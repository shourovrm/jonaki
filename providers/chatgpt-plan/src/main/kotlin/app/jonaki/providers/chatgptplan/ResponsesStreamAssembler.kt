package app.jonaki.providers.chatgptplan

import app.jonaki.core.model.ToolCall
import app.jonaki.core.providerapi.FinishReason
import app.jonaki.core.providerapi.StreamEvent
import app.jonaki.core.providerapi.Usage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Turns the Responses API's stream events into [StreamEvent]s. Unlike chat
 * completions, a tool call arrives whole in "response.output_item.done", so
 * nothing is pieced together here.
 */
class ResponsesStreamAssembler {
    private var sawToolCall = false
    private var ended = false

    fun accept(payload: String): List<StreamEvent> {
        val event = runCatching { Json.parseToJsonElement(payload) as? JsonObject }.getOrNull() ?: return emptyList()
        return when (event.stringOrNull("type")) {
            "response.output_text.delta" -> textEvent(event) { text -> StreamEvent.TextDelta(text) }
            "response.reasoning_summary_text.delta" -> textEvent(event) { text -> StreamEvent.ReasoningDelta(text) }
            "response.output_item.done" -> toolCallEvent(event.objectOrNull("item"))
            "response.completed" -> finish(if (sawToolCall) FinishReason.TOOL_CALLS else FinishReason.STOP, event)
            "response.incomplete" -> finish(incompleteReason(event), event)
            "response.failed" -> fail(event.objectOrNull("response")?.objectOrNull("error"))
            "error" -> fail(event)
            else -> emptyList()
        }
    }

    /** Called when the stream closes; a stream cut before its last event is a failure the user may retry. */
    fun finish(): List<StreamEvent> {
        if (ended) {
            return emptyList()
        }
        ended = true
        return listOf(StreamEvent.Failed("The reply from ChatGPT stopped before it was complete.", retryable = true))
    }

    private fun textEvent(event: JsonObject, wrap: (String) -> StreamEvent): List<StreamEvent> {
        val text = event.stringOrNull("delta")
        if (text.isNullOrEmpty()) {
            return emptyList()
        }
        return listOf(wrap(text))
    }

    private fun toolCallEvent(item: JsonObject?): List<StreamEvent> {
        if (item == null || item.stringOrNull("type") != "function_call") {
            return emptyList()
        }
        sawToolCall = true
        val toolCall = ToolCall(
            id = item.stringOrNull("call_id").orEmpty(),
            toolName = item.stringOrNull("name").orEmpty(),
            argumentsJson = item.stringOrNull("arguments") ?: "{}",
        )
        return listOf(StreamEvent.ToolCallReady(toolCall))
    }

    private fun incompleteReason(event: JsonObject): FinishReason {
        val reason = event.objectOrNull("response")?.objectOrNull("incomplete_details")?.stringOrNull("reason")
        return if (reason == "max_output_tokens") FinishReason.LENGTH else FinishReason.OTHER
    }

    private fun finish(reason: FinishReason, event: JsonObject): List<StreamEvent> {
        ended = true
        return listOf(StreamEvent.Finished(reason, usageOf(event.objectOrNull("response")?.objectOrNull("usage"))))
    }

    private fun fail(error: JsonObject?): List<StreamEvent> {
        ended = true
        val message = error?.stringOrNull("message") ?: "no details"
        // A server error may pass on a second try; anything else will fail the same way again.
        val retryable = error?.stringOrNull("code") == "server_error"
        return listOf(StreamEvent.Failed("ChatGPT failed: $message", retryable))
    }

    /** Reasoning tokens are already counted in output_tokens. */
    private fun usageOf(usage: JsonObject?): Usage? {
        if (usage == null) {
            return null
        }
        return Usage(
            inputTokens = usage.intOrNull("input_tokens") ?: 0,
            outputTokens = usage.intOrNull("output_tokens") ?: 0,
            cachedInputTokens = usage.objectOrNull("input_tokens_details")?.intOrNull("cached_tokens"),
        )
    }
}
