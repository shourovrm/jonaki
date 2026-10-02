package app.jonaki.deciders.jev

import app.jonaki.core.deciderapi.FactCandidate
import app.jonaki.core.deciderapi.MessageQuestions
import app.jonaki.core.deciderapi.ResultCandidate
import app.jonaki.core.deciderapi.ResultQuestions
import app.jonaki.core.deciderapi.SkillOption
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * The typed questions Jev answers. The wording was measured in spike S-5
 * (spikes/jev-s5/run_s5.py holds the same text; change both together).
 */
internal object JevQuestions {
    const val SKILL_KEY = "skill"
    const val DURABLE_FACT_KEY = "durable_fact"
    const val NO_SKILL_OPTION = "none_of_these"

    /** Jev's state limit is 32k tokens with the longest question; a chat message rarely comes near this. */
    private const val MAX_MESSAGE_CHARACTERS = 8_000
    private const val MAX_SNIPPET_CHARACTERS = 500

    fun factKey(factId: Long): String = "fact_$factId"

    fun resultKey(index: Int): String = "result_$index"

    fun messageState(questions: MessageQuestions): JsonObject = buildJsonObject {
        put("user_message", questions.message.take(MAX_MESSAGE_CHARACTERS))
    }

    fun forMessage(questions: MessageQuestions): JsonObject = buildJsonObject {
        if (questions.skills.isNotEmpty()) {
            put(SKILL_KEY, skillQuestion(questions.skills))
        }
        if (questions.askDurableFact) {
            put(DURABLE_FACT_KEY, durableFactQuestion())
        }
        for (fact in questions.facts) {
            put(factKey(fact.id), factQuestion(fact))
        }
    }

    fun resultState(search: ResultQuestions): JsonObject = buildJsonObject {
        put("search_query", search.query)
        put("user_message", search.message.take(MAX_MESSAGE_CHARACTERS))
    }

    fun forResults(search: ResultQuestions): JsonObject = buildJsonObject {
        search.results.forEachIndexed { index, result ->
            put(resultKey(index), resultQuestion(result))
        }
    }

    private fun skillQuestion(skills: List<SkillOption>): JsonObject = buildJsonObject {
        put("type", "choice")
        put("instructions", "Which one skill (a saved instruction set) should the assistant load to handle `user_message`?")
        putJsonObject("criteria") {
            for (skill in skills) {
                put(skill.name, skill.description)
            }
            put(
                NO_SKILL_OPTION,
                "No listed skill fits: conversation, questions, quick lookups, calculations, " +
                    "remembering something, or a task none of the skills above describes.",
            )
        }
    }

    private fun durableFactQuestion(): JsonObject = buildJsonObject {
        put("type", "noul")
        put(
            "instructions",
            "Does `user_message` state a lasting fact about the user or their life that is worth " +
                "saving for future conversations?",
        )
        putJsonObject("criteria") {
            put(
                "true",
                "A fact that stays true for weeks or longer: family, home, job, health, preferences, plans, " +
                    "dates, contact details, or something the user asks to remember.",
            )
            put("false", "A question, a request for a task, small talk, or something that only matters right now.")
        }
    }

    private fun factQuestion(fact: FactCandidate): JsonObject = buildJsonObject {
        put("type", "noul")
        putJsonObject("instructions") {
            put("saved_fact", fact.text)
            put("question", "Would the assistant answer or act on `user_message` better if it knew `saved_fact`?")
        }
        putJsonObject("criteria") {
            put("true", "The fact changes or personalises the answer, or the message updates or contradicts the fact.")
            put("false", "The fact has nothing to do with this message.")
        }
    }

    private fun resultQuestion(result: ResultCandidate): JsonObject = buildJsonObject {
        put("type", "noul")
        putJsonObject("instructions") {
            putJsonObject("search_result") {
                put("title", result.title)
                put("link", result.url)
                put("snippet", result.snippet.take(MAX_SNIPPET_CHARACTERS))
            }
            put("question", "Could `search_result` help answer `user_message` or the search `search_query`?")
        }
        putJsonObject("criteria") {
            put("true", "The result is on the topic searched for and may hold the answer.")
            put("false", "The result is about something else.")
        }
    }
}
