package com.healthify.app.history

import com.healthify.app.data.db.AppDatabase
import com.healthify.app.data.db.CheckInEntity
import com.healthify.app.data.db.DayEntryEntity
import com.healthify.app.data.db.HabitEntity
import com.healthify.app.data.db.MealEntryEntity
import com.healthify.app.data.db.UserEntity
import com.healthify.app.data.db.WorkoutSessionEntity
import com.healthify.app.journal.DayTags
import com.healthify.app.time.DayClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import java.time.LocalDate

/** Everything known about one day. */
data class DayPage(
    val date: LocalDate,
    val user: UserEntity?,
    val checkIn: CheckInEntity?,
    val water: Int,
    val meals: List<MealEntryEntity>,
    /** Finished activities and workouts. */
    val workouts: List<WorkoutSessionEntity>,
    val entry: DayEntryEntity?,
) {
    // What's typed in is mirrored into the check-in, and Health Connect's
    // final numbers land there too, so a check-in is never behind the entry.
    val sleep: Float? get() = checkIn?.sleepHours?.takeIf { it > 0f } ?: entry?.sleepHours
    val steps: Int? get() = checkIn?.steps?.takeIf { it > 0 } ?: entry?.steps
}

/** A stretch of days, keyed by date. */
data class Span(
    val from: LocalDate,
    val to: LocalDate,
    val checkIns: Map<LocalDate, CheckInEntity> = emptyMap(),
    val water: Map<LocalDate, Int> = emptyMap(),
    /** Minutes of finished activities, and how many there were. */
    val activeMin: Map<LocalDate, Int> = emptyMap(),
    val workouts: Map<LocalDate, Int> = emptyMap(),
    val entries: Map<LocalDate, DayEntryEntity> = emptyMap(),
    val habits: List<HabitEntity> = emptyList(),
    /** Habit id → day → count. */
    val habitCounts: Map<Long, Map<LocalDate, Int>> = emptyMap(),
)

/** A day with something written about it. */
data class JournalItem(val date: LocalDate, val note: String, val tags: Set<String>, val mood: Int?)

/** Looking back: one day, a stretch of days, and everything written. Reads only. */
class HistoryRepository(private val db: AppDatabase) {

    private fun date(iso: String): LocalDate? = runCatching { LocalDate.parse(iso) }.getOrNull()

    private fun <T> Iterable<T>.byDay(iso: (T) -> String): Map<LocalDate, T> = buildMap {
        for (row in this@byDay) date(iso(row))?.let { put(it, row) }
    }

    fun dayFlow(day: LocalDate): Flow<DayPage> {
        val iso = DayClock.iso(day)
        return combine(
            db.userDao().getUser(),
            db.checkInDao().getCheckInForDateFlow(iso),
            db.waterLogDao().totalForDateFlow(iso),
            db.mealDao().forDateFlow(iso),
            db.workoutDao().forDateFlow(iso),
        ) { user, checkIn, water, meals, workouts ->
            DayPage(day, user, checkIn, water, meals, workouts.filter { it.endedAt != null }, null)
        }.combine(db.dayEntryDao().forDateFlow(iso)) { page, entry -> page.copy(entry = entry) }
    }

    fun spanFlow(from: LocalDate, to: LocalDate): Flow<Span> {
        val lo = DayClock.iso(from)
        val hi = DayClock.iso(to)
        val logs = combine(
            db.checkInDao().rangeFlow(lo, hi),
            db.waterLogDao().totalsByDayFlow(lo, hi),
            db.workoutDao().activityByDayFlow(lo, hi),
            db.dayEntryDao().rangeFlow(lo, hi),
        ) { checkIns, water, activity, entries ->
            Span(
                from, to,
                checkIns  = checkIns.byDay { it.date },
                water     = water.byDay { it.date }.mapValues { it.value.total },
                activeMin = activity.byDay { it.date }.mapValues { it.value.minutes },
                workouts  = activity.byDay { it.date }.mapValues { it.value.sessions },
                entries   = entries.byDay { it.date },
            )
        }
        return combine(logs, db.habitDao().allFlow(), db.habitDao().logsFlow(lo, hi)) { span, habits, ticks ->
            span.copy(
                habits = habits,
                habitCounts = ticks.groupBy { it.habitId }
                    .mapValues { (_, rows) -> rows.byDay { it.date }.mapValues { it.value.count } },
            )
        }.flowOn(Dispatchers.Default)
    }

    fun journalFlow(): Flow<List<JournalItem>> =
        combine(db.dayEntryDao().journalFlow(), db.checkInDao().getAllCheckIns()) { entries, checkIns ->
            val moods = checkIns.associate { it.date to it.moodScore }
            entries.mapNotNull { e ->
                date(e.date)?.let { JournalItem(it, e.note, DayTags.parse(e.tags), moods[e.date]?.takeIf { m -> m in 0..4 }) }
            }
        }.flowOn(Dispatchers.Default)
}
