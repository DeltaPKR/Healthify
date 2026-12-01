package com.healthify.app.notifications

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.healthify.app.HealthifyApp
import com.healthify.app.R
import com.healthify.app.fern.ArtRenderer
import com.healthify.app.nav.DeepLinks
import com.healthify.app.nav.Dest
import com.healthify.app.streak.StreakSnapshot
import com.healthify.app.streak.StreakStatus
import com.healthify.app.time.WellnessDay
import com.healthify.app.ui.theme.BgDark
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/**
 * The evening heads-up on the STREAK channel: at 21:30, only if today isn't
 * checked in and a streak of two or more is at stake. Not a user reminder
 * row — on by default, switched in Reminders → Smart nudges.
 */
object StreakAlarm {
    const val HOUR = 21
    const val MINUTE = 30
    const val NOTIF_ID = 9_100
    const val KEY_ENABLED = "streak_alerts_enabled"
    private const val ACTION = "com.healthify.app.action.STREAK_ALARM"
    private const val REQUEST = 9_100

    private fun prefs(context: Context) =
        context.getSharedPreferences(HealthifyApp.PREFS_FILE, Context.MODE_PRIVATE)

    fun enabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, on).apply()
        if (on) schedule(context) else cancel(context)
    }

    /** Arms the next 21:30 (real clock). Idempotent; inexact is fine for a heads-up. */
    fun schedule(context: Context) {
        if (!enabled(context)) { cancel(context); return }
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val at = WellnessDay.nextAt(Instant.now(), ZoneId.systemDefault(), HOUR, MINUTE)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), pendingIntent(context))
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(pendingIntent(context))
    }

    /** Clears a posted heads-up, e.g. once today is checked in. */
    fun dismiss(context: Context) = NotificationManagerCompat.from(context).cancel(NOTIF_ID)

    private fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, REQUEST,
        Intent(context, StreakAlarmReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** Posts the heads-up when it applies; [force] skips the checks (debug tools). */
    suspend fun fire(context: Context, force: Boolean = false) {
        val app = context.applicationContext as? HealthifyApp ?: return
        val snap = app.streakRepository.refreshCache()
        val s = snap.streak
        val atStake = s.alive && s.status != StreakStatus.DONE_TODAY && s.current >= 2
        if (!force && (!atStake || !enabled(context) || ReminderPause.paused(context))) return
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        post(context, snap)
    }

    private fun post(context: Context, snap: StreakSnapshot) {
        val s = snap.streak
        val title = "Keep your ${s.current}-day streak 🌿"
        val text = if (s.freezes > 0)
            "A streak freeze will cover today if you skip it — but a 1-minute check-in grows your fern."
        else
            "Your fern is waiting. A 1-minute check-in keeps your streak going."
        val open = DeepLinks.pendingIntent(context, Dest.CHECK_IN, slot = 1)
        // The fern itself, drooping a little: drawn off-screen, on the app's
        // night background so it reads in a light notification shade too.
        val fern = runCatching { ArtRenderer.fern(snap.fern, 192, background = BgDark) }.getOrNull()
        val publicVersion = NotificationCompat.Builder(context, NotificationChannels.STREAK)
            .setSmallIcon(R.drawable.ic_stat_healthify)
            .setContentTitle("Fernday")
            .setContentText("Check-in reminder")
            .build()
        val notification = NotificationCompat.Builder(context, NotificationChannels.STREAK)
            .setSmallIcon(R.drawable.ic_stat_healthify)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .apply { if (fern != null) setLargeIcon(fern) }
            .setContentIntent(open)
            .addAction(0, "Check in", open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, notification)
    }
}

/** Fires at 21:30, posts the heads-up if it applies, and arms tomorrow's. */
class StreakAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                StreakAlarm.fire(context)
            } finally {
                StreakAlarm.schedule(context)
                pendingResult.finish()
            }
        }
    }
}
