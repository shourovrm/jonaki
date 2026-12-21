package app.jonaki.connectors.github

import app.jonaki.core.toolapi.SideEffect
import app.jonaki.core.toolapi.ToolContext
import app.jonaki.core.toolapi.ToolOutput
import java.nio.file.Files
import java.util.Base64
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GitHubToolTest {
    private val server = MockWebServer()
    private val context = ToolContext(Files.createTempDirectory("thread").toFile(), OkHttpClient())
    private lateinit var tool: GitHubTool

    @Before
    fun start() {
        server.start()
        tool = GitHubTool("test-token", server.url("/").toString())
    }

    @After
    fun stop() = server.shutdown()

    private fun answer(body: String, status: Int = 200) = server.enqueue(MockResponse().setResponseCode(status).setBody(body))

    private fun arguments(json: String) = Json.parseToJsonElement(json).jsonObject

    private fun run(json: String): ToolOutput = runBlocking { tool.run(arguments(json), context) }

    @Test
    fun listsTheUsersRepositoriesWithTheToken() {
        answer("""[{"full_name":"me/notes","private":true,"description":null}]""")

        assertEquals("- me/notes (private): no description", run("""{"action":"repos"}""").text)

        val request = server.takeRequest()
        assertEquals("Bearer test-token", request.getHeader("Authorization"))
        assertEquals("/user/repos?sort=pushed&per_page=50", request.path)
    }

    @Test
    fun readsAFileAndAFolder() {
        val content = Base64.getEncoder().encodeToString("# Hello".toByteArray())
        answer("""{"type":"file","encoding":"base64","content":"$content"}""")
        answer("""{"type":"dir","entries":[{"path":"docs","type":"dir"},{"path":"README.md","type":"file"}]}""")

        assertEquals("# Hello", run("""{"action":"read","repo":"me/notes","path":"README.md","ref":"dev"}""").text)
        assertEquals("- docs/\n- README.md", run("""{"action":"read","repo":"me/notes"}""").text)
        assertEquals("/repos/me/notes/contents/README.md?ref=dev", server.takeRequest().path)
        assertEquals("/repos/me/notes/contents", server.takeRequest().path)
    }

    @Test
    fun aPullRequestComesWithCommentsAndChanges() {
        answer("""{"number":7,"state":"open","title":"Fix","body":"Why","created_at":"2026-12-01","user":{"login":"ann"},"pull_request":{}}""")
        answer("""[{"body":"Nice","created_at":"2026-12-02","user":{"login":"bob"}}]""")
        answer("diff --git a/x b/x")

        val text = run("""{"action":"issue","repo":"me/notes","number":7}""").text

        assertTrue(text, text.startsWith("Pull request #7 (open): Fix\nBy ann"))
        assertTrue(text, "Comment by bob, 2026-12-02:\nNice" in text)
        assertTrue(text, text.endsWith("Changes:\ndiff --git a/x b/x"))
    }

    @Test
    fun createsAnIssue() {
        answer("""{"number":8,"html_url":"https://github.com/me/notes/issues/8"}""", status = 201)

        assertEquals(
            "Issue #8 created: https://github.com/me/notes/issues/8",
            run("""{"action":"create_issue","repo":"me/notes","title":"Bug","body":"Steps"}""").text,
        )
        assertEquals("""{"title":"Bug","body":"Steps"}""", server.takeRequest().body.readUtf8())
    }

    @Test
    fun onlyPostingAsksTheUser() {
        assertEquals(SideEffect.READ_ONLY, tool.sideEffectOf(arguments("""{"action":"read"}""")))
        assertEquals(SideEffect.CHANGES, tool.sideEffectOf(arguments("""{"action":"comment"}""")))
        assertEquals(SideEffect.CHANGES, tool.sideEffectOf(arguments("""{"action":"create_issue"}""")))
    }

    @Test
    fun aPathOrRepositoryCannotLeaveItsAddress() {
        assertTrue(run("""{"action":"read","repo":"me/notes","path":"a/../../../user"}""").isError)
        assertTrue(run("""{"action":"read","repo":"me/.."}""").isError)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun anExpiredTokenSendsTheUserToSettings() {
        answer("""{"message":"Bad credentials"}""", status = 401)

        val output = run("""{"action":"repos"}""")

        assertTrue(output.isError)
        assertTrue(output.text, "Bad credentials" in output.text && "Settings > Connectors" in output.text)
    }
}
