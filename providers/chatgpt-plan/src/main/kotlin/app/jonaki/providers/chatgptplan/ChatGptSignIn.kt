package app.jonaki.providers.chatgptplan

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** A sign-in that failed for a reason the user must act on, such as a refused or revoked grant. */
class ChatGptSignInException(message: String) : Exception(message)

/**
 * One sign-in in progress: the page to open in the browser, and the two
 * random values the callback and the token request must match.
 */
data class ChatGptLogin(
    val authorizationUrl: String,
    val state: String,
    val codeVerifier: String,
)

/** What the browser's redirect carries back: a one-time code and the client OpenAI made for this sign-in. */
data class AuthorizationCode(val code: String, val clientId: String)

/**
 * Sign in with ChatGPT, OpenAI's OAuth flow that bills an app's model calls
 * to the user's ChatGPT plan (D-201). It is a public client with PKCE and no
 * secret: OpenAI registers a client for each sign-in and returns its id in the
 * redirect. The flow and its values follow pi, one of the launch apps
 * (pi-ai dist/auth/oauth/openai-chatgpt.js).
 */
class ChatGptSignIn(
    private val httpClient: OkHttpClient,
    private val tokenUrl: String = TOKEN_URL,
) {
    /** Trades the redirect's one-time code for the first tokens. */
    fun exchange(login: ChatGptLogin, authorization: AuthorizationCode, nowMillis: Long): ChatGptCredential {
        val form = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("client_id", authorization.clientId)
            .add("code", authorization.code)
            .add("code_verifier", login.codeVerifier)
            .add("redirect_uri", REDIRECT_URI)
            .add("resource", RESOURCE)
            .build()
        return credentialFrom(postToken(form), authorization.clientId, nowMillis)
    }

    /** Gets a new access token; the answer also replaces the refresh token, so the caller must save it. */
    fun refresh(credential: ChatGptCredential, nowMillis: Long): ChatGptCredential {
        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("client_id", credential.clientId)
            .add("refresh_token", credential.refreshToken)
            .add("resource", RESOURCE)
            .build()
        return credentialFrom(postToken(form), credential.clientId, nowMillis)
    }

    private fun postToken(form: FormBody): JsonObject {
        val request = Request.Builder().url(tokenUrl).post(form).header("Accept", "application/json").build()
        httpClient.newCall(request).execute().use { response ->
            val bodyText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw ChatGptSignInException("OpenAI's sign-in answered HTTP ${response.code}: ${bodyText.take(300)}")
            }
            return runCatching { Json.parseToJsonElement(bodyText) as? JsonObject }.getOrNull()
                ?: throw ChatGptSignInException("OpenAI's sign-in answered with something that is not JSON.")
        }
    }

    private fun credentialFrom(token: JsonObject, clientId: String, nowMillis: Long): ChatGptCredential {
        val accessToken = token.stringOrNull("access_token") ?: throw missingField("access_token")
        val refreshToken = token.stringOrNull("refresh_token") ?: throw missingField("refresh_token")
        val expiresInSeconds = token.longOrNull("expires_in") ?: throw missingField("expires_in")
        val scopes = token.stringOrNull("scope").orEmpty().split(" ")
        // Without this scope the token cannot call the model API, so the sign-in is useless.
        if (DIRECT_TOKEN_SCOPE !in scopes) {
            throw ChatGptSignInException("OpenAI did not grant $DIRECT_TOKEN_SCOPE, so ChatGPT cannot answer through Jonaki.")
        }
        return ChatGptCredential(accessToken, refreshToken, nowMillis + expiresInSeconds * 1000, clientId)
    }

    private fun missingField(name: String) = ChatGptSignInException("OpenAI's sign-in answer has no $name.")

    companion object {
        const val CALLBACK_PORT = 1455
        const val CALLBACK_PATH = "/auth/callback"
        const val REDIRECT_URI = "http://127.0.0.1:$CALLBACK_PORT$CALLBACK_PATH"

        private const val AUTHORIZE_URL = "https://auth.openai.com/api/accounts/authorize"
        private const val TOKEN_URL = "https://auth.openai.com/api/accounts/oauth/token"
        private const val RESOURCE = "https://api.openai.com/v1"

        // OpenAI replaces this with a client of its own for each sign-in.
        private const val DYNAMIC_CLIENT_ID = "dynamic_agent_client"
        private const val DIRECT_TOKEN_SCOPE = "chatgpt.tokens.use.direct"
        private const val SCOPE = "openid profile email offline_access resource.invoke $DIRECT_TOKEN_SCOPE"

        /** [deviceId] is the install's UUID; OpenAI lists each install as its own "agent host". */
        fun newLogin(deviceId: String, random: SecureRandom = SecureRandom()): ChatGptLogin {
            val state = randomValue(random)
            val codeVerifier = randomValue(random)
            val url = AUTHORIZE_URL.toHttpUrl().newBuilder()
                .addQueryParameter("client_id", DYNAMIC_CLIENT_ID)
                .addQueryParameter("agent_name_hint", "Jonaki")
                .addQueryParameter("ext_agent_host_id", "urn:uuid:${deviceId.lowercase()}")
                .addQueryParameter("response_type", "code")
                .addQueryParameter("redirect_uri", REDIRECT_URI)
                .addQueryParameter("resource", RESOURCE)
                .addQueryParameter("scope", SCOPE)
                .addQueryParameter("state", state)
                .addQueryParameter("code_challenge", codeChallengeOf(codeVerifier))
                .addQueryParameter("code_challenge_method", "S256")
                .addQueryParameter("nonce", randomValue(random))
                .build()
            return ChatGptLogin(url.toString(), state, codeVerifier)
        }

        /**
         * Reads the address the browser was sent back to, whether the loopback
         * listener caught it or the user pasted it.
         */
        fun authorizationFrom(callbackUrl: String, expectedState: String): AuthorizationCode {
            val url = callbackUrl.trim().toHttpUrlOrNull()
            val expected = REDIRECT_URI.toHttpUrl()
            if (url == null || url.host != expected.host || url.port != expected.port || url.encodedPath != expected.encodedPath) {
                throw ChatGptSignInException("That is not the sign-in address. It starts with $REDIRECT_URI.")
            }
            url.queryParameter("error")?.let { error ->
                throw ChatGptSignInException("ChatGPT refused the sign-in: $error")
            }
            if (url.queryParameter("state") != expectedState) {
                throw ChatGptSignInException("That address belongs to an older sign-in. Start again.")
            }
            val code = url.queryParameter("code") ?: throw ChatGptSignInException("The sign-in address has no code.")
            val clientId = url.queryParameter("client_id")?.trim()?.takeIf { it.isNotEmpty() }
                ?: throw ChatGptSignInException("The sign-in address has no client_id.")
            return AuthorizationCode(code, clientId)
        }

        private fun randomValue(random: SecureRandom): String {
            val bytes = ByteArray(32)
            random.nextBytes(bytes)
            return base64Url(bytes)
        }

        private fun codeChallengeOf(codeVerifier: String): String =
            base64Url(MessageDigest.getInstance("SHA-256").digest(codeVerifier.toByteArray(Charsets.US_ASCII)))

        private fun base64Url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}
