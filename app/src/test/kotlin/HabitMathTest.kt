package com.healthify.app.habits

import com.healthify.app.data.db.HabitEntity
import com.healthify.app.data.db.ReminderKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class HabitMathTest {

    private val today = LocalDate.of(2026, 12, 1)   // a Tuesday
    private fun d(ago: Long): LocalDate = today.minusDays(ago)
    private fun habit(days: String = "1,2,3,4,5,6,7", target: Int = 1, created: Long = 60, archived: LocalDate? = null) =
        HabitEntity(id = 1, name = "Read", emoji = "📖", color = "sky", days = days, target = target,
            createdOn = d(created).toString(), archivedOn = archived?.toString())
    private fun done(vararg ago: Long, count: Int = 1) = ago.associate { d(it) to count }

    @Test fun dueOnItsDaysFromItsFirstDayUntilArchived() {
        val weekdays = habit(days = "1,2,3,4,5")
        assertTrue(HabitMath.isDue(weekdays, today))
        assertFalse("Sunday", HabitMath.isDue(weekdays, d(2)))
        val fresh = habit(created = 3)
        assertTrue(HabitMath.isDue(fresh, d(3)))
        assertFalse(HabitMath.isDue(fresh, d(4)))
        val gone = habit(archived = d(5))
        assertTrue(HabitMath.isDue(gone, d(6)))
        assertFalse(HabitMath.isDue(gone, d(5)))
    }

    @Test fun aTapCountsUpAndFromDoneStartsOver() {
        val once = habit()
        assertEquals(1, HabitMath.nextCount(once, 0))
        assertEquals(0, HabitMath.nextCount(once, 1))
        val thrice = habit(target = 3)
        assertEquals(listOf(1, 2, 3, 0), (0..3).map { HabitMath.nextCount(thrice, it) })
        assertEquals("target was lowered later", 0, HabitMath.nextCount(thrice, 5))
    }

    @Test fun todayIsNotAMissUntilItsOver() {
        val s = HabitMath.stats(habit(), done(1, 2, 3), today)
        assertEquals(3, s.current)
        val withToday = HabitMath.stats(habit(), done(0, 1, 2, 3), today)
        assertEquals(4, withToday.current)
        assertEquals(0, HabitMath.stats(habit(), done(2, 3), today).current)
    }

    @Test fun daysItIsntDueDontBreakTheRun() {
        // Weekdays only: Fri, (Sat, Sun,) Mon, Tue.
        val s = HabitMath.stats(habit(days = "1,2,3,4,5"), done(0, 1, 4), today)
        assertEquals(3, s.current)
    }

    @Test fun halfACountIsNotDone() {
        val h = habit(target = 2)
        val s = HabitMath.stats(h, done(0, 1, count = 1) + done(2, 3, count = 2), today)
        assertEquals(0, s.current)
        assertEquals(2, s.best)
        assertEquals(2, s.total)
    }

    @Test fun bestRunIsRemembered() {
        val s = HabitMath.stats(habit(), done(20, 21, 22, 23, 1, 2), today)
        assertEquals(2, s.current)
        assertEquals(4, s.best)
        assertEquals(6, s.total)
    }

    @Test fun rateIsOverDueDaysOnly() {
        assertEquals(100, HabitMath.stats(habit(created = 4), done(0, 1, 2, 3, 4), today).rate30)
        // Today not done yet doesn't count against it.
        assertEquals(100, HabitMath.stats(habit(created = 4), done(1, 2, 3, 4), today).rate30)
        assertEquals(50, HabitMath.stats(habit(created = 4), done(1, 2), today).rate30)
        assertNull("created today, nothing to judge yet", HabitMath.stats(habit(created = 0), emptyMap(), today).rate30)
    }

    @Test fun weekEndsOnTheDayAsked() {
        val w = HabitMath.week(habit(created = 2), today, done(0, 1))
        assertEquals(7, w.size)
        assertEquals(today, w.last().date)
        assertEquals(listOf(false, false, false, false, true, true, true), w.map { it.due })
        assertEquals(2, w.count { it.done })
    }

    @Test fun storedDaysRoundTripAndIgnoreRubbish() {
        assertEquals(setOf(1, 3, 7), HabitMath.days("7, 1,3,x,9"))
        assertEquals("1,3,7", HabitMath.store(setOf(7, 1, 3)))
    }

    @Test fun schedules() {
        assertEquals("Every day", HabitMath.schedule(habit()))
        assertEquals("Weekdays", HabitMath.schedule(habit(days = "1,2,3,4,5")))
        assertEquals("3 days a week · 2× a day", HabitMath.schedule(habit(days = "1,3,5", target = 2)))
        assertEquals("Once a week", HabitMath.schedule(habit(days = "6")))
    }

    @Test fun aHabitsReminderCarriesItsId() {
        val kind = ReminderKind.habit("abc")
        assertEquals("abc", ReminderKind.habitSyncId(kind))
        assertNull(ReminderKind.habitSyncId(ReminderKind.CHECKIN))
        assertNull(ReminderKind.habitSyncId(""))
    }

    @Test fun templatesFitTheirLimits() {
        assertTrue(HabitMath.TEMPLATES.all { it.name.length <= HabitMath.MAX_NAME && it.target in 1..HabitMath.MAX_TARGET })
        assertTrue(HabitMath.TEMPLATES.all { it.emoji in HabitMath.EMOJI })
        assertEquals(HabitMath.EMOJI.size, HabitMath.EMOJI.toSet().size)
    }
}
