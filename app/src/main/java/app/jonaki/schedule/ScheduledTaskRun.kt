package app.jonaki.schedule

import android.content.Context
import app.jonaki.R
import app.jonaki.core.model.Role
import app.jonaki.core.storage.HistoryMapper
import app.jonaki.core.storage.JonakiDatabase
import app.jonaki.phone.JonakiNotifications
import app.jonaki.run.AgentRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs a scheduled task's prompt as a new message in its thread, through the
 * same runner and foreground service as a typed message, and posts the
 * answer as a notification (D-100).
 */
class ScheduledTaskRun(
    private val context: Context,
    private val runner: AgentRunner,
    private val database: JonakiDatabase,
) {
    /** Runs the prompt, posts how it ended, and returns that end for the run log (D-198). */
    suspend fun runAndReport(task: StoredTask): ScheduledRunEnd {
        var sent = false
        var startedAtMillis = 0L
        val finished = withTimeoutOrNull(RUN_LIMIT_MINUTES * 60_000L) {
            startedAtMillis = sendWhenIdle(task)
            sent = true
            waitForRunEnd(task)
        }
        if (finished != null) {
            return reportAnswer(task, startedAtMillis)
        }
        if (!sent) {
            // The user's own run kept the thread busy, so it must not be stopped.
            post(task, context.getString(R.string.scheduled_task_not_started))
            return ScheduledRunEnd.NOT_STARTED
        }
        runner.stop(task.threadId)
        post(task, context.getString(R.string.scheduled_task_stopped, RUN_LIMIT_MINUTES))
        return ScheduledRunEnd.STOPPED_AFTER_LIMIT
    }

    /** Waits while a run the user started is going, then sends the prompt. Returns the time it was sent. */
    private suspend fun sendWhenIdle(task: StoredTask): Long {
        val threadId = task.threadId
        while (true) {
            runner.runningThreadIds.first { running -> threadId !in running }
            val startedAtMillis = System.currentTimeMillis()
            // The screen sends on the main thread too, so the two never start a run at once.
            val sent = withContext(Dispatchers.Main) { runner.sendIfIdle(threadId, messageFor(task)) }
            if (sent) {
                return startedAtMillis
            }
        }
    }

    /** Posts a request for each approval the run waits for, and returns when the run ends. */
    private suspend fun waitForRunEnd(task: StoredTask) {
        val threadId = task.threadId
        coroutineScope {
            val approvalWatch = launch {
                // After Allow the run can ask again, so every new approval of this thread gets its request.
                runner.pendingApprovals
                    .map { pending -> pending[threadId].orEmpty().firstOrNull() }
                    .distinctUntilChangedBy { approval -> approval?.toolCall?.id }
                    .collect { approval ->
                        if (approval != null) {
                            ApprovalNotification.post(context, task, approval)
                        }
                    }
            }
            runner.runningThreadIds.first { running -> threadId !in running }
            approvalWatch.cancel()
        }
    }

    /** Posts the run's last answer or error, cut to what a notification shows well, and returns how the run ended. */
    private suspend fun reportAnswer(task: StoredTask, startedAtMillis: Long): ScheduledRunEnd {
        val last = database.messageDao().listThread(task.threadId).lastOrNull { row ->
            val isAnswerOrError = row.role == Role.ASSISTANT.name || row.role == HistoryMapper.ERROR_ROLE
            row.createdAtMillis >= startedAtMillis && isAnswerOrError && row.text.isNotBlank()
        }
        if (last == null) {
            post(task, context.getString(R.string.scheduled_task_no_answer))
            return ScheduledRunEnd.NO_ANSWER
        }
        val text = last.text.trim().take(MAX_NOTIFICATION_CHARACTERS)
        if (last.role == HistoryMapper.ERROR_ROLE) {
            post(task, context.getString(R.string.scheduled_task_failed, text))
            return ScheduledRunEnd.FAILED
        }
        post(task, text)
        return ScheduledRunEnd.ANSWERED
    }

    /** One notification per task; the answer replaces the approval request. */
    private fun post(task: StoredTask, text: String) {
        JonakiNotifications.post(context, JonakiNotifications.Channel.SCHEDULED_TASKS, task.id.hashCode(), task.title, text)
    }

    private fun messageFor(task: StoredTask) = "Scheduled task \"${task.title}\": ${task.prompt}"

    companion object {
        /** WorkManager stops a worker after 10 minutes; this leaves time to stop the run and post. */
        const val RUN_LIMIT_MINUTES = 9

        private const val MAX_NOTIFICATION_CHARACTERS = 2_000
    }
}
