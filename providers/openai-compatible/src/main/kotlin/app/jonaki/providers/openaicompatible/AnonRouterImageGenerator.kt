package app.jonaki.providers.openaicompatible

import app.jonaki.core.toolapi.ImageFailure
import app.jonaki.core.toolapi.ImageGenerator
import app.jonaki.core.toolapi.ImageOutcome
import app.jonaki.core.toolapi.ImageRequest
import app.jonaki.core.toolapi.await
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Makes pictures through AnonRouter's POST /images/generations (D-216). It
 * takes a size in pixels instead of an aspect ratio, and no reference
 * pictures. Its answer has the form of OpenRouter's, without a cost.
 */
class AnonRouterImageGenerator(
    private val readApiKey: () -> String?,
    private val httpClient: OkHttpClient,
    private val baseUrl: String = ProviderPresets.anonRouter.baseUrl,
) : ImageGenerator {
    override suspend fun generate(request: ImageRequest): ImageOutcome {
        val apiKey = readApiKey()
        if (apiKey.isNullOrBlank()) {
            return ImageOutcome.Failed(ImageFailure.KEY_PROBLEM, "no AnonRouter key is saved")
        }
        val httpRequest = Request.Builder()
            .url(baseUrl.trimEnd('/') + "/images/generations")
            .header("Authorization", "Bearer $apiKey")
            .post(requestBody(request).toString().toRequestBody("application/json".toMediaType()))
            .build()
        // Shorter than the tool's 120 s limit, so the answer is a clear time-out and not a cancelled tool.
        val client = httpClient.newBuilder().callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS).build()
        return withContext(Dispatchers.IO) {
            try {
                client.newCall(httpRequest).await().use { response ->
                    OpenRouterImageGenerator.answerFrom(response.code, response.body?.string().orEmpty())
                }
            } catch (timeout: InterruptedIOException) {
                ImageOutcome.Failed(ImageFailure.TIMED_OUT, "no answer within $CALL_TIMEOUT_SECONDS seconds")
            } catch (networkError: IOException) {
                ImageOutcome.Failed(ImageFailure.OTHER, "no connection: ${networkError.message}")
            }
        }
    }

    companion object {
        private const val CALL_TIMEOUT_SECONDS = 110L

        /** The longest side every image model in the catalog allows (2026-12-21); the shortest side allowed is 128. */
        private const val LONG_SIDE = 1280
        private const val SHORTEST_SIDE = 128

        /** Image models work in blocks of pixels, so a side is a multiple of 16. */
        private const val BLOCK = 16

        fun requestBody(request: ImageRequest): JsonObject = buildJsonObject {
            put("model", request.modelId)
            put("prompt", request.prompt)
            sizeFor(request.aspectRatio)?.let { size -> put("size", size) }
            put("response_format", "b64_json")
        }

        /** "16:9" becomes "1280x720"; null, which leaves the size to AnonRouter, for no or an unreadable ratio. */
        fun sizeFor(aspectRatio: String?): String? {
            val sides = aspectRatio?.split(':')?.map { side -> side.trim().toDoubleOrNull() ?: return null } ?: return null
            if (sides.size != 2 || sides.any { side -> side <= 0 }) {
                return null
            }
            val (width, height) = sides
            val longest = maxOf(width, height)
            return "${pixels(width / longest)}x${pixels(height / longest)}"
        }

        private fun pixels(shareOfLongSide: Double): Int =
            (Math.round(LONG_SIDE * shareOfLongSide / BLOCK).toInt() * BLOCK).coerceAtLeast(SHORTEST_SIDE)
    }
}
