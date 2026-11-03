package com.healthify.app.data.db

import androidx.room.DeleteColumn
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase

// ═══════════════════════════════════════════════════════════════════════════
// AUTO-MIGRATION SPECS
// One spec per version step that needs more than added tables/columns.
// Each step is covered by MigrationTest (src/androidTest).
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 1 → 2 (app 1.1.0)
 * - users: + unitSystem (added by Room from the entity's column default)
 * - check_ins: − heartRateAvg (heart-rate permission dropped in 1.0.15,
 *   Play "Minimum Scope"; this also deletes values stored by ≤1.0.14)
 * - check_ins: − aiInsight (never written)
 */
@DeleteColumn.Entries(
    DeleteColumn(tableName = "check_ins", columnName = "heartRateAvg"),
    DeleteColumn(tableName = "check_ins", columnName = "aiInsight"),
)
class Migration1To2Spec : AutoMigrationSpec

/**
 * 2 → 3 (app 1.2.0): + water_logs, meal_entries, workout_sessions.
 * The water log becomes the source of truth for a day's glasses, so every
 * existing check-in's water is carried over as one "backfill" log row;
 * check_ins.waterGlasses then still equals its day's log sum.
 */
class Migration2To3Spec : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """INSERT INTO water_logs (date, glasses, loggedAt, source)
               SELECT date, waterGlasses, timestamp, 'backfill'
               FROM check_ins WHERE waterGlasses > 0"""
        )
    }
}

/**
 * 5 → 6 (app 1.5.0)
 * - users: + streakSeedDate/streakSeedCount. The streak is now derived from
 *   check_ins (StreakMath); the seed keeps the counter ≤ 1.4.2 computed, so
 *   an upgrade never resets anyone's streak. + appearance (fern look).
 * - users.conditions cleared: health conditions are no longer collected.
 * - reminders: + kind. The seeded "Daily Check-in" row (lowest id) becomes
 *   kind 'checkin'; HealthifyApp corrects it from the 1.4.2 prefs id once.
 */
class Migration5To6Spec : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """UPDATE users SET streakSeedDate = lastStreakDate, streakSeedCount = currentStreak
               WHERE currentStreak > 0 AND lastStreakDate != ''"""
        )
        db.execSQL("UPDATE users SET conditions = ''")
        db.execSQL(
            """UPDATE reminders SET kind = 'checkin' WHERE id =
               (SELECT MIN(id) FROM reminders WHERE label = 'Daily Check-in' AND category = 'wellness')"""
        )
    }
}
