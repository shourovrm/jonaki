package app.jonaki.schedule

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScheduledRunLogTest {
    private val file = File(Files.createTempDirectory("runs").toFile(), "scheduled-runs.json")

    private fun started(runId: String) = ScheduledRunEntry(
        runId = runId,
        taskId = "3f2a1b9c",
        title = "News",
        plannedAtMillis = 1_000,
        startedAtMillis = 1_200,
    )

    @Test
    fun startThenEndSurvivesARestart() {
        val entry = started("run-1")
        ScheduledRunLog(file).started(entry)
        ScheduledRunLog(file).ended("run-1", endedAtMillis = 5_000, end = ScheduledRunEnd.ANSWERED, stopReason = null)

        assertEquals(
            listOf(entry.copy(endedAtMillis = 5_000, end = ScheduledRunEnd.ANSWERED)),
            ScheduledRunLog(file).latest(20),
        )
    }

    @Test
    fun aStopReasonIsKeptWithTheSystemStop() {
        ScheduledRunLog(file).started(started("run-1"))
        ScheduledRunLog(file).ended("run-1", endedAtMillis = 9_000, end = ScheduledRunEnd.STOPPED_BY_SYSTEM, stopReason = 3)

        val saved = ScheduledRunLog(file).latest(20).single()
        assertEquals(ScheduledRunEnd.STOPPED_BY_SYSTEM, saved.end)
        assertEquals(3, saved.stopReason)
    }

    @Test
    fun aRunNeverEndedKeepsANullEnd() {
        ScheduledRunLog(file).started(started("run-1"))

        val saved = ScheduledRunLog(file).latest(20).single()
        assertNull(saved.endedAtMillis)
        assertNull(saved.end)
    }

    @Test
    fun theFileKeepsOnlyTheNewest200Entries() {
        val log = ScheduledRunLog(file)
        for (number in 0..200) {
            log.started(started("run-$number"))
        }

        val kept = ScheduledRunLog(file).latest(300)
        assertEquals(200, kept.size)
        assertEquals("run-200", kept.first().runId)
        assertEquals("run-1", kept.last().runId)
    }

    @Test
    fun latestGivesTheNewestFirst() {
        val log = ScheduledRunLog(file)
        log.started(started("run-a"))
        log.started(started("run-b"))
        log.started(started("run-c"))

        assertEquals(listOf("run-c", "run-b"), log.latest(2).map { it.runId })
    }

    @Test
    fun endingAnUnknownRunChangesNothing() {
        val log = ScheduledRunLog(file)
        log.started(started("run-1"))

        log.ended("no-such-run", endedAtMillis = 5_000, end = ScheduledRunEnd.FAILED, stopReason = null)

        assertEquals(listOf(started("run-1")), log.latest(20))
    }

    @Test
    fun anUnreadableFileStartsEmpty() {
        file.writeText("not json")

        assertEquals(emptyList<ScheduledRunEntry>(), ScheduledRunLog(file).latest(20))
    }
}
