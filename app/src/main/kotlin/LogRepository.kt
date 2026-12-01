package com.healthify.app.data.repository

import androidx.room.withTransaction
import com.healthify.app.data.db.*
import com.healthify.app.firebase.FirebaseSync
import com.healthify.app.health.WorkoutHealthSync
import com.healthify.app.journal.DayTags
import com.healthify.app.logs.ActivityType
import com.healthify.app.logs.LogSource
import com.healthify.app.logs.MealQuality
import com.healthify.app.logs.MealType
import com.healthify.app.score.HealthScore
import com.healthify.app.time.DayClock
import com.healthify.app.time.WellnessDay
import com.healthify.app.workout.WorkoutMath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID

/**
 * All-day logs: water, meals, activities.
 *
 * Water rule: the water log is the source of truth. For any date with a
 * check-in, check_ins.waterGlasses always equals that date's log sum, and
 * the check-in's score is re-computed when it changes. Every write to the
 * log goes through [changeWater] so the two can't drift.
 *
 * Firestore writes are fire-and-forget on [syncScope]: callers include a
 * notification receiver, which must not wait for a network ack.
 */
class LogRepository(
    private val db: AppDatabase,
    private val syncScope: CoroutineScope,
    /** Copies finished activities to Health Connect when that's turned on. */
    private val healthSync: WorkoutHealthSync? = null,
    /** Called after a day's water changed, with its new total. */
    private val onWater: (date: String, total: Int) -> Unit = { _, _ -> },
) {
    private val waterDao   = db.waterLogDao()
    private val mealDao    = db.mealDao()
    private val workoutDao = db.workoutDao()
    private val checkInDao = db.checkInDao()
    private val userDao    = db.userDao()
    private val entryDao   = db.dayEntryDao()

    // ── Water ────────────────────────────────────────────────────────────────
    fun waterTotalFlow(date: String): Flow<Int> = waterDao.totalForDateFlow(date)
    suspend fun waterTotal(date: String = DayClock.todayIso()): Int = waterDao.totalForDate(date)

    /**
     * Adds [delta] glasses (removes when negative, newest logs first, never
     * below zero) and returns the day's new total.
     */
    suspend fun changeWater(delta: Int, source: String, date: String = DayClock.todayIso()): Int {
        if (delta == 0) return waterTotal(date)
        return editWater(date) {
            if (delta > 0) waterDao.insert(WaterLogEntity(date = date, glasses = delta, source = source))
            else removeNewest(date, -delta)
        }
    }

    fun waterLogsFlow(date: String): Flow<List<WaterLogEntity>> = waterDao.forDateFlow(date)

    /** Takes one entry back, whichever it is. */
    suspend fun removeWaterLog(log: WaterLogEntity): Int = editWater(log.date) { waterDao.delete(log) }

    /** Undo of [removeWaterLog]: the entry returns at its own time. */
    suspend fun restoreWaterLog(log: WaterLogEntity): Int = editWater(log.date) { waterDao.insert(log.copy(id = 0)) }

    /** Runs [change] on the day's log, then mirrors its total into the check-in and the cloud copy. */
    private suspend fun editWater(date: String, change: suspend () -> Unit): Int {
        val (total, checkIn) = db.withTransaction {
            change()
            val total = waterDao.totalForDate(date)
            total to mirrorIntoCheckIn(date, total)
        }
        onWater(date, total)
        syncScope.launch { FirebaseSync.syncWaterDay(date, total) }
        checkIn?.let { syncScope.launch { FirebaseSync.syncCheckIn(it) } }
        return total
    }

    private suspend fun removeNewest(date: String, glasses: Int) {
        var left = glasses
        for (log in waterDao.forDateNewestFirst(date)) {
            if (left <= 0) break
            if (log.glasses <= left) {
                waterDao.delete(log)
                left -= log.glasses
            } else {
                waterDao.update(log.copy(glasses = log.glasses - left))
                left = 0
            }
        }
    }

    /** Returns the re-scored check-in when one exists and changed. */
    private suspend fun mirrorIntoCheckIn(date: String, total: Int): CheckInEntity? {
        val ci = checkInDao.getCheckInForDate(date) ?: return null
        if (ci.waterGlasses == total) return null
        val updated = ci.copy(waterGlasses = total)
        val scored = updated.copy(wellnessScore = HealthScore.of(updated, userDao.getUserOnce()))
        checkInDao.upsert(scored)
        return scored
    }

    // ── Day entries: note, tags, sleep and steps typed in by hand ────────────
    // Stay on the phone; only a check-in's own sleep and steps are synced.
    fun entryFlow(date: String): Flow<DayEntryEntity?> = entryDao.forDateFlow(date)
    suspend fun entry(date: String): DayEntryEntity? = entryDao.forDate(date)
    suspend fun allTags(): List<String> = entryDao.allTags()

    private suspend fun editEntry(date: String, change: (DayEntryEntity) -> DayEntryEntity) {
        val before = entryDao.forDate(date) ?: DayEntryEntity(date = date)
        val after = change(before)
        when {
            after.isEmpty   -> entryDao.delete(date)
            after != before -> entryDao.upsert(after.copy(updatedAt = System.currentTimeMillis()))
        }
    }

    suspend fun setNote(date: String, note: String, tags: Set<String>) = db.withTransaction {
        editEntry(date) { it.copy(note = note.trim(), tags = DayTags.store(tags)) }
    }

    /**
     * Sleep and steps typed in for [date]: null leaves a value alone, zero
     * clears it. Like water, they're mirrored into the day's check-in (and
     * its score) when there is one, so the two can't drift apart.
     */
    suspend fun setTyped(date: String, sleep: Float? = null, steps: Int? = null) {
        if (sleep == null && steps == null) return
        val checkIn = db.withTransaction {
            editEntry(date) { e ->
                e.copy(
                    sleepHours = if (sleep == null) e.sleepHours else sleep.takeIf { it > 0f },
                    steps      = if (steps == null) e.steps else steps.takeIf { it > 0 },
                )
            }
            val ci = checkInDao.getCheckInForDate(date) ?: return@withTransaction null
            val changed = ci.copy(sleepHours = sleep ?: ci.sleepHours, steps = steps ?: ci.steps)
            if (changed == ci) return@withTransaction null
            changed.copy(wellnessScore = HealthScore.of(changed, userDao.getUserOnce()))
                .also { checkInDao.upsert(it) }
        }
        checkIn?.let { syncScope.launch { FirebaseSync.syncCheckIn(it) } }
    }

    // ── Meals ────────────────────────────────────────────────────────────────
    fun mealsFlow(date: String): Flow<List<MealEntryEntity>> = mealDao.forDateFlow(date)
    suspend fun mealsFor(date: String = DayClock.todayIso()): List<MealEntryEntity> = mealDao.forDate(date)

    suspend fun saveMeal(meal: MealEntryEntity): MealEntryEntity {
        val stamped = meal.copy(updatedAt = System.currentTimeMillis())
        val rowId = mealDao.upsert(stamped)
        val saved = if (stamped.id == 0L) stamped.copy(id = rowId) else stamped
        syncScope.launch { FirebaseSync.syncMeal(saved) }
        return saved
    }

    /** Creates a meal for [date] or updates [existing] with the dialog's answers. */
    suspend fun saveMeal(
        existing: MealEntryEntity?,
        type: MealType,
        name: String,
        quality: MealQuality,
        date: String = DayClock.todayIso(),
    ): MealEntryEntity = saveMeal(
        (existing ?: MealEntryEntity(date = date, mealType = type.key, quality = quality.key, loggedAt = mealTime(type, date)))
            .copy(mealType = type.key, name = name, quality = quality.key)
    )

    /** What this slot usually gets: the meals logged into it most in the last weeks. */
    suspend fun usualMeals(type: MealType, limit: Int = 3): List<MealEntryEntity> =
        mealDao.usualFor(type.key, DayClock.iso(DayClock.today().minusDays(USUAL_DAYS)), limit)

    fun recentMealsFlow(limit: Int = 40): Flow<List<MealEntryEntity>> = mealDao.recentDistinctFlow(limit)
    suspend fun lastMealOf(foodId: Long): MealEntryEntity? = mealDao.lastOfFood(foodId)

    /** What [type] held the last time it was used in the two weeks before [date]; empty when it wasn't. */
    suspend fun lastSlot(type: MealType, date: String): List<MealEntryEntity> {
        val from = DayClock.iso(LocalDate.parse(date).minusDays(SLOT_DAYS))
        val day = mealDao.lastDateWith(type.key, date, from) ?: return emptyList()
        return mealDao.forSlot(day, type.key)
    }

    /** Logs all of [meals] again into [type] on [date], in the same order. */
    suspend fun copyMeals(meals: List<MealEntryEntity>, type: MealType, date: String): List<MealEntryEntity> =
        meals.map { repeatMeal(it, type, date) }

    /** Undo of [deleteMeal]: the same meal, at its own time. */
    suspend fun restoreMeal(meal: MealEntryEntity): MealEntryEntity = saveMeal(meal.copy(id = 0))

    /** Logs [meal] again, with the same food, amount and quality, into [type] on [date]. */
    suspend fun repeatMeal(meal: MealEntryEntity, type: MealType, date: String = DayClock.todayIso()): MealEntryEntity =
        saveMeal(meal.copy(id = 0, syncId = UUID.randomUUID().toString(), date = date, mealType = type.key, loggedAt = mealTime(type, date)))

    /**
     * When a meal logged now for [date] was eaten: now for today, the
     * slot's usual hour for a day that has passed.
     */
    fun mealTime(type: MealType, date: String): Long =
        if (date == DayClock.todayIso()) DayClock.now().toEpochMilli()
        else WellnessDay.instantOn(LocalDate.parse(date), type.usualHour, 0, DayClock.zone()).toEpochMilli()

    suspend fun deleteMeal(meal: MealEntryEntity) {
        mealDao.delete(meal)
        syncScope.launch { FirebaseSync.deleteMeal(meal.syncId) }
    }

    // ── Activities ───────────────────────────────────────────────────────────
    fun workoutsFlow(date: String): Flow<List<WorkoutSessionEntity>> = workoutDao.forDateFlow(date)
    fun minutesByDayFlow(from: String, to: String): Flow<List<DayMinutes>> =
        workoutDao.minutesByDayFlow(from, to)

    /**
     * Logs a finished activity of [minutes]. Without a start time it ended
     * just now, or on a day that has passed began at [ACTIVITY_HOUR].
     */
    suspend fun logActivity(
        type: ActivityType,
        minutes: Int,
        date: String = DayClock.todayIso(),
        startedAt: Long? = null,
    ): WorkoutSessionEntity {
        val start = notAhead(startedAt ?: activityStart(minutes, date), minutes)
        return saveWorkout(
            WorkoutSessionEntity(
                date         = date,
                activityType = type.key,
                startedAt    = start,
                endedAt      = start + minutes * 60_000L,
                durationMin  = minutes,
                source       = LogSource.QUICK,
                kcalEstimate = kcalFor(type, minutes)
            )
        )
    }

    /** Edits a logged activity; without a new start time it keeps the time it ended. */
    suspend fun updateActivity(session: WorkoutSessionEntity, type: ActivityType, minutes: Int, startedAt: Long? = null) {
        val end = session.endedAt ?: System.currentTimeMillis()
        val start = notAhead(startedAt ?: (end - minutes * 60_000L), minutes)
        saveWorkout(
            session.copy(
                activityType = type.key,
                durationMin  = minutes,
                startedAt    = start,
                endedAt      = start + minutes * 60_000L,
                kcalEstimate = kcalFor(type, minutes)
            )
        )
    }

    /** When an activity of [minutes] logged now for [date] is taken to have started. */
    fun activityStart(minutes: Int, date: String): Long =
        if (date == DayClock.todayIso()) DayClock.now().toEpochMilli() - minutes * 60_000L
        else WellnessDay.instantOn(LocalDate.parse(date), ACTIVITY_HOUR, 0, DayClock.zone()).toEpochMilli()

    /** Nothing ends in the future: Health Connect would refuse it. */
    private fun notAhead(startedAt: Long, minutes: Int): Long =
        minOf(startedAt, DayClock.now().toEpochMilli() - minutes * 60_000L)

    private suspend fun kcalFor(type: ActivityType, minutes: Int): Float? =
        WorkoutMath.kcal(type.met, userDao.getUserOnce()?.weightKg ?: 0f, minutes)

    suspend fun saveWorkout(session: WorkoutSessionEntity): WorkoutSessionEntity {
        // Keep the stored hcSyncedAt: the caller's copy may predate the
        // Health Connect write, and losing it would orphan that copy.
        val stored = if (session.id != 0L) workoutDao.byId(session.id) else null
        val stamped = session.copy(
            updatedAt  = System.currentTimeMillis(),
            hcSyncedAt = stored?.hcSyncedAt ?: session.hcSyncedAt
        )
        val rowId = workoutDao.upsert(stamped)
        val saved = if (stamped.id == 0L) stamped.copy(id = rowId) else stamped
        syncScope.launch { FirebaseSync.syncWorkout(saved) }
        if (saved.endedAt != null) healthSync?.requestSync()
        return saved
    }

    suspend fun deleteWorkout(session: WorkoutSessionEntity) {
        val stored = workoutDao.byId(session.id) ?: session
        workoutDao.delete(stored)
        syncScope.launch { FirebaseSync.deleteWorkout(stored.syncId) }
        healthSync?.onDeleted(stored)
    }

    /** Undo of [deleteWorkout] for a logged activity: the same row, to be written to Health Connect again. */
    suspend fun restoreActivity(session: WorkoutSessionEntity): WorkoutSessionEntity =
        saveWorkout(session.copy(id = 0, hcSyncedAt = null))

    private companion object {
        const val USUAL_DAYS = 60L
        const val SLOT_DAYS  = 14L
        const val ACTIVITY_HOUR = 18
    }
}
