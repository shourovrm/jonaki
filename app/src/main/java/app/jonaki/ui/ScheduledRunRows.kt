package app.jonaki.ui

import android.content.Context
import app.jonaki.R
import app.jonaki.feature.settings.ScheduledRunUi
import app.jonaki.schedule.ScheduledRunEnd
import app.jonaki.schedule.ScheduledRunEntry
import app.jonaki.schedule.ScheduledTaskRun
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** The words of a past run's row, from string resources so they follow the app's language (D-198). */
class ScheduledRunWords(
    /** "answered", "failed", "no answer", "not started, chat was busy", "stopped by the system". */
    val answered: String,
    val failed: String,
    val noAnswer: String,
    /** "stopped after 9 minutes". */
    val stoppedAfterLimit: (minutes: Int) -> String,
    val notStarted: String,
    val stoppedBySystem: String,
    /** A run with no end that started more than ten minutes ago. */
    val didNotFinish: String,
    /** A run with no end that started less than ten minutes ago. */
    val running: String,
    /** "Planned 07:00 · started 07:12 · answered", given the three parts. */
    val line: (planned: String, started: String, end: String) -> String,
)

/** The Past runs rows of Settings > Files and schedule: the latest runs, newest first (D-198). */
object ScheduledRunRows {
    const val SHOWN_RUNS = 20

    /** WorkManager stops a worker after 10 minutes (D-100), so an older run with no end did not finish. */
    private const val UNFINISHED_AFTER_MILLIS = 10 * 60_000L

    fun wordsOf(context: Context) = ScheduledRunWords(
        answered = context.getString(R.string.scheduled_run_answered),
        failed = context.getString(R.string.scheduled_run_failed),
        noAnswer = context.getString(R.string.scheduled_run_no_answer),
        stoppedAfterLimit = { minutes -> context.getString(R.string.scheduled_run_stopped_after_limit, minutes) },
        notStarted = context.getString(R.string.scheduled_run_not_started),
        stoppedBySystem = context.getString(R.string.scheduled_run_stopped_by_system),
        didNotFinish = context.getString(R.string.scheduled_run_did_not_finish),
        running = context.getString(R.string.scheduled_run_running),
        line = { planned, started, end -> context.getString(R.string.scheduled_run_line, planned, started, end) },
    )

    fun build(
        runs: List<ScheduledRunEntry>,
        words: ScheduledRunWords,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): List<ScheduledRunUi> = runs.take(SHOWN_RUNS).map { run ->
        ScheduledRunUi(
            title = run.title,
            detail = detailOf(run, words, nowMillis, zone, locale),
        )
    }

    private fun detailOf(run: ScheduledRunEntry, words: ScheduledRunWords, nowMillis: Long, zone: ZoneId, locale: Locale): String {
        val planned = timeOf(run.plannedAtMillis, nowMillis, zone, locale)
        val started = timeOf(run.startedAtMillis, nowMillis, zone, locale)
        return words.line(planned, started, endOf(run, words, nowMillis))
    }

    private fun endOf(run: ScheduledRunEntry, words: ScheduledRunWords, nowMillis: Long): String {
        val end = run.end ?: return unfinishedWord(run, words, nowMillis)
        return when (end) {
            ScheduledRunEnd.ANSWERED -> words.answered
            ScheduledRunEnd.FAILED -> words.failed
            ScheduledRunEnd.NO_ANSWER -> words.noAnswer
            ScheduledRunEnd.STOPPED_AFTER_LIMIT -> words.stoppedAfterLimit(ScheduledTaskRun.RUN_LIMIT_MINUTES)
            ScheduledRunEnd.NOT_STARTED -> words.notStarted
            ScheduledRunEnd.STOPPED_BY_SYSTEM -> words.stoppedBySystem
        }
    }

    private fun unfinishedWord(run: ScheduledRunEntry, words: ScheduledRunWords, nowMillis: Long): String {
        if (nowMillis - run.startedAtMillis > UNFINISHED_AFTER_MILLIS) {
            return words.didNotFinish
        }
        return words.running
    }

    /** The time of day, with the date too when it is not today. */
    private fun timeOf(atMillis: Long, nowMillis: Long, zone: ZoneId, locale: Locale): String {
        val at = Instant.ofEpochMilli(atMillis).atZone(zone)
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        if (at.toLocalDate() == today) {
            return at.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
        }
        return at.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale))
    }
}
