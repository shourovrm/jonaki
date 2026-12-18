package app.jonaki.providers.chatgptplan

import app.jonaki.core.model.ImagePart
import app.jonaki.core.model.Message
import app.jonaki.core.model.Role
import app.jonaki.core.model.ToolCall
import app.jonaki.core.providerapi.ChatRequest
import app.jonaki.core.providerapi.ThinkingLevel
import app.jonaki.core.providerapi.ToolDefinition
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ResponsesRequestBodyTest {
    private val clockTool = ToolDefinition("clock", "Current time", Json.parseToJsonElement("""{"type":"object"}""") as JsonObject)

    @Test
    fun systemPromptGoesToInstructionsAndNothingIsStored() {
        val body = ResponsesRequestBody.build(ChatRequest("gpt-6-luna", "Be brief.", listOf(Message(Role.USER, "hi"))))
        assertEquals(
            """{"model":"gpt-6-luna","store":false,"stream":true,"instructions":"Be brief.",""" +
                """"input":[{"role":"user","content":[{"type":"input_text","text":"hi"}]}]}""",
            body.toString(),
        )
    }

    @Test
    fun toolTurnBecomesTextItemCallItemAndOutputItem() {
        val messages = listOf(
            Message(Role.USER, "Time?", images = listOf(ImagePart("image/jpeg", "QUJD"))),
            Message(Role.ASSISTANT, "Checking.", toolCalls = listOf(ToolCall("call_1", "clock", """{"city":"Dhaka"}"""))),
            Message(Role.TOOL, "14:30", toolCallId = "call_1"),
        )
        val body = ResponsesRequestBody.build(ChatRequest("m", "s", messages, tools = listOf(clockTool)))
        val input = body["input"].toString()
        assertEquals(
            """[{"role":"user","content":[{"type":"input_text","text":"Time?"},""" +
                """{"type":"input_image","image_url":"data:image/jpeg;base64,QUJD"}]},""" +
                """{"role":"assistant","content":[{"type":"output_text","text":"Checking."}]},""" +
                """{"type":"function_call","call_id":"call_1","name":"clock","arguments":"{\"city\":\"Dhaka\"}"},""" +
                """{"type":"function_call_output","call_id":"call_1","output":"14:30"}]""",
            input,
        )
        assertEquals(
            """[{"type":"function","name":"clock","description":"Current time","parameters":{"type":"object"}}]""",
            body["tools"].toString(),
        )
        assertFalse(body.containsKey("tool_choice"))
    }

    @Test
    fun thinkingOffSendsEffortNoneWithoutSummary() {
        val request = ChatRequest("m", "s", emptyList(), thinkingLevel = ThinkingLevel.OFF)
        assertEquals("""{"effort":"none"}""", ResponsesRequestBody.build(request)["reasoning"].toString())
        val high = request.copy(thinkingLevel = ThinkingLevel.HIGH)
        assertEquals("""{"effort":"high","summary":"auto"}""", ResponsesRequestBody.build(high)["reasoning"].toString())
    }

    @Test
    fun toolsThatMayNotBeCalledAreSentWithToolChoiceNone() {
        val request = ChatRequest("m", "s", emptyList(), tools = listOf(clockTool), toolsCallable = false)
        assertEquals("\"none\"", ResponsesRequestBody.build(request)["tool_choice"].toString())
    }
}
