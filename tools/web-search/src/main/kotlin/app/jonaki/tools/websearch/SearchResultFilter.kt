package app.jonaki.tools.websearch

import app.jonaki.core.searchapi.SearchResult

/**
 * Leaves out results that are off-topic before the model reads them (D-022).
 * The app implements it with its decider; without one, every result is kept.
 */
fun interface SearchResultFilter {
    /** The results worth keeping, in their original order. */
    suspend fun keep(query: String, results: List<SearchResult>): List<SearchResult>
}
