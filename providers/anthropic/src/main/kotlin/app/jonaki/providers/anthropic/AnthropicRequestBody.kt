package app.jonaki.providers.anthropic

import app.jonaki.core.model.Message
import app.jonaki.core.model.Role
import app.jonaki.core.model.ToolCall
import app.jonaki.core.providerapi.ChatRequest
import app.jonaki.core.providerapi.ToolDefinition
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Builds the JSON body of an Anthropic Messages API request for a Claude
 * plan token. The token only works with the Claude Code identity in the
 * system prompt and Claude Code's tool names, as pi does it
 * (pi-ai dist/api/anthropic-messages.js).
 */
object AnthropicRequestBody {
    /** Anthropic accepts a Claude plan token only when the prompt carries this identity. */
    const val CLAUDE_CODE_IDENTITY = "You are Claude Code, Anthropic's official CLI for Claude."

    /** Anthropic requires max_tokens; the agent loop's own requests leave it unset. */
    const val DEFAULT_MAX_OUTPUT_TOKENS = 8192

    private val claudeCodeTools = listOf(
        "Read", "Write", "Edit", "Bash", "Grep", "Glob", "AskUserQuestion",
        "EnterPlanMode", "ExitPlanMode", "KillShell", "NotebookEdit", "Skill",
        "Task", "TaskOutput", "TodoWrite", "WebFetch", "WebSearch",
    )

    private val claudeCodeNamesByLowercase = claudeCodeTools.associateBy { name -> name.lowercase() }

    private val cacheControl: JsonObject = buildJsonObject { put("type", "ephemeral") }

    fun build(request: ChatRequest): JsonObject = buildJsonObject {
        put("model", request.model)
        put("max_tokens", request.maxOutputTokens ?: DEFAULT_MAX_OUTPUT_TOKENS)
        put("stream", true)
        putJsonArray("system") {
            addJsonObject {
                put("type", "text")
                put("text", CLAUDE_CODE_IDENTITY)
                put("cache_control", cacheControl)
            }
            if (request.systemPrompt.isNotEmpty()) {
                addJsonObject {
                    put("type", "text")
                    put("text", request.systemPrompt)
                    put("cache_control", cacheControl)
                }
            }
        }
        put("messages", messagesFrom(request.messages))
        if (request.tools.isNotEmpty()) {
            putJsonArray("tools") {
                for ((index, tool) in request.tools.withIndex()) {
                    addJsonObject {
                        put("name", claudeCodeName(tool.name))
                        put("description", tool.description)
                        put("input_schema", inputSchemaFor(tool))
                        if (index == request.tools.lastIndex) {
                            put("cache_control", cacheControl)
                        }
                    }
                }
            }
            if (!request.toolsCallable) {
                putJsonObject("tool_choice") { put("type", "none") }
            }
        }
    }

    /** Claude Code's canonical casing for a tool it also has; other names pass unchanged. */
    internal fun claudeCodeName(toolName: String): String =
        claudeCodeNamesByLowercase[toolName.lowercase()] ?: toolName

    /** The app's own spelling of a tool name Claude answered with. */
    internal fun originalToolName(name: String, tools: List<ToolDefinition>): String =
        tools.firstOrNull { tool ->
            tool.name.equals(name, ignoreCase = true) || claudeCodeName(tool.name).equals(name, ignoreCase = true)
        }?.name ?: name

    private fun inputSchemaFor(tool: ToolDefinition): JsonObject {
        val schema = tool.parameterSchema
        return buildJsonObject {
            put("type", "object")
            put("properties", schema.objectOrNull("properties") ?: JsonObject(emptyMap()))
            put("required", schema["required"] as? JsonArray ?: JsonArray(emptyList()))
            schema["additionalProperties"]?.let { value -> put("additionalProperties", value) }
            schema["\$defs"]?.let { value -> put("\$defs", value) }
            schema["definitions"]?.let { value -> put("definitions", value) }
        }
    }

