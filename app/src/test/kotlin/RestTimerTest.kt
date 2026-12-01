package com.healthify.app.workout

import com.healthify.app.data.db.SetHistoryRow
import com.healthify.app.data.db.WorkoutSetEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RestTimerTest {

    private val rest = Rest.starting(sessionId = 1, sec = 60, next = "Squat", now = 10_000)

    @Test fun countsDownInWholeSecondsRoundedUp() {
        assertEquals(60, rest.leftSec(10_000))
        assertEquals(60, rest.leftSec(10_001))
        assertEquals(1, rest.leftSec(69_001))
        assertEquals(0, rest.leftSec(70_000))
        assertEquals("never negative", 0, rest.leftSec(99_000))
    }

    @Test fun isOverAtItsEnd() {
        assertFalse(rest.isOver(69_999))
        assertTrue(rest.isOver(70_000))
    }

    @Test fun canBeLengthenedAndShortened() {
        val longer = rest.adjusted(15, now = 20_000)!!
        assertEquals(85_000, longer.endAt)
        assertEquals(75, longer.totalSec)
        val shorter = rest.adjusted(-15, now = 20_000)!!
        assertEquals(55_000, shorter.endAt)
        assertNull("nothing left", rest.adjusted(-15, now = 60_000))
        assertEquals("Squat", longer.next)
    }

    // ── Plan changes during a workout ────────────────────────────────────

    private fun item(key: Int, ex: String, sets: Int = 3, sec: Int? = null) =
        PlanItem(key, ex, sets, if (sec == null) 8 else null, sec, restSec = 90, note = "slow")

    private val plan = listOf(item(0, "squat"), item(1, "row"), item(2, "plank", sets = 2, sec = 45))

    @Test fun exercisesMoveWithinTheList() {
        assertEquals(listOf(1, 0, 2), WorkoutPlan.move(plan, 0, 1).map { it.key })
        assertEquals(listOf(0, 2, 1), WorkoutPlan.move(plan, 2, -1).map { it.key })
        assertEquals("already first", plan, WorkoutPlan.move(plan, 0, -1))
        assertEquals("already last", plan, WorkoutPlan.move(plan, 2, 1))
        assertEquals("not there", plan, WorkoutPlan.move(plan, 9, 1))
    }

    @Test fun swappingKeepsTheTargetsWhenItsDoneTheSameWay() {
        val p = WorkoutPlan.replace(plan, 1, "press", Tracking.WEIGHT, logged = 0)
        assertEquals(listOf(0, 1, 2), p.map { it.key })
        assertEquals(PlanItem(1, "press", 3, 8, null, 90), p[1])
    }

    @Test fun swappingForATimedExerciseTakesItsDefaults() {
        val p = WorkoutPlan.replace(plan, 1, "hold", Tracking.TIME, logged = 0)
        assertTrue(p[1].timed)
        assertEquals("sets and rest stay", 3 to 90, p[1].sets to p[1].restSec)
    }

    @Test fun setsAlreadyDoneStayWithTheOldExercise() {
        val p = WorkoutPlan.replace(plan, 0, "press", Tracking.REPS, logged = 2)
        assertEquals(listOf("squat", "press", "row", "plank"), p.map { it.exerciseId })
        assertEquals(2, p[0].sets)
        assertEquals(1, p[1].sets)
        assertEquals("a key of its own", 3, p[1].key)
        assertEquals("all done: at least one set of the new one", 1, WorkoutPlan.replace(plan, 0, "press", Tracking.REPS, logged = 3)[1].sets)
    }

    @Test fun swappingForItselfChangesNothing() {
        assertEquals(plan, WorkoutPlan.replace(plan, 0, "squat", Tracking.WEIGHT, logged = 1))
        assertEquals(plan, WorkoutPlan.replace(plan, 9, "press", Tracking.WEIGHT, logged = 0))
    }

    @Test fun knowsWhatComesNext() {
        val name: (String) -> String = { it.uppercase() }
        assertEquals("SQUAT, set 2 of 3", WorkoutPlan.upNext(plan, plan[0], 0, name))
        assertEquals("ROW", WorkoutPlan.upNext(plan, plan[0], 2, name))
        assertNull("the last set of the workout", WorkoutPlan.upNext(plan, plan[2], 1, name))
    }

    // ── Progress ─────────────────────────────────────────────────────────

    private fun row(day: String, at: Long, reps: Int? = null, kg: Float? = null, sec: Int? = null, warm: Boolean = false) = SetHistoryRow(
        WorkoutSetEntity(sessionId = at, exerciseId = "x", slot = 0, setIndex = 0, reps = reps, weightKg = kg, durationSec = sec, isWarmup = warm), day, at
    )

    @Test fun progressIsEachDaysBestOldestFirst() {
        val rows = listOf(
            row("2026-11-03", 3, 5, 60f), row("2026-11-03", 3, 8, 55f), row("2026-11-03", 3, 3, 90f, warm = true),
            row("2026-11-01", 1, 5, 50f),
        )
        assertEquals(listOf("2026-11-01" to 50f, "2026-11-03" to 60f), WorkoutMath.progress(rows, Tracking.WEIGHT))
        val est = WorkoutMath.progress(rows, Tracking.WEIGHT, oneRepMax = true)
        assertEquals(60f * (1 + 5 / 30f), est[1].second, 0.01f)
    }

    @Test fun progressFollowsHowTheExerciseIsTracked() {
        assertEquals(listOf("d" to 12f), WorkoutMath.progress(listOf(row("d", 1, 12), row("d", 1, 9)), Tracking.REPS))
        assertEquals(listOf("d" to 75f), WorkoutMath.progress(listOf(row("d", 1, sec = 75), row("d", 1, sec = 60)), Tracking.TIME))
        assertTrue("no weight, no point", WorkoutMath.progress(listOf(row("d", 1, 12)), Tracking.WEIGHT).isEmpty())
    }

    @Test fun durationsReadNaturally() {
        assertEquals(listOf("0 min", "45 min", "2 h", "1 h 20 m", "32 h"), listOf(0, 45, 120, 80, 1_930).map(WorkoutMath::longDuration))
    }
}
