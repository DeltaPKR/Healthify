package com.healthify.app.ui.logs

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.healthify.app.data.db.WaterLogEntity
import com.healthify.app.data.repository.AppRepository
import com.healthify.app.data.repository.LogRepository
import com.healthify.app.logs.LogSource
import com.healthify.app.sound.Sfx
import com.healthify.app.sound.Sounds
import com.healthify.app.time.DayClock
import com.healthify.app.time.WellnessDay
import com.healthify.app.ui.theme.*
import com.healthify.app.ui.workout.Stepper
import com.healthify.app.units.UnitSystem
import com.healthify.app.units.Units
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.util.Date

private val WaterTint = Color(0xFF6FD6FF)

/**
 * One day's water: add one, two or three glasses, take any entry back, and
 * set how big a glass is and how many to aim for. Opened from the water
 * ring, a long press on Home's water tile, the Food tab and the day page.
 */
@Composable
fun WaterSheet(
    date: String,
    logRepo: LogRepository,
    repo: AppRepository,
    onDismiss: () -> Unit,
) {
    val user by remember { repo.getUser() }.collectAsState(initial = null)
    val logs by remember(date) { logRepo.waterLogsFlow(date) }.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val u = user ?: return
    val list = logs ?: return
    val unit = UnitSystem.of(u.unitSystem)
    val goal = u.waterGoalGlasses.coerceAtLeast(1)
    val total = list.sumOf { it.glasses }
    val isToday = date == DayClock.todayIso()
    // Undo lives in the sheet: a snackbar would sit behind it.
    var removed by remember { mutableStateOf<WaterLogEntity?>(null) }

    fun add(glasses: Int) {
        haptics.tick()
        Sounds.water(total, total + glasses, goal)
        removed = null
        scope.launch { logRepo.changeWater(glasses, LogSource.HOME, date) }
    }

    GlassDialog(onDismiss = onDismiss, accent = WaterTint) {
        Text(
            if (isToday) "WATER TODAY" else "WATER",
            style = MaterialTheme.typography.labelSmall, color = WaterTint
        )
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val fill by rememberSweep((total.toFloat() / goal).coerceIn(0f, 1f), durationMs = 700)
            Box(Modifier.size(112.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val sw = 11.dp.toPx()
                    val arc = Size(size.width - sw, size.height - sw)
                    val tl = Offset(sw / 2, sw / 2)
                    drawArc(WaterTint.copy(alpha = 0.14f), -90f, 360f, false, tl, arc, style = Stroke(sw))
                    drawArc(
                        Brush.linearGradient(listOf(Color(0xFF2F8BFF), WaterTint)), -90f, 360f * fill, false, tl, arc,
                        style = Stroke(sw, cap = StrokeCap.Round)
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$total", style = MaterialTheme.typography.headlineLarge.copy(fontFeatureSettings = TABULAR), color = TextPrimary)
                    Text("of $goal", style = MaterialTheme.typography.labelMedium, color = TextMuted)
                }
            }
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(Units.formatVolume(total * u.glassMl, unit), style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
                Text(
                    if (total >= goal) "Goal reached 🎉"
                    else "${Units.formatVolume((goal - total) * u.glassMl, unit)} to go",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (total >= goal) Green else TextMuted
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1, 2, 3).forEach { n ->
                GlassCard(
                    Modifier.weight(1f), shape = RoundedCornerShape(18.dp), tint = WaterTint,
                    onClick = { add(n) }
                ) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("+$n", style = MaterialTheme.typography.titleLarge, color = WaterTint)
                        Text(
                            Units.formatVolume(n * u.glassMl, unit),
                            style = MaterialTheme.typography.labelMedium, color = TextMuted, maxLines = 1
                        )
                    }
                }
            }
        }

        if (list.isNotEmpty() || removed != null) {
            Spacer(Modifier.height(18.dp))
            FieldLabel("Logged")
            list.forEach { log ->
                WaterRow(log, date, Units.formatVolume(log.glasses * u.glassMl, unit)) {
                    haptics.tick()
                    Sounds.play(Sfx.UNDROP)
                    removed = log
                    scope.launch { logRepo.removeWaterLog(log) }
                }
            }
            removed?.let { log ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("${glasses(log.glasses)} removed", style = MaterialTheme.typography.bodyMedium, color = TextMuted,
                        modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        haptics.tick()
                        Sounds.play(Sfx.REMOVE)
                        removed = null
                        scope.launch { logRepo.restoreWaterLog(log) }
                    }) { Text("Undo", color = Green) }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Stepper(
            "One glass", Units.formatVolume(u.glassMl, unit),
            onMinus = { scope.launch { repo.setWaterPrefs(goal, Units.stepGlass(u.glassMl, -1, unit)) } },
            onPlus = { scope.launch { repo.setWaterPrefs(goal, Units.stepGlass(u.glassMl, 1, unit)) } }
        )
        Stepper(
            "Daily goal", glasses(goal),
            onMinus = { scope.launch { repo.setWaterPrefs((goal - 1).coerceAtLeast(1), u.glassMl) } },
            onPlus = { scope.launch { repo.setWaterPrefs((goal + 1).coerceAtMost(30), u.glassMl) } }
        )
        Spacer(Modifier.height(16.dp))
        GlowButton("Done", onDismiss, accent = WaterTint, height = 52.dp)
    }
}

private fun glasses(n: Int) = if (n == 1) "1 glass" else "$n glasses"

@Composable
private fun WaterRow(log: WaterLogEntity, date: String, volume: String, onRemove: () -> Unit) {
    val context = LocalContext.current
    val timeFormat = remember { DateFormat.getTimeFormat(context) }
    // Logged for a day that had already passed: the clock time says nothing.
    val sameDay = WellnessDay.dayOf(Instant.ofEpochMilli(log.loggedAt), DayClock.zone()) == LocalDate.parse(date)
    val from = when (log.source) {
        LogSource.NOTIFICATION -> "from a reminder"
        LogSource.CHECKIN      -> "in the check-in"
        LogSource.WIDGET       -> "from the widget"
        LogSource.TILE         -> "from Quick Settings"
        LogSource.SHORTCUT     -> "from the app icon"
        else                   -> null
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("${glasses(log.glasses)} · $volume", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Text(
                listOfNotNull(if (sameDay) timeFormat.format(Date(log.loggedAt)) else "added later", from).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = TextMuted, textAlign = TextAlign.Start
            )
        }
        IconButton(onClick = onRemove) {
            Icon(Icons.Rounded.Close, "Remove ${glasses(log.glasses)}", tint = TextMuted, modifier = Modifier.size(20.dp))
        }
    }
}
