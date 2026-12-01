package com.healthify.app.time

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

/**
 * Calendar weeks the way the phone's region counts them: Monday first in
 * most of the world, Sunday first in the US, Saturday first in much of the
 * Middle East. Only for showing weeks; streaks don't care.
 */
object Weeks {
    fun first(locale: Locale = Locale.getDefault()): DayOfWeek = WeekFields.of(locale).firstDayOfWeek

    /** The first day of the week [date] falls in. */
    fun startOf(date: LocalDate, first: DayOfWeek = first()): LocalDate =
        date.with(TemporalAdjusters.previousOrSame(first))

    /** The seven days of the week [date] falls in. */
    fun days(date: LocalDate, first: DayOfWeek = first()): List<LocalDate> =
        startOf(date, first).let { start -> (0L..6L).map(start::plusDays) }

    /** The seven weekdays in display order. */
    fun order(first: DayOfWeek = first()): List<DayOfWeek> = (0L..6L).map(first::plus)
}
