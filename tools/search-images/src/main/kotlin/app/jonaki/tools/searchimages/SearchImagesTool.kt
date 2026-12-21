package app.jonaki.tools.searchimages

import app.jonaki.core.toolapi.Capability
import app.jonaki.core.toolapi.SideEffect
import app.jonaki.core.toolapi.Tool
import app.jonaki.core.toolapi.ToolContext
import app.jonaki.core.toolapi.ToolOutput
import app.jonaki.core.toolapi.await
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
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/**
 * Finds free pictures on Wikimedia Commons, the media library of Wikipedia
 * (D-207). It needs no key and costs nothing, so it comes before the picture
 * results of the paid search services.
 */
class SearchImagesTool(private val apiUrl: String = "https://commons.wikimedia.org/w/api.php") : Tool {
    override val name: String = "search_images"

    override val promptLine: String =
        "search_images: find free photos, diagrams and maps on Wikimedia Commons, to show in an answer"

    override val guidelines: List<String> = listOf(
        "When the user asks what something is, looks like, is built like or how it works, and it can be seen (a place, " +
            "animal, plant, body part, machine, artwork, well-known person, map or process), call search_images before " +
            "answering, even when you know the answer, and show one picture. Not for small talk, code, opinions or quick facts.",
        "Search with one to three words that name the subject, such as DNS or heart anatomy; never names of private " +
            "people or personal details.",
        "Prefer a picture whose labels are words in the language of your answer; a title often ends in the language code " +
            "of its labels (en, bn, fr), and numbered labels are useless without their key.",
        "Save the best match with save_web_image. If nothing fits, web_search with include_images covers software, " +
            "products and news; a loosely related picture is worse than none.",
        "When a saved picture turns out unfit, try the next result. Never replace it with generate_image, which costs " +
            "money, unless the user asked for a new picture.",
    )

    override val parameterSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("query") {
                put("type", "string")
                put("description", "One to three words naming the subject, in English when it has an English name")
            }
        }
        putJsonArray("required") { add("query") }
    }

    override val sideEffect: SideEffect = SideEffect.READ_ONLY

    // Anyone can write the titles and descriptions on Commons.
    override fun outsideContentSourceOf(arguments: JsonObject): String = "commons.wikimedia.org"

    override val requiredCapabilities: Set<Capability> = emptySet()
    override val timeLimit: Duration = 20.seconds

    override suspend fun run(arguments: JsonObject, context: ToolContext): ToolOutput {
        val query = (arguments["query"] as? JsonPrimitive)?.contentOrNull?.trim()
        if (query.isNullOrEmpty()) {
            return ToolOutput.error("argument query is missing", "Call search_images again with one to three words.")
        }
        val request = Request.Builder().url(searchUrl(query)).header("User-Agent", USER_AGENT).build()
        return try {
            context.httpClient.newCall(request).await().use { response ->
                if (!response.isSuccessful) {
                    return ToolOutput.error("Wikimedia Commons answered HTTP ${response.code}", TRY_WEB_SEARCH)
                }
                val body = withContext(Dispatchers.IO) { response.body!!.string() }
                ToolOutput.success(describe(query, CommonsAnswer.picturesIn(body)))
            }
        } catch (networkError: IOException) {
            ToolOutput.error("could not reach Wikimedia Commons (${networkError.message})", TRY_WEB_SEARCH)
        }
    }

    private fun searchUrl(query: String): HttpUrl = apiUrl.toHttpUrl().newBuilder()
        .addQueryParameter("action", "query")
        .addQueryParameter("format", "json")
        .addQueryParameter("formatversion", "2")
        .addQueryParameter("generator", "search")
        // Photos and drawings only; Commons also holds sound, video and scanned books.
        .addQueryParameter("gsrsearch", "filetype:bitmap|drawing $query")
        .addQueryParameter("gsrnamespace", FILE_NAMESPACE)
        .addQueryParameter("gsrlimit", RESULT_COUNT)
        .addQueryParameter("prop", "imageinfo")
        .addQueryParameter("iiprop", "url|extmetadata")
        // A smaller copy; for an SVG it is a PNG, which save_web_image accepts.
        .addQueryParameter("iiurlwidth", PICTURE_WIDTH)
        .addQueryParameter("iiextmetadatafilter", "LicenseShortName|Artist|ImageDescription")
        .build()

    private fun describe(query: String, pictures: List<CommonsPicture>): String {
        if (pictures.isEmpty()) {
            return "No pictures on Wikimedia Commons for \"$query\". Try fewer or more general words, or $WEB_SEARCH_HINT."
        }
        val builder = StringBuilder("${pictures.size} pictures from Wikimedia Commons for \"$query\":\n")
        for (picture in pictures) {
            builder.append("\n- ${picture.title}\n  Image: ${picture.imageUrl}\n  Page: ${picture.pageUrl}\n")
            if (picture.description.isNotEmpty()) builder.append("  Shows: ${picture.description}\n")
            builder.append("  Credit: ${picture.credit}\n")
        }
        return builder.toString()
    }

    private companion object {
        const val FILE_NAMESPACE = "6"
        const val RESULT_COUNT = "8"
        const val PICTURE_WIDTH = "960"
        const val WEB_SEARCH_HINT = "web_search with include_images"
        const val TRY_WEB_SEARCH = "Try $WEB_SEARCH_HINT, or answer without a picture."
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Jonaki/0.1"
    }
}
