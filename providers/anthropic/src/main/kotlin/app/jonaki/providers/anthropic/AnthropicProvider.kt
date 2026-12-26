package app.jonaki.providers.anthropic

import app.jonaki.core.providerapi.ChatProvider
import app.jonaki.core.providerapi.ChatRequest
import app.jonaki.core.providerapi.FailureKind
import app.jonaki.core.providerapi.ServerSentEventReader
import app.jonaki.core.providerapi.StreamEvent
import app.jonaki.core.providerapi.isRetryableHttpStatus
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Streams replies billed to the user's Claude plan through the Anthropic
 * Messages API, using the OAuth access token from the Claude sign-in.
 * [accessToken] returns a valid token, refreshing it when needed; it throws
 * [AnthropicSignInException] when the user must sign in again.
 */
class AnthropicProvider(
    private val accessToken: () -> String,
    private val httpClient: OkHttpClient,
    private val baseUrl: String = BASE_URL,
) : ChatProvider {
    override val id: String = "anthropic"

    override fun stream(request: ChatRequest): Flow<StreamEvent> = flow {
        val token = try {
            accessToken()
        } catch (signInError: AnthropicSignInException) {
            emit(StreamEvent.Failed("${signInError.message} Sign in to Claude again in Settings.", retryable = false))
            return@flow
        } catch (networkError: IOException) {
            emit(StreamEvent.Failed("Could not reach Claude's sign-in: ${networkError.message}", retryable = true))
            return@flow
        }
        streamWith(request, token)
    }.flowOn(Dispatchers.IO)

    private suspend fun FlowCollector<StreamEvent>.streamWith(request: ChatRequest, token: String) {
        val call = httpClient.newCall(httpRequestFor(request, token))
        // Stop's cancellation must abort the blocking read, not wait for the next chunk.
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
        try {
            val response = try {
                call.execute()
            } catch (networkError: IOException) {
                currentCoroutineContext().ensureActive()
                emit(StreamEvent.Failed("Could not reach Claude: ${networkError.message}", retryable = true))
                return
            }
            response.use {
                if (!response.isSuccessful) {
                    emit(failureFor(response.code, response.body?.string().orEmpty()))
                    return
                }
                val assembler = AnthropicStreamAssembler(request.tools)
                val reader = ServerSentEventReader(response.body!!.charStream().buffered())
                try {
                    while (true) {
                        val payload = reader.nextData() ?: break
                        assembler.accept(payload).forEach { event -> emit(event) }
                    }
                    assembler.finish().forEach { event -> emit(event) }
                } catch (networkError: IOException) {
                    currentCoroutineContext().ensureActive()
                    emit(StreamEvent.Failed("The connection to Claude broke: ${networkError.message}", retryable = true))
                }
            }
        } finally {
            cancelHandle?.dispose()
        }
    }

    private fun httpRequestFor(request: ChatRequest, token: String): Request =
        Request.Builder()
            .url(baseUrl.trimEnd('/') + "/v1/messages")
            .post(AnthropicRequestBody.build(request).toString().toRequestBody(jsonMediaType))
            .header("Accept", "text/event-stream")
            .header("Authorization", "Bearer $token")
            .header("anthropic-version", ANTHROPIC_VERSION)
            .header("anthropic-beta", OAUTH_BETA_FEATURES)
            .header("user-agent", "claude-cli/$CLAUDE_CODE_VERSION")
            .header("x-app", "cli")
            .build()

    companion object {
        const val BASE_URL = "https://api.anthropic.com"

        /** Claude Sonnet 5, the general-purpose model of the plan. */
        const val DEFAULT_MODEL = "claude-sonnet-5"

        private const val ANTHROPIC_VERSION = "2023-06-01"

        /** What GET /v1/models needs besides the sign-in token (D-221). */
        val MODEL_LIST_HEADERS = mapOf("anthropic-version" to ANTHROPIC_VERSION, "anthropic-beta" to "oauth-2025-04-20")
        private const val OAUTH_BETA_FEATURES = "claude-code-20250219,oauth-2025-04-20"
        private const val CLAUDE_CODE_VERSION = "2.1.322"

        private val jsonMediaType = "application/json".toMediaType()

        internal fun failureFor(statusCode: Int, bodyText: String): StreamEvent.Failed {
            val serviceMessage = errorMessageFrom(bodyText)
            if (statusCode == 401) {
                return StreamEvent.Failed(
                    "Claude no longer accepts this sign-in (HTTP 401: $serviceMessage). Sign in to Claude again in Settings.",
                    retryable = false,
                )
            }
            val kind = if (statusCode == 429) FailureKind.RATE_LIMIT else null
            return StreamEvent.Failed("Claude answered HTTP $statusCode: $serviceMessage", isRetryableHttpStatus(statusCode), kind)
        }

        /** Anthropic answers {"type":"error","error":{"type":…,"message":…}}. */
        private fun errorMessageFrom(bodyText: String): String {
            val root = runCatching { Json.parseToJsonElement(bodyText) as? JsonObject }.getOrNull()
            val error = root?.objectOrNull("error")
            error?.stringOrNull("message")?.let { return it }
            root?.stringOrNull("message")?.let { return it }
            return bodyText.take(300).ifBlank { "no details" }
        }
    }
}
