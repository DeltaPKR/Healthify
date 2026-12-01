package com.healthify.app.ui.checkin

import com.healthify.app.journal.DayTags
import com.healthify.app.journal.Tag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CheckInFlowTest {

    private val all = CheckInFlow.questions(askSleep = true, askSteps = true)

    @Test fun healthConnectAnswersDropTheirQuestions() {
        assertEquals(Question.entries, all)
        val short = CheckInFlow.questions(askSleep = false, askSteps = false)
        assertFalse(Question.SLEEP in short)
        assertFalse(Question.STEPS in short)
        assertEquals(Question.SUMMARY, short.last())
    }

    @Test fun aQuestionThatDropsOutResolvesToTheNextOne() {
        val noSleep = CheckInFlow.questions(askSleep = false, askSteps = true)
        assertEquals(Question.RATING, noSleep[CheckInFlow.indexOf(noSleep, Question.SLEEP)])
        val noSteps = CheckInFlow.questions(askSleep = true, askSteps = false)
        assertEquals(Question.NOTE, noSteps[CheckInFlow.indexOf(noSteps, Question.STEPS)])
    }

    @Test fun nextWalksToTheSummaryAndStays() {
        var q = Question.MOOD
        val seen = mutableListOf(q)
        while (q != Question.SUMMARY) { q = CheckInFlow.next(all, q, fromSummary = false); seen += q }
        assertEquals(all, seen)
        assertEquals(Question.SUMMARY, CheckInFlow.next(all, Question.SUMMARY, fromSummary = false))
    }

    @Test fun anAnswerOpenedFromTheSummaryGoesBackToIt() {
        assertEquals(Question.SUMMARY, CheckInFlow.next(all, Question.MOOD, fromSummary = true))
        assertEquals(Question.SUMMARY, CheckInFlow.back(all, Question.FOOD, fromSummary = true, editing = false))
    }

    @Test fun backLeavesFromTheFirstQuestionAndFromAnEditsSummary() {
        assertNull(CheckInFlow.back(all, Question.MOOD, fromSummary = false, editing = false))
        assertEquals(Question.MOOD, CheckInFlow.back(all, Question.WATER, fromSummary = false, editing = false))
        assertEquals(Question.NOTE, CheckInFlow.back(all, Question.SUMMARY, fromSummary = false, editing = false))
        assertNull(CheckInFlow.back(all, Question.SUMMARY, fromSummary = false, editing = true))
    }
}

class CheckInFormTest {

    private fun filled() = CheckInForm().apply {
        mood = 3; water = 6; loggedWater = 4; food = "well"; sleep = 7.5f; sleepTyped = true
        rating = 4; steps = 8200; note = "Long | walk"; tags = linkedSetOf("outdoors", "c:Piano")
        loggedMeals = 2; editing = true; question = Question.NOTE; fromSummary = true; prefilled = true; done = true
    }

    @Test fun everythingSurvivesSaveAndRestore() {
        val back = CheckInForm.restore(filled().save())
        assertEquals(filled().save(), back.save())
        assertEquals("Long | walk", back.note)
        assertEquals(setOf("outdoors", "c:Piano"), back.tags)
        assertEquals(Question.NOTE, back.question)
    }

    @Test fun glassesLoggedElsewhereMoveTheAnswerWithThem() {
        val f = CheckInForm().apply { loggedWater = 4; water = 6 }
        val before = f.answers()
        f.rebaseWater(5)
        assertEquals(7, f.water)
        assertEquals(5, f.loggedWater)
        assertEquals("the user's own change is the same", before, f.answers())
        f.rebaseWater(0)
        assertEquals(2, f.water)
    }

    @Test fun answersTellWhetherAnythingChanged() {
        val f = filled()
        val before = f.answers()
        f.question = Question.MOOD
        assertEquals(before, f.answers())
        f.rating = 5
        assertNotEquals(before, f.answers())
    }

    @Test fun draftsAreKeptPerDayUntilCleared() {
        CheckInDrafts.keep("2026-12-01", filled())
        assertNull(CheckInDrafts.take("2026-12-02"))
        val back = CheckInDrafts.take("2026-12-01")!!
        assertTrue(back.resumed)
        assertEquals(3, back.mood)
        CheckInDrafts.clear("2026-12-02")
        assertTrue(CheckInDrafts.take("2026-12-01") != null)
        CheckInDrafts.clear("2026-12-01")
        assertNull(CheckInDrafts.take("2026-12-01"))
    }

    @Test fun wordsFollowTheDay() {
        val today = LocalDate.of(2026, 12, 1)
        val words = DayWords(today, today)
        assertNull(words.banner(editing = false))
        assertEquals("Editing today's check-in", words.banner(editing = true))
        val late = DayWords(today.minusDays(1), today)
        assertEquals("Checking in for yesterday", late.banner(editing = false))
        assertEquals("How did you feel yesterday?", late.mood)
        val past = DayWords(LocalDate.of(2026, 11, 24), today)
        assertEquals("Editing Tuesday's check-in", past.banner(editing = true))
        assertEquals("How did you feel on Tuesday?", past.mood)
        assertEquals("Rate Tuesday", past.rate)
    }
}

class DayTagsTest {

    @Test fun storedTagsRoundTripInOrder() {
        val tags = linkedSetOf("work", "c:Piano", "outdoors")
        assertEquals(tags.toList(), DayTags.parse(DayTags.store(tags)).toList())
        assertTrue(DayTags.parse("").isEmpty())
        assertTrue(DayTags.parse(null).isEmpty())
        assertTrue(DayTags.parse("||c:|").isEmpty())
    }

    @Test fun aTypedLabelBecomesOneCleanTag() {
        assertEquals("c:Piano lesson", DayTags.custom("  piano   lesson "))
        assertEquals("c:A b", DayTags.custom("a|b"))
        assertNull(DayTags.custom("  | "))
        assertEquals(DayTags.MAX_LABEL, DayTags.label(DayTags.custom("x".repeat(60))!!).length)
    }

    @Test fun typingABuiltInNameUsesTheBuiltInTag() {
        assertEquals(Tag.OUTDOORS.key, DayTags.custom("outdoors"))
        assertEquals(Tag.LATE_NIGHT.key, DayTags.custom("Late Night"))
    }

    @Test fun ownTagsAreLearnedMostUsedFirst() {
        val days = listOf("work|c:Piano", "c:Garden", "c:piano|outdoors")
        assertEquals(listOf("c:Piano", "c:Garden"), DayTags.customIn(days))
    }

    @Test fun aFullDayTakesNoMore() {
        var tags = emptySet<String>()
        repeat(DayTags.MAX_PER_DAY) { tags = DayTags.toggle(tags, "c:T$it") }
        assertEquals(tags, DayTags.toggle(tags, "c:One more"))
        assertEquals(DayTags.MAX_PER_DAY - 1, DayTags.toggle(tags, "c:T0").size)
    }

    @Test fun builtInKeysAreUniqueAndStorable() {
        assertEquals(Tag.entries.size, Tag.entries.map { it.key }.toSet().size)
        assertTrue(Tag.entries.none { '|' in it.key || it.key.startsWith("c:") })
        assertTrue(Tag.entries.all { it.label.length <= DayTags.MAX_LABEL })
    }
}
