package app.jonaki.providers.chatgptplan

import java.security.MessageDigest
import java.util.Base64
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatGptSignInTest {
    private val server = MockWebServer()

    @After
    fun stopServer() {
        server.shutdown()
    }

    @Test
    fun loginUrlCarriesTheS256ChallengeOfItsVerifier() {
        val login = ChatGptSignIn(OkHttpClient()).newLogin("0B6E4C1A-1111-4222-8333-944455556666")
        val url = login.authorizationUrl.toHttpUrl()
        val expectedChallenge = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(login.codeVerifier.toByteArray()))
        assertEquals("auth.openai.com", url.host)
        assertEquals(expectedChallenge, url.queryParameter("code_challenge"))
        assertEquals(login.state, url.queryParameter("state"))
        assertEquals("urn:uuid:0b6e4c1a-1111-4222-8333-944455556666", url.queryParameter("ext_agent_host_id"))
        assertEquals(ChatGptSignIn.REDIRECT_URI, url.queryParameter("redirect_uri"))
    }

    @Test
    fun callbackGivesCodeAndIssuedClient() {
        val authorization = ChatGptSignIn(OkHttpClient()).authorizationFrom(
            "http://127.0.0.1:1455/auth/callback?code=abc&state=s1&client_id=oaiapp_x",
            expectedState = "s1",
        )
        assertEquals(AuthorizationCode("abc", "oaiapp_x"), authorization)
    }

    @Test
    fun callbackFromAnotherSignInOrAnotherAddressIsRefused() {
        assertThrows(ChatGptSignInException::class.java) {
            ChatGptSignIn(OkHttpClient()).authorizationFrom("http://127.0.0.1:1455/auth/callback?code=abc&state=old&client_id=c", "s1")
        }
        assertThrows(ChatGptSignInException::class.java) {
            ChatGptSignIn(OkHttpClient()).authorizationFrom("https://example.com/auth/callback?code=abc&state=s1&client_id=c", "s1")
        }
        val refused = assertThrows(ChatGptSignInException::class.java) {
            ChatGptSignIn(OkHttpClient()).authorizationFrom("http://127.0.0.1:1455/auth/callback?error=access_denied&state=s1", "s1")
        }
        assertTrue(refused.message!!.contains("access_denied"))
    }

    @Test
    fun exchangeSendsVerifierAndKeepsTheIssuedClient() {
        server.enqueue(tokenAnswer(scope = "openid offline_access chatgpt.tokens.use.direct"))
        val signIn = ChatGptSignIn(OkHttpClient(), server.url("/token").toString())
        val login = ChatGptLogin("unused", "s1", "verifier-1")
        val credential = signIn.exchange(login, AuthorizationCode("code-1", "oaiapp_x"), nowMillis = 1_000)
        assertEquals(ChatGptCredential("at", "rt", 1_000 + 3_600_000, "oaiapp_x"), credential)
        val form = server.takeRequest().body.readUtf8()
        assertTrue(form.contains("grant_type=authorization_code"))
        assertTrue(form.contains("code_verifier=verifier-1"))
        assertTrue(form.contains("client_id=oaiapp_x"))
    }

    @Test
    fun grantWithoutTheModelScopeIsRefused() {
        server.enqueue(tokenAnswer(scope = "openid offline_access"))
        val signIn = ChatGptSignIn(OkHttpClient(), server.url("/token").toString())
        assertThrows(ChatGptSignInException::class.java) {
            signIn.refresh(ChatGptCredential("old", "rt0", 0, "oaiapp_x"), nowMillis = 0)
        }
    }

    @Test
    fun revokedRefreshTokenFailsWithTheServiceAnswer() {
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":"invalid_grant"}"""))
        val signIn = ChatGptSignIn(OkHttpClient(), server.url("/token").toString())
        val failure = assertThrows(ChatGptSignInException::class.java) {
            signIn.refresh(ChatGptCredential("old", "rt0", 0, "oaiapp_x"), nowMillis = 0)
        }
        assertTrue(failure.message!!.contains("invalid_grant"))
    }

    @Test
    fun credentialSurvivesJsonAndRefreshesBeforeExpiry() {
        val credential = ChatGptCredential("at", "rt", expiresAtMillis = 10 * 60_000, clientId = "c")
        assertEquals(credential, ChatGptCredential.fromJson(credential.toJson()))
        assertNull(ChatGptCredential.fromJson("sk-not-json"))
        assertTrue(credential.needsRefresh(nowMillis = 8 * 60_000))
    }

    private fun tokenAnswer(scope: String) = MockResponse().setBody(
        """{"access_token":"at","refresh_token":"rt","expires_in":3600,"id_token":"x","scope":"$scope"}""",
    )
}
