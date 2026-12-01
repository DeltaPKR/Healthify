package com.healthify.app.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

// ═══════════════════════════════════════════════════════════════════════════
// ENTITIES
// ═══════════════════════════════════════════════════════════════════════════

@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey val id: Int = 0,         // singleton row
    val name: String = "",
    val age: Int = 0,
    val gender: String = "",
    val heightCm: Float = 0f,
    val weightKg: Float = 0f,
    val conditions: String = "",          // no longer collected (1.5.0); cleared by the 5 → 6 migration
    val goals: String = "",               // comma-separated Focus keys (FocusArea.key)
    val stepGoal: Int = 10_000,
    val waterGoalGlasses: Int = 8,
    val sleepGoalHours: Float = 8f,
    val onboardingComplete: Boolean = false,
    val currentStreak: Int = 0,
    val longestStreak: Int = 0,
    val lastStreakDate: String = "",       // ISO date "2024-06-01"
    // Display preference only — heightCm / weightKg are always metric.
    @ColumnInfo(defaultValue = "metric")
    val unitSystem: String = "metric",     // "metric" | "imperial"
    // ── Nutrition (v4). Calories are opt-in: off, the app shows meal
    // quality only and never a number.
    @ColumnInfo(defaultValue = "0")
    val countCalories: Boolean = false,
    @ColumnInfo(defaultValue = "")
    val activityLevel: String = "",        // ActivityLevel.key, "" = not asked yet
    @ColumnInfo(defaultValue = "maintain")
    val calorieGoal: String = "maintain",  // CalorieGoal.key
    @ColumnInfo(defaultValue = "0")
    val calorieTargetOverride: Int = 0,    // kcal/day set by the user; 0 = use the estimate
    // ── Streak (v6). The streak is derived from check_ins (StreakMath);
    // currentStreak/longestStreak/lastStreakDate above are a cache of it.
    // The seed is the counter app ≤ 1.4.2 had computed, so nobody's
    // streak resets on upgrade.
    @ColumnInfo(defaultValue = "")
    val streakSeedDate: String = "",       // ISO date the seed count was reached
    @ColumnInfo(defaultValue = "0")
    val streakSeedCount: Int = 0,
    // Fern look (v6): Appearance JSON — species, pot, seed. "" = defaults.
    @ColumnInfo(defaultValue = "")
    val appearance: String = "",
    // Size of one glass (v7). Display only: water is stored in glasses.
    @ColumnInfo(defaultValue = "250")
    val glassMl: Int = 250
)

@Entity(tableName = "check_ins")
data class CheckInEntity(
    @PrimaryKey val date: String = "",    // ISO date, one per day
    val moodScore: Int = -1,              // 0–4
    val waterGlasses: Int = 0,
    val foodQuality: String = "",         // "well","ok","poor","skip"
    val sleepHours: Float = 0f,
    val dayRating: Int = 0,               // 1–5
    val steps: Int = 0,                   // synced from Health Connect
    val wellnessScore: Int = 0,           // computed 0–100
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "reminders")
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val label: String = "",
    val emoji: String = "",
    val hourOfDay: Int = 8,
    val minute: Int = 0,
    val repeatDays: String = "1,2,3,4,5,6,7",  // comma-sep day-of-week (1=Mon)
    val enabled: Boolean = true,
    val category: String = "general",     // "water","meds","movement","wellness"
    val workerId: String = "",            // unused since reminders moved to AlarmManager
    // Identity of a reminder the app manages itself (v6), "" for the
    // user's own. The check-in reminder can't be renamed or deleted.
    @ColumnInfo(defaultValue = "")
    val kind: String = ""
)

object ReminderKind {
    const val CHECKIN = "checkin"
    private const val HABIT = "habit:"

    /** A habit's reminder: the kind carries the habit's syncId. */
    fun habit(syncId: String) = HABIT + syncId
    fun habitSyncId(kind: String): String? = kind.takeIf { it.startsWith(HABIT) }?.removePrefix(HABIT)
}

// ═══════════════════════════════════════════════════════════════════════════
// DAOs
// ═══════════════════════════════════════════════════════════════════════════

@Dao
interface UserDao {
    @Query("SELECT * FROM users WHERE id = 0")
    fun getUser(): Flow<UserEntity?>

    @Query("SELECT * FROM users WHERE id = 0")
    suspend fun getUserOnce(): UserEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(user: UserEntity)

    @Query("UPDATE users SET currentStreak=:streak, longestStreak=:longest, lastStreakDate=:date WHERE id=0")
    suspend fun updateStreak(streak: Int, longest: Int, date: String)

    @Query("UPDATE users SET heightCm=:heightCm, weightKg=:weightKg, unitSystem=:unitSystem WHERE id=0")
    suspend fun updateBodyMetrics(heightCm: Float, weightKg: Float, unitSystem: String)

    /** Partial update, so a stale whole-row [upsert] elsewhere can't race it. */
    @Query("UPDATE users SET appearance=:json WHERE id=0")
    suspend fun setAppearance(json: String)

    @Query("UPDATE users SET waterGoalGlasses=:goal, glassMl=:glassMl WHERE id=0")
    suspend fun setWaterPrefs(goal: Int, glassMl: Int)

    @Query("UPDATE users SET goals=:goals WHERE id=0")
    suspend fun setGoals(goals: String)
}

