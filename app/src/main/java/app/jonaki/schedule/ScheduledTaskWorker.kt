package app.jonaki.schedule

import android.os.Build
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.jonaki.JonakiApplication
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * One planned run of a scheduled task. It plans the next run first, then
 * sends the prompt to the task's thread and posts the answer (D-100). Each
 * run is written to the run log when it starts and when it ends (D-198).
 */
class ScheduledTaskWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val application = applicationContext as JonakiApplication
        val scheduledTasks = application.scheduledTasks
        val taskId = inputData.getString(KEY_TASK_ID) ?: return Result.success()
        val runAtMillis = inputData.getLong(KEY_RUN_AT_MILLIS, 0)
        // Cancelled, or this run was already handled before the process died.
        val task = scheduledTasks.book.find(taskId) ?: return Result.success()
        if (!task.isPlannedFor(runAtMillis)) {
            return Result.success()
        }
        scheduledTasks.planRunAfter(task, runAtMillis, System.currentTimeMillis())
        if (application.database.threadDao().find(task.threadId) == null) {
            // The thread was deleted, so its task has nowhere to run.
            scheduledTasks.cancel(task.id)
            return Result.success()
        }
        val runLog = application.scheduledRuns
        val runId = UUID.randomUUID().toString()
        runLog.started(
            ScheduledRunEntry(
                runId = runId,
                taskId = task.id,
                title = task.title,
                plannedAtMillis = runAtMillis,
                startedAtMillis = System.currentTimeMillis(),
            ),
        )
        try {
            val end = ScheduledTaskRun(application, application.runner, application.database).runAndReport(task)
            runLog.ended(runId, System.currentTimeMillis(), end, stopReason = null)
        } catch (cancelled: CancellationException) {
            // Runs without cancellation so the entry is saved even though this coroutine is being cancelled.
            // Android gives a stop reason from version 12 on.
            val reason = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) stopReason else null
            withContext(NonCancellable) {
                runLog.ended(runId, System.currentTimeMillis(), ScheduledRunEnd.STOPPED_BY_SYSTEM, reason)
            }
            throw cancelled
        }
        return Result.success()
    }

    companion object {
        const val KEY_TASK_ID = "task_id"
        const val KEY_RUN_AT_MILLIS = "run_at_millis"
    }
}
