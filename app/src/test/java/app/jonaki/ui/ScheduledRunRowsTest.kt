package app.jonaki.ui

import app.jonaki.schedule.ScheduledRunEnd
import app.jonaki.schedule.ScheduledRunEntry
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class ScheduledRunRowsTest {
    private val words = ScheduledRunWords(
        answered = "answered",
        failed = "failed",
        noAnswer = "no answer",
        stoppedAfterLimit = { minutes -> "stopped after $minutes minutes" },
        notStarted = "not started, chat was busy",
        stoppedBySystem = "stopped by the system",
        didNotFinish = "did not finish",
        running = "running",
        line = { planned, started, end -> "Planned $planned · started $started · $end" },
    )

    /** 17 Nov 2026, 12:00 UTC. */
    private val now = millis("2026-11-17T12:00:00Z")

    private fun millis(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun run(
        plannedAt: String = "2026-11-17T07:00:00Z",
        startedAt: String = "2026-11-17T07:12:00Z",
        end: ScheduledRunEnd? = ScheduledRunEnd.ANSWERED,
    ) = ScheduledRunEntry(
        runId = "run-1",
        taskId = "3f2a1b9c",
        title = "Morning news",
        plannedAtMillis = millis(plannedAt),
        startedAtMillis = millis(startedAt),
        endedAtMillis = end?.let { millis(startedAt) + 60_000 },
        end = end,
    )

    private fun detailOf(run: ScheduledRunEntry, nowMillis: Long = now): String =
        ScheduledRunRows.build(listOf(run), words, nowMillis, ZoneOffset.UTC, Locale.UK).single().detail

    @Test
    fun eachEndKindHasItsWord() {
        val expected = listOf(
            ScheduledRunEnd.ANSWERED to "answered",
            ScheduledRunEnd.FAILED to "failed",
            ScheduledRunEnd.NO_ANSWER to "no answer",
            ScheduledRunEnd.STOPPED_AFTER_LIMIT to "stopped after 9 minutes",
            ScheduledRunEnd.NOT_STARTED to "not started, chat was busy",
            ScheduledRunEnd.STOPPED_BY_SYSTEM to "stopped by the system",
        )
        for ((end, word) in expected) {
            assertEquals("Planned 07:00 · started 07:12 · $word", detailOf(run(end = end)))
        }
    }

    @Test
    fun aRunFromAnotherDayShowsTheDayWithItsTimes() {
        val yesterday = run(plannedAt = "2026-11-16T07:00:00Z", startedAt = "2026-11-16T07:12:00Z")

        assertEquals("Planned 16 Nov 2026, 07:00 · started 16 Nov 2026, 07:12 · answered", detailOf(yesterday))
    }

    @Test
    fun aRunPlannedYesterdayAndStartedTodayShowsTheDayOnlyForThePlannedTime() {
        val overMidnight = run(plannedAt = "2026-11-16T23:50:00Z", startedAt = "2026-11-17T00:05:00Z")

        assertEquals("Planned 16 Nov 2026, 23:50 · started 00:05 · answered", detailOf(overMidnight))
    }

    @Test
    fun aRunWithoutEndStartedLessThanTenMinutesAgoIsRunning() {
        val running = run(startedAt = "2026-11-17T11:50:00Z", end = null)

        assertEquals("Planned 07:00 · started 11:50 · running", detailOf(running))
    }

    @Test
    fun aRunWithoutEndStartedMoreThanTenMinutesAgoDidNotFinish() {
        val lost = run(startedAt = "2026-11-17T11:49:00Z", end = null)

        assertEquals("Planned 07:00 · started 11:49 · did not finish", detailOf(lost))
    }

    @Test
    fun aRunExactlyTenMinutesOldIsStillRunning() {
        val edge = run(startedAt = "2026-11-17T11:50:00Z", end = null)

        assertEquals("Planned 07:00 · started 11:50 · running", detailOf(edge, nowMillis = millis("2026-11-17T12:00:00Z")))
    }

    @Test
    fun theListShowsTheLatestTwentyRunsInTheOrderGiven() {
        val runs = (1..25).map { number -> run().copy(runId = "run-$number", title = "Task $number") }

        val rows = ScheduledRunRows.build(runs, words, now, ZoneOffset.UTC, Locale.UK)

        assertEquals(20, rows.size)
        assertEquals("Task 1", rows.first().title)
        assertEquals("Task 20", rows.last().title)
    }
}
