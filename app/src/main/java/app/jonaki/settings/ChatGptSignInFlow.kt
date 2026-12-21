package app.jonaki.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.jonaki.files.VisibleActivity
import app.jonaki.providers.chatgptplan.ChatGptLogin
import app.jonaki.providers.chatgptplan.ChatGptSignIn
import app.jonaki.providers.chatgptplan.ChatGptSignInException
import app.jonaki.providers.chatgptplan.LoopbackCallback
import app.jonaki.providers.chatgptplan.PlanSignIn
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Where a ChatGPT sign-in stands, for the service card. */
sealed interface ChatGptSignInStatus {
    data object Idle : ChatGptSignInStatus

    data object WaitingForBrowser : ChatGptSignInStatus

    data class Failed(val message: String) : ChatGptSignInStatus
}

/**
 * Runs one Sign in with ChatGPT at a time (D-201): opens OpenAI's page in the
 * browser, then waits for the redirect on the loopback port, or for the
 * address the user pastes when the redirect did not reach the app, and saves
 * the tokens. It lives in the application, so a sign-in outlives the
 * Settings screen while the browser is in front. The official sign-in and
 * the Codex one (D-214) each have a flow, told apart by [signIn] and [secret].
 */
class ChatGptSignInFlow(
    private val context: Context,
    private val secrets: SecretStore,
    private val secret: SecretName,
    private val signIn: PlanSignIn,
    private val visibleActivity: VisibleActivity,
    private val scope: CoroutineScope,
) {
    private val mutableStatus = MutableStateFlow<ChatGptSignInStatus>(ChatGptSignInStatus.Idle)
    val status: StateFlow<ChatGptSignInStatus> = mutableStatus.asStateFlow()

    /** The sign-in a redirect may still finish; taken by the first one that does. */
    private var pendingLogin: ChatGptLogin? = null
    private var listener: LoopbackCallback? = null

    fun start() {
        cancel()
        val login = signIn.newLogin(DeviceId.get(context))
        val callback = try {
            LoopbackCallback.open()
        } catch (portTaken: IOException) {
            mutableStatus.value = ChatGptSignInStatus.Failed(
                "Port ${ChatGptSignIn.CALLBACK_PORT} is in use, probably by another app's sign-in. Finish or close it and try again.",
            )
            return
        }
        synchronized(this) {
            pendingLogin = login
            listener = callback
        }
        mutableStatus.value = ChatGptSignInStatus.WaitingForBrowser
        scope.launch(Dispatchers.IO) {
            val callbackUrl = try {
                callback.awaitCallbackUrl()
            } catch (closed: IOException) {
                // Closed by Cancel, a new sign-in or a pasted address; that path reports its own outcome.
                return@launch
            }
            finish(login, callbackUrl)
        }
        val browser = Intent(Intent.ACTION_VIEW, Uri.parse(login.authorizationUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(browser)
    }

    /** The address the browser shows when its redirect to the app failed. */
    fun pasteCallback(callbackUrl: String) {
        val login = synchronized(this) { pendingLogin } ?: return
        scope.launch(Dispatchers.IO) { finish(login, callbackUrl) }
    }

    fun cancel() {
        synchronized(this) {
            pendingLogin = null
            listener?.close()
            listener = null
        }
        mutableStatus.value = ChatGptSignInStatus.Idle
    }

    private suspend fun finish(login: ChatGptLogin, callbackUrl: String) {
        val authorization = try {
            signIn.authorizationFrom(callbackUrl, login.state)
        } catch (wrongAddress: ChatGptSignInException) {
            // A wrong paste leaves the sign-in open, so the user can paste the right address.
            mutableStatus.value = ChatGptSignInStatus.Failed(wrongAddress.message.orEmpty())
            return
        }
        // Android gives an app no network while the browser is in front, so the tokens wait for the user's return.
        while (!visibleActivity.isOnScreen()) {
            delay(500)
        }
        if (!claim(login)) {
            return
        }
        try {
            val credential = signIn.exchange(login, authorization, System.currentTimeMillis())
            secrets.save(secret, credential.toJson())
            mutableStatus.value = ChatGptSignInStatus.Idle
        } catch (refused: ChatGptSignInException) {
            mutableStatus.value = ChatGptSignInStatus.Failed(refused.message.orEmpty())
        } catch (networkError: IOException) {
            mutableStatus.value = ChatGptSignInStatus.Failed("Could not reach OpenAI: ${networkError.message}")
        }
    }

    /** A code works once, so only the first of the redirect and a paste may trade it. */
    private fun claim(login: ChatGptLogin): Boolean = synchronized(this) {
        if (pendingLogin !== login) {
            return false
        }
        pendingLogin = null
        listener?.close()
        listener = null
        true
    }
}