@Dao
interface CheckInDao {
    @Query("SELECT * FROM check_ins ORDER BY date DESC")
    fun getAllCheckIns(): Flow<List<CheckInEntity>>

    @Query("SELECT * FROM check_ins ORDER BY date DESC LIMIT :n")
    suspend fun getRecentCheckIns(n: Int): List<CheckInEntity>

    @Query("SELECT * FROM check_ins WHERE date = :date")
    suspend fun getCheckInForDate(date: String): CheckInEntity?

    @Query("SELECT * FROM check_ins WHERE date = :date")
    fun getCheckInForDateFlow(date: String): Flow<CheckInEntity?>

    @Query("SELECT * FROM check_ins WHERE date >= :from AND date <= :to ORDER BY date ASC")
    suspend fun getCheckInsInRange(from: String, to: String): List<CheckInEntity>

    @Query("SELECT * FROM check_ins WHERE date >= :from AND date <= :to ORDER BY date ASC")
    fun rangeFlow(from: String, to: String): Flow<List<CheckInEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(checkIn: CheckInEntity)

    @Query("SELECT AVG(wellnessScore) FROM check_ins WHERE date >= :from")
    suspend fun avgScoreSince(from: String): Float?

    @Query("SELECT COUNT(*) FROM check_ins")
    suspend fun totalCount(): Int

    @Query("SELECT * FROM check_ins")
    suspend fun getAllOnce(): List<CheckInEntity>

    @Query("UPDATE check_ins SET wellnessScore = :score WHERE date = :date")
    suspend fun updateScore(date: String, score: Int)

    @Query("UPDATE check_ins SET steps = :steps, sleepHours = :sleep, wellnessScore = :score WHERE date = :date")
    suspend fun updateLiveMetrics(date: String, steps: Int, sleep: Float, score: Int)
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders ORDER BY hourOfDay, minute")
    fun getAllReminders(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE enabled = 1")
    suspend fun getEnabledReminders(): List<ReminderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(reminder: ReminderEntity): Long

    @Query("UPDATE reminders SET enabled=:enabled WHERE id=:id")
    suspend fun setEnabled(id: Int, enabled: Boolean)

    @Delete
    suspend fun delete(reminder: ReminderEntity)

    @Query("SELECT * FROM reminders WHERE id=:id")
    suspend fun getById(id: Int): ReminderEntity?

    @Query("SELECT * FROM reminders WHERE label = :label LIMIT 1")
    suspend fun findByLabel(label: String): ReminderEntity?

    @Query("SELECT * FROM reminders WHERE kind = :kind ORDER BY id LIMIT 1")
    suspend fun findByKind(kind: String): ReminderEntity?

    @Query("UPDATE reminders SET kind = CASE WHEN id = :id THEN :kind ELSE '' END WHERE id = :id OR kind = :kind")
    suspend fun assignKind(id: Int, kind: String)

    @Query("SELECT COUNT(*) FROM reminders")
    suspend fun totalCount(): Int
}

// ═══════════════════════════════════════════════════════════════════════════
// DATABASE
// ═══════════════════════════════════════════════════════════════════════════

// Schema changes: bump `version`, add an AutoMigration (with a spec in
// Migrations.kt when it drops/renames anything), commit the new
// app/schemas JSON and add a MigrationTest case. Never reintroduce
// fallbackToDestructiveMigration() — the DB is the only copy of the data.
@Database(
    entities = [
        UserEntity::class, CheckInEntity::class, ReminderEntity::class,
        WaterLogEntity::class, MealEntryEntity::class, WorkoutSessionEntity::class,
        FoodItemEntity::class,
        RoutineEntity::class, RoutineExerciseEntity::class, WorkoutSetEntity::class, CustomExerciseEntity::class,
        DayEntryEntity::class, HabitEntity::class, HabitLogEntity::class,
    ],
    version = AppDatabase.VERSION,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2, spec = Migration1To2Spec::class),
        AutoMigration(from = 2, to = 3, spec = Migration2To3Spec::class),
        // 3 → 4 (app 1.3.0): users + calorie settings, meal_entries +
        // nullable nutrient snapshot, + food_items. Additive only.
        AutoMigration(from = 3, to = 4),
        // 4 → 5 (app 1.4.0): workout_sessions + routine/plan/notes/kcal/HC
        // columns; + routines, routine_exercises, workout_sets,
        // custom_exercises. Additive only.
        AutoMigration(from = 4, to = 5),
        // 5 → 6 (app 1.5.0): streak seed, fern appearance, reminders.kind.
        AutoMigration(from = 5, to = 6, spec = Migration5To6Spec::class),
        // 6 → 7 (app 1.6.0): + day_entries, habits, habit_logs; users.glassMl.
        // Additive only.
        AutoMigration(from = 6, to = 7),
    ]
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun checkInDao(): CheckInDao
    abstract fun reminderDao(): ReminderDao
    abstract fun waterLogDao(): WaterLogDao
    abstract fun mealDao(): MealDao
    abstract fun workoutDao(): WorkoutDao
    abstract fun foodDao(): FoodDao
    abstract fun routineDao(): RoutineDao
    abstract fun workoutSetDao(): WorkoutSetDao
    abstract fun customExerciseDao(): CustomExerciseDao
    abstract fun dayEntryDao(): DayEntryDao
    abstract fun habitDao(): HabitDao

    companion object {
        const val VERSION = 7
        const val NAME = "healthify.db"
    }
}
