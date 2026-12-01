package com.healthify.app.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

class WellnessDayTest {

    private val berlin  = ZoneId.of("Europe/Berlin")
    private val ny      = ZoneId.of("America/New_York")
    private val kolkata = ZoneId.of("Asia/Kolkata")
    private val chatham = ZoneId.of("Pacific/Chatham")

    private fun at(zone: ZoneId, y: Int, m: Int, d: Int, h: Int, min: Int = 0): Instant =
        ZonedDateTime.of(LocalDateTime.of(y, m, d, h, min), zone).toInstant()

    private fun date(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d)

    @Test fun rolloverIsAtFour() {
        assertEquals(date(2026, 11, 2), WellnessDay.dayOf(at(berlin, 2026, 11, 3, 3, 59), berlin))
        assertEquals(date(2026, 11, 3), WellnessDay.dayOf(at(berlin, 2026, 11, 3, 4, 0), berlin))
        assertEquals(date(2026, 11, 2), WellnessDay.dayOf(at(berlin, 2026, 11, 3, 0, 30), berlin))
        assertEquals(date(2026, 11, 3), WellnessDay.dayOf(at(berlin, 2026, 11, 3, 23, 59), berlin))
    }

    @Test fun halfAndQuarterHourZones() {
        for (zone in listOf(kolkata, chatham)) {
            assertEquals(date(2026, 11, 2), WellnessDay.dayOf(at(zone, 2026, 11, 3, 3, 59), zone))
            assertEquals(date(2026, 11, 3), WellnessDay.dayOf(at(zone, 2026, 11, 3, 4, 0), zone))
        }
    }

    @Test fun dstSpringForwardDayIs23Hours() {
        val day = date(2026, 3, 7)  // NY clocks jump 02:00 → 03:00 on Mar 8
        assertEquals(Duration.ofHours(23), Duration.between(WellnessDay.start(day, ny), WellnessDay.end(day, ny)))
        assertEquals(day, WellnessDay.dayOf(at(ny, 2026, 3, 8, 3, 30), ny))
        assertEquals(date(2026, 3, 8), WellnessDay.dayOf(at(ny, 2026, 3, 8, 4, 0), ny))
    }

    @Test fun dstFallBackDayIs25Hours() {
        val day = date(2026, 10, 31)  // NY clocks fall back 02:00 → 01:00 on Nov 1
        assertEquals(Duration.ofHours(25), Duration.between(WellnessDay.start(day, ny), WellnessDay.end(day, ny)))
        assertEquals(day, WellnessDay.dayOf(at(ny, 2026, 11, 1, 1, 30), ny))
    }

    @Test fun startAndDayOfAgree() {
        var day = date(2026, 1, 1)
        repeat(400) {
            for (zone in listOf(berlin, ny, kolkata, chatham)) {
                assertEquals(day, WellnessDay.dayOf(WellnessDay.start(day, zone), zone))
                assertEquals(day, WellnessDay.dayOf(WellnessDay.end(day, zone).minusMillis(1), zone))
            }
            day = day.plusDays(1)
        }
    }

    @Test fun stepsWindowRunsFromFourUntilNow() {
        val day = date(2026, 11, 2)
        val now = at(berlin, 2026, 11, 2, 10, 0)
        assertEquals(at(berlin, 2026, 11, 2, 4) to now, WellnessDay.stepsWindow(day, berlin, now))
        // A finished day is closed at the next 04:00.
        val later = at(berlin, 2026, 11, 5, 9)
        assertEquals(at(berlin, 2026, 11, 2, 4) to at(berlin, 2026, 11, 3, 4), WellnessDay.stepsWindow(day, berlin, later))
        // Before the day starts the window is empty, never inverted.
        val early = at(berlin, 2026, 11, 2, 3)
        val (s, e) = WellnessDay.stepsWindow(day, berlin, early)
        assertEquals(s, e)
    }

    @Test fun sleepWindowIsAnchoredAtSixPm() {
        val day = date(2026, 11, 2)
        val morning = at(berlin, 2026, 11, 2, 9)
        assertEquals(at(berlin, 2026, 11, 1, 18) to morning, WellnessDay.sleepWindow(day, berlin, morning))
        val evening = at(berlin, 2026, 11, 2, 21)
        assertEquals(at(berlin, 2026, 11, 1, 18) to at(berlin, 2026, 11, 2, 18), WellnessDay.sleepWindow(day, berlin, evening))
        // Consecutive days don't overlap.
        assertEquals(
            WellnessDay.sleepWindow(day, berlin, evening).second,
            WellnessDay.sleepWindow(day.plusDays(1), berlin, at(berlin, 2026, 11, 3, 21)).first
        )
    }

