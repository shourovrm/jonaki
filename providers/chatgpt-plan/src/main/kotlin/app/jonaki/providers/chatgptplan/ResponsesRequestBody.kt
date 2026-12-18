package app.jonaki.providers.chatgptplan

import app.jonaki.core.model.Message
import app.jonaki.core.model.Role
import app.jonaki.core.providerapi.ChatRequest
import app.jonaki.core.providerapi.ThinkingLevel
import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Builds the JSON body of a streaming Responses API request, the only format
 * a ChatGPT plan token is accepted on (D-201). Checked by hand on 2026-12-18:
 * input must be a list, stream must be true, and nothing is stored, so every
 * request carries the whole thread.
 */
object ResponsesRequestBody {
    fun build(request: ChatRequest): JsonObject = buildJsonObject {
        put("model", request.model)
        put("store", false)
        put("stream", true)
        put("instructions", request.systemPrompt)
        request.maxOutputTokens?.let { put("max_output_tokens", it) }
        request.thinkingLevel?.let { level ->
            putJsonObject("reasoning") {
                put("effort", effortOf(level))
                if (level != ThinkingLevel.OFF) {
                    put("summary", "auto")
                }
            }
        }
        putJsonArray("input") {
            for (message in request.messages) {
                addMessage(message)
            }
        }
        if (request.tools.isNotEmpty()) {
            putJsonArray("tools") {
                for (tool in request.tools) {
                    addJsonObject {
                        put("type", "function")
                        put("name", tool.name)
                        put("description", tool.description)
                        put("parameters", tool.parameterSchema)
                    }
                }
            }
            if (!request.toolsCallable) {
                put("tool_choice", "none")
            }
        }
    }

    private fun JsonArrayBuilder.addMessage(message: Message) {
        when (message.role) {
            Role.USER -> addUserMessage(message)
            Role.ASSISTANT -> addAssistantMessage(message)
            Role.TOOL -> addJsonObject {
                put("type", "function_call_output")
                put("call_id", message.toolCallId)
                put("output", message.text)
            }
        }
    }

    private fun JsonArrayBuilder.addUserMessage(message: Message) {
        addJsonObject {
            put("role", "user")
            putJsonArray("content") {
                if (message.text.isNotEmpty()) {
                    addJsonObject {
                        put("type", "input_text")
                        put("text", message.text)
                    }
                }
                for (image in message.images) {
                    addJsonObject {
                        put("type", "input_image")
                        put("image_url", "data:${image.mimeType};base64,${image.base64Data}")
                    }
                }
            }
        }
    }

    /** In this format an answer's text and each of its tool calls are separate items. */
    private fun JsonArrayBuilder.addAssistantMessage(message: Message) {
        if (message.text.isNotEmpty()) {
            addJsonObject {
                put("role", "assistant")
                putJsonArray("content") {
                    addJsonObject {
                        put("type", "output_text")
                        put("text", message.text)
                    }
                }
            }
        }
        for (toolCall in message.toolCalls) {
            addJsonObject {
                put("type", "function_call")
                put("call_id", toolCall.id)
                put("name", toolCall.toolName)
                put("arguments", toolCall.argumentsJson)
            }
        }
    }

    private fun effortOf(level: ThinkingLevel): String = when (level) {
        ThinkingLevel.OFF -> "none"
        ThinkingLevel.LOW -> "low"
        ThinkingLevel.MEDIUM -> "medium"
        ThinkingLevel.HIGH -> "high"
    }
}
