package com.healthify.app.streak

import android.content.Context
import com.healthify.app.HealthifyApp
import com.healthify.app.analytics.Analytics
import com.healthify.app.analytics.Event
import com.healthify.app.data.db.AppDatabase
import com.healthify.app.data.db.CheckInEntity
import com.healthify.app.data.db.ReminderKind
import com.healthify.app.data.db.UserEntity
import com.healthify.app.fern.Appearance
import com.healthify.app.fern.FernInput
import com.healthify.app.fern.FernModel
import com.healthify.app.fern.FernProgress
import com.healthify.app.fern.FernState
import com.healthify.app.firebase.FirebaseSync
import com.healthify.app.notifications.NotificationScheduler
import com.healthify.app.notifications.StreakAlarm
import com.healthify.app.score.HealthScore
import com.healthify.app.time.DayClock
import com.healthify.app.time.DayPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.random.Random

/** Everything the streak and the fern show, from one read of the data. */
data class StreakSnapshot(
    val streak: StreakState,
    val fern: FernState,
    val today: LocalDate,
    val graceOpen: Boolean,
    val user: UserEntity?,
    /** All check-ins, newest first. */
    val checkIns: List<CheckInEntity>,
    val todayCheckIn: CheckInEntity?,
)

/**
 * The streak and fern, derived from check_ins (see [StreakMath]). The
 * users.currentStreak/longestStreak/lastStreakDate columns are only a cache
 * for Firestore and old readers; [refreshCache] keeps them in step.
 */
class StreakRepository(
    private val context: Context,
    private val db: AppDatabase,
    private val scope: CoroutineScope,
) {
    private val prefs get() = context.getSharedPreferences(HealthifyApp.PREFS_FILE, Context.MODE_PRIVATE)

    /** Counts that unlock pots, apart from the check-ins. */
    private fun extras(): Flow<Extras> = combine(
        db.workoutDao().finishedCountFlow(),
        db.habitDao().completedCountFlow(),
        db.dayEntryDao().noteCountFlow(),
    ) { workouts, habits, notes -> Extras(workouts, habits, notes) }

    fun snapshots(): Flow<StreakSnapshot> = combine(
        db.checkInDao().getAllCheckIns(),
        db.userDao().getUser(),
        extras(),
        DayClock.phaseFlow(),
    ) { checkIns, user, extras, phase -> compute(checkIns, user, extras, phase) }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()

    suspend fun snapshot(): StreakSnapshot = withContext(Dispatchers.Default) {
        compute(
            db.checkInDao().getAllCheckIns().first(),
            db.userDao().getUserOnce(),
            extras().first(),
            DayClock.phase(),
        )
    }

    /**
     * Writes the derived streak into the users cache columns, only when it
     * changed (an unconditional UPDATE re-triggers every user observer — the
     * "Profile endlessly refreshing" loop of 1.0.x). Also gives the fern its
     * per-install seed once, and logs newly spent streak freezes.
     */
    suspend fun refreshCache(): StreakSnapshot {
        ensureFernSeed()
        val snap = snapshot()
        val user = snap.user ?: return snap
        val s = snap.streak
        val last = s.lastCheckIn?.let(DayClock::iso) ?: ""
        if (s.current != user.currentStreak || s.longest != user.longestStreak || last != user.lastStreakDate) {
            withContext(NonCancellable) { db.userDao().updateStreak(s.current, s.longest, last) }
            scope.launch { FirebaseSync.pushStreakUpdate(streak = s.current, longest = s.longest) }
        }
        // Checked in: the evening heads-up and the check-in reminder, if
        // they're showing, are now stale.
        if (s.status == StreakStatus.DONE_TODAY) {
            StreakAlarm.dismiss(context)
            db.reminderDao().findByKind(ReminderKind.CHECKIN)?.let { NotificationScheduler.dismiss(context, it) }
        }
        logSpentFreezes(s)
        return snap
    }

    private suspend fun ensureFernSeed() {
        val user = db.userDao().getUserOnce() ?: return
        val appearance = Appearance.parse(user.appearance)
        if (appearance.seed != 0L) return
        val seed = Random.nextLong().let { if (it == 0L) 1L else it }
        db.userDao().setAppearance(appearance.copy(seed = seed).toJson())
    }

    /** Bridged days before the last check-in are spent; later ones are still provisional. */
    private fun logSpentFreezes(s: StreakState) {
        val last = s.lastCheckIn ?: return
        val spent = s.bridged.filter { it.isBefore(last) }
        val seen = prefs.getString(KEY_FREEZE_SEEN_THROUGH, "")?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val fresh = spent.count { seen == null || it.isAfter(seen) }
        val newest = spent.maxOrNull() ?: return
        if (fresh > 0 && seen != null) Analytics.log(Event.FreezeUsed(fresh))
        if (seen == null || newest.isAfter(seen)) {
            prefs.edit().putString(KEY_FREEZE_SEEN_THROUGH, DayClock.iso(newest)).apply()
        }
    }

    companion object {
        private const val KEY_FREEZE_SEEN_THROUGH = "freeze_seen_through"

        /** Finished workouts and activities, habit days done, days with a note. */
        data class Extras(val workouts: Int = 0, val habitDays: Int = 0, val notes: Int = 0)

        fun compute(checkIns: List<CheckInEntity>, user: UserEntity?, extras: Extras, phase: DayPhase): StreakSnapshot {
            val sleepGoal = user?.sleepGoalHours ?: 8f
            val today = phase.today
            val dates = checkIns.mapNotNull { runCatching { LocalDate.parse(it.date) }.getOrNull() }.toSet()
            val seed = user?.takeIf { it.streakSeedCount > 0 && it.streakSeedDate.isNotEmpty() }?.let { u ->
                runCatching { StreakSeed(LocalDate.parse(u.streakSeedDate), u.streakSeedCount) }.getOrNull()
            }
            val streak = StreakMath.replay(StreakHistory(dates, seed, user?.longestStreak ?: 0), today, phase.graceOpen)
            val past = dates.filter { !it.isAfter(today) }.sorted()
            val fern = FernModel.state(
                FernInput(
                    totalCheckIns   = past.size,
                    checkInsLast28  = past.count { !it.isBefore(today.minusDays(27)) },
                    streak          = streak,
                    today           = today,
                    hour            = if (phase.evening) DayClock.EVENING_HOUR else 12,
                    previousCheckIn = past.lastOrNull { it.isBefore(today) },
                    firstCheckIn    = past.firstOrNull(),
                    progress        = FernProgress(
                        totalCheckIns    = past.size,
                        longestStreak    = streak.longest,
                        finishedWorkouts = extras.workouts,
                        healthyDays      = checkIns.count { HealthScore.isHealthyDay(it, user) },
                        habitDays        = extras.habitDays,
                        notes            = extras.notes,
                        goalNights       = checkIns.count { it.sleepHours > 0f && it.sleepHours >= sleepGoal },
                    ),
                    appearance      = Appearance.parse(user?.appearance),
                )
            )
            val todayIso = DayClock.iso(today)
            return StreakSnapshot(
                streak = streak, fern = fern, today = today, graceOpen = phase.graceOpen,
                user = user, checkIns = checkIns, todayCheckIn = checkIns.firstOrNull { it.date == todayIso },
            )
        }
    }
}
