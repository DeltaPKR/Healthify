package com.healthify.app.notifications

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.healthify.app.HealthifyApp
import com.healthify.app.R
import com.healthify.app.data.db.ReminderEntity
import com.healthify.app.data.db.ReminderKind
import com.healthify.app.nav.DeepLinks
import com.healthify.app.nav.Dest
import com.healthify.app.time.DayClock
import com.healthify.app.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Calendar

// ═══════════════════════════════════════════════════════════════════════════
// NOTIFICATION CHANNELS
// ═══════════════════════════════════════════════════════════════════════════

object NotificationChannels {
    const val REMINDERS   = "healthify_reminders"
    const val CHECK_IN    = "healthify_checkin"
    const val STREAK      = "healthify_streak"
    const val WORKOUT     = "healthify_workout"

    // Bump this any time we need to force every existing install to drop
    // and re-create its NotificationChannels with refreshed settings.
    // NotificationChannel settings (sound, importance, vibration) are
    // immutable once created — only the user can change them through OS
    // settings — so calling createNotificationChannel() with new values
    // on an existing id is a no-op. Bumping this constant flips the
    // SharedPreferences gate below and forces a one-time delete + create.
    private const val CHANNEL_SETTINGS_REVISION = 2
    private const val KEY_CHANNEL_SETTINGS_REV  = "channel_settings_rev"

    fun createAll(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val prefs = context.getSharedPreferences(
            HealthifyApp.PREFS_FILE, Context.MODE_PRIVATE
        )

        // One-time refresh: if the current revision doesn't match the
        // value we last persisted, drop every existing channel so that
        // the createNotificationChannel calls below get fresh settings
        // (including the explicit sound + vibration we set up next).
        // Without this step the original silent-by-accident channel
        // config from older installs would persist forever — testers
        // reported "no sound when notification is sent" for exactly
        // this reason.
        val storedRev = prefs.getInt(KEY_CHANNEL_SETTINGS_REV, 0)
        if (storedRev != CHANNEL_SETTINGS_REVISION) {
            listOf(REMINDERS, CHECK_IN, STREAK).forEach { id ->
                try { nm.deleteNotificationChannel(id) } catch (_: Exception) { /* ignore */ }
            }
            prefs.edit().putInt(KEY_CHANNEL_SETTINGS_REV, CHANNEL_SETTINGS_REVISION).apply()
        }

        // Explicit sound + vibration. Without setSound() the platform
        // sometimes leaves a channel silent depending on OEM defaults
        // (especially on Xiaomi / Vivo / Realme variants); calling it
        // unconditionally with the system default tone guarantees an
        // audible ping.
        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        nm.createNotificationChannel(
            NotificationChannel(
                REMINDERS,
                context.getString(R.string.channel_reminders_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.channel_reminders_desc)
                setSound(soundUri, audioAttrs)
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 250L, 200L, 250L)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHECK_IN,
                context.getString(R.string.channel_checkin_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.channel_checkin_desc)
                setSound(soundUri, audioAttrs)
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 300L, 200L, 300L)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                STREAK,
                context.getString(R.string.channel_streak_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.channel_streak_desc)
                setSound(soundUri, audioAttrs)
                enableVibration(true)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                WORKOUT,
                context.getString(R.string.channel_workout_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.channel_workout_desc)
                setSound(soundUri, audioAttrs)
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 250L, 150L, 250L)
            }
        )
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// NOTIFICATION SCHEDULER (AlarmManager-based for exact, reliable timing)
// ═══════════════════════════════════════════════════════════════════════════

object NotificationScheduler {

    const val ACTION_FIRE = "com.healthify.app.action.REMINDER_FIRE"
    const val EXTRA_REMINDER_ID = "reminder_id"
    /** A one-off repeat of a snoozed reminder; the daily alarm is untouched. */
    const val EXTRA_SNOOZED = "snoozed"

    /** Water reminders share one notification, so ignored ones don't pile up. */
    const val WATER_NOTIF_ID = 9_000
    private const val REQ_SNOOZED_BASE = 60_000

