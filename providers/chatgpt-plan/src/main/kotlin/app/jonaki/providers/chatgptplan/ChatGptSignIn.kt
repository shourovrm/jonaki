package app.jonaki.providers.chatgptplan

import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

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
) : PlanSignIn {
    /** OpenAI lists each install as its own "agent host", by [deviceId]. */
    override fun newLogin(deviceId: String): ChatGptLogin {
        val state = randomValue()
        val codeVerifier = randomValue()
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
            .addQueryParameter("nonce", randomValue())
            .build()
        return ChatGptLogin(url.toString(), state, codeVerifier)
    }

    override fun authorizationFrom(callbackUrl: String, expectedState: String): AuthorizationCode {
        val callback = checkedCallback(callbackUrl, expectedState)
        val code = codeIn(callback)
        val clientId = callback.queryParameter("client_id")?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw ChatGptSignInException("The sign-in address has no client_id.")
        return AuthorizationCode(code, clientId)
    }

    override fun exchange(login: ChatGptLogin, authorization: AuthorizationCode, nowMillis: Long): ChatGptCredential {
        val form = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("client_id", authorization.clientId)
            .add("code", authorization.code)
            .add("code_verifier", login.codeVerifier)
            .add("redirect_uri", REDIRECT_URI)
            .add("resource", RESOURCE)
            .build()
        return grantedCredential(form, authorization.clientId, nowMillis)
    }

    override fun refresh(credential: ChatGptCredential, nowMillis: Long): ChatGptCredential {
        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("client_id", credential.clientId)
            .add("refresh_token", credential.refreshToken)
            .add("resource", RESOURCE)
            .build()
        return grantedCredential(form, credential.clientId, nowMillis)
    }

    private fun grantedCredential(form: FormBody, clientId: String, nowMillis: Long): ChatGptCredential {
        val token = postTokenForm(httpClient, tokenUrl, form)
        val credential = credentialFrom(token, clientId, nowMillis)
        val scopes = token.stringOrNull("scope").orEmpty().split(" ")
        // Without this scope the token cannot call the model API, so the sign-in is useless.
        if (DIRECT_TOKEN_SCOPE !in scopes) {
            throw ChatGptSignInException("OpenAI did not grant $DIRECT_TOKEN_SCOPE, so ChatGPT cannot answer through Jonaki.")
        }
        return credential
    }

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
    }
}
