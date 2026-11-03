package com.healthify.app.streak

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class StreakMathTest {

    private val today = LocalDate.of(2026, 11, 10)

    /** [offset] days from today: d(0) = today, d(-1) = yesterday. */
    private fun d(offset: Int): LocalDate = today.plusDays(offset.toLong())
    private fun days(range: IntRange) = range.map { d(it) }.toSet()
    private fun days(vararg offsets: Int) = offsets.map { d(it) }.toSet()

    private fun replay(
        checkIns: Set<LocalDate>,
        seed: StreakSeed? = null,
        longest: Int = 0,
        grace: Boolean = false,
    ) = StreakMath.replay(StreakHistory(checkIns, seed, longest), today, grace)

    @Test fun neverCheckedIn() {
        val s = replay(emptySet())
        assertEquals(StreakStatus.NONE, s.status)
        assertEquals(0, s.current)
        assertNull(s.lastCheckIn)
    }

    @Test fun consecutiveDaysThroughToday() {
        val s = replay(days(-4..0))
        assertEquals(StreakStatus.DONE_TODAY, s.status)
        assertEquals(5, s.current)
        assertEquals(5, s.longest)
    }

    @Test fun consecutiveThroughYesterdayIsPending() {
        val s = replay(days(-4..-1))
        assertEquals(StreakStatus.PENDING, s.status)
        assertEquals(4, s.current)
        assertTrue(s.alive)
    }

    @Test fun gapWithoutFreezesStartsOver() {
        val s = replay(days(-5, -4, -2, -1, 0))
        assertEquals(3, s.current)
        assertEquals(3, s.longest)
        assertTrue(s.bridged.isEmpty())
    }

    @Test fun reSavingTodayChangesNothing() {
        val once = replay(days(-3..0))
        val twice = replay(days(-3..0) + d(0))
        assertEquals(once, twice)
    }

    @Test fun freezeBridgesAGapWithoutCounting() {
        val s = replay(days(-9..-3) + days(-1, 0))   // 7 days, miss -2, then 2 more
        assertEquals(StreakStatus.DONE_TODAY, s.status)
        assertEquals(9, s.current)
        assertEquals(0, s.freezes)
        assertEquals(listOf(d(-2)), s.bridged)
    }

    @Test fun twoFreezesCoverATwoDayGap() {
        val s = replay(days(-17..-4) + days(-1, 0))  // 14 days earns 2
        assertEquals(16, s.current)
        assertEquals(0, s.freezes)
        assertEquals(listOf(d(-3), d(-2)), s.bridged)
    }

    @Test fun tooFewFreezesBreakTheRunAndSpendNothing() {
        val s = replay(days(-10..-4) + days(-1, 0))  // 7 days earns 1, gap of 2
        assertEquals(2, s.current)
        assertEquals(1, s.freezes)
        assertEquals(7, s.longest)
        assertTrue(s.bridged.isEmpty())
    }

    @Test fun graceBeforeNoonKeepsTheStreak() {
        val s = replay(days(-6..-2), grace = true)
        assertEquals(StreakStatus.GRACE, s.status)
        assertEquals(5, s.current)
        assertEquals(d(-1), s.graceDay)
    }

    @Test fun graceCheckInForYesterdayContinuesTheRun() {
        val s = replay(days(-6..-2) + d(-1), grace = true)
        assertEquals(StreakStatus.PENDING, s.status)
        assertEquals(6, s.current)
        assertNull(s.graceDay)
    }

    @Test fun afterNoonAMissedYesterdayBreaksWithoutFreezes() {
        val s = replay(days(-6..-2), grace = false)
        assertEquals(StreakStatus.BROKEN, s.status)
        assertEquals(0, s.current)
        assertEquals(5, s.lostStreak)
        assertEquals(d(-1), s.lostOn)
        assertEquals(5, s.longest)
    }

    @Test fun afterNoonAFreezeIsProvisionallySpent() {
        val s = replay(days(-8..-2), grace = false)  // 7 days earns 1
        assertEquals(StreakStatus.PENDING, s.status)
        assertEquals(7, s.current)
        assertEquals(0, s.freezes)
        assertEquals(listOf(d(-1)), s.bridged)
    }

    @Test fun graceDayIsOfferedEvenWhenTheRunIsAlreadyLost() {
        val s = replay(days(-9..-6), grace = true)
        assertEquals(StreakStatus.BROKEN, s.status)
        assertEquals(d(-1), s.graceDay)
    }

    @Test fun freezesAreEarnedEverySevenDaysAndCappedAtTwo() {
        assertEquals(1, replay(days(-6..0)).freezes)
        assertEquals(1, replay(days(-12..0)).freezes)
        assertEquals(2, replay(days(-13..0)).freezes)
        assertEquals(2, replay(days(-20..0)).freezes)
    }

    @Test fun seedFromTheOldCounterIsHonouredAndExtended() {
        val s = replay(days(-1, 0), seed = StreakSeed(d(-1), 40))
        assertEquals(StreakStatus.DONE_TODAY, s.status)
        assertEquals(41, s.current)
        assertEquals(2, s.freezes)
        assertEquals(41, s.longest)
    }

    @Test fun seedOnAMultipleOfSevenDoesNotEarnTwice() {
        val s = replay(days(-1), seed = StreakSeed(d(-1), 7))
        assertEquals(7, s.current)
        assertEquals(1, s.freezes)
    }

    @Test fun historyBeforeTheSeedIsSummarisedByIt() {
        val s = replay(days(-30..-1), seed = StreakSeed(d(-1), 30))
        assertEquals(StreakStatus.PENDING, s.status)
        assertEquals(30, s.current)
    }

    @Test fun seedSurvivesMissedDaysBeforeTheUpgradeWithFreezes() {
        // 1.4.2 said 14 on d(-3); the user missed d(-2) and d(-1).
        val s = replay(days(-3), seed = StreakSeed(d(-3), 14), grace = false)
        assertEquals(StreakStatus.PENDING, s.status)
        assertEquals(14, s.current)
        assertEquals(0, s.freezes)
    }

    @Test fun storedLongestNeverGoesDown() {
        assertEquals(50, replay(days(-2..0), longest = 50).longest)
    }

    @Test fun futureDatesAreIgnored() {
        val s = replay(days(-2..0) + days(1, 2))
        assertEquals(StreakStatus.DONE_TODAY, s.status)
        assertEquals(3, s.current)
    }

    @Test fun seedInTheFutureIsIgnored() {
        val s = replay(days(-2..0), seed = StreakSeed(d(5), 99))
        assertEquals(3, s.current)
    }

    @Test fun travellingEastSkipsADayAFreezeCovers() {
        val s = replay(days(-13..-2) + d(0))  // 12 days earns 1, d(-1) skipped
        assertEquals(13, s.current)
        assertEquals(listOf(d(-1)), s.bridged)
    }

    @Test fun lostStreakRemembersTheRun() {
        val s = replay(days(-10..-5))
        assertEquals(StreakStatus.BROKEN, s.status)
        assertEquals(6, s.lostStreak)
        assertEquals(d(-4), s.lostOn)
        assertFalse(s.alive)
    }

    @Test fun milestones() {
        listOf(3, 7, 14, 21, 30, 60, 90, 100, 365).forEach { assertTrue(StreakMath.isMilestone(it)) }
        listOf(0, 1, 2, 8, 50, 364).forEach { assertFalse(StreakMath.isMilestone(it)) }
    }
}
