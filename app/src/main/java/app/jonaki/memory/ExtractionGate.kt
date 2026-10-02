package app.jonaki.memory

import java.util.concurrent.ConcurrentHashMap

/**
 * Remembers the user messages Jev judged, with confidence, to hold no
 * durable fact (D-022). Background extraction skips its call when every
 * unread user message is among them. The list lives in memory only: after a
 * restart nothing is marked, so extraction runs as it does without Jev.
 */
class ExtractionGate {
    private val messagesWithoutFacts: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun markWithoutDurableFact(messageId: String) {
        messagesWithoutFacts += messageId
    }

    fun allowsSkipping(newUserMessageIds: List<String>): Boolean =
        newUserMessageIds.isNotEmpty() && newUserMessageIds.all { id -> id in messagesWithoutFacts }

    /** Called once the messages count as read, so the set does not grow forever. */
    fun forget(messageIds: List<String>) {
        messagesWithoutFacts -= messageIds.toSet()
    }
}
