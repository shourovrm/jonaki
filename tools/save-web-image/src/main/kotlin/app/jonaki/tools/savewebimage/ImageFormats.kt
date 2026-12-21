package app.jonaki.tools.savewebimage

/** Tells a picture by its first bytes; a server's content type can be wrong. */
internal object ImageFormats {
    private const val WEBP_MARK_OFFSET = 8

    /** The file ending for a format the chat can draw, or null for anything else. */
    fun endingOf(bytes: ByteArray): String? = when {
        bytes.hasTextAt(1, "PNG") -> "png"
        bytes.size > 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "jpg"
        bytes.hasTextAt(0, "GIF8") -> "gif"
        bytes.hasTextAt(0, "RIFF") && bytes.hasTextAt(WEBP_MARK_OFFSET, "WEBP") -> "webp"
        else -> null
    }

    private fun ByteArray.hasTextAt(offset: Int, text: String): Boolean =
        size >= offset + text.length && String(this, offset, text.length, Charsets.ISO_8859_1) == text
}
