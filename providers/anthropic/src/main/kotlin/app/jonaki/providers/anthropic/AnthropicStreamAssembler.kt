package app.jonaki.providers.anthropic

import app.jonaki.core.model.ToolCall
import app.jonaki.core.providerapi.FinishReason
import app.jonaki.core.providerapi.FailureKind
import app.jonaki.core.providerapi.StreamEvent
import app.jonaki.core.providerapi.ToolDefinition
import app.jonaki.core.providerapi.Usage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Turns Anthropic Messages stream events into [StreamEvent]s: text and
 * reasoning deltas, tool calls assembled from partial JSON, token usage and
 * the stop reason.
 */
class AnthropicStreamAssembler(private val tools: List<ToolDefinition> = emptyList()) {
    private data class OpenBlock(
        val type: String,
        val id: String? = null,
        val name: String? = null,
        val startInput: JsonObject? = null,
        val partialJson: StringBuilder = StringBuilder(),
    )

    private val openBlocks = mutableMapOf<Int, OpenBlock>()
    private var sawToolCall = false
    private var ended = false
    private var stopReason: String? = null
    private var sawUsage = false
    private var inputTokens = 0
    private var outputTokens = 0
    private var cacheReadTokens: Int? = null
    private var cacheWriteTokens = 0

    fun accept(payload: String): List<StreamEvent> {
        val event = runCatching { Json.parseToJsonElement(payload) as? JsonObject }.getOrNull() ?: return emptyList()
        return when (event.stringOrNull("type")) {
            "message_start" -> {
                event.objectOrNull("message")?.objectOrNull("usage")?.let { usage -> applyUsage(usage) }
                emptyList()
            }
            "content_block_start" -> startBlock(event)
            "content_block_delta" -> deltaEvent(event)
            "content_block_stop" -> stopBlock(event)
            "message_delta" -> {
                val delta = event.objectOrNull("delta")
                delta?.stringOrNull("stop_reason")?.let { reason -> stopReason = reason }
                event.objectOrNull("usage")?.let { usage -> applyUsage(usage) }
                emptyList()
            }
            "message_stop" -> finishStream()
            "error" -> failStream(event.objectOrNull("error"))
            else -> emptyList()
        }
    }

    /** Called when the stream closes; a stream cut before its last event is a failure the user may retry. */
    fun finish(): List<StreamEvent> {
        if (ended) {
            return emptyList()
        }
        ended = true
        return listOf(StreamEvent.Failed("The reply from Claude stopped before it was complete.", retryable = true))
    }

    private fun startBlock(event: JsonObject): List<StreamEvent> {
        val index = event.intOrNull("index") ?: return emptyList()
        val block = event.objectOrNull("content_block") ?: return emptyList()
        return when (val type = block.stringOrNull("type")) {
            "text" -> {
                openBlocks[index] = OpenBlock(type)
                val initialText = block.stringOrNull("text").orEmpty()
                if (initialText.isEmpty()) emptyList() else listOf(StreamEvent.TextDelta(initialText))
            }
            "thinking" -> {
                openBlocks[index] = OpenBlock(type)
                emptyList()
            }
            "redacted_thinking" -> {
                openBlocks[index] = OpenBlock(type)
                listOf(StreamEvent.ReasoningDelta("[Reasoning redacted]"))
            }
            "tool_use" -> {
                openBlocks[index] = OpenBlock(
                    type = type,
                    id = block.stringOrNull("id"),
                    name = block.stringOrNull("name"),
                    startInput = block.objectOrNull("input"),
                )
                emptyList()
            }
            else -> emptyList()
        }
    }

    private fun deltaEvent(event: JsonObject): List<StreamEvent> {
        val index = event.intOrNull("index") ?: return emptyList()
        val block = openBlocks[index] ?: return emptyList()
        val delta = event.objectOrNull("delta") ?: return emptyList()
        return when (delta.stringOrNull("type")) {
            "text_delta" -> {
                val text = delta.stringOrNull("text")
                if (block.type == "text" && !text.isNullOrEmpty()) listOf(StreamEvent.TextDelta(text)) else emptyList()
            }
            "thinking_delta" -> {
                val thinking = delta.stringOrNull("thinking")
                if (block.type == "thinking" && !thinking.isNullOrEmpty()) {
                    listOf(StreamEvent.ReasoningDelta(thinking))
                } else {
                    emptyList()
                }
            }
            "input_json_delta" -> {
                if (block.type == "tool_use") {
                    block.partialJson.append(delta.stringOrNull("partial_json").orEmpty())
                }
                emptyList()
            }
            else -> emptyList()
        }
    }

