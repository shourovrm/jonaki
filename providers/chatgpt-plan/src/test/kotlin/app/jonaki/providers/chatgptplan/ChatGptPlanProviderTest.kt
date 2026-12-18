package app.jonaki.providers.chatgptplan

import app.jonaki.core.model.Message
import app.jonaki.core.model.Role
import app.jonaki.core.providerapi.ChatRequest
import app.jonaki.core.providerapi.FinishReason
import app.jonaki.core.providerapi.StreamEvent
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatGptPlanProviderTest {
    private val server = MockWebServer()
    private val request = ChatRequest("gpt-6-luna", "Be brief.", listOf(Message(Role.USER, "hi")))

    @After
    fun stopServer() {
        server.shutdown()
    }

    private fun provider(accessToken: () -> String = { "token-1" }) =
        ChatGptPlanProvider(accessToken, OkHttpClient(), server.url("/v1").toString())

    @Test
    fun streamsTheReplyWithTheBearerToken() = runBlocking {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "text/event-stream").setBody(
                "event: response.output_text.delta\n" +
                    "data: {\"type\":\"response.output_text.delta\",\"delta\":\"ok\"}\n\n" +
                    "data: {\"type\":\"response.completed\",\"response\":{\"usage\":{\"input_tokens\":5,\"output_tokens\":1}}}\n\n",
            ),
        )
        val events = provider().stream(request).toList()
        assertEquals(StreamEvent.TextDelta("ok"), events[0])
        assertEquals(FinishReason.STOP, (events[1] as StreamEvent.Finished).reason)
        val sent = server.takeRequest()
        assertEquals("/v1/responses", sent.path)
        assertEquals("Bearer token-1", sent.getHeader("Authorization"))
    }

    @Test
    fun revokedSignInAsksTheUserToSignInAgain() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"message":"Unauthorized"}}"""))
        val failure = provider().stream(request).toList().single() as StreamEvent.Failed
        assertFalse(failure.retryable)
        assertTrue(failure.message.contains("Sign in to ChatGPT again"))
    }

    @Test
    fun failedRefreshSendsNoRequest() = runBlocking {
        val failure = provider { throw ChatGptSignInException("Not signed in.") }.stream(request).toList().single() as StreamEvent.Failed
        assertEquals("Not signed in. Sign in to ChatGPT again in Settings.", failure.message)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun detailOnlyErrorsKeepTheServiceWords() {
        val failure = ChatGptPlanProvider.failureFor(400, """{"detail":"Input must be a list"}""")
        assertEquals("ChatGPT answered HTTP 400: Input must be a list", failure.message)
    }
}
