package app.jonaki.providers.anthropic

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

class AnthropicProviderTest {
    private val server = MockWebServer()
    private val request = ChatRequest("claude-sonnet-5", "Be brief.", listOf(Message(Role.USER, "hi")))

    @After
    fun stopServer() {
        server.shutdown()
    }

    private fun provider(accessToken: () -> String = { "sk-ant-oat01-token" }) =
        AnthropicProvider(accessToken, OkHttpClient(), server.url("").toString().trimEnd('/'))

    @Test
    fun streamsTheReplyWithTheClaudeCodeHeaders() = runBlocking {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "text/event-stream").setBody(
                "event: message_start\n" +
                    "data: {\"type\":\"message_start\",\"message\":{\"usage\":{\"input_tokens\":5,\"output_tokens\":0}}}\n\n" +
                    "data: {\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}\n\n" +
                    "data: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"ok\"}}\n\n" +
                    "data: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"},\"usage\":{\"output_tokens\":1}}\n\n" +
                    "data: {\"type\":\"message_stop\"}\n\n",
            ),
        )
        val events = provider().stream(request).toList()
        assertEquals(StreamEvent.TextDelta("ok"), events[0])
        assertEquals(FinishReason.STOP, (events[1] as StreamEvent.Finished).reason)
        val sent = server.takeRequest()
        assertEquals("/v1/messages", sent.path)
        assertEquals("Bearer sk-ant-oat01-token", sent.getHeader("Authorization"))
        assertTrue(sent.getHeader("anthropic-beta")!!.contains("oauth-2025-04-20"))
        assertTrue(sent.getHeader("anthropic-beta")!!.contains("claude-code-20250219"))
        assertEquals("2023-06-01", sent.getHeader("anthropic-version"))
        assertTrue(sent.getHeader("user-agent")!!.startsWith("claude-cli/"))
        assertEquals("cli", sent.getHeader("x-app"))
    }

    @Test
    fun revokedSignInAsksTheUserToSignInAgain() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"type":"error","error":{"type":"authentication_error","message":"Unauthorized"}}"""))
        val failure = provider().stream(request).toList().single() as StreamEvent.Failed
        assertFalse(failure.retryable)
        assertTrue(failure.message.contains("Sign in to Claude again"))
    }

    @Test
    fun failedTokenRefreshSendsNoRequest() = runBlocking {
        val failure = provider { throw AnthropicSignInException("Not signed in.") }.stream(request).toList().single() as StreamEvent.Failed
        assertEquals("Not signed in. Sign in to Claude again in Settings.", failure.message)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun errorBodyKeepsTheServiceWords() {
        val failure = AnthropicProvider.failureFor(400, """{"type":"error","error":{"type":"invalid_request_error","message":"Bad input"}}""")
        assertEquals("Claude answered HTTP 400: Bad input", failure.message)
    }
}
