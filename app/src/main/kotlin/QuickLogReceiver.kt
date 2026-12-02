package com.healthify.app.notifications

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.healthify.app.HealthifyApp
import com.healthify.app.nav.DeepLinks
import com.healthify.app.nav.Dest
import com.healthify.app.R
import com.healthify.app.logs.LogSource
import com.healthify.app.widget.WidgetUpdater
import kotlinx.coroutines.launch

/**
 * Handles "+1 glass" on water reminders and on the widget: logs the glass
 * without opening the app. A reminder is swapped for a short confirmation,
 * the widget redraws. Starts no activity, so Android 12's
 * notification-trampoline limit doesn't apply.
 */
class QuickLogReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_LOG_WATER) return
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
        val source = intent.getStringExtra(EXTRA_SOURCE) ?: LogSource.NOTIFICATION
        val app = context.applicationContext as? HealthifyApp ?: return

        val pendingResult = goAsync()
        app.appScope.launch {
            try {
                val total = app.logRepository.changeWater(1, source)
                val goal = (app.repository.getUserOnce()?.waterGoalGlasses ?: 8).coerceAtLeast(1)
                if (notifId > 0) confirm(context, notifId, total, goal)
                WidgetUpdater.update(app)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun confirm(context: Context, notifId: Int, total: Int, goal: Int) {
        val open = DeepLinks.pendingIntent(context, Dest.HOME)
        val text = if (total >= goal) "Logged 💧 $total of $goal — goal reached! 🎉"
                   else "Logged 💧 $total of $goal glasses today"
        val notification = NotificationCompat.Builder(context, NotificationChannels.REMINDERS)
            .setSmallIcon(R.drawable.ic_stat_water)
            .setContentTitle("💧 Fernday")
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(open)
            .setTimeoutAfter(CONFIRMATION_TIMEOUT_MS)
            .build()
        // The reminder goes and the confirmation comes under its own id: the
        // goal being met also clears the reminder, a moment later, and would
        // take a confirmation that shared its id with it.
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(notifId)
        nm.notify(CONFIRM_NOTIF_ID, notification)
    }

    companion object {
        const val ACTION_LOG_WATER = "com.healthify.app.action.LOG_WATER"
        const val EXTRA_NOTIF_ID   = "notif_id"
        private const val EXTRA_SOURCE = "source"

        // Request codes for the action's PendingIntent, kept clear of the
        // reminder ids that ReminderReceiver's own PendingIntents use.
        private const val REQ_LOG_WATER_BASE = 50_000
        private const val CONFIRM_NOTIF_ID = 9_001
        private const val CONFIRMATION_TIMEOUT_MS = 5_000L

        /** The widget's "+1". */
        fun widgetIntent(context: Context, requestCode: Int): PendingIntent = PendingIntent.getBroadcast(
            context, requestCode,
            Intent(context, QuickLogReceiver::class.java).setAction(ACTION_LOG_WATER).putExtra(EXTRA_SOURCE, LogSource.WIDGET),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        fun pendingIntent(context: Context, notifId: Int): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                REQ_LOG_WATER_BASE + notifId,
                Intent(context, QuickLogReceiver::class.java).apply {
                    action = ACTION_LOG_WATER
                    putExtra(EXTRA_NOTIF_ID, notifId)
                },
                // IMMUTABLE is required for PendingIntents on API 31+.
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
    }
}
