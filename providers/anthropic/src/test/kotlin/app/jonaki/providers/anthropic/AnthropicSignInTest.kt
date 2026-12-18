package app.jonaki.providers.anthropic

import java.security.MessageDigest
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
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

class AnthropicSignInTest {
    private val server = MockWebServer()

    @After
    fun stopServer() {
        server.shutdown()
    }

    @Test
    fun loginUrlCarriesTheS256ChallengeAndStateIsTheVerifier() {
        val login = AnthropicSignIn.newLogin()
        val url = login.authorizationUrl.toHttpUrl()
        val expectedChallenge = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(login.codeVerifier.toByteArray()))
        assertEquals("claude.ai", url.host)
        assertEquals(AnthropicSignIn.CLIENT_ID, url.queryParameter("client_id"))
        assertEquals(expectedChallenge, url.queryParameter("code_challenge"))
        assertEquals("S256", url.queryParameter("code_challenge_method"))
        assertEquals(login.codeVerifier, url.queryParameter("state"))
        assertEquals(AnthropicSignIn.REDIRECT_URI, url.queryParameter("redirect_uri"))
    }

    @Test
    fun pastedCodeIsReadFromTheCopyCodeFormOrAnAddress() {
        assertEquals(
            AnthropicAuthorization("abc", "s1"),
            AnthropicSignIn.authorizationFrom("abc#s1", expectedState = "s1"),
        )
        assertEquals(
            AnthropicAuthorization("abc", "s1"),
            AnthropicSignIn.authorizationFrom("https://platform.claude.com/oauth/code/callback?code=abc&state=s1", "s1"),
        )
        assertEquals(
            AnthropicAuthorization("abc", "s1"),
            AnthropicSignIn.authorizationFrom("code=abc&state=s1", "s1"),
        )
        assertEquals(
            AnthropicAuthorization("abc", "s1"),
            AnthropicSignIn.authorizationFrom("  abc  ", "s1"),
        )
    }

    @Test
    fun codeFromAnotherSignInOrEmptyPasteIsRefused() {
        val stale = assertThrows(AnthropicSignInException::class.java) {
            AnthropicSignIn.authorizationFrom("abc#old", expectedState = "s1")
        }
        assertTrue(stale.message!!.contains("older sign-in"))
        assertThrows(AnthropicSignInException::class.java) {
            AnthropicSignIn.authorizationFrom("  ", expectedState = "s1")
        }
    }

    @Test
    fun exchangePostsJsonWithTheVerifierAndState() {
        server.enqueue(tokenAnswer())
        val signIn = AnthropicSignIn(OkHttpClient(), server.url("/token").toString())
        val login = AnthropicLogin("unused", "s1", "verifier-1")
        val credential = signIn.exchange(login, AnthropicAuthorization("code-1", "s1"), nowMillis = 1_000)
        assertEquals(AnthropicCredential("at", "rt", 1_000 + 3_600_000), credential)
        val sent = server.takeRequest()
        assertEquals("POST", sent.method)
        val body = Json.parseToJsonElement(sent.body.readUtf8()) as JsonObject
        assertEquals("authorization_code", body["grant_type"]!!.jsonPrimitive.content)
        assertEquals(AnthropicSignIn.CLIENT_ID, body["client_id"]!!.jsonPrimitive.content)
        assertEquals("code-1", body["code"]!!.jsonPrimitive.content)
        assertEquals("s1", body["state"]!!.jsonPrimitive.content)
        assertEquals("verifier-1", body["code_verifier"]!!.jsonPrimitive.content)
        assertEquals(AnthropicSignIn.REDIRECT_URI, body["redirect_uri"]!!.jsonPrimitive.content)
    }

    @Test
    fun refreshSendsTheRefreshGrantAndReplacesBothTokens() {
        server.enqueue(tokenAnswer(access = "at2", refresh = "rt2"))
        val signIn = AnthropicSignIn(OkHttpClient(), server.url("/token").toString())
        val refreshed = signIn.refresh(AnthropicCredential("old", "rt", 0), nowMillis = 0)
        assertEquals(AnthropicCredential("at2", "rt2", 3_600_000), refreshed)
        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()) as JsonObject
        assertEquals("refresh_token", body["grant_type"]!!.jsonPrimitive.content)
        assertEquals(AnthropicSignIn.CLIENT_ID, body["client_id"]!!.jsonPrimitive.content)
        assertEquals("rt", body["refresh_token"]!!.jsonPrimitive.content)
    }

    @Test
    fun revokedRefreshTokenFailsWithTheServiceAnswer() {
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":"invalid_grant"}"""))
        val signIn = AnthropicSignIn(OkHttpClient(), server.url("/token").toString())
        val failure = assertThrows(AnthropicSignInException::class.java) {
            signIn.refresh(AnthropicCredential("old", "rt0", 0), nowMillis = 0)
        }
        assertTrue(failure.message!!.contains("invalid_grant"))
    }

    @Test
    fun credentialSurvivesJsonAndRefreshesBeforeExpiry() {
        val credential = AnthropicCredential("at", "rt", expiresAtMillis = 10 * 60_000)
        assertEquals(credential, AnthropicCredential.fromJson(credential.toJson()))
        assertNull(AnthropicCredential.fromJson("sk-not-json"))
        assertTrue(credential.needsRefresh(nowMillis = 6 * 60_000))
    }

    private fun tokenAnswer(access: String = "at", refresh: String = "rt") = MockResponse().setBody(
        """{"access_token":"$access","refresh_token":"$refresh","expires_in":3600}""",
    )
}
