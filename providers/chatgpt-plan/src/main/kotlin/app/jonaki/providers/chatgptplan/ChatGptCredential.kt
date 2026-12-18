package app.jonaki.providers.chatgptplan

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * What Sign in with ChatGPT gives the app (D-201). The access token lasts
 * about an hour; the refresh token gets a new one and is itself replaced on
 * every refresh. [clientId] is the client OpenAI made for this sign-in, and
 * every refresh must name it.
 */
data class ChatGptCredential(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMillis: Long,
    val clientId: String,
) {
    /** True a few minutes before the real expiry, so a long request never starts with a token about to run out. */
    fun needsRefresh(nowMillis: Long): Boolean = nowMillis >= expiresAtMillis - REFRESH_MARGIN_MILLIS

    fun toJson(): String = buildJsonObject {
        put("access_token", accessToken)
        put("refresh_token", refreshToken)
        put("expires_at", expiresAtMillis)
        put("client_id", clientId)
    }.toString()

    companion object {
        private const val REFRESH_MARGIN_MILLIS = 3 * 60 * 1000L

        /** Null when [text] is not a credential this class wrote. */
        fun fromJson(text: String): ChatGptCredential? {
            val root = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
            return ChatGptCredential(
                accessToken = root.stringOrNull("access_token") ?: return null,
                refreshToken = root.stringOrNull("refresh_token") ?: return null,
                expiresAtMillis = root.longOrNull("expires_at") ?: return null,
                clientId = root.stringOrNull("client_id") ?: return null,
            )
        }
    }
}
