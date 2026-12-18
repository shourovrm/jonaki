package app.jonaki.providers.anthropic

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** A sign-in that failed for a reason the user must act on, such as a refused or revoked grant. */
class AnthropicSignInException(message: String) : Exception(message)

/**
 * One Claude sign-in in progress: the page to open in the browser, and the
 * verifier the pasted code must match. The state is the verifier itself, as
 * in pi's flow.
 */
data class AnthropicLogin(
    val authorizationUrl: String,
    val state: String,
    val codeVerifier: String,
)

/** The code Claude shows after sign-in, together with the state it was issued for. */
data class AnthropicAuthorization(val code: String, val state: String)

/**
 * Claude Pro/Max sign-in through the OAuth flow pi uses
 * (pi-ai dist/auth/oauth/anthropic.js). It is a public client with PKCE and
 * no secret; the user signs in in the browser and pastes the code Claude
 * shows, so no callback listener is needed on the phone.
 */
class AnthropicSignIn(
    private val httpClient: OkHttpClient,
    private val tokenUrl: String = TOKEN_URL,
) {
    /** Trades the pasted code for the first tokens. */
    fun exchange(login: AnthropicLogin, authorization: AnthropicAuthorization, nowMillis: Long): AnthropicCredential {
        val body = buildJsonObject {
            put("grant_type", "authorization_code")
            put("client_id", CLIENT_ID)
            put("code", authorization.code)
            put("state", authorization.state)
            put("redirect_uri", REDIRECT_URI)
            put("code_verifier", login.codeVerifier)
        }
        return credentialFrom(postToken(body), nowMillis)
    }

    /** Gets a new access token; the answer also replaces the refresh token, so the caller must save it. */
    fun refresh(credential: AnthropicCredential, nowMillis: Long): AnthropicCredential {
        val body = buildJsonObject {
            put("grant_type", "refresh_token")
            put("client_id", CLIENT_ID)
            put("refresh_token", credential.refreshToken)
        }
        return credentialFrom(postToken(body), nowMillis)
    }

    private fun postToken(body: JsonObject): JsonObject {
        val request = Request.Builder()
            .url(tokenUrl)
            .post(body.toString().toRequestBody(jsonMediaType))
            .header("Accept", "application/json")
            .build()
        httpClient.newCall(request).execute().use { response ->
            val bodyText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw AnthropicSignInException("Claude's sign-in answered HTTP ${response.code}: ${bodyText.take(300)}")
            }
            return runCatching { Json.parseToJsonElement(bodyText) as? JsonObject }.getOrNull()
                ?: throw AnthropicSignInException("Claude's sign-in answered with something that is not JSON.")
        }
    }

    private fun credentialFrom(token: JsonObject, nowMillis: Long): AnthropicCredential {
        val accessToken = token.stringOrNull("access_token") ?: throw missingField("access_token")
        val refreshToken = token.stringOrNull("refresh_token") ?: throw missingField("refresh_token")
        val expiresInSeconds = token.longOrNull("expires_in") ?: throw missingField("expires_in")
        return AnthropicCredential(accessToken, refreshToken, nowMillis + expiresInSeconds * 1000)
    }

    private fun missingField(name: String) = AnthropicSignInException("Claude's sign-in answer has no $name.")

    companion object {
        // Claude Code's public OAuth client, the one pi uses. Anthropic publishes no
        // third-party client id for this flow.
        const val CLIENT_ID = "9d1c250a-e61b-44d9-88ed-5944d1962f5e"
        const val AUTHORIZE_URL = "https://claude.ai/oauth/authorize"
        const val TOKEN_URL = "https://platform.claude.com/v1/oauth/token"
        const val REDIRECT_URI = "https://platform.claude.com/oauth/code/callback"
        const val SCOPES = "org:create_api_key user:profile user:inference user:sessions:claude_code user:mcp_servers user:file_upload"

        fun newLogin(random: SecureRandom = SecureRandom()): AnthropicLogin {
            val verifier = randomValue(random)
            val url = AUTHORIZE_URL.toHttpUrl().newBuilder()
                .addQueryParameter("code", "true")
                .addQueryParameter("client_id", CLIENT_ID)
                .addQueryParameter("response_type", "code")
                .addQueryParameter("redirect_uri", REDIRECT_URI)
                .addQueryParameter("scope", SCOPES)
                .addQueryParameter("code_challenge", codeChallengeOf(verifier))
                .addQueryParameter("code_challenge_method", "S256")
                .addQueryParameter("state", verifier)
                .build()
            return AnthropicLogin(url.toString(), verifier, verifier)
        }

        /**
         * Reads what the user pasted from Claude's page: a full address, the
         * "code#state" pair the copy-code page shows, a query string, or a
         * bare code. A state that names another sign-in is refused.
         */
        fun authorizationFrom(input: String, expectedState: String): AnthropicAuthorization {
            val value = input.trim()
            if (value.isEmpty()) {
                throw AnthropicSignInException("Paste the code Claude shows after you sign in.")
            }
            val parsed = parse(value)
            val state = parsed.state ?: expectedState
            if (state != expectedState) {
                throw AnthropicSignInException("That code belongs to an older sign-in. Start again.")
            }
            val code = parsed.code ?: throw AnthropicSignInException("The pasted text has no code Claude can use.")
            return AnthropicAuthorization(code = code, state = state)
        }

        private data class ParsedInput(val code: String?, val state: String?)

        private fun parse(value: String): ParsedInput {
            val url = value.toHttpUrlOrNull()
            if (url != null) {
                return ParsedInput(url.queryParameter("code"), url.queryParameter("state"))
            }
            if ('#' in value) {
                val parts = value.split("#", limit = 2)
                return ParsedInput(parts[0], parts[1])
            }
            if (value.contains("code=")) {
                val params = value.removePrefix("?").split("&").mapNotNull { pair ->
                    val separator = pair.indexOf('=')
                    if (separator <= 0) null else pair.substring(0, separator) to pair.substring(separator + 1)
                }.toMap()
                return ParsedInput(params["code"], params["state"])
            }
            return ParsedInput(value, null)
        }

        private fun randomValue(random: SecureRandom): String {
            val bytes = ByteArray(32)
            random.nextBytes(bytes)
            return base64Url(bytes)
        }

        private fun codeChallengeOf(codeVerifier: String): String =
            base64Url(MessageDigest.getInstance("SHA-256").digest(codeVerifier.toByteArray(Charsets.US_ASCII)))

        private fun base64Url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        private val jsonMediaType = "application/json".toMediaType()
    }
}
