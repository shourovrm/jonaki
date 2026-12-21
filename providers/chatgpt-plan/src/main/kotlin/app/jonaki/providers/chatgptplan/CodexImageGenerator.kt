package app.jonaki.providers.chatgptplan

import app.jonaki.core.providerapi.ServerSentEventReader
import app.jonaki.core.toolapi.ImageFailure
import app.jonaki.core.toolapi.ImageGenerator
import app.jonaki.core.toolapi.ImageOutcome
import app.jonaki.core.toolapi.ImageRequest
import java.io.IOException
import java.io.InterruptedIOException
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * Makes pictures on the user's ChatGPT plan through the address Codex uses
 * (D-214), since the official one refuses the image_generation tool. A chat
 * model is asked to call that tool. [accessToken] returns a token of
 * [CodexSignIn] and works as in [ChatGptPlanProvider].
 *
 * Seen on 2026-12-21: the address picks the image model, size and quality
 * itself and ignores those in the request, so none are sent; it does follow
 * an aspect ratio written in the prompt.
 */
class CodexImageGenerator(
    private val accessToken: () -> String,
    private val httpClient: OkHttpClient,
    private val baseUrl: String = BASE_URL,
) : ImageGenerator {
    override suspend fun generate(request: ImageRequest): ImageOutcome = withContext(Dispatchers.IO) {
        // Shorter than the tool's 120 s limit, so the answer is a clear time-out and not a cancelled tool.
        val client = httpClient.newBuilder().callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS).build()
        try {
            client.newCall(httpRequestFor(request, accessToken())).execute().use { response -> outcomeOf(response) }
        } catch (signInError: ChatGptSignInException) {
            ImageOutcome.Failed(ImageFailure.KEY_PROBLEM, "${signInError.message} Sign in again in Settings > Models > Image generation.")
        } catch (timeout: InterruptedIOException) {
            ImageOutcome.Failed(ImageFailure.TIMED_OUT, "no picture within $CALL_TIMEOUT_SECONDS seconds")
        } catch (networkError: IOException) {
            ImageOutcome.Failed(ImageFailure.OTHER, "no connection: ${networkError.message}")
        }
    }

    private fun httpRequestFor(request: ImageRequest, token: String): Request =
        Request.Builder()
            .url(baseUrl.trimEnd('/') + "/responses")
            .post(requestBody(request).toString().toRequestBody(JSON_TYPE))
            .header("Accept", "text/event-stream")
            .header("Authorization", "Bearer $token")
            .header("ChatGPT-Account-Id", accountIdIn(token))
            .header("originator", CodexSignIn.ORIGINATOR)
            .build()

    private fun outcomeOf(response: Response): ImageOutcome {
        if (!response.isSuccessful) {
            val said = ChatGptPlanProvider.errorMessageFrom(response.body?.string().orEmpty())
            return ImageOutcome.Failed(failureKindFor(response.code), "HTTP ${response.code}: $said")
        }
        return outcomeOf(ServerSentEventReader(response.body!!.charStream().buffered()))
    }

    /** The picture arrives in an event of its own, before the last one, which holds the token counts. */
    private fun outcomeOf(reader: ServerSentEventReader): ImageOutcome {
        var picture: ByteArray? = null
        var modelText = ""
        while (true) {
            val payload = reader.nextData() ?: break
            val event = runCatching { Json.parseToJsonElement(payload) as? JsonObject }.getOrNull() ?: continue
            when (event.stringOrNull("type")) {
                "response.output_item.done" -> picture = pictureIn(event.objectOrNull("item")) ?: picture
                "response.output_text.done" -> modelText = event.stringOrNull("text").orEmpty()
                "response.completed" -> return finished(picture, modelText, event.objectOrNull("response")?.objectOrNull("usage"))
                "response.failed" -> return refused(event.objectOrNull("response")?.objectOrNull("error"))
                "error" -> return refused(event.objectOrNull("error") ?: event)
            }
        }
        return finished(picture, modelText, usage = null)
    }

    private fun pictureIn(item: JsonObject?): ByteArray? {
        if (item?.stringOrNull("type") != "image_generation_call") {
            return null
        }
        val encoded = item.stringOrNull("result") ?: return null
        return Base64.getMimeDecoder().decode(encoded)
    }

    private fun finished(picture: ByteArray?, modelText: String, usage: JsonObject?): ImageOutcome {
        if (picture == null) {
            return ImageOutcome.Failed(ImageFailure.NO_IMAGE, modelText.ifBlank { "the answer had no picture" })
        }
        return ImageOutcome.Success(
            bytes = picture,
            mediaType = "image/png",
            // The plan pays, so there is no price for one picture.
            costUsd = null,
            inputTokens = usage?.intOrNull("input_tokens") ?: 0,
            outputTokens = usage?.intOrNull("output_tokens") ?: 0,
        )
    }

    private fun refused(error: JsonObject?): ImageOutcome.Failed {
        val kind = when (error?.stringOrNull("code")) {
            "moderation_blocked", "content_policy_violation" -> ImageFailure.BLOCKED
            "rate_limit_exceeded", "usage_limit_reached" -> ImageFailure.OUT_OF_CREDIT
            else -> ImageFailure.OTHER
        }
        return ImageOutcome.Failed(kind, error?.stringOrNull("message") ?: "no details")
    }

    private fun failureKindFor(statusCode: Int): ImageFailure = when (statusCode) {
        401 -> ImageFailure.KEY_PROBLEM
        429 -> ImageFailure.OUT_OF_CREDIT
        else -> ImageFailure.OTHER
    }

    companion object {
        private const val BASE_URL = "https://chatgpt.com/backend-api/codex"
        private val JSON_TYPE = "application/json".toMediaType()
        private const val CALL_TIMEOUT_SECONDS = 110L

        fun requestBody(request: ImageRequest): JsonObject = buildJsonObject {
            put("model", ChatGptPlanProvider.DEFAULT_MODEL)
            put("store", false)
            put("stream", true)
            put("instructions", "Make the requested picture. Pass the user's description on word for word.")
            putJsonArray("input") {
                addJsonObject {
                    put("role", "user")
                    putJsonArray("content") {
                        for (reference in request.references) {
                            addJsonObject {
                                put("type", "input_image")
                                put("image_url", "data:${reference.mediaType};base64," + Base64.getEncoder().encodeToString(reference.bytes))
                            }
                        }
                        addJsonObject {
                            put("type", "input_text")
                            put("text", promptFor(request))
                        }
                    }
                }
            }
            putJsonArray("tools") {
                addJsonObject {
                    put("type", "image_generation")
                    put("output_format", "png")
                }
            }
            putJsonObject("tool_choice") { put("type", "image_generation") }
        }

        private fun promptFor(request: ImageRequest): String {
            if (request.aspectRatio == null) {
                return request.prompt
            }
            return "${request.prompt}\n\nAspect ratio: ${request.aspectRatio}"
        }

        /** The account the token belongs to, read from the token itself (a JWT). */
        private fun accountIdIn(token: String): String {
            val payload = token.split(".").getOrNull(1).orEmpty()
            val claims = runCatching { Json.parseToJsonElement(String(Base64.getUrlDecoder().decode(payload))) as? JsonObject }.getOrNull()
            return claims?.objectOrNull("https://api.openai.com/auth")?.stringOrNull("chatgpt_account_id")
                ?: throw ChatGptSignInException("The sign-in names no ChatGPT account.")
        }
    }
}
