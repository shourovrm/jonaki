package app.jonaki.providers.chatgptplan

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * A browser sign-in to a ChatGPT account: PKCE without a secret, ending in a
 * redirect to the loopback port. [ChatGptSignIn] is the official one for apps
 * (D-201), [CodexSignIn] the one of OpenAI's Codex (D-214).
 */
interface PlanSignIn {
    /** [deviceId] is the install's UUID. */
    fun newLogin(deviceId: String): ChatGptLogin

    /**
     * Reads the address the browser was sent back to, whether the loopback
     * listener caught it or the user pasted it.
     */
    fun authorizationFrom(callbackUrl: String, expectedState: String): AuthorizationCode

    /** Trades the redirect's one-time code for the first tokens. */
    fun exchange(login: ChatGptLogin, authorization: AuthorizationCode, nowMillis: Long): ChatGptCredential

    /** Gets a new access token; the answer also replaces the refresh token, so the caller must save it. */
    fun refresh(credential: ChatGptCredential, nowMillis: Long): ChatGptCredential
}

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

/** What the browser's redirect carries back: a one-time code and the client it was made for. */
data class AuthorizationCode(val code: String, val clientId: String)

internal fun postTokenForm(httpClient: OkHttpClient, tokenUrl: String, form: FormBody): JsonObject {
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

internal fun credentialFrom(token: JsonObject, clientId: String, nowMillis: Long): ChatGptCredential {
    val accessToken = token.stringOrNull("access_token") ?: throw missingField("access_token")
    val refreshToken = token.stringOrNull("refresh_token") ?: throw missingField("refresh_token")
    val expiresInSeconds = token.longOrNull("expires_in") ?: throw missingField("expires_in")
    return ChatGptCredential(accessToken, refreshToken, nowMillis + expiresInSeconds * 1000, clientId)
}

private fun missingField(name: String) = ChatGptSignInException("OpenAI's sign-in answer has no $name.")

/** The redirect's address, once it is known to answer the sign-in with [expectedState]. */
internal fun checkedCallback(callbackUrl: String, expectedState: String): HttpUrl {
    val url = callbackUrl.trim().toHttpUrlOrNull()
    val isLoopback = url != null && (url.host == "127.0.0.1" || url.host == "localhost")
    if (url == null || !isLoopback || url.port != ChatGptSignIn.CALLBACK_PORT || url.encodedPath != ChatGptSignIn.CALLBACK_PATH) {
        throw ChatGptSignInException("That is not the sign-in address. It contains :${ChatGptSignIn.CALLBACK_PORT}${ChatGptSignIn.CALLBACK_PATH}.")
    }
    url.queryParameter("error")?.let { error ->
        throw ChatGptSignInException("ChatGPT refused the sign-in: $error")
    }
    if (url.queryParameter("state") != expectedState) {
        throw ChatGptSignInException("That address belongs to an older sign-in. Start again.")
    }
    return url
}

internal fun codeIn(callback: HttpUrl): String =
    callback.queryParameter("code") ?: throw ChatGptSignInException("The sign-in address has no code.")

internal fun randomValue(): String {
    val bytes = ByteArray(32)
    SecureRandom().nextBytes(bytes)
    return base64Url(bytes)
}

internal fun codeChallengeOf(codeVerifier: String): String =
    base64Url(MessageDigest.getInstance("SHA-256").digest(codeVerifier.toByteArray(Charsets.US_ASCII)))

private fun base64Url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
