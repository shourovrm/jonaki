package app.jonaki.tools.searchimages

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal data class CommonsPicture(
    val title: String,
    val imageUrl: String,
    val pageUrl: String,
    val description: String,
    /** Author and licence, for example "Jane Doe, CC BY-SA 4.0"; most licences ask for both. */
    val credit: String,
)

/** Reads the answer of the Commons picture search. */
internal object CommonsAnswer {
    private const val MAX_DESCRIPTION_CHARACTERS = 160
    private const val MAX_AUTHOR_CHARACTERS = 60
    private val htmlTag = Regex("<[^>]*>")
    private val whitespace = Regex("\\s+")

    fun picturesIn(body: String): List<CommonsPicture> {
        // Without a match Commons leaves "query" out.
        val pages = Json.parseToJsonElement(body).jsonObject["query"]?.jsonObject?.get("pages")?.jsonArray.orEmpty()
        return pages.map { page -> page.jsonObject }
            // The pages come in no order; "index" is the rank in the search.
            .sortedBy { page -> page.getValue("index").jsonPrimitive.int }
            .mapNotNull(::pictureFrom)
    }

    private fun pictureFrom(page: JsonObject): CommonsPicture? {
        val image = page["imageinfo"]?.jsonArray?.firstOrNull()?.jsonObject ?: return null
        val imageUrl = image.text("thumburl") ?: return null
        val details = image["extmetadata"] as? JsonObject
        val author = details.plainValue("Artist").take(MAX_AUTHOR_CHARACTERS)
        val licence = details.plainValue("LicenseShortName")
        return CommonsPicture(
            title = page.text("title").orEmpty().removePrefix("File:").substringBeforeLast('.'),
            // What follows the question mark only counts visits.
            imageUrl = imageUrl.substringBefore('?'),
            pageUrl = image.text("descriptionurl").orEmpty(),
            description = details.plainValue("ImageDescription").take(MAX_DESCRIPTION_CHARACTERS),
            credit = listOf(author, licence).filter(String::isNotEmpty).joinToString(", ").ifEmpty { "not stated" },
        )
    }

    /** These values are HTML written by the uploader; only their text is of use. */
    private fun JsonObject?.plainValue(key: String): String {
        val html = (this?.get(key) as? JsonObject)?.text("value").orEmpty()
        return html.replace(htmlTag, " ").replace("&amp;", "&").replace(whitespace, " ").trim()
    }

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
}
