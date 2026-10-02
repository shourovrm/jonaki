package app.jonaki.deciders.jev

/**
 * Where Jev is called (D-022). Both take the same questions and return the
 * same answers; they differ in address, model name, key and how the cost
 * is reported.
 */
enum class JevEndpoint(val url: String, val model: String) {
    /** OpenRouter's decisions endpoint, paid from the OpenRouter key; reports `usage.cost`. */
    OPENROUTER("https://openrouter.ai/api/alpha/decisions", "typesafe/jev-1.13"),

    /** TypeSafe's own API with a TypeSafe key; reports tokens only, priced at [PRICE_PER_INPUT_TOKEN_USD]. */
    TYPESAFE("https://api.typesafe.ai/v1/systemone", "jev-1.13.0"),
    ;

    companion object {
        /** $0.042 per million input tokens; output is free (docs.typesafe.ai/models, 2026-10-03). */
        const val PRICE_PER_INPUT_TOKEN_USD = 0.042 / 1_000_000
    }
}
