package com.healthify.app.notifications

import android.content.Context
import com.healthify.app.HealthifyApp
import com.healthify.app.data.db.ReminderEntity
import com.healthify.app.time.DayClock
import com.healthify.app.time.WellnessDay
import java.time.Instant
import java.time.ZoneId

/** The times of a reminder that repeats through the day. Pure. */
object ReminderTimes {
    const val MAX = 12
    /** Choices for "every …", in minutes. */
    val STEPS = listOf(30, 60, 90, 120, 180, 240)

    /** Minutes of the day from [fromMin] to [toMin], [stepMin] apart; at most [MAX] of them. */
    fun every(fromMin: Int, toMin: Int, stepMin: Int): List<Int> {
        val from = fromMin.coerceIn(0, DAY - 1)
        val to = toMin.coerceIn(0, DAY - 1)
        if (stepMin <= 0 || to <= from) return listOf(from)
        return generateSequence(from) { it + stepMin }.takeWhile { it <= to }.take(MAX).toList()
    }

    fun stepLabel(minutes: Int): String = when {
        minutes < 60      -> "$minutes min"
        minutes % 60 == 0 -> "${minutes / 60} h"
        else              -> "${minutes / 60}½ h"
    }

    /** One reminder per time, otherwise all alike. */
    fun expand(template: ReminderEntity, times: List<Int>): List<ReminderEntity> =
        times.map { template.copy(id = 0, hourOfDay = it / 60, minute = it % 60) }

    private const val DAY = 24 * 60
}

/** Reminders that are the same thing at several times, shown as one. */
data class ReminderGroup(val reminders: List<ReminderEntity>) {
    val first: ReminderEntity get() = reminders.first()
    val isSet: Boolean get() = reminders.size > 1
    val anyEnabled: Boolean get() = reminders.any { it.enabled }

    companion object {
        /**
         * Groups the user's own reminders that share a name, icon, type and
         * days. The ones the app manages (check-in, habits) stay on their
         * own. Ordered by each group's earliest time.
         */
        fun of(all: List<ReminderEntity>): List<ReminderGroup> =
            all.sortedWith(compareBy({ it.hourOfDay }, { it.minute }, { it.id }))
                .groupBy { r ->
                    if (r.kind.isNotEmpty()) listOf("#", r.id)
                    else listOf(r.label.trim().lowercase(), r.emoji, r.category, r.repeatDays)
                }
                .values.map { ReminderGroup(it) }
    }
}

/** "Not now": every reminder and the streak heads-up stay quiet until a moment the user picked. */
object ReminderPause {
    private const val KEY = "reminders_paused_until"

    enum class Length(val label: String, val days: Long) {
        TODAY("Rest of today", 1),
        THREE_DAYS("3 days", 3),
        WEEK("1 week", 7);

        /** The end of the wellness day that many days from now: today's is the first. */
        fun end(now: Instant, zone: ZoneId): Instant =
            WellnessDay.start(WellnessDay.dayOf(now, zone).plusDays(days), zone)
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(HealthifyApp.PREFS_FILE, Context.MODE_PRIVATE)

    /** When the pause ends (epoch ms), or 0 when there's none. */
    fun until(context: Context): Long =
        prefs(context).getLong(KEY, 0L).takeIf { it > DayClock.now().toEpochMilli() } ?: 0L

    fun paused(context: Context): Boolean = until(context) > 0L

    fun pause(context: Context, length: Length): Long {
        val end = length.end(DayClock.now(), DayClock.zone()).toEpochMilli()
        prefs(context).edit().putLong(KEY, end).apply()
        return end
    }

    fun resume(context: Context) = prefs(context).edit().remove(KEY).apply()
}