    private fun stopBlock(event: JsonObject): List<StreamEvent> {
        val index = event.intOrNull("index") ?: return emptyList()
        val block = openBlocks.remove(index) ?: return emptyList()
        if (block.type != "tool_use") {
            return emptyList()
        }
        sawToolCall = true
        val argumentsJson = when {
            block.partialJson.isNotEmpty() -> block.partialJson.toString()
            block.startInput != null && block.startInput.isNotEmpty() -> block.startInput.toString()
            else -> "{}"
        }
        val toolName = AnthropicRequestBody.originalToolName(block.name.orEmpty(), tools)
        val toolCall = ToolCall(id = block.id.orEmpty(), toolName = toolName, argumentsJson = argumentsJson)
        return listOf(StreamEvent.ToolCallReady(toolCall))
    }

    private fun applyUsage(usage: JsonObject): Unit {
        sawUsage = true
        usage.intOrNull("input_tokens")?.let { tokens -> inputTokens = tokens }
        usage.intOrNull("output_tokens")?.let { tokens -> outputTokens = tokens }
        usage.intOrNull("cache_read_input_tokens")?.let { tokens -> cacheReadTokens = tokens }
        usage.intOrNull("cache_creation_input_tokens")?.let { tokens -> cacheWriteTokens = tokens }
    }

    private fun finishStream(): List<StreamEvent> {
        ended = true
        val reason = stopReason
        if (reason == "refusal" || reason == "sensitive") {
            val detail = if (reason == "refusal") "Claude refused to complete the request." else "Claude stopped with: sensitive."
            return listOf(StreamEvent.Failed(detail, retryable = false))
        }
        if (reason == "pause_turn" && !sawToolCall) {
            // Anthropic asks for the same turn again; itself holds no error.
            return listOf(StreamEvent.Finished(FinishReason.STOP, usageOrNull()))
        }
        val finish = when {
            // Both cut the reply short, even inside a tool call: the first at max_tokens, the second at the context window.
            reason == "max_tokens" || reason == "model_context_window_exceeded" -> FinishReason.LENGTH
            sawToolCall || reason == "tool_use" -> FinishReason.TOOL_CALLS
            reason == "end_turn" || reason == "stop_sequence" || reason == "pause_turn" -> FinishReason.STOP
            else -> FinishReason.OTHER
        }
        return listOf(StreamEvent.Finished(finish, usageOrNull()))
    }

    private fun failStream(error: JsonObject?): List<StreamEvent> {
        ended = true
        val type = error?.stringOrNull("type")
        val message = error?.stringOrNull("message") ?: "no details"
        if (type == "authentication_error" || type == "permission_error") {
            return listOf(
                StreamEvent.Failed(
                    "Claude no longer accepts this sign-in: $message. Sign in to Claude again in Settings.",
                    retryable = false,
                ),
            )
        }
        val retryable = type == "overloaded_error" || type == "api_error" ||
            type == "rate_limit_error" || type == "timeout_error"
        val kind = if (type == "rate_limit_error") FailureKind.RATE_LIMIT else null
        return listOf(StreamEvent.Failed("Claude failed: $message", retryable, kind))
    }

    private fun usageOrNull(): Usage? {
        if (!sawUsage) {
            return null
        }
        val cached = cacheReadTokens
        // Anthropic counts cache reads and writes apart from input_tokens; the app's
        // input count is the whole prompt, as OpenRouter reports it.
        val wholeInput = inputTokens + (cached ?: 0) + cacheWriteTokens
        return Usage(inputTokens = wholeInput, outputTokens = outputTokens, cachedInputTokens = cached)
    }
}
