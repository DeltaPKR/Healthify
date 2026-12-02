package com.healthify.app.widget

import com.healthify.app.nav.Dest
import com.healthify.app.streak.StreakState
import com.healthify.app.streak.StreakStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class WidgetModelTest {

    private val today = LocalDate.of(2026, 12, 1)
    private fun streak(status: StreakStatus, current: Int, grace: LocalDate? = null) =
        StreakState(current, 30, status, 1, emptyList(), grace, 0, null, today.minusDays(1))
    private fun model(s: StreakState, water: Int = 3, goal: Int = 8, done: Int = 1, due: Int = 3) =
        WidgetModel.of(s, water, goal, done, due)

    @Test fun beforeTheCheckInItAsksForIt() {
        val m = model(streak(StreakStatus.PENDING, 12))
        assertEquals("12-day streak", m.streak)
        assertEquals("Check in" to Dest.CHECK_IN, m.action to m.dest)
        assertTrue(m.due)
    }

    @Test fun onceDoneTheButtonIsQuietAndOpensHome() {
        val m = model(streak(StreakStatus.DONE_TODAY, 13))
        assertEquals("Checked in ✓" to Dest.HOME, m.action to m.dest)
        assertFalse(m.due)
    }

    @Test fun graceGoesToYesterday() {
        val m = model(streak(StreakStatus.GRACE, 12, today.minusDays(1)))
        assertEquals("Save your streak" to Dest.CHECK_IN_YESTERDAY, m.action to m.dest)
    }

    @Test fun withoutAStreakItSaysWhatToDo() {
        assertEquals("Start a new streak", model(streak(StreakStatus.BROKEN, 0)).streak)
        assertEquals("Grow your fern", model(streak(StreakStatus.NONE, 0)).streak)
    }

    @Test fun waterNeverDividesByZeroOrOverflows() {
        assertEquals("💧 3 of 8 glasses", model(streak(StreakStatus.NONE, 0)).waterLine)
        assertEquals(37, model(streak(StreakStatus.NONE, 0)).waterPercent)
        assertEquals(100, model(streak(StreakStatus.NONE, 0), water = 12).waterPercent)
        assertEquals("a goal of none counts as one", 100, model(streak(StreakStatus.NONE, 0), water = 2, goal = 0).waterPercent)
    }

    @Test fun habitsShowOnlyWhenSomeAreDue() {
        assertEquals("✅ 1 of 3 habits", model(streak(StreakStatus.NONE, 0)).habitsLine)
        assertEquals("✅ All habits done", model(streak(StreakStatus.NONE, 0), done = 3).habitsLine)
        assertNull(model(streak(StreakStatus.NONE, 0), done = 0, due = 0).habitsLine)
    }

    @Test fun beforeOnboardingThereIsNothingToShow() {
        assertFalse(WidgetModel.NOT_READY.ready)
        assertEquals(Dest.HOME, WidgetModel.NOT_READY.dest)
    }

    @Test fun refreshesWhenTheDayTurnsWhenGraceClosesAndInTheEvening() {
        val zone = ZoneId.of("Asia/Yerevan")
        fun next(h: Int, m: Int) = WidgetModel.nextRefresh(LocalDateTime.of(2026, 12, 1, h, m).atZone(zone).toInstant(), zone)
            .atZone(zone).toLocalDateTime().toString()
        assertEquals("2026-12-01T04:00", next(0, 30))
        assertEquals("2026-12-01T12:00", next(4, 0))
        assertEquals("2026-12-01T18:00", next(12, 1))
        assertEquals("2026-12-02T04:00", next(22, 15))
    }
}
