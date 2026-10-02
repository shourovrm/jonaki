package app.jonaki.deciders.jev

import app.jonaki.core.deciderapi.DeciderResult
import app.jonaki.core.deciderapi.FactCandidate
import app.jonaki.core.deciderapi.MessageDecision
import app.jonaki.core.deciderapi.MessageQuestions
import app.jonaki.core.deciderapi.ResultCandidate
import app.jonaki.core.deciderapi.ResultDecision
import app.jonaki.core.deciderapi.ResultQuestions
import app.jonaki.core.deciderapi.SkillAnswer
import app.jonaki.core.deciderapi.SkillOption
import app.jonaki.core.deciderapi.Verdict
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class JevDeciderTest {
    private val server = MockWebServer()

    @Before
    fun start() {
        server.start()
    }

    @After
    fun stop() {
        server.shutdown()
    }

    private fun decider(endpoint: JevEndpoint = JevEndpoint.OPENROUTER, timeLimitMillis: Long = 1_500) = JevDecider(
        apiKey = "test-key",
        endpoint = endpoint,
        httpClient = OkHttpClient(),
        url = server.url("/decide").toString(),
        timeLimit = timeLimitMillis.milliseconds,
    )

    private val allQuestions = MessageQuestions(
        message = "kalke class e present korbo, solar energy niye 8 ta slide banay dao",
        skills = listOf(
            SkillOption("report", "Write a researched report."),
            SkillOption("slides", "Build a slide presentation."),
        ),
        facts = listOf(FactCandidate(4, "The user does not eat beef."), FactCandidate(9, "The user teaches physics.")),
        askDurableFact = true,
    )

    private fun answerWith(answers: String, usage: String = """{"input_tokens":2280,"output_tokens":40,"cost":0.000096}""") {
        server.enqueue(MockResponse().setBody("""{"model":"typesafe/jev-1.13-20260917","answers":$answers,"usage":$usage}"""))
    }

    private fun skillAnswer(choice: String, confidence: Double) =
        """{"type":"choice","choice":"$choice","probabilities":{},"confidence":$confidence}"""

    private fun noul(probability: Double) = """{"type":"noul","noul":$probability}"""

    private fun decide(questions: MessageQuestions = allQuestions, decider: JevDecider = decider()): DeciderResult<MessageDecision> =
        runBlocking { decider.decide(questions) }

    private fun answered(result: DeciderResult<MessageDecision>): MessageDecision =
        (result as DeciderResult.Answered).decision

    private fun sentBody(): JsonObject = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject

    @Test
    fun asksEveryQuestionInOneOpenRouterCall() {
        answerWith("""{"skill":${skillAnswer("slides", 0.9)},"durable_fact":${noul(0.1)},"fact_4":${noul(0.1)},"fact_9":${noul(0.8)}}""")

        decide()

        val request = server.takeRequest()
        assertEquals("Bearer test-key", request.getHeader("Authorization"))
        val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
        assertEquals("typesafe/jev-1.13", body["model"]!!.jsonPrimitive.content)
        // Refuse rather than reach a provider that keeps or trains on prompts.
        assertEquals("deny", body["provider"]!!.jsonObject["data_collection"]!!.jsonPrimitive.content)
        assertEquals(allQuestions.message, body["state"]!!.jsonObject["user_message"]!!.jsonPrimitive.content)
        val questions = body["questions"]!!.jsonObject
        assertEquals(setOf("skill", "durable_fact", "fact_4", "fact_9"), questions.keys)
        val skillOptions = questions["skill"]!!.jsonObject["criteria"]!!.jsonObject.keys
        assertEquals(setOf("report", "slides", "none_of_these"), skillOptions)
        assertEquals("noul", questions["fact_4"]!!.jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test
    fun readsConfidentAnswers() {
        answerWith("""{"skill":${skillAnswer("slides", 0.9)},"durable_fact":${noul(0.85)},"fact_4":${noul(0.1)},"fact_9":${noul(0.8)}}""")

        val result = decide()

        val decision = answered(result)
        assertEquals(SkillAnswer.Use("slides"), decision.skill)
        assertEquals(listOf(9L), decision.keptFactIds)
        assertEquals(Verdict.YES, decision.durableFact)
        assertEquals(0.000096, (result as DeciderResult.Answered).costUsd, 1e-12)
    }

    @Test
    fun answersUnderTheThresholdAreUnsure() {
        answerWith("""{"skill":${skillAnswer("slides", 0.55)},"durable_fact":${noul(0.5)},"fact_4":${noul(0.45)},"fact_9":${noul(0.3)}}""")

        val decision = answered(decide())

        assertEquals(SkillAnswer.Unsure, decision.skill)
        assertEquals(Verdict.UNSURE, decision.durableFact)
        // An unsure fact stays in; only a confident "no" leaves it out (D-JEV-1).
        assertEquals(listOf(4L), decision.keptFactIds)
    }

    @Test
    fun confidentNoneMeansNoSkillAndConfidentNoIsNo() {
        answerWith("""{"skill":${skillAnswer("none_of_these", 0.95)},"durable_fact":${noul(0.2)},"fact_4":${noul(0.2)},"fact_9":${noul(0.2)}}""")

        val decision = answered(decide())

        assertEquals(SkillAnswer.NoSkill, decision.skill)
        assertEquals(Verdict.NO, decision.durableFact)
        assertEquals(emptyList<Long>(), decision.keptFactIds)
    }

    @Test
    fun missingOrUnknownAnswersCountAsUnsure() {
        answerWith("""{"skill":${skillAnswer("cooking", 0.99)}}""")

        val decision = answered(decide())

        assertEquals(SkillAnswer.Unsure, decision.skill)
        assertEquals(Verdict.UNSURE, decision.durableFact)
        assertEquals(listOf(4L, 9L), decision.keptFactIds)
    }

    @Test
    fun leavesOutQuestionsThatWereNotAsked() {
        answerWith("""{"durable_fact":${noul(0.9)}}""")

        val decision = answered(decide(allQuestions.copy(skills = emptyList(), facts = emptyList())))

        assertEquals(setOf("durable_fact"), sentBody()["questions"]!!.jsonObject.keys)
        assertNull(decision.skill)
        assertEquals(Verdict.YES, decision.durableFact)
    }

    @Test
    fun makesNoCallWhenNothingIsAsked() {
        val result = decide(MessageQuestions("hello", emptyList(), emptyList(), askDurableFact = false))

        assertEquals(0, server.requestCount)
        assertEquals(0.0, (result as DeciderResult.Answered).costUsd, 0.0)
    }

    @Test
    fun typeSafeDirectUsesItsModelNameAndPricesTheTokens() {
        answerWith("""{"durable_fact":${noul(0.9)}}""", usage = """{"input_tokens":1000000,"output_tokens":20}""")

        val result = decide(allQuestions.copy(skills = emptyList(), facts = emptyList()), decider(JevEndpoint.TYPESAFE))

        val body = sentBody()
        assertEquals("jev-1.13.0", body["model"]!!.jsonPrimitive.content)
        assertFalse(body.containsKey("provider"))
        // $0.042 per million input tokens; output is free.
        assertEquals(0.042, (result as DeciderResult.Answered).costUsd, 1e-9)
    }

    @Test
    fun aSlowAnswerFails() {
        server.enqueue(MockResponse().setBody("""{"answers":{}}""").setBodyDelay(2, TimeUnit.SECONDS))

        val result = decide(decider = decider(timeLimitMillis = 300))

        assertTrue(result is DeciderResult.Failed)
    }

    @Test
    fun anHttpErrorFailsWithItsCode() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"message":"No auth"}}"""))

        val result = decide()

        assertTrue((result as DeciderResult.Failed).reason.contains("401"))
    }

    @Test
    fun anUnreadableBodyFails() {
        server.enqueue(MockResponse().setBody("not json"))

        assertTrue(decide() is DeciderResult.Failed)
    }

    @Test
    fun judgesSearchResultsOneQuestionEach() {
        answerWith("""{"result_0":${noul(0.9)},"result_1":${noul(0.1)},"result_2":${noul(0.5)}}""")
        val search = ResultQuestions(
            query = "Dhaka metro line 5",
            message = "When does metro line 5 open?",
            results = listOf(
                ResultCandidate("MRT Line 5 opening date", "https://a.example", "Line 5 opens in 2028."),
                ResultCandidate("Best biryani in Dhaka", "https://b.example", "Ten places to eat."),
                ResultCandidate("Dhaka transport news", "https://c.example", "Roads and rail."),
            ),
        )

        val result = runBlocking { decider().judgeResults(search) }

        val body = sentBody()
        assertEquals(setOf("result_0", "result_1", "result_2"), body["questions"]!!.jsonObject.keys)
        assertEquals("Dhaka metro line 5", body["state"]!!.jsonObject["search_query"]!!.jsonPrimitive.content)
        assertEquals(ResultDecision(rejectedIndexes = setOf(1)), (result as DeciderResult.Answered).decision)
    }
}
