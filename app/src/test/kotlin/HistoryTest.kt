package com.healthify.app.history

import com.healthify.app.data.db.CheckInEntity
import com.healthify.app.data.db.DayEntryEntity
import com.healthify.app.data.db.HabitEntity
import com.healthify.app.data.db.UserEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class HistoryTest {

    private val today = LocalDate.of(2026, 12, 1)
    private val user = UserEntity(sleepGoalHours = 8f, stepGoal = 8_000, waterGoalGlasses = 8)
    private fun d(ago: Int): LocalDate = today.minusDays(ago.toLong())

    private fun day(ago: Int, mood: Int, sleep: Float = 0f, steps: Int = 0, water: Int = 0, score: Int = 50) =
        d(ago) to CheckInEntity(date = d(ago).toString(), moodScore = mood, sleepHours = sleep, steps = steps, waterGlasses = water, wellnessScore = score)

    private fun span(vararg days: Pair<LocalDate, CheckInEntity>) = Span(d(89), today, checkIns = mapOf(*days))

    // ── Patterns ─────────────────────────────────────────────────────────

    /** Twenty days: good sleep and a good mood on the even ones. */
    private val sleepy = span(*(0 until 20).map { day(it, if (it % 2 == 0) 4 else 2, if (it % 2 == 0) 8.5f else 6f) }.toTypedArray())

    @Test fun findsWhatGoesWithBetterDays() {
        val p = Patterns.find(sleepy, user).single()
        assertEquals("Sleeping 8 h or more", p.label)
        assertEquals(5f, p.withAvg, 0.01f)
        assertEquals(3f, p.withoutAvg, 0.01f)
        assertEquals(10 to 10, p.withDays to p.withoutDays)
        assertTrue(p.delta > 0)
    }

    @Test fun saysNothingWithTooFewDays() {
        val few = sleepy.copy(checkIns = sleepy.checkIns.filterKeys { it.isAfter(d(13)) })
        assertEquals(13, few.checkIns.size)
        assertTrue(Patterns.find(few, user).isEmpty())
    }

    @Test fun saysNothingWhenOneSideIsTooSmall() {
        val lopsided = span(*(0 until 20).map { day(it, if (it < 4) 4 else 2, if (it < 4) 8.5f else 6f) }.toTypedArray())
        assertTrue(Patterns.find(lopsided, user).isEmpty())
    }

    @Test fun saysNothingAboutSmallDifferences() {
        // One day in ten differs: 0.2 apart.
        val flat = span(*(0 until 20).map { day(it, if (it == 0 || it == 2) 3 else 2, if (it % 2 == 0) 8.5f else 6f) }.toTypedArray())
        assertTrue(Patterns.find(flat, user).none { it.label.startsWith("Sleeping") })
    }

    @Test fun unknownSleepAndStepsTakeNoSide() {
        val days = (0 until 20).map { day(it, if (it < 10) 4 else 2, sleep = if (it < 10) 8.5f else 0f) }
        assertTrue("no nights under the goal to compare with", Patterns.find(span(*days.toTypedArray()), user).isEmpty())
    }

    @Test fun theScoreIsNeverTheOutcome() {
        // Same mood throughout, wildly different scores.
        val days = (0 until 20).map { day(it, 2, if (it % 2 == 0) 8.5f else 5f, score = if (it % 2 == 0) 95 else 20) }
        assertTrue(Patterns.find(span(*days.toTypedArray()), user).isEmpty())
    }

    @Test fun tagsCountOnlyOnTaggedDaysAndIgnoreCase() {
        val days = (0 until 24).map { day(it, if (it < 6) 4 else 1) }
        val entries = buildMap {
            (0 until 6).forEach { put(d(it), DayEntryEntity(d(it).toString(), tags = if (it % 2 == 0) "c:Piano" else "c:piano")) }
            (6 until 12).forEach { put(d(it), DayEntryEntity(d(it).toString(), tags = "work")) }
            // Untagged days say nothing about tags.
        }
        val found = Patterns.find(span(*days.toTypedArray()).copy(entries = entries), user)
        val piano = found.single { it.label.equals("piano", ignoreCase = true) }
        assertEquals(6 to 6, piano.withDays to piano.withoutDays)
        assertEquals(3f, piano.delta, 0.01f)
        val work = found.single { it.label == "Work" }
        assertTrue("and the other way round", work.delta < 0)
    }

    @Test fun habitsCountOnTheDaysTheyWereDue() {
        val h = HabitEntity(id = 7, name = "Read", emoji = "📖", color = "sky", createdOn = d(11).toString())
        val days = (0 until 20).map { day(it, if (it < 6) 4 else 2) }
        val span = span(*days.toTypedArray()).copy(habits = listOf(h), habitCounts = mapOf(7L to (0 until 6).associate { d(it) to 1 }))
        val p = Patterns.find(span, user).single()
        assertEquals("Read", p.label)
        assertEquals(6 to 6, p.withDays to p.withoutDays)
    }

    @Test fun movingIsJudgedOnEveryDay() {
        val days = (0 until 20).map { day(it, if (it < 8) 4 else 2) }
        val p = Patterns.find(span(*days.toTypedArray()).copy(activeMin = (0 until 8).associate { d(it) to 25 }), user).single()
        assertEquals("Moving 10 minutes or more", p.label)
        assertEquals(8 to 12, p.withDays to p.withoutDays)
    }

    @Test fun keepsTheStrongestFive() {
        val days = (0 until 40).map { day(it, if (it < 20) 4 else 1) }
        val entries = (0 until 40).associate { d(it) to DayEntryEntity(d(it).toString(), tags = if (it < 20) "a|b|c|d" else "e|f|g|h") }
        assertEquals(Patterns.MAX, Patterns.find(span(*days.toTypedArray()).copy(entries = entries), user).size)
    }

    // ── Sums ─────────────────────────────────────────────────────────────

    @Test fun statsCoverOnlyTheAskedDaysAndNoFuture() {
        val span = span(day(0, 4, 8f, 9_000, 8, 90), day(1, 2, 0f, 0, 4, 50), day(40, 0, 5f, 100, 1, 10))
            .copy(water = mapOf(d(0) to 8, d(1) to 4, d(40) to 1), activeMin = mapOf(d(1) to 30), workouts = mapOf(d(1) to 2))
        val s = HistoryMath.stats(span, LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 31), today)
        assertEquals(2, s.days)
        assertEquals(2, s.checkIns)
        assertEquals(70f, s.avgScore!!, 0.01f)
        assertEquals("moods count from 1", 4f, s.avgMood!!, 0.01f)
        assertEquals("unknown sleep isn't zero", 8f, s.avgSleep!!, 0.01f)
        assertEquals(9_000, s.avgSteps)
        assertEquals(12, s.glasses)
        assertEquals(30 to 2, s.activeMin to s.workouts)
        assertEquals(listOf(0, 0, 1, 0, 1), s.moods)
    }

    @Test fun anEmptyStretchHasNoAverages() {
        val s = HistoryMath.stats(Span(today, today), today, today, today)
        assertNull(s.avgScore); assertNull(s.avgMood); assertNull(s.avgSleep); assertNull(s.avgSteps)
        assertEquals(0, s.longestRun)
        assertEquals("a month that hasn't started", 0, HistoryMath.stats(Span(today, today), today.plusDays(1), today.plusDays(9), today).days)
    }

    @Test fun tagsAndNotesAreCounted() {
        val entries = mapOf(
            d(0) to DayEntryEntity(d(0).toString(), note = "Hi", tags = "work|calm"),
            d(1) to DayEntryEntity(d(1).toString(), tags = "work"),
        )
        val s = HistoryMath.stats(Span(d(5), today, entries = entries), d(5), today, today)
        assertEquals(listOf("work" to 2, "calm" to 1), s.tags)
        assertEquals(1, s.notes)
    }

    @Test fun habitDaysAreCountedWhereDue() {
        val h = HabitEntity(id = 1, name = "Read", emoji = "📖", color = "sky", target = 2, createdOn = d(3).toString())
        val s = HistoryMath.stats(
            Span(d(9), today, habits = listOf(h), habitCounts = mapOf(1L to mapOf(d(0) to 2, d(1) to 1, d(2) to 3))), d(9), today, today
        )
        assertEquals(2 to 4, s.habitsDone to s.habitsDue)
    }

    @Test fun longestRunIsConsecutiveDays() {
        assertEquals(3, HistoryMath.longestRun(setOf(d(0), d(1), d(4), d(5), d(6), d(9))))
        assertEquals(0, HistoryMath.longestRun(emptySet()))
    }

    @Test fun monthsWithoutCheckInsHaveNoAverage() {
        val m = HistoryMath.monthlyScores(span(day(0, 3, score = 80), day(1, 3, score = 40), day(2, 3, score = 60)), 2026)
        assertEquals(12, m.size)
        assertEquals(80f, m[11]!!, 0.01f)
        assertEquals(50f, m[10]!!, 0.01f)
        assertNull(m[0])
    }

    @Test fun everyScoreHasAStep() {
        assertEquals(listOf(0, 0, 1, 2, 3, 4, 4), listOf(0, 39, 40, 55, 70, 85, 100).map(HistoryMath::scoreStep))
    }

    // ── Journal ──────────────────────────────────────────────────────────

    private val items = listOf(
        JournalItem(d(0), "Long walk by the river", setOf("outdoors", "c:Piano"), 4),
        JournalItem(d(1), "", setOf("work"), 2),
        JournalItem(d(2), "River again", setOf("c:piano"), null),
    )

    @Test fun searchNeedsEveryWordInTheNoteOrATag() {
        assertEquals(listOf(d(0), d(2)), JournalSearch.filter(items, " RIVER ", null).map { it.date })
        assertEquals(listOf(d(0)), JournalSearch.filter(items, "river walk", null).map { it.date })
        assertEquals("by a tag's name", listOf(d(1)), JournalSearch.filter(items, "work", null).map { it.date })
        assertEquals(3, JournalSearch.filter(items, "  ", null).size)
    }

    @Test fun tagFilterIgnoresCaseAndJoinsSearch() {
        assertEquals(listOf(d(0), d(2)), JournalSearch.filter(items, "", "c:Piano").map { it.date })
        assertEquals(listOf(d(0)), JournalSearch.filter(items, "walk", "c:Piano").map { it.date })
    }

    @Test fun tagsComeMostUsedFirst() {
        assertEquals(listOf("c:piano", "outdoors", "work"), JournalSearch.tags(items).map { it.lowercase() })
    }
}
