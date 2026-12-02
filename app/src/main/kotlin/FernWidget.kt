package com.healthify.app.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import com.healthify.app.HealthifyApp
import com.healthify.app.R
import com.healthify.app.fern.ArtRenderer
import com.healthify.app.fern.FernModel
import com.healthify.app.fern.FernState
import com.healthify.app.nav.DeepLinks
import com.healthify.app.nav.Dest
import com.healthify.app.notifications.QuickLogReceiver
import com.healthify.app.time.DayClock
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/**
 * The home-screen widget: the fern, the streak, water with "+1", habits and
 * the check-in. Plain RemoteViews; everything it shows comes from [WidgetModel].
 */
class FernWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == WidgetUpdater.ACTION_REFRESH) refresh(context)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        // From Android 12 the launcher picks the layout for the size itself.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) refresh(context)
    }

    override fun onDisabled(context: Context) = WidgetUpdater.cancelAlarm(context)

    private fun refresh(context: Context) {
        val app = context.applicationContext as? HealthifyApp ?: return
        val pending: BroadcastReceiver.PendingResult? = goAsync()
        app.appScope.launch {
            try { WidgetUpdater.update(app) } finally { pending?.finish() }
        }
    }
}

object WidgetUpdater {
    const val ACTION_REFRESH = "com.healthify.app.action.WIDGET_REFRESH"
    private const val REQ_REFRESH = 9_300
    private const val REQ_WATER = 49_000
    /** PendingIntent slot of the widget's taps, apart from notifications'. */
    private const val SLOT = 2
    private const val FERN_PX = 400
    /** Wide enough for the fern and the rows side by side. */
    private const val WIDE_DP = 220

    private var job: Job? = null

    private fun component(context: Context) = ComponentName(context, FernWidgetProvider::class.java)

    private fun ids(context: Context): IntArray =
        runCatching { AppWidgetManager.getInstance(context)?.getAppWidgetIds(component(context)) }.getOrNull() ?: IntArray(0)

    /** Something the widget shows may have changed. Cheap when there is no widget. */
    fun request(app: HealthifyApp) {
        if (ids(app).isEmpty()) return
        job?.cancel()
        job = app.appScope.launch {
            delay(250)   // several changes in a row draw once
            update(app)
        }
    }

    /** Draws every widget now. For receivers, which must finish the work they came for. */
    suspend fun update(app: HealthifyApp) {
        val ids = ids(app)
        if (ids.isEmpty()) { cancelAlarm(app); return }
        arm(app)
        val manager = AppWidgetManager.getInstance(app) ?: return
        val (model, fernState) = load(app)
        val fern = fernState?.let { state -> runCatching { ArtRenderer.trim(ArtRenderer.fern(state, FERN_PX)) }.getOrNull() to FernModel.describe(state) }
        ids.forEach { id -> manager.updateAppWidget(id, views(app, manager, id, model, fern)) }
    }

    /** Today's numbers, for the widget and the tile. */
    suspend fun load(app: HealthifyApp): Pair<WidgetModel, FernState?> {
        val user = app.repository.getUserOnce()
        if (user?.onboardingComplete != true) return WidgetModel.NOT_READY to null
        val snap = app.streakRepository.snapshot()
        val today = DayClock.todayIso()
        val habits = app.habitRepository.onDay(today)
        val model = WidgetModel.of(
            snap.streak, app.logRepository.waterTotal(today), user.waterGoalGlasses,
            habits.count { it.done }, habits.size
        )
        return model to snap.fern
    }

