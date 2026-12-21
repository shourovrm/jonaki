package app.jonaki.providers.chatgptplan

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CodexSignInTest {
    private val server = MockWebServer()

    @After
    fun stopServer() {
        server.shutdown()
    }

    @Test
    fun loginNamesJonakiAndReturnsToLocalhost() {
        val login = CodexSignIn(OkHttpClient()).newLogin("device-1")

        val url = login.authorizationUrl.toHttpUrl()
        assertEquals("jonaki", url.queryParameter("originator"))
        assertEquals("http://localhost:1455/auth/callback", url.queryParameter("redirect_uri"))
        assertEquals(login.state, url.queryParameter("state"))
    }

    @Test
    fun aCallbackNeedsNoClientIdAndMayNameEitherLoopbackHost() {
        val signIn = CodexSignIn(OkHttpClient())

        for (host in listOf("localhost", "127.0.0.1")) {
            assertEquals("abc", signIn.authorizationFrom("http://$host:1455/auth/callback?code=abc&state=s1", "s1").code)
        }
    }

    @Test
    fun refreshReplacesBothTokens() {
        server.enqueue(MockResponse().setBody("""{"access_token":"at","refresh_token":"rt","expires_in":3600}"""))
        val old = ChatGptCredential("old", "rt0", 0, "client-1")

        val credential = CodexSignIn(OkHttpClient(), server.url("/token").toString()).refresh(old, nowMillis = 1_000)

        assertEquals(ChatGptCredential("at", "rt", 1_000 + 3_600_000, "client-1"), credential)
        assertTrue(server.takeRequest().body.readUtf8().contains("refresh_token=rt0"))
    }
}
