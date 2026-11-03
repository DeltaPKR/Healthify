package com.healthify.app.analytics

import android.content.Context
import android.os.Bundle
import com.google.firebase.Firebase
import com.google.firebase.analytics.analytics
import com.google.firebase.crashlytics.crashlytics
import com.healthify.app.BuildConfig
import com.healthify.app.HealthifyApp

/**
 * The only custom analytics events. Parameters are integers, booleans or
 * fixed keys: never a health value, never free text (see the Play Data
 * safety form and PRIVACY_POLICY.md).
 */
sealed class Event(val name: String) {
    abstract val params: Map<String, Any>

    data class CheckInComplete(val late: Boolean, val edit: Boolean, val streak: Int) : Event("check_in_complete") {
        override val params get() = mapOf("late" to late, "edit" to edit, "streak_bucket" to streakBucket(streak))
    }

    data class FreezeUsed(val count: Int) : Event("freeze_used") {
        override val params get() = mapOf("count" to count)
    }

    data class OnboardingComplete(val focusCount: Int, val notificationsOn: Boolean, val healthConnected: Boolean) :
        Event("onboarding_complete") {
        override val params get() = mapOf(
            "focus_count" to focusCount, "notifications_on" to notificationsOn, "health_connected" to healthConnected,
        )
    }

    companion object {
        /** Coarse buckets, so no exact streak length is sent. */
        fun streakBucket(streak: Int): String = when {
            streak <= 0  -> "0"
            streak < 3   -> "1-2"
            streak < 7   -> "3-6"
            streak < 14  -> "7-13"
            streak < 30  -> "14-29"
            else         -> "30+"
        }
    }
}

object Analytics {
    /** Profile → Privacy switch: anonymous usage events and crash reports. On by default. */
    private const val KEY_ENABLED = "analytics_enabled"

    fun enabled(context: Context): Boolean =
        context.getSharedPreferences(HealthifyApp.PREFS_FILE, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, on: Boolean) {
        context.getSharedPreferences(HealthifyApp.PREFS_FILE, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, on).apply()
        applyConsent(context)
    }

    /** Crash reports also stay off on debug builds, whatever the switch says. */
    fun applyConsent(context: Context) {
        val on = enabled(context)
        Firebase.analytics.setAnalyticsCollectionEnabled(on)
        Firebase.crashlytics.setCrashlyticsCollectionEnabled(on && !BuildConfig.DEBUG)
    }

    fun log(event: Event) {
        runCatching {
            val bundle = Bundle()
            event.params.forEach { (k, v) ->
                when (v) {
                    is Boolean -> bundle.putLong(k, if (v) 1L else 0L)
                    is Int     -> bundle.putLong(k, v.toLong())
                    else       -> bundle.putString(k, v.toString())
                }
            }
            Firebase.analytics.logEvent(event.name, bundle)
        }
    }
}
