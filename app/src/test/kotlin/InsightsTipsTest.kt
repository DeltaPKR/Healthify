package com.healthify.app.insights

import com.healthify.app.analytics.Event
import com.healthify.app.data.db.CheckInEntity
import com.healthify.app.focus.FocusArea
import com.healthify.app.tips.TipInput
import com.healthify.app.tips.Tips
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class InsightsMathTest {

    private val today = LocalDate.of(2026, 11, 10)
    private fun ci(daysAgo: Int, score: Int = 70, steps: Int = 0, sleep: Float = 0f, water: Int = 0) =
        CheckInEntity(date = today.minusDays(daysAgo.toLong()).toString(), wellnessScore = score,
            steps = steps, sleepHours = sleep, waterGlasses = water)

    @Test fun windowIsByDateNotByCount() {
        val all = listOf(ci(0), ci(3), ci(6), ci(7), ci(30))
        assertEquals(3, InsightsMath.window(all, today.minusDays(6), today).size)
        assertEquals(1, InsightsMath.window(all, today.minusDays(13), today.minusDays(7)).size)
    }

    @Test fun emptyWindowHasNoAverages() {
        val s = InsightsMath.stats(emptyList())
        assertEquals(0, s.count)
        assertNull(s.avgScore); assertNull(s.avgSteps); assertNull(s.avgWater); assertNull(s.avgSleep)
    }

    @Test fun unknownStepsAndSleepDontDragAveragesDown() {
        val s = InsightsMath.stats(listOf(ci(0, 80, steps = 8000, sleep = 7f), ci(1, 60, steps = 0, sleep = 0f)))
        assertEquals(70f, s.avgScore!!, 0.001f)
        assertEquals(8000, s.avgSteps)
        assertEquals(7.0, s.avgSleep!!, 0.001)
    }
}

class TipsTest {

    private fun input(
        steps: Int = 0, stepsKnown: Boolean = false, sleep: Float = 0f, sleepKnown: Boolean = false,
        water: Int = 4, hour: Int = 10, focus: Set<FocusArea> = emptySet(), checkIn: CheckInEntity? = null,
    ) = TipInput(steps, stepsKnown, sleep, sleepKnown, 10_000, water, 8, checkIn, focus, hour, dayIndex = 3)

    @Test fun neverClaimsShortSleepWhenSleepIsUnknown() {
        assertFalse("slept under" in Tips.pick(input(sleep = 0f, sleepKnown = false)))
        assertTrue("slept under" in Tips.pick(input(sleep = 5f, sleepKnown = true)))
    }

    @Test fun noStepNaggingInTheMorningOrWithoutASource() {
        assertFalse("step goal" in Tips.pick(input(steps = 500, stepsKnown = true, hour = 9)))
        assertFalse("step goal" in Tips.pick(input(steps = 0, stepsKnown = false, hour = 16)))
        assertTrue("step goal" in Tips.pick(input(steps = 500, stepsKnown = true, hour = 16)))
    }

    @Test fun focusWinsAmongTipsThatApply() {
        val both = input(sleep = 5f, sleepKnown = true, water = 1, hour = 16, focus = setOf(FocusArea.WATER))
        assertTrue(Tips.pick(both).startsWith("💧"))
        assertTrue(Tips.pick(both.copy(focus = emptySet())).startsWith("🌙"))
    }

    @Test fun evergreenTipFollowsFocusOrFallsBack() {
        assertEquals(Tips.DEFAULT, Tips.pick(input(water = 8)))
        assertTrue(Tips.pick(input(water = 8, focus = setOf(FocusArea.STRENGTH))).startsWith("💪"))
    }
}

class AnalyticsEventTest {

    @Test fun streakIsBucketedNotExact() {
        assertEquals("0", Event.streakBucket(0))
        assertEquals("1-2", Event.streakBucket(2))
        assertEquals("3-6", Event.streakBucket(6))
        assertEquals("7-13", Event.streakBucket(7))
        assertEquals("14-29", Event.streakBucket(29))
        assertEquals("30+", Event.streakBucket(400))
    }

    @Test fun eventsCarryOnlyAllowlistedParams() {
        val allowed = mapOf(
            "check_in_complete" to setOf("late", "edit", "streak_bucket"),
            "freeze_used" to setOf("count"),
            "onboarding_complete" to setOf("focus_count", "notifications_on", "health_connected"),
        )
        listOf(
            Event.CheckInComplete(late = true, edit = false, streak = 12),
            Event.FreezeUsed(1),
            Event.OnboardingComplete(2, notificationsOn = true, healthConnected = false),
        ).forEach { e ->
            assertEquals(e.name, allowed.getValue(e.name), e.params.keys)
            assertTrue(e.params.values.all { it is Int || it is Boolean || it is String && it.length <= 8 })
        }
    }
}

class FocusAreaTest {

    @Test fun keysRoundTrip() {
        val set = setOf(FocusArea.WATER, FocusArea.MOOD)
        assertEquals(set, FocusArea.parse(FocusArea.store(set)))
    }

    @Test fun readsTheOldOnboardingLabels() {
        val parsed = FocusArea.parse("💧 Drink more water,😴 Better sleep,🧘 Manage stress,💊 Medication reminders")
        assertEquals(setOf(FocusArea.WATER, FocusArea.SLEEP, FocusArea.MOOD), parsed)
        assertTrue(FocusArea.parse("💊 Medication reminders,❤️ Heart health").isEmpty())
        assertTrue(FocusArea.parse("").isEmpty())
        assertTrue(FocusArea.parse(null).isEmpty())
    }
}
