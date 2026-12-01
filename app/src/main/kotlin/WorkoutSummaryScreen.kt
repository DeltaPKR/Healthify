package com.healthify.app.ui.workout

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.healthify.app.Entitlements
import com.healthify.app.Feature
import com.healthify.app.data.db.WorkoutSessionEntity
import com.healthify.app.health.WorkoutHealthSync
import com.healthify.app.logs.ActivityType
import com.healthify.app.sound.Sfx
import com.healthify.app.sound.Sounds
import com.healthify.app.ui.move.HealthConnectOffer
import com.healthify.app.ui.snack.Snacks
import com.healthify.app.ui.theme.*
import com.healthify.app.units.UnitSystem
import com.healthify.app.workout.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val Accent = Green

/**
 * A finished workout: length, sets, volume, records and first-time
 * baselines, then every set. Opened right after finishing ([fresh], with
 * confetti when there's a record) or later from the Move tab.
 */
@Composable
fun WorkoutSummaryScreen(
    repo: WorkoutRepository,
    healthSync: WorkoutHealthSync,
    sessionId: Long,
    fresh: Boolean,
    unit: UnitSystem,
    showCalories: Boolean,
    onDone: () -> Unit,
    /** A workout was started from here. */
    onStarted: (Long) -> Unit,
) {
    val summary by produceState<WorkoutSummary?>(null, sessionId) { value = repo.summary(sessionId) }
    // Live row, for hcSyncedAt: the Health Connect write lands after finishing.
    val live by remember(sessionId) { repo.sessionFlow(sessionId) }.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    val active by remember { repo.activeSessionFlow() }.collectAsState(initial = null)
    var askDelete by remember { mutableStateOf(false) }
    var askBusy by remember { mutableStateOf<WorkoutSessionEntity?>(null) }
    var editNotes by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var confetti by remember { mutableIntStateOf(0) }

    val s = summary
    val records = s?.sets.orEmpty().filter { it.prType != null }
    val recordCount = records.sumOf { PrType.parse(it.prType).size }
    LaunchedEffect(s) {
        if (s != null && fresh && (records.isNotEmpty() || s.sets.isNotEmpty())) {
            delay(250)
            confetti = 1
            Sounds.play(if (records.isNotEmpty()) Sfx.MILESTONE else Sfx.COMPLETE)
        }
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TabHeader(if (fresh) "Workout done" else (s?.session?.title ?: "Workout"), kicker = s?.let { dateLabel(it.session.date) }, onBack = onDone) {
                    if (s != null && !fresh) GlassIconButton(Icons.Rounded.Delete, "Delete workout", { askDelete = true }, tint = Coral)
                }
            },
            bottomBar = {
                if (fresh) Box(Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
                    GlowButton("Done", onDone, height = 56.dp)
                }
            },
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0)
        ) { pad ->
            val sum = s ?: return@Scaffold
            val session = sum.session
            val working = sum.sets.filter { !it.isWarmup }
            val volume = WorkoutMath.volumeKg(sum.sets)
            Column(
                Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                GlassCard(Modifier.fillMaxWidth(), tint = Accent) {
                    Column(Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconOrb(Accent, size = 52.dp) { Text(ActivityType.of(session.activityType).emoji, fontSize = 24.sp) }
                            Spacer(Modifier.width(14.dp))
                            Column {
                                Text(session.title, style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                                Text(
                                    if (recordCount > 0) "$recordCount new record${if (recordCount == 1) "" else "s"} 🏆"
                                    else "Nice work. Every session counts.",
                                    style = MaterialTheme.typography.bodyMedium, color = TextMuted
                                )
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(Modifier.fillMaxWidth()) {
                            Stat("${session.durationMin} min", "Time", Modifier.weight(1f))
                            Stat("${working.size}", if (working.size == 1) "Set" else "Sets", Modifier.weight(1f))
                            if (volume > 0f) Stat(Weight.format(volume, unit), "Volume", Modifier.weight(1.3f))
                            if (showCalories) session.kcalEstimate?.let { Stat("≈ ${it.toInt()}", "kcal (estimate)", Modifier.weight(1.2f)) }
                        }
                    }
                }

                if (fresh) HealthConnectOffer(healthSync)

                if (records.isNotEmpty() || sum.firstTimes.isNotEmpty()) {
                    GlassCard(Modifier.fillMaxWidth(), tint = Gold) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionLabel(if (records.isNotEmpty()) "Records" else "First times")
                            records.forEach { set ->
                                val name = sum.exercises[set.exerciseId]?.name ?: "Exercise"
                                PrType.parse(set.prType).forEach { type ->
                                    RecordLine("🏆", name, "${type.label}: ${recordValue(type, set, unit)}")
                                }
                            }
                            sum.firstTimes.forEach { id ->
                                val best = sum.sets.filter { it.exerciseId == id && !it.isWarmup }
                                    .maxWithOrNull(compareBy({ it.weightKg ?: 0f }, { it.reps ?: 0 }, { it.durationSec ?: 0 }))
                                RecordLine("📍", sum.exercises[id]?.name ?: "Exercise",
                                    "First time: your baseline" + (best?.let { " is ${it.label(unit)}" } ?: ""))
                            }
                        }
                    }
                }

                val bySlot = sum.sets.groupBy { it.slot }
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionLabel("Sets")
                        if (bySlot.isEmpty()) Text("No sets logged.", style = MaterialTheme.typography.bodyMedium, color = TextMuted)
                        bySlot.values.forEach { list ->
                            val name = sum.exercises[list.first().exerciseId]?.name ?: "Exercise"
                            Column {
                                Text(name, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                Text(
                                    list.sortedBy { it.setIndex }.joinToString("  ·  ") {
                                        it.label(unit, compact = true) + (if (it.isWarmup) " (w)" else "") + (if (it.prType != null) " 🏆" else "")
                                    },
                                    style = MaterialTheme.typography.bodyMedium, color = TextMuted
                                )
                            }
                        }
                    }
                }
                val notes = live?.notes ?: session.notes
                GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), onClick = { editNotes = true }) {
                    Row(Modifier.padding(18.dp)) {
                        Text("📝", fontSize = 20.sp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                notes.ifBlank { "Add a note" }, style = MaterialTheme.typography.bodyLarge,
                                color = if (notes.isBlank()) TextMuted else TextPrimary
                            )
                            if (notes.isBlank()) Text("How it felt, what to change. Stays on this phone.", style = MaterialTheme.typography.bodySmall, color = TextDim)
                        }
                    }
                }

                val hasPlan = remember(session.plan) { WorkoutPlan.fromJson(session.plan).isNotEmpty() }
                if (hasPlan) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!fresh) GhostButton("Do it again", {
                        val busy = active
                        if (busy != null) askBusy = busy
                        else scope.launch { onStarted(repo.startAgain(session)) }
                    }, Modifier.weight(1f), color = Accent)
                    if (Entitlements.has(Feature.CUSTOM_ROUTINES)) {
                        GhostButton("Save as routine", { naming = true }, Modifier.weight(1f))
                    }
                }

                if (showCalories && session.kcalEstimate != null) {
                    Text("Calories are a rough estimate from the activity type, your weight and the time.",
                        style = MaterialTheme.typography.bodySmall, color = TextDim)
                }
                if (live?.hcSyncedAt != null) {
                    Text("🔗 Saved to Health Connect", style = MaterialTheme.typography.bodySmall, color = TextDim)
                }
                Spacer(Modifier.height(LocalBottomBarClearance.current + 8.dp))
            }
        }
        ConfettiBurst(confetti, Modifier.fillMaxSize(), origin = Offset(0.5f, 0.25f), intensity = if (records.isNotEmpty()) 1.8f else 1f)
    }

    askBusy?.let { busy ->
        BusyDialog(
            busy,
            onResume = { askBusy = null; onStarted(busy.id) },
            onReplace = {
                askBusy = null
                scope.launch {
                    RestTimer.stopFor(busy.id)
                    repo.discard(busy.id)
                    s?.let { onStarted(repo.startAgain(it.session)) }
                }
            },
            onDismiss = { askBusy = null }
        )
    }
    if (editNotes) TextDialog(
        label = "Notes", title = "How was it?", initial = live?.notes ?: s?.session?.notes.orEmpty(),
        placeholder = "e.g. Felt strong. More weight on rows next time.", lines = 4, max = 500,
        onSave = { editNotes = false; scope.launch { repo.setNotes(sessionId, it) } },
        onDismiss = { editNotes = false }
    )
    if (naming) s?.let { sum ->
        TextDialog(
            label = "Save as routine", title = "Name your routine", initial = sum.session.title,
            placeholder = "e.g. Monday push day", lines = 1, max = 40, required = true,
            onSave = { name ->
                naming = false
                scope.launch {
                    repo.saveAsRoutine(sum.session, name)
                    Snacks.show("Saved to your routines", "💪")
                }
            },
            onDismiss = { naming = false }
        )
    }
    if (askDelete) {
        ConfirmDialog(
            emoji = "🗑️", title = "Delete this workout?",
            message = "Its sets and any records it set are removed. This can't be undone.",
            confirmLabel = "Delete",
            onConfirm = { askDelete = false; scope.launch { repo.delete(sessionId); onDone() } },
            onDismiss = { askDelete = false }
        )
    }
}

