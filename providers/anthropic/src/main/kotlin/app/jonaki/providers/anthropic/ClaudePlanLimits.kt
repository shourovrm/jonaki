package app.jonaki.providers.anthropic

import app.jonaki.core.balanceapi.Balance
import app.jonaki.core.balanceapi.BalanceSource
import app.jonaki.core.balanceapi.PlanWindow
import java.io.IOException
import java.time.OffsetDateTime
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * How much of the Claude plan's 5-hour and weekly windows is used (D-209).
 * The address is the one Claude Code's /usage reads. It is not a documented
 * API, so an answer in another shape gives no limits rather than guessed ones.
 */
class ClaudePlanLimits(
    private val accessToken: () -> String,
    private val httpClient: OkHttpClient,
    private val baseUrl: String = AnthropicProvider.BASE_URL,
) : BalanceSource {
    override suspend fun fetch(): Balance = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(baseUrl.trimEnd('/') + "/api/oauth/usage")
                .header("Authorization", "Bearer ${accessToken()}")
                .header("anthropic-beta", "oauth-2025-04-20")
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) limitsIn(response.body?.string().orEmpty()) else Balance.Failed("Claude answered HTTP ${response.code}")
            }
        } catch (signInError: AnthropicSignInException) {
            Balance.Failed(signInError.message.orEmpty())
        } catch (networkError: IOException) {
            Balance.Failed("no connection: ${networkError.message}")
        }
    }

    private fun limitsIn(body: String): Balance {
        val root = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
        val windows = (root?.get("limits") as? JsonArray).orEmpty().filterIsInstance<JsonObject>().mapNotNull(::windowFrom)
        return if (windows.isEmpty()) Balance.Unavailable else Balance.PlanLimits(windows)
    }

    /** Limits of a single model ("weekly_scoped") are left out: the two windows here cover every model. */
    private fun windowFrom(limit: JsonObject): PlanWindow? {
        val hours = when (limit.stringOrNull("kind")) {
            "session" -> SESSION_HOURS
            "weekly_all" -> WEEK_HOURS
            else -> return null
        }
        val percent = limit.stringOrNull("percent")?.toDoubleOrNull() ?: return null
        val resetsAt = limit.stringOrNull("resets_at")?.let { text ->
            runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()
        }
        return PlanWindow(hours, percent.roundToInt(), resetsAt)
    }

    private companion object {
        const val SESSION_HOURS = 5
        const val WEEK_HOURS = 7 * 24
    }
}
