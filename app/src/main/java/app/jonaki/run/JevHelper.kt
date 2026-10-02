package app.jonaki.run

import android.util.Log
import app.jonaki.core.agent.MessageNotes
import app.jonaki.core.agent.PromptFact
import app.jonaki.core.agent.PromptSkill
import app.jonaki.core.deciderapi.Decider
import app.jonaki.core.deciderapi.Verdict
import app.jonaki.core.model.Role
import app.jonaki.core.storage.JonakiDatabase
import app.jonaki.core.storage.MemoryEntity
import app.jonaki.core.storage.MemorySearchIndex
import app.jonaki.core.storage.MessageEntity
import app.jonaki.deciders.jev.JevDecider
import app.jonaki.deciders.jev.JevEndpoint
import app.jonaki.memory.ExtractionGate
import app.jonaki.memory.FactCandidates
import app.jonaki.settings.AppSettings
import app.jonaki.settings.JevEndpointChoice
import app.jonaki.settings.SecretName
import app.jonaki.settings.SecretStore
import app.jonaki.tools.websearch.SearchResultFilter
import okhttp3.OkHttpClient

/** Jev is on and has a key; the switches say which parts it serves (D-022). */
data class JevMode(
    val decider: Decider,
    val pickSkills: Boolean,
    val pickMemories: Boolean,
    val filterSearchResults: Boolean,
)

/**
 * Connects Jev to the app: whether it is usable, the note on each new user
 * message, the extraction gate and the web_search filter. With Jev off or
 * without a key, [mode] is null and the app works as it did before Jev.
 */
class JevHelper(
    private val settings: AppSettings,
    private val secrets: SecretStore,
    private val httpClient: OkHttpClient,
    private val database: JonakiDatabase,
    private val extractionGate: ExtractionGate,
) {
    fun mode(): JevMode? {
        val jev = settings.snapshot.value.jev
        if (!jev.enabled) {
            return null
        }
        val endpoint = when (jev.endpoint) {
            JevEndpointChoice.OPENROUTER -> JevEndpoint.OPENROUTER
            JevEndpointChoice.TYPESAFE -> JevEndpoint.TYPESAFE
        }
        val secret = when (jev.endpoint) {
            JevEndpointChoice.OPENROUTER -> SecretName.OPENROUTER
            JevEndpointChoice.TYPESAFE -> SecretName.TYPESAFE
        }
        val key = secrets.read(secret) ?: return null
        return JevMode(
            decider = JevDecider(key, endpoint, httpClient),
            pickSkills = jev.pickSkills,
            pickMemories = jev.pickMemories,
            filterSearchResults = jev.filterSearchResults,
        )
    }

    /**
     * Asks Jev about a user message that was just saved and appends its note
     * to the saved text, so every later request resends the same bytes (D-005).
     * [userText] is what the user typed; [skills] are the thread's enabled skills.
     */
    suspend fun annotate(mode: JevMode, threadId: String, saved: MessageEntity, userText: String, skills: List<PromptSkill>) {
        val facts = if (mode.pickMemories) factCandidates(threadId, userText) else null
        val skillsToPick = if (mode.pickSkills) skills else null
        val advice = MessageAdvisor(mode.decider).advise(userText, skillsToPick, facts)
        settings.addJevCost(advice.costUsd)
        if (advice.failure != null) {
            Log.w(TAG, "Jev gave no answer, so the note falls back to all skills and candidates: ${advice.failure}")
        }
        if (advice.durableFact == Verdict.NO) {
            extractionGate.markWithoutDurableFact(saved.id)
        }
        if (advice.note.isNotEmpty()) {
            database.messageDao().upsert(saved.copy(text = MessageNotes.appendTo(saved.text, advice.note)))
        }
    }

    /** Null when Jev does not filter search results. */
    suspend fun resultFilter(mode: JevMode, threadId: String): SearchResultFilter? {
        if (!mode.filterSearchResults) {
            return null
        }
        return DeciderResultFilter(mode.decider, latestUserText(threadId), onCost = settings::addJevCost)
    }

    private suspend fun factCandidates(threadId: String, userText: String): List<PromptFact> {
        val memoryDao = database.memoryDao()
        val matches = FactCandidates.searchTerms(userText).flatMap { term ->
            try {
                memoryDao.searchByMatch(MemorySearchIndex.matchPhrase(term), threadId, FactCandidates.MAX_CANDIDATES)
            } catch (searchError: RuntimeException) {
                // Recent facts still make a fair list without the index.
                Log.w(TAG, "Fact search failed for a Jev candidate list: ${searchError.message}")
                emptyList()
            }
        }
        val chosen = FactCandidates.choose(matches, memoryDao.listVisibleFrom(threadId))
        return chosen.map(::promptFactOf)
    }

    private suspend fun latestUserText(threadId: String): String {
        val latest = database.messageDao().listThread(threadId).lastOrNull { row -> row.role == Role.USER.name }
            ?: return ""
        return MessageNotes.withoutNote(latest.text).replaceFirst(timeLine, "")
    }

    private fun promptFactOf(memory: MemoryEntity) = PromptFact(
        id = memory.id,
        text = memory.text,
        isGlobal = memory.threadId == null,
        pinned = memory.pinned,
        lastUsedAtMillis = memory.lastUsedAtMillis,
    )

    private companion object {
        const val TAG = "JevHelper"

        /** The "[date, time zone]" line saved in front of each user message. */
        val timeLine = Regex("""^\[[^\]\n]*]\n""")
    }
}
