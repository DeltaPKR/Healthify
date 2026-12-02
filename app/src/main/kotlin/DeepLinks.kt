package com.healthify.app.nav

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.healthify.app.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate

/**
 * Where a notification, app shortcut or widget tap should land. New ones go
 * at the end: request codes come from the order.
 */
enum class Dest {
    HOME, CHECK_IN, CHECK_IN_YESTERDAY, FOOD, MOVE, INSIGHTS, REMINDERS, WATER_ADD, WORKOUT_START, MEAL_ADD;

    companion object {
        /** A name from an intent extra (also shortcuts.xml); unknown or missing → HOME. */
        fun of(name: String?): Dest = entries.firstOrNull { it.name == name } ?: HOME
    }
}

/**
 * Explicit MainActivity intents carrying a [Dest]. MainActivity is
 * singleTop and these use CLEAR_TOP, so a tap reuses the running app
 * instead of restarting it (an open workout survives).
 */
object DeepLinks {
    const val ACTION_OPEN = "com.healthify.app.action.OPEN"
    const val EXTRA_DEST = "dest"
    private const val REQUEST_BASE = 7_000

    fun intent(context: Context, dest: Dest): Intent =
        Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN
            putExtra(EXTRA_DEST, dest.name)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }

    /** One PendingIntent per destination; [slot] separates several for the same one. */
    fun pendingIntent(context: Context, dest: Dest, slot: Int = 0): PendingIntent =
        PendingIntent.getActivity(
            context,
            REQUEST_BASE + dest.ordinal * 100 + slot,
            intent(context, dest),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    /** The destination [intent] asks for; null for a plain launch, HOME for an unknown one. */
    fun parse(intent: Intent?): Dest? {
        if (intent?.action != ACTION_OPEN) return null
        return Dest.of(intent.getStringExtra(EXTRA_DEST))
    }
}

/** Requests handed from MainActivity's intents to the Compose nav graph. */
object NavRequests {
    val pending = MutableStateFlow<Dest?>(null)
    /** Pager page MainTabs should show next. */
    val tab = MutableStateFlow<Int?>(null)

    fun offer(intent: Intent?) {
        DeepLinks.parse(intent)?.let { pending.value = it }
    }

    fun take(): Dest? = pending.getAndUpdate { null }
    fun takeTab(): Int? = tab.getAndUpdate { null }
}
