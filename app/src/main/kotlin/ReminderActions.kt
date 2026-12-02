package com.healthify.app.notifications

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.healthify.app.HealthifyApp
import com.healthify.app.R
import com.healthify.app.data.db.ReminderEntity
import com.healthify.app.data.db.ReminderKind
import com.healthify.app.nav.DeepLinks
import com.healthify.app.nav.Dest
import com.healthify.app.time.DayClock
import com.healthify.app.widget.WidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The buttons on a reminder: Snooze asks again a little later, Done ticks a
 * habit. Explicit PendingIntents from our own notifications; opens no screen.
 */
class ReminderActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.getIntExtra(EXTRA_REMINDER_ID, -1)
        if (reminderId <= 0) return
        val app = context.applicationContext as? HealthifyApp ?: return
        val pending = goAsync()
        app.appScope.launch {
            try {
                val reminder = app.repository.getReminderById(reminderId) ?: return@launch
                when (intent.action) {
                    ACTION_SNOOZE -> {
                        val minutes = snoozeMinutes(reminder)
                        NotificationScheduler.dismiss(context, reminder)
                        NotificationScheduler.snooze(context, reminder.id, minutes)
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "${reminder.emoji} Again in ${ReminderTimes.stepLabel(minutes)}", Toast.LENGTH_SHORT).show()
                        }
                    }
                    ACTION_HABIT -> {
                        NotificationScheduler.dismiss(context, reminder)
                        val habit = ReminderKind.habitSyncId(reminder.kind)?.let { app.habitRepository.bySyncId(it) } ?: return@launch
                        val count = app.habitRepository.addOne(habit, DayClock.todayIso())
                        WidgetUpdater.update(app)
                        withContext(Dispatchers.Main) {
                            val text = if (count >= habit.target) "${habit.emoji} Done ✓" else "${habit.emoji} $count of ${habit.target}"
                            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val ACTION_SNOOZE = "com.healthify.app.action.SNOOZE"
        private const val ACTION_HABIT = "com.healthify.app.action.HABIT_DONE"
        private const val EXTRA_REMINDER_ID = "reminder_id"
        private const val REQ_SNOOZE_BASE = 70_000
        private const val REQ_HABIT_BASE = 80_000

        /** The check-in can wait an hour; everything else comes back in fifteen minutes. */
        fun snoozeMinutes(reminder: ReminderEntity): Int = if (reminder.kind == ReminderKind.CHECKIN) 60 else 15

        fun snoozeIntent(context: Context, reminderId: Int): PendingIntent = PendingIntent.getBroadcast(
            context, REQ_SNOOZE_BASE + reminderId,
            Intent(context, ReminderActionReceiver::class.java).setAction(ACTION_SNOOZE).putExtra(EXTRA_REMINDER_ID, reminderId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        fun habitIntent(context: Context, reminderId: Int): PendingIntent = PendingIntent.getBroadcast(
            context, REQ_HABIT_BASE + reminderId,
            Intent(context, ReminderActionReceiver::class.java).setAction(ACTION_HABIT).putExtra(EXTRA_REMINDER_ID, reminderId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

/** A notification on demand, to hear what a reminder sounds like. */
object ReminderTest {
    private const val NOTIF_ID = 9_002

    fun send(context: Context) {
        val notification = NotificationCompat.Builder(context, NotificationChannels.REMINDERS)
            .setSmallIcon(R.drawable.ic_stat_healthify)
            .setContentTitle("🌿 A test reminder")
            .setContentText("This is how your reminders arrive.")
            .setAutoCancel(true)
            .setContentIntent(DeepLinks.pendingIntent(context, Dest.REMINDERS))
            .build()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, notification)
    }
}