    @Test fun graceClosesAtNoon() {
        val today = date(2026, 11, 3)
        assertTrue(WellnessDay.graceOpen(today, berlin, at(berlin, 2026, 11, 3, 4)))
        assertTrue(WellnessDay.graceOpen(today, berlin, at(berlin, 2026, 11, 3, 11, 59)))
        assertFalse(WellnessDay.graceOpen(today, berlin, at(berlin, 2026, 11, 3, 12, 0)))
        // 01:00 belongs to the previous wellness day, whose grace closed yesterday noon.
        val night = at(berlin, 2026, 11, 4, 1)
        assertFalse(WellnessDay.graceOpen(WellnessDay.dayOf(night, berlin), berlin, night))
    }

    @Test fun checkInDayIsTodayOrYesterdayInGrace() {
        val today = date(2026, 11, 3)
        assertEquals(today, WellnessDay.checkInDay(null, today, graceOpen = true))
        assertEquals(today.minusDays(1), WellnessDay.checkInDay(today.minusDays(1), today, graceOpen = true))
        assertEquals(today, WellnessDay.checkInDay(today.minusDays(1), today, graceOpen = false))
        assertEquals(today, WellnessDay.checkInDay(today.minusDays(2), today, graceOpen = true))
        assertEquals(today, WellnessDay.checkInDay(today.plusDays(1), today, graceOpen = true))
    }

    @Test fun aPastCheckInCanBeEditedButAMissedDayStaysMissed() {
        val today = date(2026, 12, 1)
        val lastWeek = today.minusDays(7)
        assertEquals(lastWeek, WellnessDay.checkInDay(lastWeek, today, graceOpen = false, hasCheckIn = true))
        assertEquals(today, WellnessDay.checkInDay(lastWeek, today, graceOpen = true, hasCheckIn = false))
        assertEquals(today.minusDays(1), WellnessDay.checkInDay(today.minusDays(1), today, graceOpen = false, hasCheckIn = true))
        assertEquals(today, WellnessDay.checkInDay(today.plusDays(1), today, graceOpen = true, hasCheckIn = true))
    }

    @Test fun instantOnPutsSmallHoursOnTheNextCalendarMorning() {
        val day = date(2026, 12, 1)
        assertEquals(at(berlin, 2026, 12, 1, 8, 30), WellnessDay.instantOn(day, 8, 30, berlin))
        assertEquals(at(berlin, 2026, 12, 2, 1, 15), WellnessDay.instantOn(day, 1, 15, berlin))
        for (h in 0..23) assertEquals(day, WellnessDay.dayOf(WellnessDay.instantOn(day, h, 30, berlin), berlin))
    }

    @Test fun nextAtIsStrictlyAfterNow() {
        val now = at(berlin, 2026, 11, 2, 21, 30)
        assertEquals(at(berlin, 2026, 11, 3, 21, 30), WellnessDay.nextAt(now, berlin, 21, 30))
        assertEquals(at(berlin, 2026, 11, 2, 21, 31), WellnessDay.nextAt(now, berlin, 21, 31))
    }

    @Test fun nextAtAcrossDst() {
        val now = at(ny, 2026, 3, 7, 22)
        val next = WellnessDay.nextAt(now, ny, 21, 30)
        assertEquals(at(ny, 2026, 3, 8, 21, 30), next)
        assertEquals(Duration.ofMinutes(22 * 60 + 30), Duration.between(now, next))
        // 02:30 doesn't exist on Mar 8 in New York; it resolves forward to 03:30.
        val gap = WellnessDay.nextAt(at(ny, 2026, 3, 8, 0), ny, 2, 30)
        assertEquals(ZonedDateTime.of(LocalDateTime.of(2026, 3, 8, 3, 30), ny).toInstant(), gap)
    }

    @Test fun nextAtOnWeekday() {
        val monday = at(berlin, 2026, 11, 2, 12)  // a Monday
        assertEquals(at(berlin, 2026, 11, 8, 19), WellnessDay.nextAt(monday, berlin, 19, 0, DayOfWeek.SUNDAY))
        val sundayLate = at(berlin, 2026, 11, 8, 20)
        assertEquals(at(berlin, 2026, 11, 15, 19), WellnessDay.nextAt(sundayLate, berlin, 19, 0, DayOfWeek.SUNDAY))
    }
}
