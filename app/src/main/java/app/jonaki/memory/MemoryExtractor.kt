package app.jonaki.memory

import android.util.Log
import app.jonaki.core.agent.MessageNotes
import app.jonaki.core.model.Role
import app.jonaki.core.storage.JonakiDatabase
import app.jonaki.core.storage.MemoryEntity
import app.jonaki.core.storage.MemoryOrigin
import app.jonaki.core.storage.MemoryScope
import app.jonaki.core.storage.MessageEntity
import app.jonaki.run.BackgroundAnswer
import app.jonaki.run.BackgroundModel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Background memory extraction (D-009, D-036): reads a thread's messages
 * since the last extraction, asks the background model for add, update and
 * delete operations and applies the allowed ones to the thread's facts.
 */
class MemoryExtractor(
    private val database: JonakiDatabase,
    private val backgroundModel: BackgroundModel,
    /** Review mode: extracted facts wait for the user's approval. */
    private val reviewMode: () -> Boolean,
    private val clock: () -> Long,
    /** Jev's durable-fact verdicts (D-022); empty when Jev is off, so nothing is skipped. */
    private val gate: ExtractionGate = ExtractionGate(),
) {
    /** One extraction at a time, so two triggers cannot read and apply the same messages twice. */
    private val lock = Mutex()

    /**
     * Extracts when the thread has at least [minimumNewMessages] user and
     * assistant messages that no extraction has read yet.
     */
    suspend fun extractIfDue(threadId: String, threadModelKey: String?, minimumNewMessages: Int) {
        lock.withLock {
            extractLocked(threadId, threadModelKey, minimumNewMessages)
        }
    }

    private suspend fun extractLocked(threadId: String, threadModelKey: String?, minimumNewMessages: Int) {
        val thread = database.threadDao().find(threadId) ?: return
        val rows = database.messageDao().listThread(threadId)
        val readUpTo = thread.memoryExtractedUpToPosition ?: -1L
        val newMessages = rows.filter { row -> row.position > readUpTo && isConversation(row) }
        if (newMessages.size < minimumNewMessages || newMessages.isEmpty()) {
            return
        }
        val lastPosition = rows.maxOf { row -> row.position }
        val newUserMessageIds = newMessages.filter { row -> row.role == Role.USER.name }.map { row -> row.id }
        if (gate.allowsSkipping(newUserMessageIds)) {
            // Jev was sure none of these holds a lasting fact, so the call would find nothing.
            database.threadDao().setMemoryExtractedUpTo(threadId, lastPosition)
            gate.forget(newUserMessageIds)
            return
        }
        val messages = newMessages.takeLast(MAX_MESSAGES_PER_CALL).map { row ->
            // Jev's notes repeat saved facts; extraction must read only what the user wrote.
            ExtractionMessage(id = row.id, isUser = row.role == Role.USER.name, text = MessageNotes.withoutNote(row.text))
        }
        val memoryDao = database.memoryDao()
        val threadFacts = memoryDao.listThread(threadId)
        val globalFacts = memoryDao.listGlobal()
        val answer = backgroundModel.complete(
            threadId = threadId,
            threadModelKey = threadModelKey,
            systemPrompt = MemoryExtraction.SYSTEM_PROMPT,
            userText = MemoryExtraction.userPrompt(messages, threadFacts, globalFacts),
            maxOutputTokens = MAX_OUTPUT_TOKENS,
        )
        if (answer is BackgroundAnswer.Failed) {
            // The mark stays, so the next trigger tries these messages again.
            Log.w(TAG, "Memory extraction failed: ${answer.message}")
            return
        }
        val text = (answer as BackgroundAnswer.Success).text
        val plan = MemoryExtraction.plan(MemoryExtraction.parse(text), threadFacts, globalFacts, messages)
        if (plan.failure != null) {
            // Asking again would likely cost as much and fail the same way, so these messages count as read.
            Log.w(TAG, "Memory extraction answer unreadable: ${plan.failure}")
        }
        apply(threadId, plan)
        database.threadDao().setMemoryExtractedUpTo(threadId, lastPosition)
        gate.forget(newUserMessageIds)
    }

    private suspend fun apply(threadId: String, plan: ExtractionPlan) {
        val memoryDao = database.memoryDao()
        val now = clock()
        val waitForReview = reviewMode()
        for (newFact in plan.adds) {
            memoryDao.insert(
                MemoryEntity(
                    scope = MemoryScope.THREAD,
                    threadId = threadId,
                    text = newFact.text,
                    sourceMessageId = newFact.sourceMessageId,
                    origin = MemoryOrigin.EXTRACTED,
                    pendingReview = waitForReview,
                    createdAtMillis = now,
                    updatedAtMillis = now,
                ),
            )
        }
        for (update in plan.updates) {
            val current = memoryDao.find(update.factId) ?: continue
            memoryDao.update(current.copy(text = update.text, updatedAtMillis = now))
        }
        for (factId in plan.deletes) {
            memoryDao.delete(factId)
        }
    }

    private fun isConversation(row: MessageEntity): Boolean {
        val isUserOrAssistant = row.role == Role.USER.name || row.role == Role.ASSISTANT.name
        return isUserOrAssistant && row.text.isNotBlank()
    }

    companion object {
        /** Extraction runs after a run once this many messages are unread (D-009: every 20 messages). */
        const val MESSAGES_PER_EXTRACTION = 20

        /** Leaving a thread after at least one exchange extracts what it holds. */
        const val MESSAGES_FOR_EXTRACTION_ON_LEAVE = 2

        private const val MAX_MESSAGES_PER_CALL = 40
        private const val MAX_OUTPUT_TOKENS = 1_000
        private const val TAG = "MemoryExtractor"
    }
}
