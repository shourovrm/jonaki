package app.jonaki.settings

/** The Gemini models offered for YouTube summaries (D-219); Google retires older ones for new keys. */
enum class YouTubeModel(val id: String, val displayName: String) {
    FLASH_LITE_3_5("gemini-3.5-flash-lite", "Gemini 3.5 Flash Lite"),
    FLASH_LITE_3_1("gemini-3.1-flash-lite", "Gemini 3.1 Flash Lite"),
    FLASH_3("gemini-3-flash-preview", "Gemini 3 Flash (preview)"),
    FLASH_3_5("gemini-3.5-flash", "Gemini 3.5 Flash"),
    FLASH_3_8("gemini-3.8-flash", "Gemini 3.8 Flash"),
    ;

    /** The model asked when this one is busy: the one that is rarely busy, or another when that is this one. */
    val fallback: YouTubeModel get() = if (this == DEFAULT) FLASH_LITE_3_1 else DEFAULT

    companion object {
        val DEFAULT = FLASH_LITE_3_5

        fun fromId(id: String?): YouTubeModel = entries.firstOrNull { model -> model.id == id } ?: DEFAULT
    }
}
