package com.healthify.app.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.util.UUID

// ═══════════════════════════════════════════════════════════════════════════
// HABITS (DB v7)
// The user's own daily checklist. Stays on the phone: FirebaseSync never
// sends these tables. Habits feed neither the score nor the streak.
// ═══════════════════════════════════════════════════════════════════════════

@Entity(tableName = "habits", indices = [Index(value = ["syncId"], unique = true)])
data class HabitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val syncId: String = UUID.randomUUID().toString(),   // stable id; its reminder's kind carries it
    val name: String,
    val emoji: String,
    val color: String,                    // HabitColor.key
    @ColumnInfo(defaultValue = "1,2,3,4,5,6,7")
    val days: String = "1,2,3,4,5,6,7",   // ISO days it's due (1 = Mon)
    @ColumnInfo(defaultValue = "1")
    val target: Int = 1,                  // times a day, 1–10
    @ColumnInfo(defaultValue = "0")
    val position: Int = 0,
    val createdOn: String,                // ISO date; not due before it
    val archivedOn: String? = null,       // ISO date; not due from it on
    val updatedAt: Long = System.currentTimeMillis()
)

/** How many times a habit was done on one wellness day; no row = none. */
@Entity(
    tableName = "habit_logs",
    primaryKeys = ["habitId", "date"],
    foreignKeys = [ForeignKey(
        entity = HabitEntity::class,
        parentColumns = ["id"],
        childColumns = ["habitId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index("date")]
)
data class HabitLogEntity(
    val habitId: Long,
    val date: String,
    val count: Int,
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface HabitDao {
    @Query("SELECT * FROM habits WHERE archivedOn IS NULL ORDER BY position, id")
    fun activeFlow(): Flow<List<HabitEntity>>

    @Query("SELECT * FROM habits ORDER BY position, id")
    fun allFlow(): Flow<List<HabitEntity>>

    @Query("SELECT * FROM habits WHERE archivedOn IS NULL ORDER BY position, id")
    suspend fun active(): List<HabitEntity>

    @Query("SELECT * FROM habits WHERE id = :id")
    suspend fun byId(id: Long): HabitEntity?

    @Query("SELECT * FROM habits WHERE id = :id")
    fun byIdFlow(id: Long): Flow<HabitEntity?>

    @Query("SELECT * FROM habits WHERE syncId = :syncId")
    suspend fun bySyncId(syncId: String): HabitEntity?

    @Query("SELECT COALESCE(MAX(position), -1) FROM habits")
    suspend fun maxPosition(): Int

    @Upsert
    suspend fun upsert(habit: HabitEntity): Long

    @Delete
    suspend fun delete(habit: HabitEntity)

    @Query("SELECT * FROM habit_logs WHERE date >= :from AND date <= :to")
    fun logsFlow(from: String, to: String): Flow<List<HabitLogEntity>>

    @Query("SELECT * FROM habit_logs WHERE date >= :from AND date <= :to")
    suspend fun logs(from: String, to: String): List<HabitLogEntity>

    @Query("SELECT * FROM habit_logs WHERE habitId = :habitId ORDER BY date")
    fun logsForFlow(habitId: Long): Flow<List<HabitLogEntity>>

    @Query("SELECT * FROM habit_logs WHERE habitId = :habitId ORDER BY date")
    suspend fun logsFor(habitId: Long): List<HabitLogEntity>

    @Query("SELECT * FROM habit_logs WHERE habitId = :habitId AND date = :date")
    suspend fun log(habitId: Long, date: String): HabitLogEntity?

    @Upsert
    suspend fun upsertLog(log: HabitLogEntity)

    @Upsert
    suspend fun upsertLogs(logs: List<HabitLogEntity>)

    @Query("DELETE FROM habit_logs WHERE habitId = :habitId AND date = :date")
    suspend fun deleteLog(habitId: Long, date: String)

    /** Habit days completed, all time (fern pot unlocks). */
    @Query("SELECT COUNT(*) FROM habit_logs l JOIN habits h ON h.id = l.habitId WHERE l.count >= h.target")
    fun completedCountFlow(): Flow<Int>
}
