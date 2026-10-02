package app.jonaki.deciders.jev

import app.jonaki.core.deciderapi.Decider
import app.jonaki.core.deciderapi.DeciderResult
import app.jonaki.core.deciderapi.MessageDecision
import app.jonaki.core.deciderapi.MessageQuestions
import app.jonaki.core.deciderapi.ResultDecision
import app.jonaki.core.deciderapi.ResultQuestions
import app.jonaki.core.deciderapi.SkillAnswer
import app.jonaki.core.deciderapi.Verdict
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.toJavaDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * TypeSafe's Jev as the app's decider (D-022): one call with every question
 * at once, answers below [CONFIDENCE_THRESHOLD] treated as unsure, and the
 * whole call given up after [timeLimit] so a slow Jev never holds up a
 * message by more than that.
 */
class JevDecider(
    private val apiKey: String,
    private val endpoint: JevEndpoint,
    httpClient: OkHttpClient,
    /** Tests point this at a local server. */
    private val url: String = endpoint.url,
    private val timeLimit: Duration = DEFAULT_TIME_LIMIT,
) : Decider {
    private val httpClient: OkHttpClient = httpClient.newBuilder().callTimeout(timeLimit.toJavaDuration()).build()

    override suspend fun decide(questions: MessageQuestions): DeciderResult<MessageDecision> {
        val asked = JevQuestions.forMessage(questions)
        if (asked.isEmpty()) {
            return DeciderResult.Answered(MessageDecision(skill = null, keptFactIds = emptyList(), durableFact = Verdict.UNSURE), 0.0, 0)
        }
        return when (val reply = call(JevQuestions.messageState(questions), asked)) {
            is Reply.Failed -> DeciderResult.Failed(reply.reason)
            is Reply.Answers -> DeciderResult.Answered(messageDecision(questions, reply.answers), reply.costUsd, reply.elapsedMillis)
        }
    }

    override suspend fun judgeResults(search: ResultQuestions): DeciderResult<ResultDecision> {
        if (search.results.isEmpty()) {
            return DeciderResult.Answered(ResultDecision(emptySet()), 0.0, 0)
        }
        return when (val reply = call(JevQuestions.resultState(search), JevQuestions.forResults(search))) {
            is Reply.Failed -> DeciderResult.Failed(reply.reason)
            is Reply.Answers -> {
                val rejected = search.results.indices.filter { index ->
                    verdictOf(reply.answers, JevQuestions.resultKey(index)) == Verdict.NO
                }
                DeciderResult.Answered(ResultDecision(rejected.toSet()), reply.costUsd, reply.elapsedMillis)
            }
        }
    }

    private fun messageDecision(questions: MessageQuestions, answers: JsonObject): MessageDecision {
        val skill = if (questions.skills.isEmpty()) {
            null
        } else {
            skillAnswerOf(answers, questions.skills.map { option -> option.name }.toSet())
        }
        val keptFactIds = questions.facts
            .filter { fact -> verdictOf(answers, JevQuestions.factKey(fact.id)) != Verdict.NO }
            .map { fact -> fact.id }
        val durableFact = if (questions.askDurableFact) verdictOf(answers, JevQuestions.DURABLE_FACT_KEY) else Verdict.UNSURE
        return MessageDecision(skill, keptFactIds, durableFact)
    }

    private fun skillAnswerOf(answers: JsonObject, skillNames: Set<String>): SkillAnswer {
        val answer = answers[JevQuestions.SKILL_KEY] as? JsonObject ?: return SkillAnswer.Unsure
        val choice = (answer["choice"] as? JsonPrimitive)?.contentOrNull
        val confidence = (answer["confidence"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
        if (confidence < CONFIDENCE_THRESHOLD) {
            return SkillAnswer.Unsure
        }
        if (choice == JevQuestions.NO_SKILL_OPTION) {
            return SkillAnswer.NoSkill
        }
        if (choice != null && choice in skillNames) {
            return SkillAnswer.Use(choice)
        }
        // A name Jev made up is no answer.
        return SkillAnswer.Unsure
    }

    /** A noul is a yes probability; Jev is sure when it is at least 0.6 one way or the other. */
    private fun verdictOf(answers: JsonObject, key: String): Verdict {
        val answer = answers[key] as? JsonObject ?: return Verdict.UNSURE
        val probability = (answer["noul"] as? JsonPrimitive)?.doubleOrNull ?: return Verdict.UNSURE
        if (probability >= CONFIDENCE_THRESHOLD) {
            return Verdict.YES
        }
        if (probability <= 1 - CONFIDENCE_THRESHOLD) {
            return Verdict.NO
        }
        return Verdict.UNSURE
    }

    private sealed interface Reply {
        data class Answers(val answers: JsonObject, val costUsd: Double, val elapsedMillis: Long) : Reply

        data class Failed(val reason: String) : Reply
    }

    private suspend fun call(state: JsonObject, questions: JsonObject): Reply = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("model", endpoint.model)
            if (endpoint == JevEndpoint.OPENROUTER) {
                // Refuse rather than reach a provider that keeps or trains on prompts.
                putJsonObject("provider") {
                    put("data_collection", "deny")
                    put("zdr", true)
                }
            }
            put("state", state)
            put("questions", questions)
        }
        val call = httpClient.newCall(
            Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $apiKey")
                .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build(),
        )
        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { call.cancel() }
        val started = System.nanoTime()
        try {
            call.execute().use { response ->
                val bodyText = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext Reply.Failed("Jev answered HTTP ${response.code}: ${bodyText.take(200)}")
                }
                val elapsedMillis = (System.nanoTime() - started) / 1_000_000
                readReply(bodyText, elapsedMillis)
            }
        } catch (networkError: IOException) {
            // A call over the time limit ends here too, as an InterruptedIOException.
            Reply.Failed("Could not reach Jev within $timeLimit: ${networkError.message}")
        } finally {
            cancelHandle?.dispose()
        }
    }

    private fun readReply(bodyText: String, elapsedMillis: Long): Reply {
        val root = try {
            Json.parseToJsonElement(bodyText) as? JsonObject
        } catch (error: SerializationException) {
            null
        } ?: return Reply.Failed("Jev's answer is not a JSON object")
        val answers = root["answers"] as? JsonObject ?: return Reply.Failed("Jev's answer has no answers")
        return Reply.Answers(answers, costOf(root["usage"] as? JsonObject), elapsedMillis)
    }

    private fun costOf(usage: JsonObject?): Double {
        if (usage == null) {
            return 0.0
        }
        val reportedCost = (usage["cost"] as? JsonPrimitive)?.doubleOrNull
        if (reportedCost != null) {
            return reportedCost
        }
        val inputTokens = (usage["input_tokens"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
        return inputTokens * JevEndpoint.PRICE_PER_INPUT_TOKEN_USD
    }

    companion object {
        /** D-022: answers less sure than this are ignored. */
        const val CONFIDENCE_THRESHOLD = 0.6

        /** D-022: a slower call is ignored. */
        val DEFAULT_TIME_LIMIT: Duration = 1_500.milliseconds

        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
    }
}
