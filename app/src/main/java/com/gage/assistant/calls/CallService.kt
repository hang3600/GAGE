package com.gage.assistant.calls

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.gage.assistant.GageApp
import com.gage.assistant.R
import com.gage.assistant.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Telecom keeps its bound InCallService alive; we need a cancellable notification, not an idle FGS. */
internal class CallNotifications(private val context: Context) {
    private val manager get() = context.getSystemService(NotificationManager::class.java)

    fun ready(): Boolean = runCatching {
        val notificationManager = manager ?: return false
        notificationManager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.calls_title), NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            },
        )
        notificationManager.areNotificationsEnabled() &&
            notificationManager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }.getOrDefault(false)

    fun show(callId: String, message: String, ringing: Boolean): Boolean = runCatching {
        if (!ready()) return false
        val takeOverIntent = Intent(context, CallNotificationAction::class.java)
            .setAction(ACTION).setData(Uri.fromParts("gage-call", callId, null))
        val takeOver = PendingIntent.getBroadcast(context, 0, takeOverIntent, PendingIntent.FLAG_IMMUTABLE)
        val openCalls = PendingIntent.getActivity(context, ID, Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(MainActivity.EXTRA_OPEN_CALLS, true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = Notification.Builder(context, CHANNEL)
            .setContentTitle(context.getString(R.string.app_name)).setContentText(message)
            .setSmallIcon(android.R.drawable.sym_action_call)
            .setOnlyAlertOnce(true).setOngoing(true).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(openCalls)
            .addAction(Notification.Action.Builder(null,
                context.getString(if (ringing) R.string.calls_cancel_ai_answer else R.string.calls_takeover), takeOver).build())
        manager?.notify(ID, builder.build()) ?: return false
        true
    }.getOrDefault(false)

    fun handoff() {
        runCatching {
            if (!ready()) return
            manager?.notify(ID, Notification.Builder(context, CHANNEL)
                .setContentTitle(context.getString(R.string.app_name)).setContentText(context.getString(R.string.calls_notification_handoff))
                .setSmallIcon(android.R.drawable.sym_action_call).setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE).setTimeoutAfter(12_000L).build())
        }
    }

    fun clear() { runCatching { manager?.cancel(ID) } }

    companion object {
        const val ACTION = "com.gage.assistant.calls.TAKEOVER"
        const val ACTION_CANCEL_LOCKED_DIAL = "com.gage.assistant.calls.CANCEL_LOCKED_DIAL"
        const val LOCKED_DIAL_SCHEME = "gage-locked-dial"
        const val CHANNEL = "gage_ai_calls"
        private const val ID = 90_117
    }
}

class CallNotificationAction : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val uri = intent.data ?: return
        if (!((action == CallNotifications.ACTION && uri.scheme == "gage-call") ||
                (action == CallNotifications.ACTION_CANCEL_LOCKED_DIAL && uri.scheme == CallNotifications.LOCKED_DIAL_SCHEME))) return
        val id = uri.schemeSpecificPart ?: return
        val app = context.applicationContext as? GageApp ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            try {
                if (action == CallNotifications.ACTION_CANCEL_LOCKED_DIAL) app.calls.cancelLockedDial(id)
                else app.calls.takeover(id)
            } finally {
                pending.finish()
            }
        }
    }
}
