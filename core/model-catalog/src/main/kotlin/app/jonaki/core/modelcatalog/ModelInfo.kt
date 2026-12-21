package app.jonaki.core.modelcatalog

import app.jonaki.core.providerapi.Usage

/** What the app knows about one model of one chat service (D-027). */
data class ModelInfo(
    /** The chat service, for example "openrouter" or "gemini". */
    val serviceKey: String,
    /** The id the service expects, for example "z-ai/glm-5.3-flash". */
    val modelId: String,
    val displayName: String,
    /** Null when unknown; the status strip then shows no percentage. */
    val contextWindowTokens: Int?,
    val inputUsdPerMillion: Double?,
    val outputUsdPerMillion: Double?,
    val cachedInputUsdPerMillion: Double? = null,
    /** True for built-in rows whose prices are copied estimates, not the service's own list. */
    val isEstimate: Boolean = false,
    /** OpenRouter lists "reasoning" among the model's parameters (D-057). */
    val supportsThinkingLevel: Boolean = false,
    /** True only when the list says the model takes images; unknown counts as no (D-049). */
    val acceptsImages: Boolean = false,
    /**
     * True when the service's free plan serves this model, false when only a
     * paid plan does, null when the app does not know (most services).
     */
    val freePlan: Boolean? = null,
    /**
     * The most output tokens one reply may have; null when unknown, and the
     * request then leaves the limit to the provider's own default.
     */
    val maxOutputTokens: Int? = null,
    /** The providers behind a reseller's model, cheapest first (AnonRouter, D-212); OpenRouter's are loaded one model at a time. */
    val providers: List<ProviderEndpoint> = emptyList(),
) {
    /** "service:modelId", the form stored in settings and on each thread. */
    val key: String
        get() = ModelKey.of(serviceKey, modelId)
}

/** Joins and splits "service:modelId"; model ids may themselves contain ':' (Ollama tags). */
object ModelKey {
    fun of(serviceKey: String, modelId: String): String = "$serviceKey:$modelId"

    fun serviceOf(key: String): String = key.substringBefore(':')

    fun modelOf(key: String): String = key.substringAfter(':')
}

/** Prices a model call in US dollars. */
object CostCalculator {
    private const val TOKENS_PER_MILLION = 1_000_000.0

    /**
     * The service's own figure when it reports one (OpenRouter does), otherwise
     * tokens times the prices of the provider that answered, or the model's
     * general prices when that provider is unknown; null when none is known.
     */
    fun costUsd(usage: Usage, model: ModelInfo?): Double? {
        usage.costUsd?.let { return it }
        val provider = model?.providers?.firstOrNull { endpoint -> endpoint.tag == usage.servedBy }
        val inputRate = provider?.inputUsdPerMillion ?: model?.inputUsdPerMillion ?: return null
        val outputRate = provider?.outputUsdPerMillion ?: model?.outputUsdPerMillion ?: return null
        val cachedTokens = (usage.cachedInputTokens ?: 0).coerceIn(0, usage.inputTokens)
        val uncachedTokens = usage.inputTokens - cachedTokens
        // A provider that names no cache price has none, so the general one must not stand in for it.
        val cachedRate = (if (provider != null) provider.cachedInputUsdPerMillion else model?.cachedInputUsdPerMillion) ?: inputRate
        val dollars = uncachedTokens * inputRate + cachedTokens * cachedRate + usage.outputTokens * outputRate
        return dollars / TOKENS_PER_MILLION
    }
}