    private class Turn(val role: String, val blocks: MutableList<JsonObject>)

    private fun messagesFrom(messages: List<Message>): JsonArray {
        val turns = mutableListOf<Turn>()

        fun append(role: String, blocks: List<JsonObject>, afterToolResultsOnly: Boolean = false) {
            if (blocks.isEmpty()) return
            val last = turns.lastOrNull()
            val mayJoin = last != null && last.role == role &&
                (!afterToolResultsOnly || last.blocks.all { block -> block.stringOrNull("type") == "tool_result" })
            if (mayJoin) {
                last.blocks.addAll(blocks)
            } else {
                turns.add(Turn(role, blocks.toMutableList()))
            }
        }

        for (message in messages) {
            when (message.role) {
                Role.USER -> append("user", userBlocks(message))
                Role.ASSISTANT -> append("assistant", assistantBlocks(message))
                Role.TOOL -> append("user", listOf(toolResultBlock(message)), afterToolResultsOnly = true)
            }
        }

        // Cache the conversation prefix on the last block the API can carry it on.
        val lastUserTurn = turns.lastOrNull { turn -> turn.role == "user" }
        val lastBlock = lastUserTurn?.blocks?.lastOrNull()
        if (lastUserTurn != null && lastBlock != null && lastBlock.stringOrNull("type") in cacheableBlockTypes) {
            val lastIndex = lastUserTurn.blocks.lastIndex
            lastUserTurn.blocks[lastIndex] = JsonObject(lastBlock.toMutableMap() + ("cache_control" to cacheControl))
        }

        return JsonArray(
            turns.map { turn ->
                buildJsonObject {
                    put("role", turn.role)
                    put("content", JsonArray(turn.blocks))
                }
            },
        )
    }

    private val cacheableBlockTypes = setOf("text", "image", "tool_result")

    private fun userBlocks(message: Message): List<JsonObject> {
        val blocks = mutableListOf<JsonObject>()
        if (message.text.isNotEmpty()) {
            blocks.add(buildJsonObject {
                put("type", "text")
                put("text", message.text)
            })
        }
        // Anthropic takes a user turn with images but no text only when a text block is present.
        if (message.text.isEmpty() && message.images.isNotEmpty()) {
            blocks.add(buildJsonObject {
                put("type", "text")
                put("text", "(see attached image)")
            })
        }
        for (image in message.images) {
            blocks.add(buildJsonObject {
                put("type", "image")
                putJsonObject("source") {
                    put("type", "base64")
                    put("media_type", image.mimeType)
                    put("data", image.base64Data)
                }
            })
        }
        return blocks
    }

    private fun assistantBlocks(message: Message): List<JsonObject> {
        val blocks = mutableListOf<JsonObject>()
        if (message.text.isNotEmpty()) {
            blocks.add(buildJsonObject {
                put("type", "text")
                put("text", message.text)
            })
        }
        for (toolCall in message.toolCalls) {
            blocks.add(toolUseBlock(toolCall))
        }
        return blocks
    }

    private fun toolUseBlock(toolCall: ToolCall): JsonObject = buildJsonObject {
        put("type", "tool_use")
        put("id", normalizedToolCallId(toolCall.id))
        put("name", claudeCodeName(toolCall.toolName))
        put("input", argumentsObject(toolCall.argumentsJson))
    }

    private fun toolResultBlock(message: Message): JsonObject = buildJsonObject {
        put("type", "tool_result")
        put("tool_use_id", normalizedToolCallId(message.toolCallId.orEmpty()))
        put("content", message.text)
    }

    private fun argumentsObject(argumentsJson: String): JsonObject =
        runCatching { Json.parseToJsonElement(argumentsJson) as? JsonObject }.getOrNull() ?: JsonObject(emptyMap())

    /** Anthropic requires tool ids to use only letters, digits, underscore and hyphen, up to 64 characters. */
    internal fun normalizedToolCallId(id: String): String =
        id.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)
}
