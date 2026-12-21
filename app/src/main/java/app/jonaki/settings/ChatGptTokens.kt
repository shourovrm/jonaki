package app.jonaki.settings

import app.jonaki.providers.chatgptplan.ChatGptCredential
import app.jonaki.providers.chatgptplan.ChatGptSignInException
import app.jonaki.providers.chatgptplan.PlanSignIn

/**
 * Hands out a valid ChatGPT access token, refreshing and saving the credential
 * when it is about to expire (D-201). [secret] is where [signIn]'s credential is kept.
 */
class ChatGptTokens(private val secrets: SecretStore, private val secret: SecretName, private val signIn: PlanSignIn) {
    /** Throws [ChatGptSignInException] when the user must sign in again, [java.io.IOException] when offline. */
    fun accessToken(): String = synchronized(refreshLock) {
        val stored = secrets.read(secret) ?: throw ChatGptSignInException("Jonaki is not signed in to ChatGPT.")
        val credential = ChatGptCredential.fromJson(stored)
            ?: throw ChatGptSignInException("The saved ChatGPT sign-in cannot be read.")
        val now = System.currentTimeMillis()
        if (!credential.needsRefresh(now)) {
            return credential.accessToken
        }
        val refreshed = signIn.refresh(credential, now)
        secrets.save(secret, refreshed.toJson())
        refreshed.accessToken
    }
}

/**
 * One lock shared by every instance: OpenAI replaces the refresh token each
 * time it is used, so two refreshes at once would leave one holding a dead token.
 */
private val refreshLock = Any()
