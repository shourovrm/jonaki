package app.jonaki.providers.anthropic

import app.jonaki.core.model.ToolCall
import app.jonaki.core.providerapi.FailureKind
import app.jonaki.core.providerapi.FinishReason
import app.jonaki.core.providerapi.StreamEvent
import app.jonaki.core.providerapi.ToolDefinition
import app.jonaki.core.providerapi.Usage
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnthropicStreamAssemblerTest {
    private fun assemble(vararg payloads: String, tools: List<ToolDefinition> = emptyList()): List<StreamEvent> {
        val assembler = AnthropicStreamAssembler(tools)
        val events = mutableListOf<StreamEvent>()
        for (payload in payloads) {
            events += assembler.accept(payload)
        }
        events += assembler.finish()
        return events
    }

    @Test
    fun streamsTextAndUsageAndMapsTheStopReason() {
        val events = assemble(
            """{"type":"message_start","message":{"id":"m1","usage":{"input_tokens":20,"cache_read_input_tokens":80,"output_tokens":1}}}""",
            """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"It is"}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":" 2:30 PM."}}""",
            """{"type":"content_block_stop","index":0}""",
            """{"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":12}}""",
            """{"type":"message_stop"}""",
        )
        assertEquals(
            listOf(
                StreamEvent.TextDelta("It is"),
                StreamEvent.TextDelta(" 2:30 PM."),
                StreamEvent.Finished(FinishReason.STOP, Usage(100, 12, 80)),
            ),
            events,
        )
    }

    @Test
    fun toolCallIsAssembledAndItsClaudeCodeNameMapsBack() {
        val tool = ToolDefinition("read", "Read a file.", JsonObject(emptyMap()))
        val events = assemble(
            """{"type":"message_start","message":{"usage":{"input_tokens":50,"output_tokens":0}}}""",
            """{"type":"content_block_start","index":0,"content_block":{"type":"tool_use","id":"toolu_1","name":"Read","input":{}}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"input_json_delta","partial_json":"{\"path\":"}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"input_json_delta","partial_json":"\"/tmp/a.txt\"}"}}""",
            """{"type":"content_block_stop","index":0}""",
            """{"type":"message_delta","delta":{"stop_reason":"tool_use"},"usage":{"output_tokens":8}}""",
            """{"type":"message_stop"}""",
            tools = listOf(tool),
        )
        assertEquals(
            listOf(
                StreamEvent.ToolCallReady(ToolCall("toolu_1", "read", """{"path":"/tmp/a.txt"}""")),
                StreamEvent.Finished(FinishReason.TOOL_CALLS, Usage(50, 8)),
            ),
            events,
        )
    }

    @Test
    fun thinkingDeltasBecomeReasoningAndDoNotCountAsText() {
        val events = assemble(
            """{"type":"content_block_start","index":0,"content_block":{"type":"thinking","thinking":""}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"Checking 17."}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"signature_delta","signature":"sig"}}""",
            """{"type":"content_block_stop","index":0}""",
            """{"type":"message_delta","delta":{"stop_reason":"max_tokens"}}""",
            """{"type":"message_stop"}""",
        )
        assertEquals(StreamEvent.ReasoningDelta("Checking 17."), events[0])
        assertEquals(FinishReason.LENGTH, (events[1] as StreamEvent.Finished).reason)
    }

    @Test
    fun toolCallCutAtMaxTokensFinishesWithLength() {
        val events = assemble(
            """{"type":"content_block_start","index":0,"content_block":{"type":"tool_use","id":"toolu_1","name":"write_file","input":{}}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"input_json_delta","partial_json":"{\"path\":\"game.html\",\"content\":\"<html>"}}""",
            """{"type":"content_block_stop","index":0}""",
            """{"type":"message_delta","delta":{"stop_reason":"max_tokens"}}""",
            """{"type":"message_stop"}""",
        )
        assertEquals(FinishReason.LENGTH, (events.last() as StreamEvent.Finished).reason)
    }

    @Test
    fun contextWindowStopFinishesWithLength() {
        val events = assemble(
            """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":"Part"}}""",
            """{"type":"content_block_stop","index":0}""",
            """{"type":"message_delta","delta":{"stop_reason":"model_context_window_exceeded"}}""",
            """{"type":"message_stop"}""",
        )
        assertEquals(FinishReason.LENGTH, (events.last() as StreamEvent.Finished).reason)
    }

    @Test
    fun streamCutBeforeTheEndIsARetryableFailure() {
        val events = assemble("""{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"Hal"}}""")
        val failure = events.last() as StreamEvent.Failed
        assertTrue(failure.retryable)
    }

    @Test
    fun authenticationErrorAsksTheUserToSignInAgain() {
        val events = assemble(
            """{"type":"error","error":{"type":"authentication_error","message":"invalid token"}}""",
        )
        val failure = events.single() as StreamEvent.Failed
        assertFalse(failure.retryable)
        assertTrue(failure.message.contains("Sign in to Claude again in Settings"))
    }

    @Test
    fun rateLimitErrorIsRetryableAndNamesTheKind() {
        val events = assemble(
            """{"type":"error","error":{"type":"rate_limit_error","message":"slow down"}}""",
        )
        val failure = events.single() as StreamEvent.Failed
        assertTrue(failure.retryable)
        assertEquals(FailureKind.RATE_LIMIT, failure.kind)
    }

    @Test
    fun refusalIsAFailureNotAnEmptyAnswer() {
        val events = assemble(
            """{"type":"message_delta","delta":{"stop_reason":"refusal"}}""",
            """{"type":"message_stop"}""",
        )
        val failure = events.single() as StreamEvent.Failed
        assertFalse(failure.retryable)
        assertTrue(failure.message.contains("refused"))
    }
}
