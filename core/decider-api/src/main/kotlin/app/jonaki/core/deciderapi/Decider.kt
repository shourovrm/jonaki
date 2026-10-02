package app.jonaki.core.deciderapi

/**
 * A small, fast model that answers typed questions about the user's message
 * so the main model sees less (D-022). Each decider is one module under
 * deciders/ (D-007). A decider applies its own confidence threshold and time
 * limit: an answer it is not sure of comes back as unsure, and a call that
 * fails or is too slow comes back as [DeciderResult.Failed]. Callers then
 * do what the app does without a decider.
 */
interface Decider {
    /** One call per user message, with every question asked at once. */
    suspend fun decide(questions: MessageQuestions): DeciderResult<MessageDecision>

    /** Which web_search results are worth the main model's tokens. */
    suspend fun judgeResults(search: ResultQuestions): DeciderResult<ResultDecision>
}

data class SkillOption(val name: String, val description: String)

data class FactCandidate(val id: Long, val text: String)

/** An empty list or false leaves that question out of the call. */
data class MessageQuestions(
    /** The user's text alone, without the time line or attachments line. */
    val message: String,
    val skills: List<SkillOption>,
    val facts: List<FactCandidate>,
    val askDurableFact: Boolean,
)

sealed interface SkillAnswer {
    data class Use(val name: String) : SkillAnswer

    /** Sure that no listed skill fits. */
    data object NoSkill : SkillAnswer

    data object Unsure : SkillAnswer
}

enum class Verdict {
    YES,
    NO,
    UNSURE,
}

data class MessageDecision(
    /** Null when no skills were asked about. */
    val skill: SkillAnswer?,
    /** Candidates the decider did not reject with confidence, in the order asked; empty when none were asked. */
    val keptFactIds: List<Long>,
    /** UNSURE when the question was not asked. */
    val durableFact: Verdict,
)

data class ResultCandidate(val title: String, val url: String, val snippet: String)

data class ResultQuestions(
    val query: String,
    /** The user's message that led to the search; empty when unknown. */
    val message: String,
    val results: List<ResultCandidate>,
)

data class ResultDecision(
    /** Positions in [ResultQuestions.results] the decider rejected with confidence. */
    val rejectedIndexes: Set<Int>,
)

sealed interface DeciderResult<out T> {
    data class Answered<T>(
        val decision: T,
        /** What the call cost, as the service reported or as its price per token gives. */
        val costUsd: Double,
        val elapsedMillis: Long,
    ) : DeciderResult<T>

    /** Off-line, refused, too slow or unreadable; [reason] is for the log. */
    data class Failed(val reason: String) : DeciderResult<Nothing>
}
