package com.healthify.app.streak

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** The counter app ≤ 1.4.2 had computed, carried over by the 5 → 6 migration. */
data class StreakSeed(val date: LocalDate, val count: Int)

data class StreakHistory(
    /** Wellness days with a check-in. */
    val checkIns: Set<LocalDate>,
    val seed: StreakSeed? = null,
    /** users.longestStreak; the best never goes down. */
    val storedLongest: Int = 0,
)

enum class StreakStatus {
    /** Checked in today. */
    DONE_TODAY,
    /** Alive, today still to do. */
    PENDING,
    /** Alive, yesterday was missed but can still be checked in (until noon). */
    GRACE,
    /** The run ended; [StreakState.lostStreak] says how long it was. */
    BROKEN,
    /** Never checked in. */
    NONE,
}

data class StreakState(
    val current: Int,
    val longest: Int,
    val status: StreakStatus,
    /** Streak freezes held now, after any provisionally spent on an open gap. */
    val freezes: Int,
    /** Days covered by a freeze, spent or provisional. */
    val bridged: List<LocalDate>,
    /** Yesterday, while it can still be checked in. */
    val graceDay: LocalDate?,
    /** When [status] is BROKEN: the run that ended, and its first missed day. */
    val lostStreak: Int,
    val lostOn: LocalDate?,
    val lastCheckIn: LocalDate?,
) {
    val alive: Boolean get() = status == StreakStatus.DONE_TODAY ||
        status == StreakStatus.PENDING || status == StreakStatus.GRACE
}

/**
 * The streak, derived from check-in days alone — no stored counter to drift.
 *
 * - The streak is the number of check-in days in the current unbroken run.
 * - A streak freeze is earned each time the run reaches a multiple of 7;
 *   at most [MAX_FREEZES] are held.
 * - A gap of missed days is bridged automatically when enough freezes are
 *   held: the run survives, the bridged days don't add to the count. A gap
 *   too long for the freezes held breaks the run and spends nothing.
 * - While the gap is still open (today not checked in) the freezes it needs
 *   are only provisionally spent; opening the app never spends one.
 * - Yesterday doesn't count as missed until grace closes at noon.
 */
object StreakMath {
    const val MAX_FREEZES = 2
    const val FREEZE_EVERY = 7
    private val MILESTONES = setOf(3, 7, 14, 21, 30, 60, 90, 100, 365)

    fun isMilestone(n: Int): Boolean = n in MILESTONES

    fun replay(history: StreakHistory, today: LocalDate, graceOpen: Boolean): StreakState {
        // History up to the seed is summarised by it; dates after today are
        // ignored (clock moved back, timezone travel westwards).
        val seed = history.seed?.takeIf { it.count > 0 && !it.date.isAfter(today) }
        val days = (history.checkIns + listOfNotNull(seed?.date))
            .filter { !it.isAfter(today) && (seed == null || !it.isBefore(seed.date)) }
            .sorted()

        var run = 0
        var tokens = 0
        var longest = history.storedLongest
        val bridged = mutableListOf<LocalDate>()
        var prev: LocalDate? = null
        for (day in days) {
            if (prev != null) {
                val gap = ChronoUnit.DAYS.between(prev, day).toInt() - 1
                if (gap > 0) {
                    if (run >= 1 && gap <= tokens) {
                        tokens -= gap
                        bridged += daysBetween(prev, day)
                    } else {
                        run = 0
                    }
                }
            }
            run += 1
            if (seed != null && day == seed.date) {
                run = maxOf(run, seed.count)
                tokens = maxOf(tokens, minOf(MAX_FREEZES, seed.count / FREEZE_EVERY))
            } else if (run % FREEZE_EVERY == 0) {
                tokens = minOf(MAX_FREEZES, tokens + 1)
            }
            longest = maxOf(longest, run)
            prev = day
        }

        val last = prev ?: return StreakState(
            current = 0, longest = longest, status = StreakStatus.NONE, freezes = 0,
            bridged = emptyList(), graceDay = null, lostStreak = 0, lostOn = null, lastCheckIn = null,
        )
        if (last == today) return StreakState(
            current = run, longest = longest, status = StreakStatus.DONE_TODAY, freezes = tokens,
            bridged = bridged, graceDay = null, lostStreak = 0, lostOn = null, lastCheckIn = last,
        )

        val yesterday = today.minusDays(1)
        val graceDay = if (graceOpen && last.isBefore(yesterday)) yesterday else null
        // Missed days so far: after the last check-in, up to the day before
        // yesterday while grace is open, else up to yesterday.
        val openEnd = if (graceDay != null) today.minusDays(2) else yesterday
        val gap = ChronoUnit.DAYS.between(last, openEnd).toInt()
        val aliveStatus = if (graceDay != null) StreakStatus.GRACE else StreakStatus.PENDING

        return when {
            gap <= 0 -> StreakState(
                current = run, longest = longest, status = aliveStatus, freezes = tokens,
                bridged = bridged, graceDay = graceDay, lostStreak = 0, lostOn = null, lastCheckIn = last,
            )
            gap <= tokens -> StreakState(
                current = run, longest = longest, status = aliveStatus, freezes = tokens - gap,
                bridged = bridged + daysBetween(last, openEnd.plusDays(1)), graceDay = graceDay,
                lostStreak = 0, lostOn = null, lastCheckIn = last,
            )
            else -> StreakState(
                current = 0, longest = longest, status = StreakStatus.BROKEN, freezes = tokens,
                bridged = bridged, graceDay = graceDay, lostStreak = run, lostOn = last.plusDays(1),
                lastCheckIn = last,
            )
        }
    }

    /** The days strictly between [from] and [to]. */
    private fun daysBetween(from: LocalDate, to: LocalDate): List<LocalDate> {
        val out = mutableListOf<LocalDate>()
        var d = from.plusDays(1)
        while (d.isBefore(to)) { out += d; d = d.plusDays(1) }
        return out
    }

    /** Emoji badge for a streak length. */
    fun badge(streak: Int): String = when {
        streak == 0  -> "🌱"
        streak < 3   -> "🌿"
        streak < 7   -> "🔥"
        streak < 14  -> "⚡"
        streak < 30  -> "🌟"
        else         -> "👑"
    }

    /** Encouragement for a streak length, shown under the count. */
    fun message(streak: Int): String = when {
        streak == 0  -> "Start your streak today! 🌱"
        streak == 1  -> "Day 1 – great start! 🌿"
        streak < 3   -> "Building momentum! Keep it up 💪"
        streak < 7   -> "$streak days strong – you're on fire! 🔥"
        streak < 14  -> "One week streak! You're unstoppable 🌟"
        streak < 30  -> "$streak days – incredible consistency 🏆"
        else         -> "$streak days – you're a wellness champion 👑"
    }
}
