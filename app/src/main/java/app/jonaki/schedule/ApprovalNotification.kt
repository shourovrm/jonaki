package app.jonaki.schedule

import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import app.jonaki.JonakiApplication
import app.jonaki.R
import app.jonaki.core.agent.ApprovalDecision
import app.jonaki.core.storage.ApprovalSource
import app.jonaki.feature.chat.approvalTitleResource
import app.jonaki.feature.chat.stepLabel
import app.jonaki.phone.JonakiNotifications
import app.jonaki.run.PendingApproval
import app.jonaki.ui.StepDetail
import app.jonaki.ui.stepDetailWords

/**
 * Answers a scheduled task's approval from its notification, so the run goes on without opening the app (D-199).
 * The notification then shows the answer in place of the buttons.
 */
class ApprovalReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val threadId = intent.getStringExtra(EXTRA_THREAD_ID) ?: return
        val approvalId = intent.getStringExtra(EXTRA_APPROVAL_ID) ?: return
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: return
        val (decision, answerResource) = when (intent.action) {
            ACTION_ALLOW -> ApprovalDecision.ALLOW_ONCE to R.string.approval_notification_allowed
            ACTION_DENY -> ApprovalDecision.DENY to R.string.approval_notification_denied
            else -> return
        }
        val runner = (context.applicationContext as JonakiApplication).runner
        // Answered in the chat already, or the run is over: the buttons are stale and nothing is claimed.
        val isWaiting = runner.pendingApprovals.value[threadId].orEmpty().any { approval -> approval.toolCall.id == approvalId }
        if (!isWaiting) {
            return
        }
        runner.answerApproval(threadId, approvalId, decision, ApprovalSource.NOTIFICATION)
        // Only scheduled tasks ask from a notification, so the answer stays in their channel.
        JonakiNotifications.post(
            context,
            JonakiNotifications.Channel.SCHEDULED_TASKS,
            notificationId,
            title,
            context.getString(answerResource),
        )
    }

    companion object {
        const val ACTION_ALLOW = "app.jonaki.APPROVAL_ALLOW"
        const val ACTION_DENY = "app.jonaki.APPROVAL_DENY"
        const val EXTRA_THREAD_ID = "app.jonaki.APPROVAL_THREAD_ID"
        const val EXTRA_APPROVAL_ID = "app.jonaki.APPROVAL_ID"
        const val EXTRA_NOTIFICATION_ID = "app.jonaki.APPROVAL_NOTIFICATION_ID"
        const val EXTRA_TITLE = "app.jonaki.APPROVAL_TITLE"
    }
}

/** The notification that asks for one approval of a scheduled task's run, with Allow and Deny buttons (D-199). */
internal object ApprovalNotification {
    /** Uses the task's notification id, so the run's final answer later replaces this request. */
    fun post(context: Context, task: StoredTask, approval: PendingApproval) {
        val notificationId = task.id.hashCode()
        val question = questionOf(context, approval.toolName)
        val detail = StepDetail.of(approval.toolCall.toolName, approval.toolCall.argumentsJson, stepDetailWords(context)).approvalText
        JonakiNotifications.post(
            context,
            JonakiNotifications.Channel.SCHEDULED_TASKS,
            notificationId = notificationId,
            title = task.title,
            text = textOf(question, detail),
            actions = listOf(
                allowButton(context, notificationId, task.title, approval),
                denyButton(context, notificationId, task.title, approval),
            ),
        )
    }

    /** The same question the chat card asks; a tool without one of its own is named by its step label. */
    private fun questionOf(context: Context, toolName: String): String {
        val titleResource = approvalTitleResource(toolName)
            ?: return context.getString(app.jonaki.feature.chat.R.string.chat_approval_title, stepLabel(toolName))
        return context.getString(titleResource)
    }

    /** The question, then the detail on the same line when there is one: "Write this file? notes/shopping.md". */
    internal fun textOf(question: String, detail: String?): String {
        if (detail.isNullOrBlank()) {
            return question
        }
        return "$question $detail"
    }

    /** Allow runs a tool on the phone, so it waits for an unlocked phone on Android 12 and later; Deny does not. */
    private fun allowButton(context: Context, notificationId: Int, title: String, approval: PendingApproval): Notification.Action {
        val pending = pendingBroadcast(context, ApprovalReceiver.ACTION_ALLOW, notificationId, title, approval)
        val builder = Notification.Action.Builder(icon(context), context.getString(app.jonaki.feature.chat.R.string.chat_approval_once), pending)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAuthenticationRequired(true)
        }
        return builder.build()
    }

    private fun denyButton(context: Context, notificationId: Int, title: String, approval: PendingApproval): Notification.Action {
        val pending = pendingBroadcast(context, ApprovalReceiver.ACTION_DENY, notificationId, title, approval)
        return Notification.Action.Builder(icon(context), context.getString(app.jonaki.feature.chat.R.string.chat_approval_deny), pending).build()
    }

    /** Intents differ by action and by the approval's data URI, so no two buttons share a PendingIntent. */
    private fun pendingBroadcast(context: Context, action: String, notificationId: Int, title: String, approval: PendingApproval): PendingIntent {
        val intent = Intent(context, ApprovalReceiver::class.java)
            .setAction(action)
            .setData(approvalUri(approval.toolCall.id))
            .putExtra(ApprovalReceiver.EXTRA_THREAD_ID, approval.threadId)
            .putExtra(ApprovalReceiver.EXTRA_APPROVAL_ID, approval.toolCall.id)
            .putExtra(ApprovalReceiver.EXTRA_NOTIFICATION_ID, notificationId)
            .putExtra(ApprovalReceiver.EXTRA_TITLE, title)
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun approvalUri(approvalId: String): Uri = Uri.fromParts("jonaki-approval", approvalId, null)

    private fun icon(context: Context): Icon = Icon.createWithResource(context, R.drawable.ic_notification)
}
