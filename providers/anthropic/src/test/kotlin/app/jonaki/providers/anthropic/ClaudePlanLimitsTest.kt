package app.jonaki.providers.anthropic

import app.jonaki.core.balanceapi.Balance
import app.jonaki.core.balanceapi.PlanWindow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class ClaudePlanLimitsTest {
    private val server = MockWebServer()

    @Before
    fun startServer() = server.start()

    @After
    fun stopServer() = server.shutdown()

    private fun fetch(): Balance = runBlocking { ClaudePlanLimits({ "token" }, OkHttpClient(), server.url("/").toString()).fetch() }

    @Test
    fun readsBothWindows() {
        server.enqueue(MockResponse().setBody("""{"limits":[{"kind":"session","percent":22.6,"resets_at":"2026-12-21T10:00:00+00:00"},{"kind":"weekly_all","percent":41,"resets_at":null},{"kind":"weekly_scoped","percent":90}]}"""))

        assertEquals(Balance.PlanLimits(listOf(PlanWindow(5, 23, 1_797_847_200_000), PlanWindow(168, 41, null))), fetch())
        val request = server.takeRequest()
        assertEquals("/api/oauth/usage", request.path)
        assertEquals("Bearer token", request.getHeader("Authorization"))
    }

    @Test
    fun anotherShapeGivesNoLimits() {
        server.enqueue(MockResponse().setBody("""{"five_hour":null}"""))

        assertEquals(Balance.Unavailable, fetch())
    }

    @Test
    fun aRefusalSaysItsCode() {
        server.enqueue(MockResponse().setResponseCode(403))

        assertEquals(true, (fetch() as Balance.Failed).message.contains("403"))
    }
}
