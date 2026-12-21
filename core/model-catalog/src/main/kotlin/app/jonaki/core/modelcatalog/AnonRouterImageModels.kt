package app.jonaki.core.modelcatalog

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.OkHttpClient

/** Reads the image models of AnonRouter's public catalog, which lists them beside the chat models (D-216). */
object AnonRouterImageModels {
    private const val LIST_URL = "https://control.anonrouter.ai/v1/catalog/models"

    fun parse(json: String): List<ImageModelInfo> {
        val root = runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull()
        val rows = root?.get("models") as? JsonArray ?: return emptyList()
        return rows.filterIsInstance<JsonObject>().filter(::isUsable).mapNotNull(::modelFrom)
    }

    suspend fun fetchList(httpClient: OkHttpClient, listUrl: String = LIST_URL): ImageModelListResult {
        val body = when (val answer = OpenRouterImageModels.get(httpClient, listUrl)) {
            is OpenRouterImageModels.Answer.Body -> answer.text
            is OpenRouterImageModels.Answer.Problem -> return ImageModelListResult.Failed(answer.reason)
        }
        val models = parse(body)
        if (models.isEmpty()) {
            return ImageModelListResult.Failed("the list was empty")
        }
        return ImageModelListResult.Loaded(models)
    }

    /** The catalog also lists models it does not serve; those that only edit a picture are among them. */
    private fun isUsable(row: JsonObject): Boolean =
        row.primitive("callable")?.booleanOrNull == true && row.primitive("primaryModality")?.contentOrNull == "image"

    private fun modelFrom(row: JsonObject): ImageModelInfo? {
        val id = row.primitive("id")?.contentOrNull ?: return null
        return ImageModelInfo(
            id = id,
            name = row.primitive("displayName")?.contentOrNull ?: id,
            usdPerImage = row.primitive("unitPriceUsd")?.doubleOrNull,
        )
    }

    private fun JsonObject.primitive(key: String): JsonPrimitive? = this[key] as? JsonPrimitive
}