    private fun views(context: Context, manager: AppWidgetManager, id: Int, m: WidgetModel, fern: Pair<Bitmap?, String>?): RemoteViews {
        val small = draw(context, R.layout.widget_small, m, fern, wide = false)
        val wide = draw(context, R.layout.widget_wide, m, fern, wide = true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return RemoteViews(mapOf(SizeF(100f, 100f) to small, SizeF(WIDE_DP.toFloat(), 100f) to wide))
        }
        val width = manager.getAppWidgetOptions(id)?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, WIDE_DP) ?: WIDE_DP
        return if (width >= WIDE_DP) wide else small
    }

    private fun draw(context: Context, layout: Int, m: WidgetModel, fern: Pair<Bitmap?, String>?, wide: Boolean): RemoteViews =
        RemoteViews(context.packageName, layout).apply {
            fern?.first?.let { setImageViewBitmap(R.id.w_fern, it) }
                ?: setImageViewResource(R.id.w_fern, R.drawable.ic_launcher_foreground)
            setContentDescription(R.id.w_fern, fern?.second?.let { "Your fern: $it" } ?: "Fernday")
            setTextViewText(R.id.w_streak, m.streak)
            setTextViewText(R.id.w_action, if (!m.due && !wide) "Done ✓" else if (!wide && m.dest == Dest.CHECK_IN_YESTERDAY) "Save it" else m.action)
            setInt(R.id.w_action, "setBackgroundResource", if (m.due) R.drawable.widget_pill else R.drawable.widget_pill_quiet)
            setTextColor(R.id.w_action, if (m.due) 0xFF06121C.toInt() else 0xFF8CF0CE.toInt())
            setContentDescription(R.id.w_action, m.action)

            val show = if (m.ready) View.VISIBLE else View.GONE
            setViewVisibility(R.id.w_plus, show)
            if (wide) {
                setViewVisibility(R.id.w_water, show)
                setViewVisibility(R.id.w_water_bar, show)
                setTextViewText(R.id.w_water, m.waterLine)
                setProgressBar(R.id.w_water_bar, 100, m.waterPercent, false)
                setViewVisibility(R.id.w_habits, if (m.ready && m.habitsLine != null) View.VISIBLE else View.GONE)
                setTextViewText(R.id.w_habits, m.habitsLine.orEmpty())
            } else {
                setTextViewText(R.id.w_plus, "💧 ${m.water}/${m.waterGoal}")
            }
            setContentDescription(R.id.w_plus, "Add a glass of water. ${m.waterShort} so far")

            setOnClickPendingIntent(android.R.id.background, DeepLinks.pendingIntent(context, Dest.HOME, SLOT))
            setOnClickPendingIntent(R.id.w_action, DeepLinks.pendingIntent(context, m.dest, SLOT))
            setOnClickPendingIntent(R.id.w_plus, QuickLogReceiver.widgetIntent(context, REQ_WATER))
        }

    // ── Refresh at set hours, only while a widget exists ─────────────────────

    private fun refreshIntent(context: Context, flag: Int): PendingIntent? = PendingIntent.getBroadcast(
        context, REQ_REFRESH,
        Intent(context, FernWidgetProvider::class.java).setAction(ACTION_REFRESH),
        flag or PendingIntent.FLAG_IMMUTABLE
    )

    /** Inexact and without waking the phone: nobody is looking at the widget while it sleeps. */
    private fun arm(context: Context) {
        val pi = refreshIntent(context, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        val at = WidgetModel.nextRefresh(Instant.now(), ZoneId.systemDefault()).toEpochMilli() + 60_000L
        (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).set(AlarmManager.RTC, at, pi)
    }

    fun cancelAlarm(context: Context) {
        refreshIntent(context, PendingIntent.FLAG_NO_CREATE)?.let {
            (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(it)
            it.cancel()
        }
    }

    // ── Adding it from inside the app ────────────────────────────────────────

    fun hasWidget(context: Context): Boolean = ids(context).isNotEmpty()

    fun canPin(context: Context): Boolean =
        runCatching { AppWidgetManager.getInstance(context)?.isRequestPinAppWidgetSupported == true }.getOrDefault(false)

    /** Asks the launcher to add the widget; it shows its own confirmation. */
    fun pin(context: Context): Boolean =
        runCatching { AppWidgetManager.getInstance(context).requestPinAppWidget(component(context), null, null) }.getOrDefault(false)
}
