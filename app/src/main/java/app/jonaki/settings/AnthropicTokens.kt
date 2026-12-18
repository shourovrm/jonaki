package app.jonaki.settings

import app.jonaki.providers.anthropic.AnthropicCredential
import app.jonaki.providers.anthropic.AnthropicSignIn
import app.jonaki.providers.anthropic.AnthropicSignInException

/** Hands out a valid Claude access token, refreshing and saving the credential when it is about to expire (D-202). */
class AnthropicTokens(private val secrets: SecretStore, private val signIn: AnthropicSignIn) {
    /** Throws [AnthropicSignInException] when the user must sign in again, [java.io.IOException] when offline. */
    fun accessToken(): String = synchronized(refreshLock) {
        val stored = secrets.read(SecretName.CLAUDE) ?: throw AnthropicSignInException("Jonaki is not signed in to Claude.")
        val credential = AnthropicCredential.fromJson(stored)
            ?: throw AnthropicSignInException("The saved Claude sign-in cannot be read.")
        val now = System.currentTimeMillis()
        if (!credential.needsRefresh(now)) {
            return credential.accessToken
        }
        val refreshed = signIn.refresh(credential, now)
        secrets.save(SecretName.CLAUDE, refreshed.toJson())
        refreshed.accessToken
    }
}

/**
 * One lock shared by every instance: Claude replaces the refresh token each
 * time it is used, so two refreshes at once would leave one holding a dead token.
 */
private val refreshLock = Any()
