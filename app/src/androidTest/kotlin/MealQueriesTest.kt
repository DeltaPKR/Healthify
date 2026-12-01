package com.healthify.app.data.repository

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.healthify.app.data.db.AppDatabase
import com.healthify.app.data.db.CheckInEntity
import com.healthify.app.data.db.MealEntryEntity
import com.healthify.app.data.db.UserEntity
import com.healthify.app.logs.LogSource
import com.healthify.app.logs.MealType
import com.healthify.app.score.HealthScore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Logging again, copying a slot, undo, and what's typed in by hand. */
@RunWith(AndroidJUnit4::class)
class MealQueriesTest {

    private lateinit var db: AppDatabase
    private lateinit var logs: LogRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, AppDatabase::class.java
        ).build()
        logs = LogRepository(db, CoroutineScope(Job().apply { cancel() }))
        runBlocking { db.userDao().upsert(UserEntity(waterGoalGlasses = 8, stepGoal = 8_000, sleepGoalHours = 8f)) }
    }

    @After fun tearDown() = db.close()

    private suspend fun log(date: String, type: MealType, name: String, quality: String = "well", food: Long? = null, grams: Float? = null) =
        logs.saveMeal(MealEntryEntity(date = date, mealType = type.key, name = name, quality = quality, foodItemId = food, grams = grams))

    @Test fun recentListsEachFoodOnceAsItWasLastLogged() = runBlocking {
        log("2026-11-01", MealType.LUNCH, "Soup")
        log("2026-11-02", MealType.LUNCH, "soup", quality = "ok")
        log("2026-11-02", MealType.DINNER, "Yogurt", food = 7, grams = 150f)
        log("2026-11-03", MealType.SNACK, "Yogurt, plain", food = 7, grams = 200f)
        log("2026-11-03", MealType.SNACK, "")                         // unnamed: nothing to repeat
        log("2026-11-03", MealType.LUNCH, "Skipped it", quality = "skip")

        val recent = db.mealDao().recentDistinctFlow(10).first()
        assertEquals(listOf("Yogurt, plain", "soup"), recent.map { it.name })
        assertEquals(200f, recent.first().grams!!, 0.001f)
        assertEquals("ok", recent.last().quality)
        assertEquals(200f, logs.lastMealOf(7)!!.grams!!, 0.001f)
        assertNull(logs.lastMealOf(8))
    }

    @Test fun usualIsTheSlotsMostLogged() = runBlocking {
        repeat(3) { log("2026-11-0${it + 1}", MealType.BREAKFAST, "Oatmeal") }
        repeat(2) { log("2026-11-0${it + 4}", MealType.BREAKFAST, "Eggs") }
        log("2026-11-06", MealType.BREAKFAST, "Pancakes")
        log("2026-11-06", MealType.LUNCH, "Soup")
        assertEquals(listOf("Oatmeal", "Eggs"), db.mealDao().usualFor("breakfast", "2026-11-01", 2).map { it.name })
        assertEquals(listOf("Pancakes"), db.mealDao().usualFor("breakfast", "2026-11-06", 5).map { it.name })
    }

    @Test fun lastSlotIsTheMostRecentDayThatHasIt() = runBlocking {
        log("2026-11-01", MealType.LUNCH, "Soup")
        log("2026-11-03", MealType.LUNCH, "Pasta")
        log("2026-11-03", MealType.LUNCH, "Salad")
        log("2026-11-04", MealType.LUNCH, "Skipped", quality = "skip")
        assertEquals(listOf("Pasta", "Salad"), logs.lastSlot(MealType.LUNCH, "2026-11-05").map { it.name })
        assertEquals(listOf("Soup"), logs.lastSlot(MealType.LUNCH, "2026-11-03").map { it.name })
        assertTrue(logs.lastSlot(MealType.DINNER, "2026-11-05").isEmpty())
        assertTrue("more than two weeks ago is too long ago", logs.lastSlot(MealType.LUNCH, "2026-11-30").isEmpty())

        val copied = logs.copyMeals(logs.lastSlot(MealType.LUNCH, "2026-11-05"), MealType.LUNCH, "2026-11-05")
        val day = logs.mealsFor("2026-11-05")
        assertEquals(listOf("Pasta", "Salad"), day.map { it.name })
        assertEquals("copies add no new kinds of meal", 3, db.mealDao().recentDistinctFlow(50).first().size)
        copied.forEach { logs.deleteMeal(it) }
        assertTrue(logs.mealsFor("2026-11-05").isEmpty())
        assertEquals(2, logs.mealsFor("2026-11-03").size)
    }

    @Test fun aDeletedMealComesBackTheSame() = runBlocking {
        val meal = log("2026-11-01", MealType.LUNCH, "Soup")
        logs.deleteMeal(meal)
        logs.restoreMeal(meal)
        val back = logs.mealsFor("2026-11-01").single()
        assertEquals(meal.syncId, back.syncId)
        assertEquals(meal.loggedAt, back.loggedAt)
    }

    @Test fun aRemovedGlassComesBackAtItsOwnTime() = runBlocking {
        val day = "2026-11-01"
        logs.changeWater(1, LogSource.HOME, day)
        logs.changeWater(2, LogSource.NOTIFICATION, day)
        val first = db.waterLogDao().forDateNewestFirst(day).last()
        assertEquals(2, logs.removeWaterLog(first))
        assertEquals(3, logs.restoreWaterLog(first))
        val back = db.waterLogDao().forDateNewestFirst(day).first { it.glasses == 1 }
        assertEquals(first.loggedAt, back.loggedAt)
        assertEquals(LogSource.HOME, back.source)
    }

    @Test fun typedSleepAndStepsMirrorIntoTheCheckIn() = runBlocking {
        val day = "2026-11-01"
        logs.setTyped(day, sleep = 7.5f)
        assertEquals(7.5f, logs.entry(day)!!.sleepHours!!, 0.001f)
        assertNull("no check-in is created", db.checkInDao().getCheckInForDate(day))

        val user = db.userDao().getUserOnce()
        db.checkInDao().upsert(CheckInEntity(date = day, moodScore = 3, dayRating = 4, sleepHours = 7.5f, foodQuality = "ok"))
        logs.setTyped(day, steps = 8_000)
        val ci = db.checkInDao().getCheckInForDate(day)!!
        assertEquals(8_000, ci.steps)
        assertEquals(7.5f, ci.sleepHours, 0.001f)
        assertEquals(HealthScore.of(ci, user), ci.wellnessScore)

        // Zero clears; an entry with nothing left in it goes away.
        logs.setTyped(day, sleep = 0f, steps = 0)
        assertNull(logs.entry(day))
        assertEquals(0, db.checkInDao().getCheckInForDate(day)!!.steps)
    }

    @Test fun notesAndTypedValuesShareADayWithoutLosingEachOther() = runBlocking {
        val day = "2026-11-01"
        logs.setTyped(day, sleep = 8f)
        logs.setNote(day, "  Long walk ", setOf("outdoors", "c:Piano"))
        val e = logs.entry(day)!!
        assertEquals("Long walk", e.note)
        assertEquals("outdoors|c:Piano", e.tags)
        assertEquals(8f, e.sleepHours!!, 0.001f)
        logs.setNote(day, "", emptySet())
        assertEquals(8f, logs.entry(day)!!.sleepHours!!, 0.001f)
        logs.setTyped(day, sleep = 0f)
        assertNull(logs.entry(day))
    }
}
