package app.jonaki.providers.chatgptplan

import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * The sign-in of OpenAI's Codex command line (D-214). Only its tokens may make
 * pictures on a ChatGPT plan; those of [ChatGptSignIn] are refused. It is not
 * documented for other apps and may stop working. The values follow pi
 * (pi-ai dist/auth/oauth/openai-codex.js).
 */
class CodexSignIn(
    private val httpClient: OkHttpClient,
    private val tokenUrl: String = TOKEN_URL,
) : PlanSignIn {
    override fun newLogin(deviceId: String): ChatGptLogin {
        val state = randomValue()
        val codeVerifier = randomValue()
        val url = AUTHORIZE_URL.toHttpUrl().newBuilder()
            .addQueryParameter("response_type", "code")
            .addQueryParameter("client_id", CLIENT_ID)
            .addQueryParameter("redirect_uri", REDIRECT_URI)
            .addQueryParameter("scope", "openid profile email offline_access")
            .addQueryParameter("code_challenge", codeChallengeOf(codeVerifier))
            .addQueryParameter("code_challenge_method", "S256")
            .addQueryParameter("state", state)
            .addQueryParameter("id_token_add_organizations", "true")
            .addQueryParameter("codex_cli_simplified_flow", "true")
            .addQueryParameter("originator", ORIGINATOR)
            .build()
        return ChatGptLogin(url.toString(), state, codeVerifier)
    }

    override fun authorizationFrom(callbackUrl: String, expectedState: String): AuthorizationCode =
        AuthorizationCode(codeIn(checkedCallback(callbackUrl, expectedState)), CLIENT_ID)

    override fun exchange(login: ChatGptLogin, authorization: AuthorizationCode, nowMillis: Long): ChatGptCredential {
        val form = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("client_id", authorization.clientId)
            .add("code", authorization.code)
            .add("code_verifier", login.codeVerifier)
            .add("redirect_uri", REDIRECT_URI)
            .build()
        return credentialFrom(postTokenForm(httpClient, tokenUrl, form), authorization.clientId, nowMillis)
    }

    override fun refresh(credential: ChatGptCredential, nowMillis: Long): ChatGptCredential {
        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("client_id", credential.clientId)
            .add("refresh_token", credential.refreshToken)
            .build()
        return credentialFrom(postTokenForm(httpClient, tokenUrl, form), credential.clientId, nowMillis)
    }

    companion object {
        /** The name Jonaki gives itself to OpenAI, as pi gives its own. */
        const val ORIGINATOR = "jonaki"

        private const val AUTHORIZE_URL = "https://auth.openai.com/oauth/authorize"
        private const val TOKEN_URL = "https://auth.openai.com/oauth/token"

        /** Codex's own client; this is what makes the route unofficial for Jonaki. */
        private const val CLIENT_ID = "app_EMoamEEZ73f0CkXaXp7hrann"

        // Registered with "localhost", unlike the address of ChatGptSignIn.
        private const val REDIRECT_URI = "http://localhost:${ChatGptSignIn.CALLBACK_PORT}${ChatGptSignIn.CALLBACK_PATH}"
    }
}
