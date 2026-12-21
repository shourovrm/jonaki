package app.jonaki.tools.savewebimage

import app.jonaki.core.toolapi.Capability
import app.jonaki.core.toolapi.SideEffect
import app.jonaki.core.toolapi.Tool
import app.jonaki.core.toolapi.ToolContext
import app.jonaki.core.toolapi.ToolOutput
import app.jonaki.core.toolapi.await
import java.io.File
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response

/**
 * Saves one picture from the web into artifacts/, so that an answer can show
 * it (D-205). The chat itself never loads a web address: a picture address
 * can carry the user's data out, and only a tool call passes the approval
 * rules (see [contactedAddressOf]).
 */
class SaveWebImageTool : Tool {
    override val name: String = "save_web_image"

    override val promptLine: String =
        "save_web_image: save a picture found by search_images or web_search into artifacts/, to show it in an answer"

    override val guidelines: List<String> = listOf(
        "Pass an image address exactly as the search returned it; never build or change one.",
        "Look at the saved file with view_image, when you have it, before showing it; if its labels are in another language, " +
            "are only numbers, or it shows something else, save another picture.",
        "Show the saved file with ![caption](path) alone on its own line, and name the source site in the caption, with author and licence when given.",
    )

    override val parameterSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("url") {
                put("type", "string")
                put("description", "The picture's address, from the results of search_images or web_search")
            }
            putJsonObject("file_name") {
                put("type", "string")
                put("description", "Name for the file without folder or ending, for example dns-lookup")
            }
        }
        putJsonArray("required") {
            add("url")
            add("file_name")
        }
    }

    override val sideEffect: SideEffect = SideEffect.CHANGES_THREAD_FOLDER

    override fun contactedAddressOf(arguments: JsonObject): String? =
        arguments.text("url")?.takeIf { address -> address.isNotEmpty() }

    override val requiredCapabilities: Set<Capability> = emptySet()
    override val timeLimit: Duration = 30.seconds

    override suspend fun run(arguments: JsonObject, context: ToolContext): ToolOutput {
        val urlText = arguments.text("url").orEmpty()
        val url = urlText.toHttpUrlOrNull()
            ?: return ToolOutput.error("\"$urlText\" is not an http or https address", "Pass an image address from search_images or web_search.")
        val baseName = safeName(arguments.text("file_name").orEmpty())
        if (baseName.isEmpty()) {
            return ToolOutput.error("argument file_name is missing", "Call save_web_image again with a short name such as dns-lookup.")
        }
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).header("Accept", "image/*").build()
        return try {
            context.httpClient.newCall(request).await().use { response -> save(response, urlText, baseName, context) }
        } catch (networkError: IOException) {
            ToolOutput.error("could not load $urlText (${networkError.message})", TRY_ANOTHER)
        }
    }

    private suspend fun save(response: Response, url: String, baseName: String, context: ToolContext): ToolOutput {
        if (!response.isSuccessful) {
            return ToolOutput.error("$url answered HTTP ${response.code}", TRY_ANOTHER)
        }
        val bytes = withContext(Dispatchers.IO) { readUpTo(response, MAX_BYTES + 1) }
        if (bytes.size > MAX_BYTES) {
            return ToolOutput.error("the picture is larger than ${MAX_BYTES / BYTES_PER_MB} MB", TRY_ANOTHER)
        }
        val ending = ImageFormats.endingOf(bytes)
            ?: return ToolOutput.error("$url is not a PNG, JPEG, GIF or WebP picture", TRY_ANOTHER)
        val file = freeFile(File(context.threadFolder, FOLDER), baseName, ending)
        withContext(Dispatchers.IO) {
            file.parentFile.mkdirs()
            file.writeBytes(bytes)
        }
        return ToolOutput.success("Saved ${context.paths.relativePath(file)} (${bytes.size / 1024} KB).")
    }

    private fun readUpTo(response: Response, limit: Int): ByteArray {
        val source = response.body!!.source()
        source.request(limit.toLong())
        return source.buffer.readByteArray(minOf(source.buffer.size, limit.toLong()))
    }

    private fun safeName(requested: String): String =
        requested.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(MAX_NAME_LENGTH)

    /** An earlier answer may still show the file of that name, so it is never replaced. */
    private fun freeFile(folder: File, baseName: String, ending: String): File {
        var file = File(folder, "$baseName.$ending")
        var number = 2
        while (file.exists()) {
            file = File(folder, "$baseName-$number.$ending")
            number += 1
        }
        return file
    }

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()

    private companion object {
        const val FOLDER = "artifacts"
        const val BYTES_PER_MB = 1024 * 1024
        const val MAX_BYTES = 5 * BYTES_PER_MB
        const val MAX_NAME_LENGTH = 60
        const val TRY_ANOTHER = "Try another picture from the search results, or answer without one."
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Jonaki/0.1"
    }
}
