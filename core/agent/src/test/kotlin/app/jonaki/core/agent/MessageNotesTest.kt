package app.jonaki.core.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageNotesTest {
    private fun skill(name: String, description: String) =
        PromptSkill(name = name, description = description, path = "/skills/$name/SKILL.md")

    private fun fact(id: Long, text: String) =
        PromptFact(id = id, text = text, isGlobal = true, pinned = false, lastUsedAtMillis = null)

    private val savedMessage = "[Friday 3 October 2026, 10:00 Asia/Dhaka]\nWhat should I cook tonight?"

    @Test
    fun nothingToSayMeansNoNote() {
        val note = MessageNotes.build(SkillNote.None, facts = emptyList())

        assertEquals("", note)
        assertEquals(savedMessage, MessageNotes.appendTo(savedMessage, note))
    }

    @Test
    fun namesThePickedSkillAndTheKeptFacts() {
        val note = MessageNotes.build(
            SkillNote.Use(skill("slides", "Build a slide presentation.")),
            facts = listOf(fact(7, "The user has type 2 diabetes."), fact(4, "The user does not eat beef.")),
        )

        assertEquals(
            "[Notes from Jonaki for this message, not written by the user]\n" +
                "Skill for this task: read /skills/slides/SKILL.md with read_file first and follow it.\n" +
                "Saved facts that may help ([id] is for the memory tool):\n" +
                "- [4] The user does not eat beef.\n" +
                "- [7] The user has type 2 diabetes.",
            note,
        )
    }

    @Test
    fun anUnsurePickListsEverySkill() {
        val note = MessageNotes.build(
            SkillNote.ListAll(listOf(skill("slides", "Make a deck."), skill("report", "Write a report."))),
            facts = emptyList(),
        )

        assertTrue(note.contains("- report: Write a report. (/skills/report/SKILL.md)"))
        assertTrue(note.contains("- slides: Make a deck. (/skills/slides/SKILL.md)"))
    }

    @Test
    fun theNoteGoesAfterTheAttachmentsAndLeavesThemReadable() {
        val withAttachment = AttachmentLine.appendTo(savedMessage, listOf("inbox/photo.jpg"))
        val note = MessageNotes.build(SkillNote.None, listOf(fact(4, "The user does not eat beef.")))

        val stored = MessageNotes.appendTo(withAttachment, note)

        assertEquals(listOf("inbox/photo.jpg"), AttachmentLine.pathsIn(stored))
        assertEquals(withAttachment, MessageNotes.withoutNote(stored))
    }

    @Test
    fun aMessageWithoutANoteIsUnchanged() {
        assertEquals(savedMessage, MessageNotes.withoutNote(savedMessage))
    }

    @Test
    fun lineBreaksInsideAFactBecomeSpaces() {
        val note = MessageNotes.build(SkillNote.None, listOf(fact(2, "Lives in\nDhaka")))

        assertTrue(note.endsWith("- [2] Lives in Dhaka"))
    }
}
