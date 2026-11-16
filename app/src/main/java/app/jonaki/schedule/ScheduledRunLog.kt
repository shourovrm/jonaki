package app.jonaki.schedule

import app.jonaki.files.JsonListFile
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/** One scheduled run: when it was planned, when the worker started, and when and how it ended (D-198). */
data class ScheduledRunEntry(
    /** Unique per run. */
    val runId: String,
    val taskId: String,
    val title: String,
    val plannedAtMillis: Long,
    val startedAtMillis: Long,
    /** Null while the run goes on, and for a run the phone killed before it ended. */
    val endedAtMillis: Long? = null,
    val end: ScheduledRunEnd? = null,
    /** WorkManager's stop reason, when the system stopped the run (D-198). */
    val stopReason: Int? = null,
)

/** How a scheduled run ended (D-198). */
enum class ScheduledRunEnd {
    ANSWERED,
    FAILED,
    NO_ANSWER,
    STOPPED_AFTER_LIMIT,
    NOT_STARTED,
    STOPPED_BY_SYSTEM,
}

/**
 * The scheduled runs, newest first, in files/scheduled-runs.json beside the
 * schedule book, so that Settings can show what happened (D-198).
 */
class ScheduledRunLog(file: File) {
    private val storage = JsonListFile(file)
    private val current = MutableStateFlow(load())

    /** Newest first. */
    val runs: StateFlow<List<ScheduledRunEntry>> = current.asStateFlow()

    /** The newest [count] runs, newest first. */
    fun latest(count: Int): List<ScheduledRunEntry> = current.value.take(count)

    @Synchronized
    fun started(entry: ScheduledRunEntry) {
        save(listOf(entry) + current.value)
    }

    /** Completes the run with [runId]; no change when no run has that id. */
    @Synchronized
    fun ended(runId: String, endedAtMillis: Long, end: ScheduledRunEnd, stopReason: Int?) {
        save(
            current.value.map { entry ->
                if (entry.runId == runId) {
                    entry.copy(endedAtMillis = endedAtMillis, end = end, stopReason = stopReason)
                } else {
                    entry
                }
            },
        )
    }

    private fun save(entries: List<ScheduledRunEntry>) {
        val kept = entries.take(MAX_ENTRIES)
        storage.write(kept.map(::toJson))
        current.value = kept
    }

    private fun load(): List<ScheduledRunEntry> = storage.read().mapNotNull(::fromJson).take(MAX_ENTRIES)

    private companion object {
        /** Enough to measure weeks of runs, and small enough to rewrite whole on each change (D-198). */
        const val MAX_ENTRIES = 200

        fun toJson(entry: ScheduledRunEntry) = JsonObject(
            mapOf(
                "runId" to JsonPrimitive(entry.runId),
                "taskId" to JsonPrimitive(entry.taskId),
                "title" to JsonPrimitive(entry.title),
                "plannedAtMillis" to JsonPrimitive(entry.plannedAtMillis),
                "startedAtMillis" to JsonPrimitive(entry.startedAtMillis),
                "endedAtMillis" to JsonPrimitive(entry.endedAtMillis),
                "end" to JsonPrimitive(entry.end?.name),
                "stopReason" to JsonPrimitive(entry.stopReason),
            ),
        )

        fun fromJson(json: JsonObject): ScheduledRunEntry? {
            fun text(key: String) = (json[key] as? JsonPrimitive)?.contentOrNull
            fun number(key: String) = (json[key] as? JsonPrimitive)?.longOrNull
            // An end name this version does not know makes the record unreadable, as ScheduleBook does.
            val end = text("end")?.let { name -> ScheduledRunEnd.entries.firstOrNull { it.name == name } ?: return null }
            return ScheduledRunEntry(
                runId = text("runId") ?: return null,
                taskId = text("taskId") ?: return null,
                title = text("title") ?: return null,
                plannedAtMillis = number("plannedAtMillis") ?: return null,
                startedAtMillis = number("startedAtMillis") ?: return null,
                endedAtMillis = number("endedAtMillis"),
                end = end,
                stopReason = (json["stopReason"] as? JsonPrimitive)?.intOrNull,
            )
        }
    }
}
