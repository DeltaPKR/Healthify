package com.healthify.app.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.util.UUID

// ═══════════════════════════════════════════════════════════════════════════
// ALL-DAY LOGS (DB v3)
// Water, meals and activities logged any time of day. The evening check-in
// pre-fills from these; the water log is the source of truth for a day's
// glasses (check_ins.waterGlasses mirrors its sum — see LogRepository).
// ═══════════════════════════════════════════════════════════════════════════

@Entity(tableName = "water_logs", indices = [Index("date")])
data class WaterLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String,                     // ISO date (DayClock)
    val glasses: Int,                     // ≥ 1
    val loggedAt: Long = System.currentTimeMillis(),
    val source: String                    // LogSource
)

@Entity(
    tableName = "meal_entries",
    indices = [Index("date"), Index(value = ["syncId"], unique = true)]
)
data class MealEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val syncId: String = UUID.randomUUID().toString(),   // Firestore doc id
    val date: String,
    val mealType: String,                 // MealType.key
    val name: String = "",
    val quality: String,                  // MealQuality.key
    val loggedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    // ── v4: food-based entries. A snapshot taken when logged, so history
    // doesn't move when Open Food Facts data does. Null for quick entries
    // (and for any nutrient the source didn't have).
    val foodItemId: Long? = null,
    val barcode: String? = null,
    val grams: Float? = null,
    val kcal: Float? = null,
    val proteinG: Float? = null,
    val carbsG: Float? = null,
    val fatG: Float? = null,
    val fiberG: Float? = null,
    val sugarG: Float? = null,
    val nutriScore: String? = null        // "a".."e"
)

/**
 * One activity / workout: either quick-logged (type + minutes) or done in
 * the workout player (source [LogSource.WORKOUT]), whose sets live in
 * workout_sets. [endedAt] null = a player session still in progress.
 */
@Entity(
    tableName = "workout_sessions",
    indices = [Index("date"), Index(value = ["syncId"], unique = true)]
)
data class WorkoutSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val syncId: String = UUID.randomUUID().toString(),
    val date: String,
    val activityType: String,             // ActivityType.key
    val title: String = "",
    val startedAt: Long,
    val endedAt: Long?,                   // null = still in progress
    val durationMin: Int,
    val source: String,                   // LogSource
    val updatedAt: Long = System.currentTimeMillis(),
    // ── v5: guided workouts.
    val routineRef: String? = null,       // RoutineRef ("builtin:…" / "custom:…"); null = quick log or empty workout
    val plan: String? = null,             // WorkoutPlan JSON: the exercises this session works through
    @ColumnInfo(defaultValue = "")
    val notes: String = "",
    val kcalEstimate: Float? = null,      // MET × body weight × hours; shown only with calorie counting on
    val hcSyncedAt: Long? = null          // when written to Health Connect (1.4.1)
)

/** Per-day minutes, for the Move tab's week bars. */
data class DayMinutes(val date: String, val minutes: Int)

/** A day's finished activities: how long and how many. */
data class DayActivity(val date: String, val minutes: Int, val sessions: Int)

/** When a routine was last finished. */
data class RoutineLast(val routineRef: String, val date: String)

/** A day's glasses. */
data class DayWater(val date: String, val total: Int)

@Dao
interface WaterLogDao {
    @Query("SELECT COALESCE(SUM(glasses), 0) FROM water_logs WHERE date = :date")
    fun totalForDateFlow(date: String): Flow<Int>

    @Query("SELECT COALESCE(SUM(glasses), 0) FROM water_logs WHERE date = :date")
    suspend fun totalForDate(date: String): Int

    @Query("SELECT date, SUM(glasses) AS total FROM water_logs WHERE date >= :from AND date <= :to GROUP BY date")
    fun totalsByDayFlow(from: String, to: String): Flow<List<DayWater>>

    @Query("SELECT * FROM water_logs WHERE date = :date ORDER BY loggedAt DESC, id DESC")
    suspend fun forDateNewestFirst(date: String): List<WaterLogEntity>

    @Query("SELECT * FROM water_logs WHERE date = :date ORDER BY loggedAt DESC, id DESC")
    fun forDateFlow(date: String): Flow<List<WaterLogEntity>>

    @Insert
    suspend fun insert(log: WaterLogEntity): Long

    @Update
    suspend fun update(log: WaterLogEntity)

    @Delete
    suspend fun delete(log: WaterLogEntity)
}

@Dao
interface MealDao {
    @Query("SELECT * FROM meal_entries WHERE date = :date ORDER BY loggedAt, id")
    fun forDateFlow(date: String): Flow<List<MealEntryEntity>>

    @Query("SELECT * FROM meal_entries WHERE date = :date ORDER BY loggedAt, id")
    suspend fun forDate(date: String): List<MealEntryEntity>

    @Upsert
    suspend fun upsert(meal: MealEntryEntity): Long

    @Delete
    suspend fun delete(meal: MealEntryEntity)

    /** Everything logged before, once each and as it was last logged, newest first. */
    @Query(
        """SELECT m.* FROM meal_entries m JOIN (
               SELECT MAX(id) AS lastId FROM meal_entries WHERE name != '' AND quality != 'skip'
               GROUP BY CASE WHEN foodItemId IS NOT NULL THEN 'f:' || foodItemId ELSE 'n:' || LOWER(name) END
           ) u ON u.lastId = m.id ORDER BY m.id DESC LIMIT :limit"""
    )
    fun recentDistinctFlow(limit: Int): Flow<List<MealEntryEntity>>

