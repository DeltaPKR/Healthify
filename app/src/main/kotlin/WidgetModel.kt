package com.healthify.app.widget

import com.healthify.app.nav.Dest
import com.healthify.app.streak.StreakState
import com.healthify.app.streak.StreakStatus
import com.healthify.app.time.WellnessDay
import java.time.Instant
import java.time.ZoneId

/** What the home-screen widget and the Quick Settings tile say. Pure. */
data class WidgetModel(
    /** Onboarding is done; before that there's nothing to show or log. */
    val ready: Boolean,
    /** "12-day streak", or what to do while there isn't one. */
    val streak: String,
    /** The button: its words, where it goes, and whether there's still something to do. */
    val action: String,
    val dest: Dest,
    val due: Boolean,
    val water: Int,
    val waterGoal: Int,
    val habitsDone: Int,
    val habitsDue: Int,
) {
    val waterLine: String get() = "💧 $water of $waterGoal glasses"
    /** For the small size and the tile. */
    val waterShort: String get() = "$water of $waterGoal"
    val waterPercent: Int get() = (100 * water / waterGoal.coerceAtLeast(1)).coerceIn(0, 100)

    /** Null when no habit is due today. */
    val habitsLine: String? get() = when {
        habitsDue == 0          -> null
        habitsDone >= habitsDue -> "✅ All habits done"
        else                    -> "✅ $habitsDone of $habitsDue habits"
    }

    companion object {
        val NOT_READY = WidgetModel(false, "Fernday", "Set up", Dest.HOME, true, 0, 8, 0, 0)

        fun of(streak: StreakState, water: Int, waterGoal: Int, habitsDone: Int, habitsDue: Int): WidgetModel {
            val done = streak.status == StreakStatus.DONE_TODAY
            val grace = streak.graceDay != null && streak.status == StreakStatus.GRACE
            return WidgetModel(
                ready      = true,
                streak     = when {
                    streak.alive && streak.current > 0 -> "${streak.current}-day streak"
                    streak.status == StreakStatus.NONE -> "Grow your fern"
                    else                               -> "Start a new streak"
                },
                action     = if (done) "Checked in ✓" else if (grace) "Save your streak" else "Check in",
                dest       = if (done) Dest.HOME else if (grace) Dest.CHECK_IN_YESTERDAY else Dest.CHECK_IN,
                due        = !done,
                water      = water,
                waterGoal  = waterGoal.coerceAtLeast(1),
                habitsDone = habitsDone,
                habitsDue  = habitsDue,
            )
        }

        /**
         * When what the widget says can change by itself: the day turns at
         * 04:00, grace closes at noon, and by the evening the fern shows
         * that it's waiting.
         */
        val REFRESH_HOURS = listOf(WellnessDay.ROLLOVER_HOUR, WellnessDay.GRACE_UNTIL_HOUR, 18)

        fun nextRefresh(now: Instant, zone: ZoneId): Instant =
            REFRESH_HOURS.minOf { WellnessDay.nextAt(now, zone, it, 0) }
    }
}
