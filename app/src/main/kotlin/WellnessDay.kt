package com.healthify.app.time

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Fernday's day. A wellness day runs from 04:00 to 04:00 the next morning
 * (local wall-clock time), so a check-in or a glass of water after
 * midnight still belongs to the evening it ends. Pure: every function takes
 * the instant and zone, so it is JVM-testable. [DayClock] feeds it "now".
 *
 * All maths is on wall-clock dates, so 23- and 25-hour DST days need no
 * special cases. A rollover that falls in a DST gap resolves forward, the
 * same way [java.time.ZonedDateTime] resolves it, which keeps [start]
 * consistent with [dayOf].
 */
object WellnessDay {
    const val ROLLOVER_HOUR = 4
    /** Until this hour, yesterday can still be checked in if it was missed. */
    const val GRACE_UNTIL_HOUR = 12
    /** Sleep for day D is read from D-1 18:00 to D 18:00, so days never overlap. */
    const val SLEEP_ANCHOR_HOUR = 18

    fun dayOf(at: Instant, zone: ZoneId): LocalDate =
        LocalDateTime.ofInstant(at, zone).minusHours(ROLLOVER_HOUR.toLong()).toLocalDate()

    fun start(day: LocalDate, zone: ZoneId): Instant =
        day.atTime(ROLLOVER_HOUR, 0).atZone(zone).toInstant()

    fun end(day: LocalDate, zone: ZoneId): Instant = start(day.plusDays(1), zone)

    /** Steps for [day]: its start until its end, or until [now] while it is running. */
    fun stepsWindow(day: LocalDate, zone: ZoneId, now: Instant): Pair<Instant, Instant> =
        clamp(start(day, zone), end(day, zone), now)

    /** Sleep for [day]: the night before it, anchored at 18:00 on both sides. */
    fun sleepWindow(day: LocalDate, zone: ZoneId, now: Instant): Pair<Instant, Instant> =
        clamp(
            day.minusDays(1).atTime(SLEEP_ANCHOR_HOUR, 0).atZone(zone).toInstant(),
            day.atTime(SLEEP_ANCHOR_HOUR, 0).atZone(zone).toInstant(),
            now,
        )

    /** True while yesterday may still be checked in (before noon of [today]). */
    fun graceOpen(today: LocalDate, zone: ZoneId, now: Instant): Boolean =
        now.isBefore(today.atTime(GRACE_UNTIL_HOUR, 0).atZone(zone).toInstant())

    /**
     * The day a check-in may be for: [requested] when it's yesterday and
     * grace is open, or any past day that already has a check-in to edit
     * ([hasCheckIn]); otherwise today. A missed day can't be filled in later,
     * and nothing can be checked in ahead.
     */
    fun checkInDay(
        requested: LocalDate?,
        today: LocalDate,
        graceOpen: Boolean,
        hasCheckIn: Boolean = false,
    ): LocalDate = requested?.takeIf {
        it.isBefore(today) && (hasCheckIn || (it == today.minusDays(1) && graceOpen))
    } ?: today

    /**
     * The moment of [hour]:[minute] on wellness day [day]: the hours before
     * the 04:00 rollover belong to the next calendar morning.
     */
    fun instantOn(day: LocalDate, hour: Int, minute: Int, zone: ZoneId): Instant =
        (if (hour < ROLLOVER_HOUR) day.plusDays(1) else day).atTime(hour, minute).atZone(zone).toInstant()

    /**
     * The first [hour]:[minute] strictly after [now], optionally only on
     * [dow]. A time inside a DST gap resolves forward.
     */
    fun nextAt(now: Instant, zone: ZoneId, hour: Int, minute: Int, dow: DayOfWeek? = null): Instant {
        var day = now.atZone(zone).toLocalDate()
        repeat(8) {
            if (dow == null || day.dayOfWeek == dow) {
                val at = day.atTime(hour, minute).atZone(zone).toInstant()
                if (at.isAfter(now)) return at
            }
            day = day.plusDays(1)
        }
        error("no $hour:$minute within a week of $now")
    }

    private fun clamp(start: Instant, end: Instant, now: Instant): Pair<Instant, Instant> {
        val stop = if (now.isBefore(end)) now else end
        return start to (if (stop.isBefore(start)) start else stop)
    }
}
