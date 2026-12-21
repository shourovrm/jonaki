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
            providers = providersOf(row),
        )
    }

    /**
     * The row itself describes one provider and additionalProviderRoutes the
     * others. An id covers a provider's variants, so its cheapest entry stands for it.
     */
    private fun providersOf(row: JsonObject): List<ProviderEndpoint> {
        val others = (row["additionalProviderRoutes"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        return (listOf(row) + others)
            .filter(::isUsable)
            .mapNotNull(::providerFrom)
            .sortedBy { provider -> provider.combinedUsdPerMillion ?: Double.MAX_VALUE }
            .distinctBy { provider -> provider.tag }
    }

    /** Every request of a chat carries tools, and an end-to-end encrypted route takes no plain request. */
    private fun isUsable(route: JsonObject): Boolean =
        route.primitive("callable")?.booleanOrNull == true &&
            route.primitive("privacyLevel")?.contentOrNull != "e2ee" &&
            "tool-calling" in route.texts("features")

    private fun providerFrom(route: JsonObject): ProviderEndpoint? {
        val tag = route.primitive("provider")?.contentOrNull ?: return null
        return ProviderEndpoint(
            providerName = route.primitive("providerName")?.contentOrNull ?: tag,
            tag = tag,
            quantization = null,
            inputUsdPerMillion = route.primitive("inputPriceUsdPerMillion")?.doubleOrNull,
            outputUsdPerMillion = route.primitive("outputPriceUsdPerMillion")?.doubleOrNull,
            contextLength = route.primitive("contextTokens")?.intOrNull,
            cachedInputUsdPerMillion = route.primitive("cacheReadPriceUsdPerMillion")?.doubleOrNull,
            privacy = privacyOf(route),
        )
    }

    /** An "anonymous" provider promises nothing about keeping prompts, so it gets no mark. */
    private fun privacyOf(route: JsonObject): ProviderPrivacy? =
        when (route.primitive("privacyLevel")?.contentOrNull) {
            "private", "tee" -> ProviderPrivacy.PRIVATE
            else -> null
        }

    private fun JsonObject.primitive(key: String): JsonPrimitive? = this[key] as? JsonPrimitive

    private fun JsonObject.texts(key: String): List<String> =
        (this[key] as? JsonArray).orEmpty().mapNotNull { element -> (element as? JsonPrimitive)?.contentOrNull }
}
