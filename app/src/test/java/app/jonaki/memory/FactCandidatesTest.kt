package app.jonaki.memory

import app.jonaki.core.storage.MemoryEntity
import app.jonaki.core.storage.MemoryOrigin
import app.jonaki.core.storage.MemoryScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FactCandidatesTest {
    private fun memory(id: Long, pinned: Boolean = false) = MemoryEntity(
        id = id,
        scope = MemoryScope.GLOBAL,
        threadId = null,
        text = "fact $id",
        pinned = pinned,
        origin = MemoryOrigin.TOOL,
        createdAtMillis = 0,
        updatedAtMillis = 0,
    )

    @Test
    fun searchTermsAreTheLongestDistinctWordsInAnyScript() {
        val terms = FactCandidates.searchTerms("Tithi র school এর annual sports day, TITHI মেয়েটা!")

        assertEquals(5, terms.size)
        // The shortest word goes last; "TITHI" is the same word as "Tithi".
        assertEquals("tithi", terms.last())
        assertTrue(terms.contains("মেয়েটা"))
        // Words under four characters match too much of everything.
        assertTrue(terms.none { term -> term == "day" || term == "র" || term == "এর" })
        assertEquals(terms.distinct(), terms)
    }

    @Test
    fun searchTermsAreCapped() {
        val message = (1..30).joinToString(" ") { number -> "word$number" }

        assertEquals(FactCandidates.MAX_SEARCH_TERMS, FactCandidates.searchTerms(message).size)
    }

    @Test
    fun matchesComeFirstThenRecentFactsWithoutPinnedOnesOrRepeats() {
        val visible = listOf(memory(1, pinned = true), memory(2), memory(3), memory(4))
        val matches = listOf(memory(4), memory(1, pinned = true), memory(4))

        val chosen = FactCandidates.choose(matches, visible)

        assertEquals(listOf(4L, 2L, 3L), chosen.map { fact -> fact.id })
    }

    @Test
    fun candidatesAreCapped() {
        val visible = (1L..40L).map { id -> memory(id) }

        assertEquals(FactCandidates.MAX_CANDIDATES, FactCandidates.choose(emptyList(), visible).size)
    }
}
