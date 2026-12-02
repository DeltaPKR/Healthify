package com.healthify.app.widget

import android.app.Activity
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.healthify.app.HealthifyApp
import com.healthify.app.MainActivity
import com.healthify.app.R
import com.healthify.app.logs.LogSource
import com.healthify.app.nav.DeepLinks
import com.healthify.app.nav.Dest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The launcher's "+1 glass" shortcut: logs it, says so, and never shows a screen. */
class QuickWaterActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = applicationContext as HealthifyApp
        app.appScope.launch {
            val user = app.repository.getUserOnce()
            val text = if (user?.onboardingComplete != true) "Open Fernday to set it up first" else {
                val total = app.logRepository.changeWater(1, LogSource.SHORTCUT)
                "💧 $total of ${user.waterGoalGlasses.coerceAtLeast(1)} glasses today"
            }
            withContext(Dispatchers.Main) { Toast.makeText(app, text, Toast.LENGTH_SHORT).show() }
        }
        finish()
    }
}

/** Quick Settings: a glass with one tap, and how many it's been. */
class WaterTileService : TileService() {
    private var job: Job? = null

    override fun onStartListening() = refresh()

    override fun onStopListening() { job?.cancel() }

    override fun onClick() {
        val app = applicationContext as HealthifyApp
        app.appScope.launch {
            if (app.repository.getUserOnce()?.onboardingComplete != true) {
                withContext(Dispatchers.Main) { openApp() }
                return@launch
            }
            app.logRepository.changeWater(1, LogSource.TILE)
            show(app)
        }
    }

    private fun refresh() {
        val app = applicationContext as HealthifyApp
        job?.cancel()
        job = app.appScope.launch { show(app) }
    }

    private suspend fun show(app: HealthifyApp) {
        val (m, _) = WidgetUpdater.load(app)
        withContext(Dispatchers.Main) {
            val tile = qsTile ?: return@withContext
            tile.label = getString(R.string.tile_water)
            tile.icon = Icon.createWithResource(this@WaterTileService, R.drawable.ic_stat_water)
            tile.state = if (m.ready && m.water >= m.waterGoal) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            val line = if (m.ready) m.waterShort else "Set up Fernday"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = line
            tile.contentDescription = "${getString(R.string.tile_water)}. $line"
            runCatching { tile.updateTile() }
        }
    }

    @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
    private fun openApp() {
        val intent = DeepLinks.intent(this, Dest.HOME)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            )
        } else startActivityAndCollapse(intent)
    }

    companion object {
        private fun component(context: Context) = ComponentName(context, WaterTileService::class.java)

        /** Water changed elsewhere; a tile in the open shade follows. */
        fun requestRefresh(context: Context) {
            runCatching { requestListeningState(context, component(context)) }
        }

        val canAdd: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

        /** Asks the system to add the tile; it shows its own confirmation. */
        fun requestAdd(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            val bar = context.getSystemService(StatusBarManager::class.java) ?: return
            runCatching {
                bar.requestAddTileService(
                    component(context), context.getString(R.string.tile_water),
                    Icon.createWithResource(context, R.drawable.ic_stat_water), context.mainExecutor
                ) { result ->
                    if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                        Toast.makeText(context, "The tile is already there", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }
}
