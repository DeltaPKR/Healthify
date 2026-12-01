package com.healthify.app.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

// ═══════════════════════════════════════════════════════════════════════════
// DAY ENTRIES (DB v7)
// What the user writes about a day, apart from the check-in: a note, tags,
// and sleep or steps typed in by hand. Kept out of check_ins so writing a
// note never creates a check-in (the streak is derived from those rows).
// Stays on the phone: FirebaseSync never sends this table.
// ═══════════════════════════════════════════════════════════════════════════

@Entity(tableName = "day_entries")
data class DayEntryEntity(
    @PrimaryKey val date: String,         // wellness day, ISO
    @ColumnInfo(defaultValue = "")
    val note: String = "",
    @ColumnInfo(defaultValue = "")
    val tags: String = "",                // DayTags.store: '|'-separated keys
    val sleepHours: Float? = null,        // typed in; null = not entered
    val steps: Int? = null,               // typed in; null = not entered
    val updatedAt: Long = System.currentTimeMillis()
) {
    val isEmpty: Boolean get() = note.isEmpty() && tags.isEmpty() && sleepHours == null && steps == null
}

@Dao
interface DayEntryDao {
    @Query("SELECT * FROM day_entries WHERE date = :date")
    fun forDateFlow(date: String): Flow<DayEntryEntity?>

    @Query("SELECT * FROM day_entries WHERE date = :date")
    suspend fun forDate(date: String): DayEntryEntity?

    @Query("SELECT * FROM day_entries WHERE date >= :from AND date <= :to ORDER BY date")
    fun rangeFlow(from: String, to: String): Flow<List<DayEntryEntity>>

    /** Days with a note or tags, newest first. */
    @Query("SELECT * FROM day_entries WHERE note != '' OR tags != '' ORDER BY date DESC")
    fun journalFlow(): Flow<List<DayEntryEntity>>

    /** Every stored tag list, newest first, to learn the user's own tags from. */
    @Query("SELECT tags FROM day_entries WHERE tags != '' ORDER BY date DESC")
    suspend fun allTags(): List<String>

    @Query("SELECT COUNT(*) FROM day_entries WHERE note != ''")
    fun noteCountFlow(): Flow<Int>

    @Upsert
    suspend fun upsert(entry: DayEntryEntity)

    @Query("DELETE FROM day_entries WHERE date = :date")
    suspend fun delete(date: String)
}
