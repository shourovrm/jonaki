package app.jonaki.providers.anthropic

import app.jonaki.core.model.ImagePart
import app.jonaki.core.model.Message
import app.jonaki.core.model.Role
import app.jonaki.core.model.ToolCall
import app.jonaki.core.providerapi.ChatRequest
import app.jonaki.core.providerapi.ToolDefinition
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnthropicRequestBodyTest {
    private val weatherTool = ToolDefinition(
        "web_fetch",
        "Fetch a web page.",
        JsonObject(
            mapOf(
                "type" to JsonPrimitive("object"),
                "properties" to JsonObject(mapOf("url" to JsonObject(mapOf("type" to JsonPrimitive("string"))))),
                "required" to JsonArray(listOf(JsonPrimitive("url"))),
            ),
        ),
    )

    @Test
    fun systemPromptStartsWithTheClaudeCodeIdentity() {
        val body = AnthropicRequestBody.build(
            ChatRequest("claude-sonnet-5", "Be brief.", listOf(Message(Role.USER, "hi"))),
        )
        val system = body["system"]!!.jsonArray
        assertEquals(AnthropicRequestBody.CLAUDE_CODE_IDENTITY, system[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("Be brief.", system[1].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("ephemeral", system[0].jsonObject["cache_control"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals(AnthropicRequestBody.DEFAULT_MAX_OUTPUT_TOKENS, body["max_tokens"]!!.jsonPrimitive.content.toInt())
        assertEquals("true", body["stream"]!!.jsonPrimitive.content)
    }

    @Test
    fun toolsUseClaudeCodeNamesAndTheAppGetsThemBack() {
        val request = ChatRequest(
            "claude-sonnet-5",
            "Be brief.",
            listOf(
                Message(
                    Role.ASSISTANT,
                    "",
                    toolCalls = listOf(ToolCall("call:1", "web_fetch", """{"url":"https://example.com"}""")),
                ),
                Message(Role.TOOL, "the page", toolCallId = "call:1"),
            ),
            tools = listOf(weatherTool),
            toolsCallable = false,
        )
        val body = AnthropicRequestBody.build(request)
        val tool = body["tools"]!!.jsonArray.single().jsonObject
        // pi's mapping is exact case-insensitive: "web_fetch" is not Claude Code's "WebFetch".
        assertEquals("web_fetch", tool["name"]!!.jsonPrimitive.content)
        assertEquals("url", tool["input_schema"]!!.jsonObject["properties"]!!.jsonObject.keys.single())
        assertEquals("none", body["tool_choice"]!!.jsonObject["type"]!!.jsonPrimitive.content)

        val messages = body["messages"]!!.jsonArray
        val toolUse = messages[0].jsonObject["content"]!!.jsonArray.single().jsonObject
        assertEquals("tool_use", toolUse["type"]!!.jsonPrimitive.content)
        assertEquals("web_fetch", toolUse["name"]!!.jsonPrimitive.content)
        assertEquals("call_1", toolUse["id"]!!.jsonPrimitive.content)
        val toolResult = messages[1].jsonObject["content"]!!.jsonArray.single().jsonObject
        assertEquals("tool_result", toolResult["type"]!!.jsonPrimitive.content)
        assertEquals("call_1", toolResult["tool_use_id"]!!.jsonPrimitive.content)
    }

    @Test
    fun claudeCodeNamesUseTheirCanonicalCaseAndMapBack() {
        assertEquals("Read", AnthropicRequestBody.claudeCodeName("read"))
        assertEquals("Bash", AnthropicRequestBody.claudeCodeName("BASH"))
        assertEquals("web_fetch", AnthropicRequestBody.claudeCodeName("web_fetch"))
        val tools = listOf(ToolDefinition("read", "Read a file.", JsonObject(emptyMap())))
        assertEquals("read", AnthropicRequestBody.originalToolName("Read", tools))
    }

    @Test
    fun consecutiveToolResultsShareOneUserTurn() {
        val body = AnthropicRequestBody.build(
            ChatRequest(
                "claude-sonnet-5",
                "Be brief.",
                listOf(
                    Message(Role.ASSISTANT, "", toolCalls = listOf(ToolCall("a", "clock", "{}"), ToolCall("b", "clock", "{}"))),
                    Message(Role.TOOL, "one", toolCallId = "a"),
                    Message(Role.TOOL, "two", toolCallId = "b"),
                ),
            ),
        )
        val messages = body["messages"]!!.jsonArray
        assertEquals(2, messages.size)
        assertEquals(2, messages[1].jsonObject["content"]!!.jsonArray.size)
    }

    @Test
    fun imagesTravelAsBase64BlocksWithOneCacheBreakpoint() {
        val body = AnthropicRequestBody.build(
            ChatRequest(
                "claude-sonnet-5",
                "Be brief.",
                listOf(
                    Message(
                        Role.USER,
                        "",
                        images = listOf(ImagePart("image/jpeg", "AAAA")),
                    ),
                ),
            ),
        )
        val content = body["messages"]!!.jsonArray.single().jsonObject["content"]!!.jsonArray
        assertEquals("(see attached image)", content[0].jsonObject["text"]!!.jsonPrimitive.content)
        val image = content[1].jsonObject
        assertEquals("image", image["type"]!!.jsonPrimitive.content)
        assertEquals("image/jpeg", image["source"]!!.jsonObject["media_type"]!!.jsonPrimitive.content)
        assertEquals("ephemeral", image["cache_control"]!!.jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test
    fun aModelRequestKeepsItsOwnOutputLimitAndLeavesThinkingOut() {
        val body = AnthropicRequestBody.build(
            ChatRequest(
                "claude-sonnet-5",
                "Be brief.",
                listOf(Message(Role.USER, "hi")),
                maxOutputTokens = 500,
            ),
        )
        assertEquals(500, body["max_tokens"]!!.jsonPrimitive.content.toInt())
        assertNull(body["thinking"])
        assertTrue(body["messages"]!!.jsonArray.single().jsonObject["content"]!!.jsonArray[0].jsonObject.containsKey("text"))
    }
}