/** One text field to fill in. */
@Composable
private fun TextDialog(
    label: String, title: String, initial: String, placeholder: String, lines: Int, max: Int,
    onSave: (String) -> Unit, onDismiss: () -> Unit, required: Boolean = false,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    GlassDialog(onDismiss = onDismiss, accent = Accent) {
        LaunchedEffect(Unit) { delay(200); runCatching { focus.requestFocus() } }
        Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = Accent)
        Spacer(Modifier.height(4.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = text, onValueChange = { text = it.take(max) },
            placeholder = { Text(placeholder, color = TextDim) },
            singleLine = lines == 1, minLines = lines,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = if (lines == 1) ImeAction.Done else ImeAction.Default
            ),
            shape = RoundedCornerShape(16.dp), colors = glassFieldColors(Accent), modifier = Modifier.fillMaxWidth().focusRequester(focus)
        )
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton("Cancel", onDismiss, Modifier.weight(1f))
            GlowButton("Save", { Sounds.play(Sfx.POP); onSave(text.trim()) }, Modifier.weight(1f), enabled = !required || text.isNotBlank(), height = 52.dp)
        }
    }
}

private fun recordValue(type: PrType, set: com.healthify.app.data.db.WorkoutSetEntity, unit: UnitSystem): String = when (type) {
    PrType.WEIGHT -> "${Weight.format(set.weightKg ?: 0f, unit)} × ${set.reps ?: 0}"
    PrType.E1RM   -> WorkoutMath.epley(set.weightKg, set.reps)?.let { "≈ ${Weight.format(it.toFloat(), unit)}" } ?: "—"
    PrType.REPS   -> "${set.reps ?: 0} reps"
    PrType.TIME   -> WorkoutMath.shortDuration(set.durationSec ?: 0)
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = TABULAR), color = TextPrimary,
            textAlign = TextAlign.Center, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextMuted, textAlign = TextAlign.Center)
    }
}

@Composable
private fun RecordLine(emoji: String, title: String, detail: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(emoji, fontSize = 18.sp)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
    }
}

private val DateFormat = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.US)

private fun dateLabel(iso: String): String =
    runCatching { LocalDate.parse(iso).format(DateFormat) }.getOrDefault(iso)