    /** The last time a food was logged. */
    @Query("SELECT * FROM meal_entries WHERE foodItemId = :foodId ORDER BY id DESC LIMIT 1")
    suspend fun lastOfFood(foodId: Long): MealEntryEntity?

    /** The latest day before [before], and not before [from], with something in a slot. */
    @Query(
        """SELECT MAX(date) FROM meal_entries
           WHERE mealType = :type AND date < :before AND date >= :from AND quality != 'skip'"""
    )
    suspend fun lastDateWith(type: String, before: String, from: String): String?

    @Query("SELECT * FROM meal_entries WHERE date = :date AND mealType = :type AND quality != 'skip' ORDER BY loggedAt, id")
    suspend fun forSlot(date: String, type: String): List<MealEntryEntity>

    /** A deleted food's meals keep their numbers; only the link goes. */
    @Query("UPDATE meal_entries SET foodItemId = NULL WHERE foodItemId = :foodId")
    suspend fun unlinkFood(foodId: Long)

    /**
     * The meals logged most often into a slot since [since], each as it was
     * last logged. A food counts once however its name was edited.
     */
    @Query(
        """SELECT m.* FROM meal_entries m JOIN (
               SELECT MAX(id) AS lastId, COUNT(*) AS n, MAX(loggedAt) AS last FROM meal_entries
               WHERE mealType = :type AND name != '' AND quality != 'skip' AND date >= :since
               GROUP BY CASE WHEN foodItemId IS NOT NULL THEN 'f:' || foodItemId ELSE 'n:' || LOWER(name) END
               ORDER BY n DESC, last DESC LIMIT :limit
           ) u ON u.lastId = m.id ORDER BY u.n DESC, u.last DESC"""
    )
    suspend fun usualFor(type: String, since: String, limit: Int): List<MealEntryEntity>
}

@Dao
interface WorkoutDao {
    @Query("SELECT * FROM workout_sessions WHERE date = :date ORDER BY startedAt, id")
    fun forDateFlow(date: String): Flow<List<WorkoutSessionEntity>>

    @Query(
        """SELECT date, SUM(durationMin) AS minutes FROM workout_sessions
           WHERE date >= :from AND date <= :to AND endedAt IS NOT NULL
           GROUP BY date"""
    )
    fun minutesByDayFlow(from: String, to: String): Flow<List<DayMinutes>>

    @Query(
        """SELECT date, SUM(durationMin) AS minutes, COUNT(*) AS sessions FROM workout_sessions
           WHERE date >= :from AND date <= :to AND endedAt IS NOT NULL
           GROUP BY date"""
    )
    fun activityByDayFlow(from: String, to: String): Flow<List<DayActivity>>

    @Query("SELECT routineRef, MAX(date) AS date FROM workout_sessions WHERE endedAt IS NOT NULL AND routineRef IS NOT NULL GROUP BY routineRef")
    fun lastDoneFlow(): Flow<List<RoutineLast>>

    /** Not a change Health Connect or the cloud copy care about, so updatedAt stays. */
    @Query("UPDATE workout_sessions SET notes = :notes WHERE id = :id")
    suspend fun setNotes(id: Long, notes: String)

    /** Everything finished, newest first. */
    @Query("SELECT * FROM workout_sessions WHERE endedAt IS NOT NULL ORDER BY date DESC, startedAt DESC, id DESC")
    fun finishedFlow(): Flow<List<WorkoutSessionEntity>>

    @Query("SELECT * FROM workout_sessions WHERE id = :id")
    suspend fun byId(id: Long): WorkoutSessionEntity?

    @Query("SELECT * FROM workout_sessions WHERE id = :id")
    fun byIdFlow(id: Long): Flow<WorkoutSessionEntity?>

    /** The workout-player session not yet finished, if any (there is at most one). */
    @Query("SELECT * FROM workout_sessions WHERE endedAt IS NULL AND source = 'workout' ORDER BY startedAt DESC LIMIT 1")
    fun activeFlow(): Flow<WorkoutSessionEntity?>

    @Query("SELECT * FROM workout_sessions WHERE endedAt IS NULL AND source = 'workout' ORDER BY startedAt DESC LIMIT 1")
    suspend fun active(): WorkoutSessionEntity?

    /** Finished workouts and activities, all time (fern species unlocks). */
    @Query("SELECT COUNT(*) FROM workout_sessions WHERE endedAt IS NOT NULL")
    fun finishedCountFlow(): Flow<Int>

    /** Finished sessions not yet written to Health Connect, or edited since. */
    @Query(
        """SELECT * FROM workout_sessions
           WHERE endedAt IS NOT NULL AND (hcSyncedAt IS NULL OR hcSyncedAt < updatedAt)
           ORDER BY startedAt, id LIMIT :limit"""
    )
    suspend fun pendingHealthSync(limit: Int): List<WorkoutSessionEntity>

    /** Marks [id] written, unless it was edited after [version] was read. */
    @Query("UPDATE workout_sessions SET hcSyncedAt = :at WHERE id = :id AND updatedAt = :version")
    suspend fun markHealthSynced(id: Long, version: Long, at: Long)

    @Upsert
    suspend fun upsert(session: WorkoutSessionEntity): Long

    @Delete
    suspend fun delete(session: WorkoutSessionEntity)
}
