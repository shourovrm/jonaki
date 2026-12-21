package app.jonaki.providers.chatgptplan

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
 * Streams replies billed to the user's ChatGPT plan through the Responses API
 * (D-201). [accessToken] returns a valid token, refreshing it when needed; it
 * throws [ChatGptSignInException] when the user must sign in again.
 */
class ChatGptPlanProvider(
    private val accessToken: () -> String,
    private val httpClient: OkHttpClient,
    private val baseUrl: String = BASE_URL,
) : ChatProvider {
    override val id: String = "chatgpt-plan"

    override fun stream(request: ChatRequest): Flow<StreamEvent> = flow {
        val token = try {
            accessToken()
        } catch (signInError: ChatGptSignInException) {
            emit(StreamEvent.Failed("${signInError.message} Sign in to ChatGPT again in Settings.", retryable = false))
            return@flow
        } catch (networkError: IOException) {
            emit(StreamEvent.Failed("Could not reach OpenAI's sign-in: ${networkError.message}", retryable = true))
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
                emit(StreamEvent.Failed("Could not reach ChatGPT: ${networkError.message}", retryable = true))
                return
            }
            response.use {
                if (!response.isSuccessful) {
                    emit(failureFor(response.code, response.body?.string().orEmpty()))
                    return
                }
                val assembler = ResponsesStreamAssembler()
                val reader = ServerSentEventReader(response.body!!.charStream().buffered())
                try {
                    while (true) {
                        val payload = reader.nextData() ?: break
                        assembler.accept(payload).forEach { event -> emit(event) }
                    }
                    assembler.finish().forEach { event -> emit(event) }
                } catch (networkError: IOException) {
                    currentCoroutineContext().ensureActive()
                    emit(StreamEvent.Failed("The connection to ChatGPT broke: ${networkError.message}", retryable = true))
                }
            }
        } finally {
            cancelHandle?.dispose()
        }
    }

    private fun httpRequestFor(request: ChatRequest, token: String): Request =
        Request.Builder()
            .url(baseUrl.trimEnd('/') + "/responses")
            .post(ResponsesRequestBody.build(request).toString().toRequestBody(jsonMediaType))
            .header("Accept", "text/event-stream")
            .header("Authorization", "Bearer $token")
            .build()

    companion object {
        const val BASE_URL = "https://api.openai.com/v1"

        /** The cheapest model every ChatGPT plan served on 2026-12-18. */
        const val DEFAULT_MODEL = "gpt-6-luna"

        private val jsonMediaType = "application/json".toMediaType()

        internal fun failureFor(statusCode: Int, bodyText: String): StreamEvent.Failed {
            val serviceMessage = errorMessageFrom(bodyText)
            if (statusCode == 401) {
                return StreamEvent.Failed(
                    "ChatGPT no longer accepts this sign-in (HTTP 401: $serviceMessage). Sign in to ChatGPT again in Settings.",
                    retryable = false,
                )
            }
            // A 429 is either a short rate limit or the plan's usage cap; the service's own words say which.
            val kind = if (statusCode == 429) FailureKind.RATE_LIMIT else null
            return StreamEvent.Failed("ChatGPT answered HTTP $statusCode: $serviceMessage", isRetryableHttpStatus(statusCode), kind)
        }

        /** OpenAI answers either {"error":{"message":…}} or {"detail":…}. */
        internal fun errorMessageFrom(bodyText: String): String {
            val root = runCatching { Json.parseToJsonElement(bodyText) as? JsonObject }.getOrNull()
            root?.objectOrNull("error")?.stringOrNull("message")?.let { return it }
            root?.stringOrNull("detail")?.let { return it }
            return bodyText.take(300).ifBlank { "no details" }
        }
    }
}