    /**
     * Schedule the next single fire for this reminder using AlarmManager.
     * AlarmManager.setExactAndAllowWhileIdle gives exact firing (within Doze
     * limits) and the receiver re-schedules itself for the next occurrence.
     *
     * Calling this for an existing reminder.id overwrites the previously
     * scheduled alarm — it is idempotent and safe to call repeatedly.
     */
    fun schedule(context: Context, reminder: ReminderEntity) {
        if (reminder.id == 0) return
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val now = Calendar.getInstance()
        val target = nextFireTime(reminder, now)
        val pi = buildPendingIntent(context, reminder.id)
            ?: return

        setExact(am, target.timeInMillis, pi)
    }

    /** Exact when the system allows it, close to it otherwise. */
    internal fun setExact(am: AlarmManager, atMillis: Long, pi: PendingIntent) {
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        try {
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pi)
            }
        } catch (se: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pi)
        }
    }

    /** Fires this reminder once more in [minutes], besides its usual times. */
    fun snooze(context: Context, reminderId: Int, minutes: Int) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = snoozedIntent(context, reminderId, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        setExact(am, System.currentTimeMillis() + minutes * 60_000L, pi)
    }

    fun cancel(context: Context, reminder: ReminderEntity) {
        if (reminder.id == 0) return
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        listOfNotNull(
            buildPendingIntent(context, reminder.id, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE),
            snoozedIntent(context, reminder.id, PendingIntent.FLAG_NO_CREATE)
        ).forEach { pi ->
            am.cancel(pi)
            pi.cancel()
        }
        dismiss(context, reminder)
    }

    /** The notification a reminder posts under. */
    fun notifId(reminder: ReminderEntity): Int = if (isWater(reminder)) WATER_NOTIF_ID else reminder.id

    fun isWater(reminder: ReminderEntity): Boolean = reminder.category == "water" && reminder.kind.isEmpty()

    /** Takes a reminder's notification off the shade, e.g. once its thing is done. */
    fun dismiss(context: Context, reminder: ReminderEntity) =
        NotificationManagerCompat.from(context).cancel(notifId(reminder))

    /** The day's water goal is met: nothing left to remind about. */
    fun dismissWater(context: Context) = NotificationManagerCompat.from(context).cancel(WATER_NOTIF_ID)

    // ── helpers ──────────────────────────────────────────────────────────────

    /** Where tapping a reminder lands: the check-in, Move, or Home. */
    fun destinationFor(reminder: ReminderEntity): Dest = when {
        reminder.kind == ReminderKind.CHECKIN -> Dest.CHECK_IN
        reminder.category == "movement"       -> Dest.MOVE
        else                                  -> Dest.HOME
    }

    /**
     * Routes a reminder to its notification channel.
     *
     * The CHECK_IN channel uses IMPORTANCE_HIGH so the daily check-in
     * nudge is hard to miss. Every other reminder — including bedtime
     * wellness reminders like the default "Wind Down" — uses the
     * standard REMINDERS channel: high importance at 22:00 is too
     * disruptive, and routing all wellness reminders to CHECK_IN was
     * the same "category = identity" mistake that caused the suppression
     * and notification-text bugs.
     */
    fun channelFor(isCheckInReminder: Boolean): String =
        if (isCheckInReminder) NotificationChannels.CHECK_IN else NotificationChannels.REMINDERS

    /** What it's about, readable at a glance: the reminder's own name. */
    fun title(reminder: ReminderEntity): String = "${reminder.emoji} ${reminder.label}".trim()

    /**
     * The line under the title. The check-in copy belongs to the check-in
     * reminder alone (reminders.kind), not to every wellness reminder: the
     * default 22:00 "Wind Down" once carried it too.
     */
    fun text(reminder: ReminderEntity): String = when {
        reminder.kind == ReminderKind.CHECKIN -> "How was your day? A 1-minute check-in grows your fern 🌿"
        // Water reminders build their own line with today's progress.
        reminder.category == "movement" -> "Even ten minutes counts."
        reminder.category == "meds"     -> "It's time."
        reminder.category == "wellness" -> "A moment for yourself."
        else                            -> "You asked to be reminded."
    }

    private fun snoozedIntent(context: Context, reminderId: Int, flag: Int): PendingIntent? =
        PendingIntent.getBroadcast(
            context, REQ_SNOOZED_BASE + reminderId,
            Intent(context, ReminderReceiver::class.java).apply {
                action = ACTION_FIRE
                putExtra(EXTRA_REMINDER_ID, reminderId)
                putExtra(EXTRA_SNOOZED, true)
            },
            flag or PendingIntent.FLAG_IMMUTABLE
        )

    private fun buildPendingIntent(
        context: Context,
        reminderId: Int,
        flags: Int = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    ): PendingIntent? {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_FIRE
            putExtra(EXTRA_REMINDER_ID, reminderId)
        }
        return PendingIntent.getBroadcast(context, reminderId, intent, flags)
    }

    /**
     * Find the next valid fire time honoring repeatDays (ISO Mon=1..Sun=7).
     * Empty repeatDays => fires every day. Looks ahead up to 7 days.
     */
    private fun nextFireTime(reminder: ReminderEntity, now: Calendar): Calendar {
        val allowed = reminder.repeatDays.split(",")
            .mapNotNull { it.trim().toIntOrNull() }.toSet()
        val cand = Calendar.getInstance().apply {
            timeInMillis = now.timeInMillis
            set(Calendar.HOUR_OF_DAY, reminder.hourOfDay)
            set(Calendar.MINUTE, reminder.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (!cand.after(now)) cand.add(Calendar.DAY_OF_YEAR, 1)
        if (allowed.isEmpty()) return cand
        repeat(7) {
            val calDow = cand.get(Calendar.DAY_OF_WEEK)
            // Calendar.DAY_OF_WEEK: Sun=1..Sat=7; ISO: Mon=1..Sun=7
            val isoDow = if (calDow == Calendar.SUNDAY) 7 else calDow - 1
            if (isoDow in allowed) return cand
            cand.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cand
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// REMINDER RECEIVER (fires on alarm; posts notification and reschedules)
// ═══════════════════════════════════════════════════════════════════════════

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != NotificationScheduler.ACTION_FIRE) return
        val reminderId = intent.getIntExtra(NotificationScheduler.EXTRA_REMINDER_ID, -1)
        if (reminderId <= 0) return
        val snoozed = intent.getBooleanExtra(NotificationScheduler.EXTRA_SNOOZED, false)

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                val app = context.applicationContext as? HealthifyApp ?: return@launch
                val reminder = app.repository.getReminderById(reminderId) ?: return@launch
                if (!reminder.enabled) return@launch

                // Suppress only the check-in nudge once today is checked
                // in. It's identified by reminders.kind (v6) — NOT by
                // channel / category: an earlier "channel == CHECK_IN"
                // check muted every wellness-category reminder (e.g. the
                // 22:00 "Wind Down") whenever the user had checked in.
                val isCheckInReminder = reminder.kind == ReminderKind.CHECKIN
                // Water reminders know today's progress: they show it, offer
                // "+1 glass", and stay quiet once the goal is met.
                // A habit's reminder only makes sense while the habit does:
                // on its days, until it's done. Gone or archived, so is this.
                val habitId = ReminderKind.habitSyncId(reminder.kind)
                val habit = habitId?.let { app.habitRepository.bySyncId(it) }?.takeIf { it.archivedOn == null }
                if (habitId != null && habit == null) {
                    NotificationScheduler.cancel(context, reminder)
                    app.repository.deleteReminder(reminder)
                    return@launch
                }
                val water = if (NotificationScheduler.isWater(reminder)) {
                    val goal = (app.repository.getUserOnce()?.waterGoalGlasses ?: 8).coerceAtLeast(1)
                    WaterProgress(app.logRepository.waterTotal(), goal)
                } else null
                val shouldFire = when {
                    ReminderPause.paused(context) -> false
                    isCheckInReminder -> !app.repository.hasCheckIn(DayClock.today())
                    habit != null     -> app.habitRepository.isOpen(habit, DayClock.today())
                    water != null     -> water.glasses < water.goal
                    else              -> true
                }

                if (shouldFire) {
                    val progress = habit?.let { HabitProgress(app.habitRepository.countOn(it, DayClock.todayIso()), it.target) }
                    postReminderNotification(context, reminder, isCheckInReminder, water, progress)
                }

                // Always queue the next occurrence so the daily cycle keeps
                // running. A snoozed repeat isn't part of that cycle.
                if (!snoozed) NotificationScheduler.schedule(context, reminder)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private data class WaterProgress(val glasses: Int, val goal: Int)
    private data class HabitProgress(val count: Int, val target: Int)

    private fun postReminderNotification(
        context: Context,
        reminder: ReminderEntity,
        isCheckInReminder: Boolean,
        water: WaterProgress?,
        habit: HabitProgress?
    ) {
        // Channel + body text both pivot on the same id-anchored flag,
        // so a wellness-category reminder (e.g. the 22:00 "Wind Down"
        // default) gets the REMINDERS channel and its own label as
        // body text instead of being forced into the CHECK_IN channel
        // with the "How's your day going?" copy.
        val channel = NotificationScheduler.channelFor(isCheckInReminder)
        // Tapping lands where the reminder is about (check-in, Move, Home),
        // reusing the running app so an open workout survives.
        val pi = DeepLinks.pendingIntent(context, NotificationScheduler.destinationFor(reminder))
        val id = NotificationScheduler.notifId(reminder)
        val text = when {
            water != null -> "${water.glasses} of ${water.goal} glasses so far"
            habit != null -> if (habit.target > 1) "${habit.count} of ${habit.target} today" else "Not ticked yet today"
            else          -> NotificationScheduler.text(reminder)
        }
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(if (water != null) R.drawable.ic_stat_water else R.drawable.ic_stat_healthify)
            .setContentTitle(NotificationScheduler.title(reminder))
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .apply {
                if (water != null) addAction(
                    R.drawable.ic_stat_water, "+1 glass",
                    QuickLogReceiver.pendingIntent(context, id)
                )
                if (isCheckInReminder) addAction(0, "Check in", pi)
                if (habit != null) addAction(
                    0, if (habit.target > 1) "+1" else "Done",
                    ReminderActionReceiver.habitIntent(context, reminder.id)
                )
                addAction(
                    0, "Snooze ${ReminderTimes.stepLabel(ReminderActionReceiver.snoozeMinutes(reminder))}",
                    ReminderActionReceiver.snoozeIntent(context, reminder.id)
                )
            }
            .build()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(id, notification)
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// BOOT RECEIVER (re-schedules all enabled reminders after device restart)
// ═══════════════════════════════════════════════════════════════════════════

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val act = intent.action ?: return
        // Receiver only handles post-unlock broadcasts so the Credential-Encrypted
        // Room database is accessible when we re-arm alarms. LOCKED_BOOT_COMPLETED
        // intentionally omitted — see the matching note in AndroidManifest.xml.
        if (act != Intent.ACTION_BOOT_COMPLETED &&
            act != "android.intent.action.QUICKBOOT_POWERON" &&
            act != "com.htc.intent.action.QUICKBOOT_POWERON" &&
            act != Intent.ACTION_MY_PACKAGE_REPLACED &&
            act != Intent.ACTION_TIME_CHANGED &&
            act != Intent.ACTION_TIMEZONE_CHANGED) return

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                val app = context.applicationContext as? HealthifyApp ?: return@launch
                app.repository.getEnabledReminders().forEach { reminder ->
                    NotificationScheduler.schedule(context, reminder)
                }
                StreakAlarm.schedule(context)
                WidgetUpdater.update(app)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
