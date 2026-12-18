package app.jonaki.providers.anthropic

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * What the Claude sign-in gives the app: an access token and the refresh
 * token that replaces it. The flow and its values follow pi
 * (pi-ai dist/auth/oauth/anthropic.js).
 */
data class AnthropicCredential(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMillis: Long,
) {
    /** True a few minutes before the real expiry, so a long request never starts with a token about to run out. */
    fun needsRefresh(nowMillis: Long): Boolean = nowMillis >= expiresAtMillis - REFRESH_MARGIN_MILLIS

    fun toJson(): String = buildJsonObject {
        put("access_token", accessToken)
        put("refresh_token", refreshToken)
        put("expires_at", expiresAtMillis)
    }.toString()

    companion object {
        private const val REFRESH_MARGIN_MILLIS = 5 * 60 * 1000L

        /** Null when [text] is not a credential this class wrote. */
        fun fromJson(text: String): AnthropicCredential? {
            val root = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
            return AnthropicCredential(
                accessToken = root.stringOrNull("access_token") ?: return null,
                refreshToken = root.stringOrNull("refresh_token") ?: return null,
                expiresAtMillis = root.longOrNull("expires_at") ?: return null,
            )
        }
    }
}
