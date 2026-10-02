package app.jonaki.core.agent

/** What a message's note says about skills (D-022). */
sealed interface SkillNote {
    /** The decider picked this skill with confidence. */
    data class Use(val skill: PromptSkill) : SkillNote

    /** The decider was unsure or failed, so the model chooses from the full list, as without a decider. */
    data class ListAll(val skills: List<PromptSkill>) : SkillNote

    /** No skill fits, or skills are not picked per message. */
    data object None : SkillNote
}

/**
 * The decider's hints for one user message (D-022). They are appended to the
 * saved user message, never to the system prompt, so the prompt cache holds
 * (D-005), and later requests resend the same bytes. The chat hides them
 * with [withoutNote].
 */
object MessageNotes {
    private const val HEADER = "[Notes from Jonaki for this message, not written by the user]"
    private const val SEPARATOR = "\n\n"
    private const val FACTS_HEADER = "Saved facts that may help ([id] is for the memory tool):"

    fun build(skillNote: SkillNote, facts: List<PromptFact>): String {
        val lines = mutableListOf<String>()
        when (skillNote) {
            is SkillNote.Use -> lines += "Skill for this task: read ${skillNote.skill.path} with read_file first and follow it."
            is SkillNote.ListAll -> lines += SkillSection.build(skillNote.skills).lines()
            SkillNote.None -> {}
        }
        if (facts.isNotEmpty()) {
            lines += FACTS_HEADER
            // Id order, like the memory section, so the same facts always give the same bytes.
            lines += facts.sortedBy { fact -> fact.id }.map { fact -> "- [${fact.id}] " + fact.text.replace('\n', ' ') }
        }
        if (lines.isEmpty()) {
            return ""
        }
        return (listOf(HEADER) + lines).joinToString("\n")
    }

    fun appendTo(message: String, note: String): String {
        if (note.isEmpty()) {
            return message
        }
        return message.trimEnd() + SEPARATOR + note
    }

    /** The message as the user wrote it, for the chat, copying and editing. */
    fun withoutNote(message: String): String {
        val noteStart = message.lastIndexOf(SEPARATOR + HEADER)
        if (noteStart < 0) {
            return message
        }
        return message.substring(0, noteStart)
    }
}
