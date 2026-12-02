package com.healthify.app

import android.app.Activity
import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.work.WorkManager
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.crashlytics.crashlytics
import com.healthify.app.data.db.AppDatabase
import com.healthify.app.data.db.DbBackup
import com.healthify.app.data.repository.AppRepository
import com.healthify.app.data.repository.LogRepository
import com.healthify.app.firebase.FirebaseSync
import com.healthify.app.food.FoodRepository
import com.healthify.app.food.OpenFoodFactsClient
import com.healthify.app.habits.HabitRepository
import com.healthify.app.health.HealthConnectManager
import com.healthify.app.history.HistoryRepository
import com.healthify.app.health.WorkoutHealthSync
import com.healthify.app.notifications.NotificationChannels
import com.healthify.app.notifications.NotificationScheduler
import com.healthify.app.notifications.StreakAlarm
import com.healthify.app.analytics.Analytics
import com.healthify.app.data.db.ReminderKind
import com.healthify.app.streak.StreakRepository
import com.healthify.app.score.HealthScore
import com.healthify.app.sound.SfxKind
import com.healthify.app.sound.Sounds
import com.healthify.app.time.DayClock
import com.healthify.app.ui.theme.Motion
import com.healthify.app.units.UnitsReview
import com.healthify.app.widget.WaterTileService
import com.healthify.app.widget.WidgetUpdater
import com.healthify.app.workout.RestTimer
import com.healthify.app.workout.WorkoutRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class HealthifyApp : Application() {

    /** Process-wide scope for fire-and-forget work (Firestore writes, seeding). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // ── Room ─────────────────────────────────────────────────────────────────
    // Upgrades must go through AutoMigrations (see AppDatabase). A missing
    // migration now crashes instead of silently wiping history. Downgrades
    // (sideloading an older build) still wipe, which beats a crash loop.
    val database by lazy {
        DbBackup.snapshotOnAppUpdate(this, AppDatabase.NAME)
        Room.databaseBuilder(this, AppDatabase::class.java, AppDatabase.NAME)
            .fallbackToDestructiveMigrationOnDowngrade()
            .build()
    }

    // ── Repository ───────────────────────────────────────────────────────────
    val repository by lazy {
        AppRepository(
            userDao     = database.userDao(),
            checkInDao  = database.checkInDao(),
            reminderDao = database.reminderDao()
        )
    }

    val logRepository by lazy { LogRepository(database, appScope, workoutHealthSync, ::onWaterChanged) }

    /** Water was logged somewhere: the goal may be met, so a reminder about it may be stale. */
    private fun onWaterChanged(date: String, total: Int) {
        appScope.launch {
            val goal = (repository.getUserOnce()?.waterGoalGlasses ?: 8).coerceAtLeast(1)
            if (date == DayClock.todayIso() && total >= goal) NotificationScheduler.dismissWater(this@HealthifyApp)
        }
        if (date == DayClock.todayIso()) {
            WidgetUpdater.request(this)
            WaterTileService.requestRefresh(this)
        }
    }

    val foodRepository by lazy {
        FoodRepository(
            database,
            OpenFoodFactsClient(
                cacheDir  = cacheDir,
                // Open Food Facts asks every client to identify itself this way.
                userAgent = "Fernday/${BuildConfig.VERSION_NAME} (deltapkr.developer@gmail.com)"
            )
        )
    }

    val workoutRepository by lazy { WorkoutRepository(this, database, appScope, workoutHealthSync) }

    /** The user's own daily checklist. */
    val habitRepository by lazy { HabitRepository(this, database) { WidgetUpdater.request(this) } }

    /** Looking back: day pages, months and years, the journal. */
    val historyRepository by lazy { HistoryRepository(database) }

    /** Streak and fern, derived from check-ins. */
    val streakRepository by lazy { StreakRepository(this, database, appScope) }

    // ── Health Connect ───────────────────────────────────────────────────────
    val healthConnectManager by lazy { HealthConnectManager(this) }

    /** Writes workouts to Health Connect once the user turns it on (Move settings). */
    val workoutHealthSync by lazy { WorkoutHealthSync(this, database, healthConnectManager, appScope) }

    override fun onCreate() {
        super.onCreate()
        _instance = this
        AppForeground.register(this)
        Sounds.init(this, appScope)
        RestTimer.init(this)
        AppLock.init(this)
        Motion.init(this)
        // Loaded with the first screen, never for a notification or a reboot.
        AppForeground.addListener(object : AppForeground.Listener {
            override fun onActivityShown(activity: Activity, first: Boolean) {
                if (first && Sounds.effectsOn) Sounds.warmUp(SfxKind.EFFECT)
            }

            // Whatever changed while the app was open, the widget has it now.
            override fun onAppHidden() = WidgetUpdater.request(this@HealthifyApp)
        })

        // Before anything reads prefs or opens Room: a restored install can
        // carry prefs that describe a database it doesn't have.
        InstallState.reconcileRestoredPrefs(this)

        // Analytics + Crashlytics follow the user's switch (Profile →
        // Privacy); Crashlytics is also off on debug builds so local crashes
        // don't pollute the production dashboard.
        Analytics.applyConsent(this)

        // Create notification channels
        NotificationChannels.createAll(this)

        UnitsReview.init(this)

        // Re-arm reminders in their own coroutine. The auth launch below can
        // hang or fail (e.g. SHA-1 mismatch on a Play-served install) — if
        // reminders waited on it, no alarms would ever fire on affected
        // devices. AlarmManager.set... is idempotent per reminder id, so
        // re-arming on every launch is safe. Since 1.5.0 nothing is seeded
        // here: onboarding creates the reminders the user picked
        // (ReminderSetup), and an empty table is the user's choice.
        appScope.launch {
            val prefs = getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
            // 1.0.0 scheduled reminders as periodic WorkManager jobs. Reminders
            // moved to AlarmManager long ago, but an install that never got
            // cleaned up can still hold those jobs; drop them once.
            if (!prefs.getBoolean(KEY_LEGACY_WORK_CANCELLED, false)) {
                WorkManager.getInstance(this@HealthifyApp).cancelAllWork()
                prefs.edit().putBoolean(KEY_LEGACY_WORK_CANCELLED, true).apply()
            }
            // The check-in reminder is identified by reminders.kind (v6). The
            // 5 → 6 migration guessed it by label; ≤ 1.4.2 cached the real row
            // id in prefs, which wins once.
            if (!prefs.getBoolean(KEY_KIND_BACKFILL_DONE, false)) {
                val cached = prefs.getInt(KEY_CHECKIN_REMINDER_ID, -1)
                if (cached > 0 && repository.getReminderById(cached) != null) {
                    repository.assignReminderKind(cached, ReminderKind.CHECKIN)
                }
                prefs.edit().putBoolean(KEY_KIND_BACKFILL_DONE, true).apply()
            }
            repository.getEnabledReminders().forEach { reminder ->
                NotificationScheduler.schedule(this@HealthifyApp, reminder)
            }
            StreakAlarm.schedule(this@HealthifyApp)
            // The streak is derived from check-ins; keep the users cache (and
            // Firestore) in step, and give the fern its seed.
            streakRepository.refreshCache()
            // A force-stop drops the widget's alarm; any start brings it back.
            WidgetUpdater.request(this@HealthifyApp)
            foodRepository.prune()
            // Health Connect writes that failed or were queued while it was
            // unavailable. Returns at once while the setting is off.
            workoutHealthSync.syncPending()
        }

        // Sign in to Firebase anonymously (offline-safe). Independent of
        // reminder scheduling above so a failure here cannot break alarms.
        appScope.launch {
            // One-time re-score of stored check-ins when the HealthScore
            // formula changed (v1 used two different formulas for home and
            // history). Local first — it doesn't wait on auth — then the
            // changed rows are pushed once sign-in is up. Firestore is
            // push-only here, so nothing can pull the old scores back.
            val prefs = getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
            val rescored = if (prefs.getInt(KEY_SCORE_VERSION, 1) < HealthScore.VERSION) {
                repository.recomputeAllScores().also {
                    prefs.edit().putInt(KEY_SCORE_VERSION, HealthScore.VERSION).apply()
                }
            } else emptyList()
            // ≤1.0.16 stored imperial input raw as cm/kg; fix it once.
            val repairedUser = UnitsReview.repairOnce(this@HealthifyApp, repository)

            FirebaseSync.ensureSignedIn()
            // Fire-and-forget: each write's await() only returns once the
            // server acks, so a sequential loop would stall offline.
            rescored.forEach { ci -> launch { FirebaseSync.syncCheckIn(ci) } }
            repairedUser?.let { u -> launch { FirebaseSync.syncUser(u) } }
            // 1.5.0 stopped collecting health conditions; remove the copy
            // ≤ 1.4.2 uploaded. Retried every launch until it succeeds.
            if (!prefs.getBoolean(KEY_CONDITIONS_PURGED, false)) launch {
                if (FirebaseSync.deleteLegacyConditions()) {
                    prefs.edit().putBoolean(KEY_CONDITIONS_PURGED, true).apply()
                }
            }
            // Tag crash reports with the anonymous Firebase UID so a single
            // user's crashes are de-duplicated server-side, without storing PII.
            Firebase.auth.currentUser?.uid?.let { Firebase.crashlytics.setUserId(it) }
        }
    }

    companion object {
        private var _instance: HealthifyApp? = null
        val instance get() = _instance!!

        // ── Shared-preferences keys ──────────────────────────────────────
        // PREFS_FILE is the single backing file every key below lives in.
        // Other modules (NotificationsScreen, ReminderReceiver) read the
        // check-in-reminder id directly via SharedPreferences, so the
        // constants need to be visible outside this class.
        const val PREFS_FILE                = "healthify_prefs"

        // ≤ 1.4.2 cached the check-in reminder's row id here; read once by
        // the reminders.kind backfill (see onCreate), never written again.
        const val KEY_CHECKIN_REMINDER_ID   = "checkin_reminder_id"

        // Set once the cached id above has been copied into reminders.kind.
        private const val KEY_KIND_BACKFILL_DONE = "kind_backfill_done"

        // Set once the health conditions ≤ 1.4.2 synced are deleted from Firestore.
        private const val KEY_CONDITIONS_PURGED = "conditions_purged"

        // HealthScore formula version the stored check-ins were scored with.
        private const val KEY_SCORE_VERSION = "health_score_version"

        // Set once the 1.0.0-era WorkManager jobs have been cancelled.
        private const val KEY_LEGACY_WORK_CANCELLED = "legacy_work_cancelled"
    }
}
