package com.healthify.app.data.repository

import com.healthify.app.data.db.*
import com.healthify.app.score.HealthScore
import com.healthify.app.time.DayClock
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class AppRepository(
    private val userDao: UserDao,
    private val checkInDao: CheckInDao,
    private val reminderDao: ReminderDao
) {
    val iso: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    // ── User ────────────────────────────────────────────────────────────────
    fun getUser(): Flow<UserEntity?> = userDao.getUser()
    suspend fun getUserOnce(): UserEntity? = userDao.getUserOnce()
    suspend fun saveUser(user: UserEntity) = userDao.upsert(user)
    suspend fun updateStreak(streak: Int, longest: Int, date: String) =
        userDao.updateStreak(streak, longest, date)
    suspend fun updateBodyMetrics(heightCm: Float, weightKg: Float, unitSystem: String) =
        userDao.updateBodyMetrics(heightCm, weightKg, unitSystem)
    suspend fun setAppearance(json: String) = userDao.setAppearance(json)
    suspend fun setWaterPrefs(goal: Int, glassMl: Int) = userDao.setWaterPrefs(goal, glassMl)
    suspend fun setGoals(goals: String) = userDao.setGoals(goals)

    // ── Check-ins ───────────────────────────────────────────────────────────
    // One row per wellness day (DayClock: 04:00 → 04:00). A day can be
    // checked in whenever it has no row; checking in again edits the row.
    fun getAllCheckIns(): Flow<List<CheckInEntity>> = checkInDao.getAllCheckIns()
    suspend fun getCheckInForToday(): CheckInEntity? = checkInFor(DayClock.today())
    suspend fun checkInFor(day: LocalDate): CheckInEntity? = checkInDao.getCheckInForDate(DayClock.iso(day))
    suspend fun hasCheckIn(day: LocalDate): Boolean = checkInFor(day) != null

    suspend fun getRecentCheckIns(n: Int = 7): List<CheckInEntity> =
        checkInDao.getRecentCheckIns(n)
    suspend fun saveCheckIn(ci: CheckInEntity) = checkInDao.upsert(ci)
    suspend fun getCheckInsInRange(from: LocalDate, to: LocalDate): List<CheckInEntity> =
        checkInDao.getCheckInsInRange(from.format(iso), to.format(iso))
    suspend fun avgScoreSince(days: Int): Float {
        val from = DayClock.today().minusDays(days.toLong()).format(iso)
        return checkInDao.avgScoreSince(from) ?: 0f
    }
    suspend fun totalCheckIns(): Int = checkInDao.totalCount()
    suspend fun updateCheckInScore(date: String, score: Int) = checkInDao.updateScore(date, score)
    fun getCheckInForDateFlow(date: String): Flow<CheckInEntity?> = checkInDao.getCheckInForDateFlow(date)

    /**
     * Writes the live steps/sleep (they keep changing after the check-in)
     * into today's row together with the score they produce, so the row
     * always reproduces its own score via HealthScore.of.
     */
    suspend fun updateLiveMetrics(date: String, steps: Int, sleep: Float, score: Int) =
        checkInDao.updateLiveMetrics(date, steps, sleep, score)

    /**
     * Re-scores every stored check-in with the current [HealthScore] formula
     * from the values recorded on the row. Returns the rows whose score
     * changed (already updated locally) so the caller can re-sync them.
     */
    suspend fun recomputeAllScores(): List<CheckInEntity> {
        val user = userDao.getUserOnce()
        return checkInDao.getAllOnce().mapNotNull { ci ->
            val score = HealthScore.of(ci, user)
            if (score == ci.wellnessScore) null
            else ci.copy(wellnessScore = score).also { checkInDao.updateScore(ci.date, score) }
        }
    }

    // ── Reminders ───────────────────────────────────────────────────────────
    // Onboarding creates the user's reminders (ReminderSetup); nothing is
    // seeded behind their back.
    fun getAllReminders(): Flow<List<ReminderEntity>> = reminderDao.getAllReminders()
    suspend fun getEnabledReminders(): List<ReminderEntity> = reminderDao.getEnabledReminders()
    suspend fun saveReminder(reminder: ReminderEntity): Long = reminderDao.upsert(reminder)
    suspend fun toggleReminder(id: Int, enabled: Boolean) = reminderDao.setEnabled(id, enabled)
    suspend fun deleteReminder(reminder: ReminderEntity) = reminderDao.delete(reminder)
    suspend fun getReminderById(id: Int): ReminderEntity? = reminderDao.getById(id)
    suspend fun findReminderByLabel(label: String): ReminderEntity? =
        reminderDao.findByLabel(label)
    suspend fun findReminderByKind(kind: String): ReminderEntity? = reminderDao.findByKind(kind)
    /** Makes [id] the one reminder of [kind], clearing it from any other row. */
    suspend fun assignReminderKind(id: Int, kind: String) = reminderDao.assignKind(id, kind)
}
