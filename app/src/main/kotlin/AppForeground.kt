package com.healthify.app

import android.app.Activity
import android.app.Application
import android.os.Bundle

/**
 * Whether any of the app's screens is showing. The rest-timer alarm stays
 * quiet while one is, the app lock times how long none was, and sounds load
 * with the first one. Rotation doesn't count as leaving.
 */
object AppForeground : Application.ActivityLifecycleCallbacks {

    interface Listener {
        /** [activity] became visible. [first] when the app wasn't showing before. */
        fun onActivityShown(activity: Activity, first: Boolean) {}
        /** Nothing of the app is visible any more. */
        fun onAppHidden() {}
    }

    private var started = 0
    private val listeners = mutableListOf<Listener>()

    val visible: Boolean get() = started > 0

    fun register(app: Application) = app.registerActivityLifecycleCallbacks(this)

    fun addListener(listener: Listener) { listeners += listener }

    override fun onActivityStarted(activity: Activity) {
        val first = started == 0
        started++
        listeners.forEach { it.onActivityShown(activity, first) }
    }

    override fun onActivityStopped(activity: Activity) {
        started = (started - 1).coerceAtLeast(0)
        if (started == 0 && !activity.isChangingConfigurations) listeners.forEach { it.onAppHidden() }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityResumed(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
