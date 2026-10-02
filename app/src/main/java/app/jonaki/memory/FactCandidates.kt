package app.jonaki.memory

import app.jonaki.core.storage.MemoryEntity

/**
 * The saved facts Jev is asked about for one message (D-022): full-text
 * matches on the message's words first, then the most recently used facts,
 * so a fact phrased unlike the message still gets a chance. Pinned facts are
 * left out because they are always in the system prompt.
 */
object FactCandidates {
    const val MAX_CANDIDATES = 15
    const val MAX_SEARCH_TERMS = 8

    /** Shorter words, such as "the", "এর" or "ami", match a part of almost every fact. */
    private const val MIN_TERM_CODE_POINTS = 4

    // \p{M} keeps Bangla vowel signs inside their word.
    private val wordSeparator = Regex("""[^\p{L}\p{M}\p{N}]+""")

    /** The message's longest distinct words, lowercased, for the trigram index. */
    fun searchTerms(message: String): List<String> =
        message.split(wordSeparator)
            .map { word -> word.lowercase() }
            .filter { word -> word.codePointCount(0, word.length) >= MIN_TERM_CODE_POINTS }
            .distinct()
            .sortedByDescending { word -> word.codePointCount(0, word.length) }
            .take(MAX_SEARCH_TERMS)

    /**
     * [matches] in the order found, then [visible] (already sorted by
     * pinned, then last use), without pinned facts or repeats.
     */
    fun choose(matches: List<MemoryEntity>, visible: List<MemoryEntity>): List<MemoryEntity> =
        (matches + visible)
            .filter { fact -> !fact.pinned }
            .distinctBy { fact -> fact.id }
            .take(MAX_CANDIDATES)
}
