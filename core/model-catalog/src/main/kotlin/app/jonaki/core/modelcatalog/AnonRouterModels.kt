package app.jonaki.core.modelcatalog

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/** Reads AnonRouter's public catalog (GET /v1/catalog/models, no key needed; D-211). */
object AnonRouterModels {
    const val SERVICE_KEY = "anonrouter"

    fun parse(json: String): List<ModelInfo> {
        val root = runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull()
        val rows = root?.get("models") as? JsonArray ?: return emptyList()
        return rows.filterIsInstance<JsonObject>().filter(::isChatModel).mapNotNull(::modelFrom)
    }

    /** The catalog also holds image, audio and video models, and models it lists but does not serve. */
    private fun isChatModel(row: JsonObject): Boolean =
        row.primitive("callable")?.booleanOrNull == true &&
            row.primitive("primaryModality")?.contentOrNull == "text" &&
            "streaming" in row.texts("features")

    private fun modelFrom(row: JsonObject): ModelInfo? {
        val id = row.primitive("id")?.contentOrNull ?: return null
        val reasoning = row["reasoning"] as? JsonObject
        return ModelInfo(
            serviceKey = SERVICE_KEY,
            modelId = id,
            displayName = row.primitive("displayName")?.contentOrNull ?: id,
            contextWindowTokens = row.primitive("contextTokens")?.intOrNull,
            inputUsdPerMillion = row.primitive("inputPriceUsdPerMillion")?.doubleOrNull,
            outputUsdPerMillion = row.primitive("outputPriceUsdPerMillion")?.doubleOrNull,
            cachedInputUsdPerMillion = row.primitive("cacheReadPriceUsdPerMillion")?.doubleOrNull,
            supportsThinkingLevel = reasoning?.primitive("effortConfigurable")?.booleanOrNull ?: false,
            acceptsImages = "image" in row.texts("modalities"),
            maxOutputTokens = row.primitive("maxOutputTokens")?.intOrNull,
        )
    }

    private fun JsonObject.primitive(key: String): JsonPrimitive? = this[key] as? JsonPrimitive

    private fun JsonObject.texts(key: String): List<String> =
        (this[key] as? JsonArray).orEmpty().mapNotNull { element -> (element as? JsonPrimitive)?.contentOrNull }
}
