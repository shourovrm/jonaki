package app.jonaki.providers.chatgptplan

import app.jonaki.core.toolapi.ImageFailure
import app.jonaki.core.toolapi.ImageOutcome
import app.jonaki.core.toolapi.ImageReference
import app.jonaki.core.toolapi.ImageRequest
import java.util.Base64
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CodexImageGeneratorTest {
    private val server = MockWebServer()
    private val request = ImageRequest("codex", "gpt-image-2-codex", "a red apple")

    /** A token whose middle part names the account "acct-1", as OpenAI's do. */
    private val token = "e30." + Base64.getUrlEncoder().withoutPadding()
        .encodeToString("""{"https://api.openai.com/auth":{"chatgpt_account_id":"acct-1"}}""".toByteArray()) + ".x"

    @After
    fun stopServer() {
        server.shutdown()
    }

    private fun generate(accessToken: () -> String = { token }): ImageOutcome = runBlocking {
        CodexImageGenerator(accessToken, OkHttpClient(), server.url("/v1").toString()).generate(request)
    }

    private fun answerWith(vararg events: String) {
        server.enqueue(MockResponse().setBody(events.joinToString("") { event -> "data: $event\n\n" }))
    }

    @Test
    fun thePictureAndTheTokenCountsAreRead() {
        answerWith(
            """{"type":"response.output_item.done","item":{"type":"image_generation_call","result":"AQID"}}""",
            """{"type":"response.completed","response":{"usage":{"input_tokens":50,"output_tokens":20}}}""",
        )

        val success = generate() as ImageOutcome.Success

        assertArrayEquals(byteArrayOf(1, 2, 3), success.bytes)
        assertEquals(listOf(50, 20), listOf(success.inputTokens, success.outputTokens))
        val sent = server.takeRequest()
        assertEquals("/v1/responses", sent.path)
        assertEquals("Bearer $token", sent.getHeader("Authorization"))
        assertEquals("acct-1", sent.getHeader("ChatGPT-Account-Id"))
    }

    @Test
    fun theRequestForcesTheImageToolAndSaysTheShapeInWords() {
        val body = CodexImageGenerator.requestBody(
            request.copy(
                aspectRatio = "16:9",
                references = listOf(ImageReference("inbox/a.png", "image/png", byteArrayOf(1, 2, 3))),
            ),
        )

        assertEquals(
            Json.parseToJsonElement("""[{"type":"image_generation","output_format":"png"}]"""),
            body["tools"],
        )
        assertEquals(Json.parseToJsonElement("""{"type":"image_generation"}"""), body["tool_choice"])
        assertEquals(
            Json.parseToJsonElement(
                """[{"role":"user","content":[{"type":"input_image","image_url":"data:image/png;base64,AQID"},{"type":"input_text","text":"a red apple\n\nAspect ratio: 16:9"}]}]""",
            ),
            body["input"],
        )
    }

    @Test
    fun anAnswerInWordsIsNoPicture() {
        answerWith("""{"type":"response.output_text.done","text":"I cannot draw that."}""", """{"type":"response.completed","response":{}}""")

        assertEquals(ImageOutcome.Failed(ImageFailure.NO_IMAGE, "I cannot draw that."), generate())
    }

    @Test
    fun aRefusedPromptIsBlocked() {
        answerWith("""{"type":"response.failed","response":{"error":{"code":"moderation_blocked","message":"Rejected by the safety system."}}}""")

        assertEquals(ImageOutcome.Failed(ImageFailure.BLOCKED, "Rejected by the safety system."), generate())
    }

    @Test
    fun aUsedUpPlanIsOutOfCredit() {
        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":{"message":"Limit reached"}}"""))

        assertEquals(ImageOutcome.Failed(ImageFailure.OUT_OF_CREDIT, "HTTP 429: Limit reached"), generate())
    }

    @Test
    fun withoutASignInNothingIsSent() {
        val failure = generate { throw ChatGptSignInException("Not signed in.") } as ImageOutcome.Failed

        assertEquals(ImageFailure.KEY_PROBLEM, failure.kind)
        assertTrue(failure.message.contains("Sign in again"))
        assertEquals(0, server.requestCount)
    }
}
