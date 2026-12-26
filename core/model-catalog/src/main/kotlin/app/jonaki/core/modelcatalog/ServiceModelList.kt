package app.jonaki.core.modelcatalog

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Reads a service's own model list in the OpenAI format (GET /models:
 * `{"data": [{"id": "gpt-6-luna"}, …]}`), which OpenAI, MiniMax, Qwen and
 * Ollama answer (D-105). Anthropic's has the same shape with a
 * `display_name` (D-221). Most lists carry ids only; NanoGPT's also tells each
 * model's context window, abilities and price (D-208), and what a list leaves
 * out stays unknown.
 */
object ServiceModelList {
    /**
     * Words in ids of models that cannot chat: embeddings, speech, images,
     * moderation. OpenAI's list has about a hundred ids, most of them these.
     */
    private val notChatWords = listOf(
        "embed", "tts", "whisper", "transcribe", "dall-e", "image", "moderation", "realtime", "audio", "search",
        "davinci", "babbage",
    )

    /** NanoGPT's own word for "dollars per million tokens"; a price in any other unit is not read. */
    private const val PER_MILLION_UNIT = "per_million_tokens"

    fun parse(serviceKey: String, json: String): List<ModelInfo> {
        val root = runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return emptyList()
        val data = root["data"] as? JsonArray ?: return emptyList()
        return data.filterIsInstance<JsonObject>()
            .mapNotNull { row -> modelFrom(serviceKey, row) }
            .filter { model -> isChatModel(model.modelId) }
    }

    private fun modelFrom(serviceKey: String, row: JsonObject): ModelInfo? {
        val id = row.primitive("id")?.contentOrNull ?: return null
        val abilities = row["capabilities"] as? JsonObject
        val prices = (row["pricing"] as? JsonObject)?.takeIf { pricing -> pricing.primitive("unit")?.contentOrNull == PER_MILLION_UNIT }
        return ModelInfo(
            serviceKey = serviceKey,
            modelId = id,
            displayName = row.primitive("name")?.contentOrNull ?: row.primitive("display_name")?.contentOrNull ?: id,
            contextWindowTokens = row.primitive("context_length")?.intOrNull,
            inputUsdPerMillion = prices?.primitive("prompt")?.doubleOrNull,
            outputUsdPerMillion = prices?.primitive("completion")?.doubleOrNull,
            // The one price given per thousand tokens, whatever "unit" says.
            cachedInputUsdPerMillion = prices?.primitive("cacheReadInputPer1kTokens")?.doubleOrNull?.times(1_000),
            supportsThinkingLevel = abilities?.primitive("reasoning")?.booleanOrNull ?: false,
            acceptsImages = abilities?.primitive("vision")?.booleanOrNull ?: false,
            maxOutputTokens = row.primitive("max_output_tokens")?.intOrNull,
        )
    }

    private fun JsonObject.primitive(key: String): JsonPrimitive? = this[key] as? JsonPrimitive

    private fun isChatModel(id: String): Boolean {
        val lowercase = id.lowercase()
        return notChatWords.none { word -> lowercase.contains(word) }
    }
}
