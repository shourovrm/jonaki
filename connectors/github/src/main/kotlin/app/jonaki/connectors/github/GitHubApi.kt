package app.jonaki.connectors.github

import app.jonaki.core.toolapi.await
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** GitHub refused a request or could not be reached; [status] is null without an HTTP answer. */
internal class GitHubFailure(val status: Int?, message: String) : Exception(message)

/** Signed-in requests to GitHub's REST API. */
internal class GitHubApi(private val token: String, private val httpClient: OkHttpClient, baseUrl: String) {
    private val base: HttpUrl = baseUrl.toHttpUrl()

    suspend fun getJson(path: String, query: Map<String, String> = emptyMap(), accept: String = ACCEPT_JSON): JsonElement =
        Json.parseToJsonElement(getText(path, query, accept))

    suspend fun getText(path: String, query: Map<String, String> = emptyMap(), accept: String): String =
        send(requestFor(path, query, accept).build())

    suspend fun postJson(path: String, body: JsonObject): JsonElement {
        val requestBody = body.toString().toRequestBody("application/json".toMediaType())
        return Json.parseToJsonElement(send(requestFor(path, emptyMap(), ACCEPT_JSON).post(requestBody).build()))
    }

    private fun requestFor(path: String, query: Map<String, String>, accept: String): Request.Builder {
        val url = base.newBuilder().addPathSegments(path)
        for ((name, value) in query) {
            url.addQueryParameter(name, value)
        }
        return Request.Builder()
            .url(url.build())
            .header("Authorization", "Bearer $token")
            .header("Accept", accept)
    }

    private suspend fun send(request: Request): String = withContext(Dispatchers.IO) {
        try {
            httpClient.newCall(request).await().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw GitHubFailure(response.code, "GitHub answered HTTP ${response.code}: ${messageIn(body)}")
                }
                body
            }
        } catch (networkError: IOException) {
            throw GitHubFailure(null, "GitHub could not be reached: ${networkError.message}")
        }
    }

    private fun messageIn(body: String): String {
        val answer = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
        return (answer?.get("message") as? JsonPrimitive)?.contentOrNull ?: "no details"
    }

    companion object {
        const val ACCEPT_JSON = "application/vnd.github+json"

        /** Answers a folder as an object with "entries", so that it never looks like a JSON file's own text. */
        const val ACCEPT_OBJECT = "application/vnd.github.object+json"
        const val ACCEPT_DIFF = "application/vnd.github.diff"
    }
}
