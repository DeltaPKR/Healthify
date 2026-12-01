package com.healthify.app.habits

import android.content.Context
import androidx.room.withTransaction
import com.healthify.app.data.db.AppDatabase
import com.healthify.app.data.db.HabitEntity
import com.healthify.app.data.db.HabitLogEntity
import com.healthify.app.data.db.ReminderEntity
import com.healthify.app.data.db.ReminderKind
import com.healthify.app.notifications.NotificationScheduler
import com.healthify.app.time.DayClock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/** Everything a deleted habit took with it, for Undo. */
data class DeletedHabit(val habit: HabitEntity, val logs: List<HabitLogEntity>, val reminder: ReminderEntity?)

/**
 * The user's own daily checklist. On the phone only. A habit's reminder is an
 * ordinary reminder row whose kind names the habit (ReminderKind.habit), so
 * it lives and dies with the habit and shows up in Reminders.
 */
class HabitRepository(
    private val context: Context,
    private val db: AppDatabase,
    /** Called after habits or their ticks changed (the widget shows them). */
    private val onChanged: () -> Unit = {},
) {
    private val dao = db.habitDao()
    private val reminders = db.reminderDao()

    fun activeFlow(): Flow<List<HabitEntity>> = dao.activeFlow()
    fun allFlow(): Flow<List<HabitEntity>> = dao.allFlow()
    fun byIdFlow(id: Long): Flow<HabitEntity?> = dao.byIdFlow(id)
    suspend fun bySyncId(syncId: String): HabitEntity? = dao.bySyncId(syncId)

    /** Days and counts of one habit, all time. */
    fun countsFlow(id: Long): Flow<Map<LocalDate, Int>> = dao.logsForFlow(id).map(::byDate)

    /** The habits due on [date], each with its count and the week up to it. */
    fun dayFlow(date: String): Flow<List<HabitOnDay>> {
        val day = LocalDate.parse(date)
        return combine(dao.allFlow(), dao.logsFlow(DayClock.iso(day.minusDays(6)), date)) { habits, logs ->
            onDay(habits, logs, day)
        }
    }

    suspend fun onDay(date: String): List<HabitOnDay> {
        val day = LocalDate.parse(date)
        return onDay(dao.active(), dao.logs(DayClock.iso(day.minusDays(6)), date), day)
    }

    private fun onDay(habits: List<HabitEntity>, logs: List<HabitLogEntity>, day: LocalDate): List<HabitOnDay> {
        val byHabit = logs.groupBy { it.habitId }
        return habits.filter { HabitMath.isDue(it, day) }.map { h ->
            val counts = byDate(byHabit[h.id].orEmpty())
            HabitOnDay(h, counts[day] ?: 0, HabitMath.week(h, day, counts))
        }
    }

    private fun byDate(logs: List<HabitLogEntity>): Map<LocalDate, Int> = buildMap {
        logs.forEach { l -> runCatching { LocalDate.parse(l.date) }.getOrNull()?.let { put(it, l.count) } }
    }

    /** A tap on a habit's tick: one more, or back to none once done. Returns the new count. */
    suspend fun tap(habit: HabitEntity, date: String): Int {
        val next = db.withTransaction {
            HabitMath.nextCount(habit, dao.log(habit.id, date)?.count ?: 0).also { write(habit.id, date, it) }
        }
        if (next >= habit.target && date == DayClock.todayIso()) dismissReminder(habit)
        onChanged()
        return next
    }

    /** One more from a notification; never goes past done. Returns the new count. */
    suspend fun addOne(habit: HabitEntity, date: String): Int {
        val next = db.withTransaction {
            ((dao.log(habit.id, date)?.count ?: 0) + 1).coerceAtMost(habit.target).also { write(habit.id, date, it) }
        }
        onChanged()
        return next
    }

    private suspend fun write(habitId: Long, date: String, count: Int) {
        if (count <= 0) dao.deleteLog(habitId, date)
        else dao.upsertLog(HabitLogEntity(habitId, date, count))
    }

    /** Due on [date] and not done yet: worth a reminder. */
    suspend fun isOpen(habit: HabitEntity, date: LocalDate): Boolean =
        HabitMath.isDue(habit, date) && (dao.log(habit.id, DayClock.iso(date))?.count ?: 0) < habit.target

    suspend fun countOn(habit: HabitEntity, date: String): Int = dao.log(habit.id, date)?.count ?: 0

    /** The reminder's time as minutes of the day; null when the habit has none. */
    suspend fun reminderMinutes(habit: HabitEntity): Int? =
        reminderOf(habit)?.takeIf { it.enabled }?.let { it.hourOfDay * 60 + it.minute }

    private suspend fun reminderOf(habit: HabitEntity): ReminderEntity? =
        reminders.findByKind(ReminderKind.habit(habit.syncId))

    /** Creates or edits a habit together with its reminder ([reminderMin]: minutes of the day, null = none). */
    suspend fun save(habit: HabitEntity, reminderMin: Int?): HabitEntity {
        val clean = habit.copy(
            name      = habit.name.trim().take(HabitMath.MAX_NAME),
            target    = habit.target.coerceIn(1, HabitMath.MAX_TARGET),
            updatedAt = System.currentTimeMillis(),
        )
        val saved = db.withTransaction {
            val row = if (clean.id == 0L) clean.copy(position = dao.maxPosition() + 1) else clean
            val id = dao.upsert(row)
            if (row.id == 0L) row.copy(id = id) else row
        }
        saveReminder(saved, reminderMin)
        onChanged()
        return saved
    }

    private suspend fun saveReminder(habit: HabitEntity, minutes: Int?) {
        val existing = reminderOf(habit)
        if (minutes == null) {
            existing?.let { NotificationScheduler.cancel(context, it); reminders.delete(it) }
            return
        }
        val row = (existing ?: ReminderEntity(kind = ReminderKind.habit(habit.syncId), category = "habit")).copy(
            label = habit.name, emoji = habit.emoji, repeatDays = habit.days,
            hourOfDay = minutes / 60, minute = minutes % 60, enabled = true,
        )
        val id = reminders.upsert(row).toInt()
        NotificationScheduler.schedule(context, if (row.id == 0) row.copy(id = id) else row)
    }

    private suspend fun dismissReminder(habit: HabitEntity) {
        reminderOf(habit)?.let { NotificationScheduler.dismiss(context, it) }
    }

    /** Stops asking for it from today; what was done stays. */
    suspend fun archive(habit: HabitEntity) {
        saveReminder(habit, null)
        dao.upsert(habit.copy(archivedOn = DayClock.todayIso(), updatedAt = System.currentTimeMillis()))
        onChanged()
    }

    /**
     * Brings an archived habit back from today. The days it was away aren't
     * misses: it starts counting again from now, at the end of the list.
     */
    suspend fun unarchive(habit: HabitEntity) {
        dao.upsert(
            habit.copy(
                archivedOn = null, createdOn = DayClock.todayIso(), position = dao.maxPosition() + 1,
                updatedAt = System.currentTimeMillis(),
            )
        )
        onChanged()
    }

    suspend fun delete(habit: HabitEntity): DeletedHabit {
        val gone = DeletedHabit(habit, dao.logsFor(habit.id), reminderOf(habit))
        saveReminder(habit, null)
        dao.delete(habit)
        onChanged()
        return gone
    }

    /** Undo of [delete]: the habit under its old id, its days and its reminder. */
    suspend fun restore(gone: DeletedHabit) {
        db.withTransaction {
            dao.upsert(gone.habit)
            dao.upsertLogs(gone.logs)
        }
        gone.reminder?.let { r ->
            reminders.upsert(r)
            if (r.enabled) NotificationScheduler.schedule(context, r)
        }
        onChanged()
    }

    /** Swaps an active habit with its neighbour [by] places away. */
    suspend fun move(habit: HabitEntity, by: Int) {
        db.withTransaction {
            val list = dao.active().toMutableList()
            val i = list.indexOfFirst { it.id == habit.id }
            val j = i + by
            if (i < 0 || j !in list.indices) return@withTransaction
            list.add(j, list.removeAt(i))
            list.forEachIndexed { pos, h -> if (h.position != pos) dao.upsert(h.copy(position = pos)) }
        }
        onChanged()
    }
}
