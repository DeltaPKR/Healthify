package com.healthify.app.time

import com.healthify.app.ui.notifications.Hours12
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale

class WeeksTest {

    private val tuesday = LocalDate.of(2026, 12, 1)
    private val sunday = LocalDate.of(2026, 12, 6)

    @Test fun firstDayFollowsTheRegion() {
        assertEquals(DayOfWeek.MONDAY, Weeks.first(Locale.GERMANY))
        assertEquals(DayOfWeek.SUNDAY, Weeks.first(Locale.US))
    }

    @Test fun weekStartsOnOrBeforeTheDay() {
        assertEquals(LocalDate.of(2026, 11, 30), Weeks.startOf(tuesday, DayOfWeek.MONDAY))
        assertEquals(LocalDate.of(2026, 11, 29), Weeks.startOf(tuesday, DayOfWeek.SUNDAY))
        assertEquals(LocalDate.of(2026, 11, 30), Weeks.startOf(sunday, DayOfWeek.MONDAY))
        assertEquals(sunday, Weeks.startOf(sunday, DayOfWeek.SUNDAY))
    }

    @Test fun sevenDaysInOrder() {
        val days = Weeks.days(tuesday, DayOfWeek.SUNDAY)
        assertEquals(7, days.size)
        assertEquals(LocalDate.of(2026, 11, 29), days.first())
        assertEquals(LocalDate.of(2026, 12, 5), days.last())
        assertEquals(listOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY), Weeks.order(DayOfWeek.SUNDAY).take(2))
    }
}

class Hours12Test {

    @Test fun midnightAndNoonAreTwelve() {
        assertEquals(12, Hours12.hour(0))
        assertEquals(12, Hours12.hour(12))
        assertEquals(1, Hours12.hour(13))
        assertEquals(11, Hours12.hour(23))
    }

    @Test fun everyHourSurvivesTheRoundTrip() {
        for (h in 0..23) assertEquals(h, Hours12.to24(Hours12.hour(h), pm = h >= 12))
    }
}
