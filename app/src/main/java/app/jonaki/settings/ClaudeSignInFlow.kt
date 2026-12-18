package app.jonaki.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.jonaki.providers.anthropic.AnthropicLogin
import app.jonaki.providers.anthropic.AnthropicSignIn
import app.jonaki.providers.anthropic.AnthropicSignInException
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** Where a Claude sign-in stands, for the service card. */
sealed interface ClaudeSignInStatus {
    data object Idle : ClaudeSignInStatus

    data object WaitingForBrowser : ClaudeSignInStatus

    data class Failed(val message: String) : ClaudeSignInStatus
}

/**
 * Runs one Claude sign-in at a time (D-202): opens Claude's page in the
 * browser, then waits for the code the user pastes back, and saves the
 * tokens. It lives in the application, so a sign-in outlives the Settings
 * screen while the browser is in front.
 */
class ClaudeSignInFlow(
    private val context: Context,
    private val secrets: SecretStore,
    httpClient: OkHttpClient,
    private val scope: CoroutineScope,
) {
    private val signIn = AnthropicSignIn(httpClient)
    private val mutableStatus = MutableStateFlow<ClaudeSignInStatus>(ClaudeSignInStatus.Idle)
    val status: StateFlow<ClaudeSignInStatus> = mutableStatus.asStateFlow()

    /** The sign-in a pasted code may still finish; taken by the first one that does. */
    private var pendingLogin: AnthropicLogin? = null

    fun start() {
        cancel()
        val login = AnthropicSignIn.newLogin()
        synchronized(this) { pendingLogin = login }
        mutableStatus.value = ClaudeSignInStatus.WaitingForBrowser
        val browser = Intent(Intent.ACTION_VIEW, Uri.parse(login.authorizationUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(browser)
    }

    /** The code Claude shows after the user signs in: "code#state", an address, or a bare code. */
    fun pasteCode(input: String) {
        val login = synchronized(this) { pendingLogin } ?: return
        scope.launch(Dispatchers.IO) { finish(login, input) }
    }

    fun cancel() {
        synchronized(this) { pendingLogin = null }
        mutableStatus.value = ClaudeSignInStatus.Idle
    }

    private fun finish(login: AnthropicLogin, input: String) {
        val authorization = try {
            AnthropicSignIn.authorizationFrom(input, login.state)
        } catch (wrongCode: AnthropicSignInException) {
            // A wrong paste leaves the sign-in open, so the user can paste the right code.
            mutableStatus.value = ClaudeSignInStatus.Failed(wrongCode.message.orEmpty())
            return
        }
        if (!claim(login)) {
            return
        }
        try {
            val credential = signIn.exchange(login, authorization, System.currentTimeMillis())
            secrets.save(SecretName.CLAUDE, credential.toJson())
            mutableStatus.value = ClaudeSignInStatus.Idle
        } catch (refused: AnthropicSignInException) {
            mutableStatus.value = ClaudeSignInStatus.Failed(refused.message.orEmpty())
        } catch (networkError: IOException) {
            mutableStatus.value = ClaudeSignInStatus.Failed("Could not reach Claude: ${networkError.message}")
        }
    }

    /** A code works once, so only the first paste may trade it. */
    private fun claim(login: AnthropicLogin): Boolean = synchronized(this) {
        if (pendingLogin !== login) {
            return false
        }
        pendingLogin = null
        true
    }
}
