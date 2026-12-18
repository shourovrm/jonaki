package app.jonaki.providers.chatgptplan

import app.jonaki.core.model.ToolCall
import app.jonaki.core.providerapi.FinishReason
import app.jonaki.core.providerapi.StreamEvent
import app.jonaki.core.providerapi.Usage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponsesStreamAssemblerTest {
    private fun assemble(vararg payloads: String): List<StreamEvent> {
        val assembler = ResponsesStreamAssembler()
        val events = mutableListOf<StreamEvent>()
        for (payload in payloads) {
            events += assembler.accept(payload)
        }
        events += assembler.finish()
        return events
    }

    @Test
    fun streamsReasoningAndTextThenUsage() {
        val events = assemble(
            """{"type":"response.created","response":{"status":"in_progress"}}""",
            """{"type":"response.reasoning_summary_text.delta","delta":"Checking 17."}""",
            """{"type":"response.output_text.delta","delta":"It is"}""",
            """{"type":"response.output_text.delta","delta":" 2:30 PM."}""",
            """{"type":"response.completed","response":{"status":"completed",
               "usage":{"input_tokens":99,"input_tokens_details":{"cached_tokens":64},"output_tokens":15}}}""",
        )
        assertEquals(
            listOf(
                StreamEvent.ReasoningDelta("Checking 17."),
                StreamEvent.TextDelta("It is"),
                StreamEvent.TextDelta(" 2:30 PM."),
                StreamEvent.Finished(FinishReason.STOP, Usage(99, 15, 64)),
            ),
            events,
        )
    }

    @Test
    fun toolCallArrivesWholeAndFinishesAsToolCalls() {
        val events = assemble(
            """{"type":"response.function_call_arguments.delta","delta":"{\"city\""}""",
            """{"type":"response.output_item.done","item":{"type":"function_call","call_id":"call_1",
               "name":"clock","arguments":"{\"city\":\"Dhaka\"}"}}""",
            """{"type":"response.completed","response":{"usage":{"input_tokens":65,"output_tokens":18}}}""",
        )
        assertEquals(StreamEvent.ToolCallReady(ToolCall("call_1", "clock", """{"city":"Dhaka"}""")), events[0])
        assertEquals(FinishReason.TOOL_CALLS, (events[1] as StreamEvent.Finished).reason)
        assertEquals(2, events.size)
    }

    @Test
    fun streamCutBeforeTheEndIsARetryableFailure() {
        val events = assemble("""{"type":"response.output_text.delta","delta":"Hal"}""")
        val failure = events.last() as StreamEvent.Failed
        assertTrue(failure.retryable)
    }

    @Test
    fun incompleteForOutputLimitFinishesAsLength() {
        val events = assemble(
            """{"type":"response.incomplete","response":{"incomplete_details":{"reason":"max_output_tokens"}}}""",
        )
        assertEquals(listOf(StreamEvent.Finished(FinishReason.LENGTH, null)), events)
    }

    @Test
    fun failedResponseNamesTheServiceMessage() {
        val events = assemble(
            """{"type":"response.failed","response":{"error":{"code":"invalid_prompt","message":"Bad input"}}}""",
        )
        val failure = events.single() as StreamEvent.Failed
        assertEquals("ChatGPT failed: Bad input", failure.message)
        assertFalse(failure.retryable)
    }
}
