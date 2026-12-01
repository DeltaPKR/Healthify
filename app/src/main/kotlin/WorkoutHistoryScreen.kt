package com.healthify.app.ui.workout

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.healthify.app.data.db.WorkoutSessionEntity
import com.healthify.app.data.repository.LogRepository
import com.healthify.app.logs.ActivityType
import com.healthify.app.logs.LogSource
import com.healthify.app.sound.Sfx
import com.healthify.app.sound.Sounds
import com.healthify.app.ui.logs.ActivityLogDialog
import com.healthify.app.ui.move.ActivityRow
import com.healthify.app.ui.snack.Snacks
import com.healthify.app.ui.theme.*
import com.healthify.app.workout.WorkoutMath
import com.healthify.app.workout.WorkoutRepository
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val MonthTitle = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)
private val ItemDate = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)

/** Every finished workout and activity by month, newest first, with what they add up to. */
@Composable
fun WorkoutHistoryScreen(
    repo: WorkoutRepository,
    logRepo: LogRepository,
    showCalories: Boolean,
    onBack: () -> Unit,
    onOpenSummary: (Long) -> Unit,
) {
    val all by remember { repo.finishedFlow() }.collectAsState(initial = null)
    var type by rememberSaveable { mutableStateOf<ActivityType?>(null) }
    var editing by remember { mutableStateOf<WorkoutSessionEntity?>(null) }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = { TabHeader("Workouts", kicker = "Everything you've done", onBack = onBack) },
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0)
    ) { pad ->
        val list = all ?: return@Scaffold
        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(pad).padding(24.dp), contentAlignment = Alignment.Center) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(26.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("🏃", fontSize = 42.sp)
                        Spacer(Modifier.height(10.dp))
                        Text("Nothing yet", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Workouts you finish and activities you log on the Move tab are listed here.",
                            style = MaterialTheme.typography.bodyMedium, color = TextMuted, textAlign = TextAlign.Center
                        )
                    }
                }
            }
            return@Scaffold
        }
        val types = remember(list) {
            list.groupingBy { ActivityType.of(it.activityType) }.eachCount().toList().sortedByDescending { it.second }.map { it.first }
        }
        val shown = remember(list, type) { list.filter { type == null || ActivityType.of(it.activityType) == type } }
        val months = remember(shown) {
            shown.groupBy { runCatching { YearMonth.from(LocalDate.parse(it.date)) }.getOrDefault(YearMonth.of(2000, 1)) }.toList()
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = LocalBottomBarClearance.current + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "totals") {
                GlassCard(Modifier.fillMaxWidth(), tint = Green) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 18.dp, horizontal = 12.dp)) {
                        Total("${shown.size}", "logged", Modifier.weight(1f))
                        Total(WorkoutMath.longDuration(shown.sumOf { it.durationMin }), "moving", Modifier.weight(1f))
                        Total(WorkoutMath.longDuration(shown.maxOfOrNull { it.durationMin } ?: 0), "longest", Modifier.weight(1f))
                    }
                }
            }
            if (types.size > 1) item(key = "types") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(types) { t -> GlassChip(t.label, selected = type == t, leading = t.emoji, onClick = { type = if (type == t) null else t }) }
                }
            }
            months.forEach { (month, rows) ->
                item(key = "m$month") {
                    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(month.format(MonthTitle).uppercase(Locale.US), style = MaterialTheme.typography.labelSmall, color = TextMuted, modifier = Modifier.weight(1f))
                        Text(
                            "${rows.size} · ${WorkoutMath.longDuration(rows.sumOf { it.durationMin })}",
                            style = MaterialTheme.typography.labelMedium, color = TextDim
                        )
                    }
                }
                item(key = "c$month") {
                    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                            rows.forEach { w ->
                                val day = runCatching { LocalDate.parse(w.date).format(ItemDate) }.getOrDefault(w.date)
                                ActivityRow(w, showCalories, day) { if (w.source == LogSource.WORKOUT) onOpenSummary(w.id) else editing = w }
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { w ->
        ActivityLogDialog(
            existing  = w,
            date      = w.date,
            onSave    = { t, minutes, startedAt ->
                scope.launch { logRepo.updateActivity(w, t, minutes, startedAt) }
                editing = null
            },
            onDelete  = {
                Sounds.play(Sfx.REMOVE)
                scope.launch {
                    logRepo.deleteWorkout(w)
                    Snacks.undo("${ActivityType.of(w.activityType).label} deleted", "🗑️") { logRepo.restoreActivity(w) }
                }
                editing = null
            },
            onDismiss = { editing = null }
        )
    }
}

@Composable
private fun Total(value: String, label: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = TABULAR), color = TextPrimary, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelMedium, color = TextMuted)
    }
}
