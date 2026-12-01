package com.healthify.app.workout

import android.app.AlarmManager
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.healthify.app.AppForeground
import com.healthify.app.R
import com.healthify.app.nav.DeepLinks
import com.healthify.app.nav.Dest
import com.healthify.app.nav.NavRequests
import com.healthify.app.notifications.NotificationChannels
import com.healthify.app.sound.Sfx
import com.healthify.app.sound.Sounds
import com.healthify.app.ui.snack.Snacks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/** A rest that's running: when it ends (elapsedRealtime) and what comes after it. Pure. */
data class Rest(val sessionId: Long, val endAt: Long, val totalSec: Int, val next: String) {

    fun isOver(now: Long): Boolean = now >= endAt

    /** Seconds left, rounded up, so it counts 3, 2, 1 and not 2, 1, 0. */
    fun leftSec(now: Long): Int = ((endAt - now + 999) / 1000).toInt().coerceAtLeast(0)

    /** Longer or shorter; null when that leaves nothing. */
    fun adjusted(bySec: Int, now: Long): Rest? {
        val end = endAt + bySec * 1000L
        return if (end <= now) null else copy(endAt = end, totalSec = (totalSec + bySec).coerceAtLeast(1))
    }

    companion object {
        fun starting(sessionId: Long, sec: Int, next: String, now: Long) = Rest(sessionId, now + sec * 1000L, sec, next)
    }
}

/**
 * The workout's rest timer. Lives as long as the process does, so leaving
 * the player (to check a routine, or Home) doesn't lose it. While the app is
 * showing, its end is a sound; while it isn't, [RestAlarm] posts a
 * notification instead.
 */
object RestTimer : AppForeground.Listener {
    var state by mutableStateOf<Rest?>(null)
        private set

    /** The player is on screen and reacts to the end itself. */
    var playerOpen = false

    /** Emits when a rest ran out while the app was showing. */
    val over = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private val scope = CoroutineScope(Dispatchers.Main)
    private var job: Job? = null
    private var context: Context? = null

    fun init(context: Context) {
        this.context = context.applicationContext
        AppForeground.addListener(this)
    }

    private fun now() = SystemClock.elapsedRealtime()

    fun start(sessionId: Long, sec: Int, next: String) = set(Rest.starting(sessionId, sec, next, now()))
    fun adjust(bySec: Int) = set(state?.adjusted(bySec, now()))
    fun stop() = set(null)

    /** The workout ended or was thrown away. */
    fun stopFor(sessionId: Long) { if (state?.sessionId == sessionId) stop() }

    private fun set(rest: Rest?) {
        job?.cancel()
        state = rest
        if (rest == null) return
        job = scope.launch {
            delay((rest.endAt - now()).coerceAtLeast(0))
            if (state != rest) return@launch
            state = null
            if (!AppForeground.visible) return@launch   // the alarm's turn
            Sounds.play(Sfx.REST_OVER)
            over.tryEmit(Unit)
            if (!playerOpen) Snacks.show("Rest over. Next: ${rest.next}", "⏱️", "Open") { NavRequests.pending.value = Dest.WORKOUT_START }
        }
    }

    override fun onAppHidden() {
        val rest = state ?: return
        context?.let { RestAlarm.set(it, rest) }
    }

    override fun onActivityShown(activity: Activity, first: Boolean) {
        val c = context ?: return
        if (first) RestAlarm.cancel(c)
        // Ran out while the app was away: already announced.
        if (state?.isOver(now()) == true) set(null)
    }
}

/** "Rest over" while the app isn't showing: one exact alarm, gone once it's back. */
object RestAlarm {
    const val NOTIF_ID = 9_200
    private const val REQUEST = 9_200
    private const val ACTION = "com.healthify.app.action.REST_OVER"
    const val EXTRA_NEXT = "next"
    /** A rest nobody came back for isn't news for long. */
    private const val TIMEOUT_MS = 10 * 60_000L

    private fun pendingIntent(context: Context, next: String?, flag: Int): PendingIntent? = PendingIntent.getBroadcast(
        context, REQUEST,
        Intent(context, RestAlarmReceiver::class.java).setAction(ACTION).putExtra(EXTRA_NEXT, next),
        flag or PendingIntent.FLAG_IMMUTABLE
    )

    fun set(context: Context, rest: Rest) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pendingIntent(context, rest.next, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        try {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, rest.endAt, pi)
            else am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, rest.endAt, pi)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, rest.endAt, pi)
        }
    }

    fun cancel(context: Context) {
        pendingIntent(context, null, PendingIntent.FLAG_NO_CREATE)?.let {
            (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(it)
            it.cancel()
        }
        NotificationManagerCompat.from(context).cancel(NOTIF_ID)
    }

    internal fun post(context: Context, next: String) {
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return
        val open = DeepLinks.pendingIntent(context, Dest.WORKOUT_START, slot = 1)
        val notification = NotificationCompat.Builder(context, NotificationChannels.WORKOUT)
            .setSmallIcon(R.drawable.ic_stat_healthify)
            .setContentTitle("Rest over")
            .apply { if (next.isNotBlank()) setContentText("Next: $next") }
            .setContentIntent(open)
            .setAutoCancel(true)
            .setTimeoutAfter(TIMEOUT_MS)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        try { nm.notify(NOTIF_ID, notification) } catch (_: SecurityException) { /* not allowed to post */ }
    }
}

class RestAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (AppForeground.visible) return
        RestAlarm.post(context, intent.getStringExtra(RestAlarm.EXTRA_NEXT).orEmpty())
    }
}
