package com.healthify.app

import android.content.Context
import com.healthify.app.data.db.AppDatabase
import com.healthify.app.ui.dashboard.WhatsNew

/**
 * Android Auto Backup used to restore healthify_prefs onto a new phone while
 * the database (deliberately excluded) started empty. Flags that describe
 * the database — "defaults seeded", the cached check-in reminder id, "already
 * asked for notifications" — then lied: no reminders, no permission prompt.
 * 1.5.0 excludes the prefs from backup too (res/xml); this cleans up what an
 * older backup may still restore.
 */
object InstallState {

    private val DB_COUPLED_KEYS = listOf(
        "default_reminders_seeded",
        HealthifyApp.KEY_CHECKIN_REMINDER_ID,
        KEY_NOTIF_PERM_ASKED,
        KEY_HC_PERMS_ASKED,
        "health_score_version",
        "legacy_units_repair_done",
        "units_review_pending",
        "hc_pending_deletes",
        "db_snapshot_version_code",
        "kind_backfill_done",
        "freeze_seen_through",
        KEY_FERN_INTRO_SEEN,
        WhatsNew.KEY,
    )

    /**
     * Runs first in Application.onCreate. Acts only when Room has never
     * created the database on this install (a fresh or restored install);
     * every existing install has the file, so nothing changes for them.
     */
    fun reconcileRestoredPrefs(context: Context) {
        if (context.getDatabasePath(AppDatabase.NAME).exists()) return
        val prefs = context.getSharedPreferences(HealthifyApp.PREFS_FILE, Context.MODE_PRIVATE)
        val stale = DB_COUPLED_KEYS.filter { prefs.contains(it) }
        if (stale.isEmpty()) return
        prefs.edit().apply { stale.forEach { remove(it) } }.apply()
    }
}
