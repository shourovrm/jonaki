package app.jonaki.run

import app.jonaki.core.agent.MessageNotes
import app.jonaki.core.agent.PromptFact
import app.jonaki.core.agent.PromptSkill
import app.jonaki.core.agent.SkillNote
import app.jonaki.core.deciderapi.Decider
import app.jonaki.core.deciderapi.DeciderResult
import app.jonaki.core.deciderapi.FactCandidate
import app.jonaki.core.deciderapi.MessageDecision
import app.jonaki.core.deciderapi.MessageQuestions
import app.jonaki.core.deciderapi.ResultCandidate
import app.jonaki.core.deciderapi.ResultQuestions
import app.jonaki.core.deciderapi.SkillAnswer
import app.jonaki.core.deciderapi.SkillOption
import app.jonaki.core.deciderapi.Verdict
import app.jonaki.core.searchapi.SearchResult
import app.jonaki.tools.websearch.SearchResultFilter

/** What the decider said about one message, ready to append to it. */
data class MessageAdvice(
    /** Empty when there is nothing to add. */
    val note: String,
    val durableFact: Verdict,
    val costUsd: Double,
    /** Why the decider gave no answer, for the log; null when it answered or was not asked. */
    val failure: String? = null,
)

/**
 * Asks the decider about one user message and writes its note (D-022).
 * When the call fails or an answer is unsure, the note falls back to what
 * the system prompt would hold without a decider: every skill, and every
 * candidate fact.
 */
class MessageAdvisor(private val decider: Decider) {
    /**
     * [skills] null means the decider does not pick skills, so the system
     * prompt lists them; [facts] null means it does not pick memories, so
     * the system prompt holds them and the durable-fact question is not
     * asked either.
     */
    suspend fun advise(message: String, skills: List<PromptSkill>?, facts: List<PromptFact>?): MessageAdvice {
        val questions = MessageQuestions(
            message = message,
            skills = skills.orEmpty().map { skill -> SkillOption(skill.name, skill.description) },
            facts = facts.orEmpty().map { fact -> FactCandidate(fact.id, fact.text) },
            askDurableFact = facts != null,
        )
        val nothingToAsk = questions.skills.isEmpty() && questions.facts.isEmpty() && !questions.askDurableFact
        if (nothingToAsk) {
            return MessageAdvice(note = "", durableFact = Verdict.UNSURE, costUsd = 0.0)
        }
        val result = decider.decide(questions)
        val decision = (result as? DeciderResult.Answered)?.decision
        val note = MessageNotes.build(skillNoteFor(decision, skills.orEmpty()), keptFacts(decision, facts.orEmpty()))
        return MessageAdvice(
            note = note,
            durableFact = decision?.durableFact ?: Verdict.UNSURE,
            costUsd = (result as? DeciderResult.Answered)?.costUsd ?: 0.0,
            failure = (result as? DeciderResult.Failed)?.reason,
        )
    }

    private fun skillNoteFor(decision: MessageDecision?, skills: List<PromptSkill>): SkillNote {
        if (skills.isEmpty()) {
            return SkillNote.None
        }
        val answer = decision?.skill
        if (answer == SkillAnswer.NoSkill) {
            return SkillNote.None
        }
        if (answer is SkillAnswer.Use) {
            val picked = skills.firstOrNull { skill -> skill.name == answer.name }
            if (picked != null) {
                return SkillNote.Use(picked)
            }
        }
        return SkillNote.ListAll(skills)
    }

    private fun keptFacts(decision: MessageDecision?, facts: List<PromptFact>): List<PromptFact> {
        if (decision == null) {
            return facts
        }
        val keptIds = decision.keptFactIds.toSet()
        return facts.filter { fact -> fact.id in keptIds }
    }
}

/** web_search's result filter backed by the decider; any failure keeps every result. */
class DeciderResultFilter(
    private val decider: Decider,
    /** The user's latest message, so Jev knows what the search is for. */
    private val userMessage: String,
    private val onCost: (Double) -> Unit,
) : SearchResultFilter {
    override suspend fun keep(query: String, results: List<SearchResult>): List<SearchResult> {
        val candidates = results.map { result -> ResultCandidate(result.title, result.url, result.snippet) }
        val answer = decider.judgeResults(ResultQuestions(query, userMessage, candidates))
        if (answer !is DeciderResult.Answered) {
            return results
        }
        onCost(answer.costUsd)
        return results.filterIndexed { index, _ -> index !in answer.decision.rejectedIndexes }
    }
}
