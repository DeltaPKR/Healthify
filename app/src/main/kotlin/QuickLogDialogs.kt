package com.healthify.app.ui.logs

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.healthify.app.HealthifyApp
import com.healthify.app.data.db.MealEntryEntity
import com.healthify.app.data.db.WorkoutSessionEntity
import com.healthify.app.logs.ActivityType
import com.healthify.app.logs.MealQuality
import com.healthify.app.logs.MealType
import com.healthify.app.sound.Sfx
import com.healthify.app.sound.Sounds
import com.healthify.app.time.DayClock
import com.healthify.app.time.WellnessDay
import com.healthify.app.ui.notifications.TimeStepper
import com.healthify.app.ui.notifications.formatTime
import com.healthify.app.ui.theme.*
import com.healthify.app.units.Decimals
import com.healthify.app.units.Units
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

// Dialogs shared by Home's quick-log row, the Food tab and the Move tab.

private const val MAX_MEAL_NAME = 60

/**
 * Log or edit one meal: slot, optional name, and how it went. [existing]
 * null means a new entry. [onDelete] is shown only when editing.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MealLogDialog(
    existing: MealEntryEntity?,
    initialType: MealType,
    /** [grams] is the edited amount for a food-based entry, [loggedAt] its changed time; else null. */
    onSave: (type: MealType, name: String, quality: MealQuality, grams: Float?, loggedAt: Long?) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
    /** New entries only: start from a meal logged before. */
    initialName: String = "",
    initialQuality: MealQuality? = null,
    /** New entries only: what this slot usually gets, and logging one of them again at once. */
    usual: (suspend (MealType) -> List<MealEntryEntity>)? = null,
    onRepeat: (MealEntryEntity, MealType) -> Unit = { _, _ -> },
    /** New entries only: look a food up instead. */
    onSearch: ((MealType) -> Unit)? = null,
) {
    var type by remember { mutableStateOf(existing?.let { MealType.of(it.mealType) } ?: initialType) }
    val usualMeals by produceState(emptyList<MealEntryEntity>(), type) { value = usual?.invoke(type).orEmpty() }
    var name by remember { mutableStateOf(existing?.name ?: initialName) }
    var quality by remember { mutableStateOf(MealQuality.of(existing?.quality) ?: initialQuality) }
    // When it was eaten, for an entry that already exists.
    val loggedTime = remember { existing?.let { Instant.ofEpochMilli(it.loggedAt).atZone(DayClock.zone()).toLocalTime() } }
    var time by remember { mutableStateOf(loggedTime) }
    // Food-based entries (logged from search/scan) can change their amount.
    var grams by remember { mutableStateOf(existing?.grams?.let { Units.plain(it, 0) } ?: "") }
    val haptics = rememberHaptics()

    GlassDialog(onDismiss = onDismiss, accent = Gold) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (existing == null) "LOG A MEAL" else "EDIT MEAL",
                    style = MaterialTheme.typography.labelSmall, color = Gold)
                Spacer(Modifier.height(4.dp))
                Text("What did you have?", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
            }
            IconOrb(Gold, size = 52.dp) { Text(type.emoji, fontSize = 24.sp) }
        }

        Spacer(Modifier.height(18.dp))
        FieldLabel("Meal")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MealType.entries.forEach { t ->
                GlassChip(t.label, selected = type == t, onClick = { type = t }, color = Gold, leading = t.emoji)
            }
        }

        if (usualMeals.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            FieldLabel("Your usual: tap to log")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                usualMeals.forEach { m ->
                    GlassChip(
                        m.name, selected = false, color = Gold,
                        leading = MealQuality.of(m.quality)?.emoji,
                        onClick = { haptics.confirm(); Sounds.play(Sfx.POP); onRepeat(m, type) }
                    )
                }
            }
        }
        if (onSearch != null) {
            Spacer(Modifier.height(14.dp))
            GhostButton("🔍  Search or scan a food", { onSearch(type) }, color = Gold, height = 46.dp)
        }

        Spacer(Modifier.height(16.dp))
        FieldLabel("Name (optional)")
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(MAX_MEAL_NAME) },
            placeholder = { Text("e.g. Oatmeal with berries", color = TextDim) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = glassFieldColors(Gold)
        )

        if (existing?.grams != null) {
            Spacer(Modifier.height(16.dp))
            FieldLabel("Amount")
            OutlinedTextField(
                value = grams,
                onValueChange = { grams = Decimals.clean(it, 6) },
                singleLine = true,
                suffix = { Text("g", color = TextMuted) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = glassFieldColors(Gold)
            )
        }

        time?.let { t ->
            Spacer(Modifier.height(16.dp))
            TimeField("Time", t.hour, t.minute, Gold) { h, m -> time = LocalTime.of(h, m) }
        }

        Spacer(Modifier.height(16.dp))
        FieldLabel(if (quality == null) "How was it? Pick one to save" else "How was it?")
        MealQuality.entries.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { q ->
                    ChoiceTile(
                        emoji = q.emoji,
                        label = q.label,
                        selected = quality == q,
                        color = Gold,
                        onClick = { haptics.tick(); quality = q },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (onDelete != null) GhostButton("Delete", onDelete, Modifier.weight(1f), color = Coral)
            else GhostButton("Cancel", onDismiss, Modifier.weight(1f))
            GlowButton(
                text = "Save",
                onClick = {
                    quality?.let {
                        haptics.confirm()
                        Sounds.play(Sfx.POP)
                        val newTime = time?.takeIf { t -> t != loggedTime && existing != null }?.let { t ->
                            WellnessDay.instantOn(LocalDate.parse(existing!!.date), t.hour, t.minute, DayClock.zone()).toEpochMilli()
                        }
                        onSave(type, name.trim(), it, grams.toFloatOrNull(), newTime)
                    }
                },
                modifier = Modifier.weight(1f),
                accent = Gold,
                enabled = quality != null && (existing?.grams == null || (grams.toFloatOrNull() ?: 0f) in 1f..5000f),
                height = 52.dp
            )
        }
    }
}

private val MINUTE_PRESETS = listOf(10, 20, 30, 45, 60)

/**
 * Log or edit a finished activity on [date]: kind, minutes and, if it wasn't
 * just now, when it started. [existing] null means a new entry, which starts
 * from the last one logged; [onDelete] is shown only when editing. The start
 * time comes back null when it wasn't touched.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActivityLogDialog(
    existing: WorkoutSessionEntity?,
    date: String,
    onSave: (type: ActivityType, minutes: Int, startedAt: Long?) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val last = remember { LastActivity.read(context) }
    var type by remember { mutableStateOf(existing?.let { ActivityType.of(it.activityType) } ?: last.first) }
    var minutes by remember { mutableIntStateOf(existing?.durationMin ?: last.second) }
    var started by remember { mutableStateOf<LocalTime?>(null) }
    val haptics = rememberHaptics()
    // Until a time is picked, what it would be: kept for an edit, ending now for today.
    val shown = started ?: remember(existing, date, minutes) {
        val at = existing?.let { e -> (e.endedAt ?: e.startedAt) - minutes * 60_000L }
            ?: HealthifyApp.instance.logRepository.activityStart(minutes, date)
        Instant.ofEpochMilli(at).atZone(DayClock.zone()).toLocalTime()
    }

    GlassDialog(onDismiss = onDismiss, accent = Green) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (existing == null) "LOG ACTIVITY" else "EDIT ACTIVITY",
                    style = MaterialTheme.typography.labelSmall, color = Green)
                Spacer(Modifier.height(4.dp))
                Text("How did you move?", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
            }
            IconOrb(Green, size = 52.dp) { Text(type.emoji, fontSize = 24.sp) }
        }

        Spacer(Modifier.height(18.dp))
        FieldLabel("Activity")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ActivityType.entries.forEach { t ->
                GlassChip(t.label, selected = type == t, onClick = { type = t }, leading = t.emoji)
            }
        }

        Spacer(Modifier.height(18.dp))
        FieldLabel("Minutes")
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { haptics.tick(); minutes = (minutes - 5).coerceAtLeast(5) }) {
                Icon(Icons.Rounded.Remove, "Five minutes less", tint = TextPrimary)
            }
            Text(
                "$minutes min",
                style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = TABULAR),
                color = Green,
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            IconButton(onClick = { haptics.tick(); minutes = (minutes + 5).coerceAtMost(600) }) {
                Icon(Icons.Rounded.Add, "Five minutes more", tint = TextPrimary)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MINUTE_PRESETS.forEach { m ->
                GlassChip("$m", selected = minutes == m, onClick = { minutes = m }, modifier = Modifier.weight(1f))
            }
        }

        Spacer(Modifier.height(18.dp))
        TimeField("Started", shown.hour, shown.minute, Green) { h, m -> started = LocalTime.of(h, m) }

        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (onDelete != null) GhostButton("Delete", onDelete, Modifier.weight(1f), color = Coral)
            else GhostButton("Cancel", onDismiss, Modifier.weight(1f))
            GlowButton(
                text = "Save",
                onClick = {
                    haptics.confirm()
                    Sounds.play(Sfx.POP)
                    if (existing == null) LastActivity.keep(context, type, minutes)
                    onSave(type, minutes, started?.let {
                        WellnessDay.instantOn(LocalDate.parse(date), it.hour, it.minute, DayClock.zone()).toEpochMilli()
                    })
                },
                modifier = Modifier.weight(1f),
                height = 52.dp
            )
        }
    }
}

/** The activity logged last, which the next one most likely repeats. */
private object LastActivity {
    private const val TYPE = "last_activity"
    private const val MINUTES = "last_activity_min"

    private fun prefs(context: Context) = context.getSharedPreferences(HealthifyApp.PREFS_FILE, Context.MODE_PRIVATE)

    fun read(context: Context): Pair<ActivityType, Int> = prefs(context).let { p ->
        ActivityType.of(p.getString(TYPE, null) ?: ActivityType.WALK.key) to p.getInt(MINUTES, 30).coerceIn(5, 600)
    }

    fun keep(context: Context, type: ActivityType, minutes: Int) =
        prefs(context).edit().putString(TYPE, type.key).putInt(MINUTES, minutes).apply()
}

/** A time of day: shows as a chip, and opens into wheels right below it. */
@Composable
fun TimeField(label: String, hour: Int, minute: Int, accent: Color, onChange: (Int, Int) -> Unit) {
    val is24h = DateFormat.is24HourFormat(LocalContext.current)
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = TextMuted, modifier = Modifier.weight(1f))
        GlassChip(formatTime(hour, minute, is24h), selected = open, onClick = { open = !open }, color = accent, leading = "🕒")
    }
    if (open) {
        Spacer(Modifier.height(10.dp))
        TimeStepper(hour, minute, accent, onHourChange = { onChange(it, minute) }, onMinuteChange = { onChange(hour, it) }, is24h = is24h)
    }
}

/** Selectable glass tile with an emoji, a label and an optional [subtitle] line. */
@Composable
fun ChoiceTile(
    emoji: String,
    label: String,
    selected: Boolean,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    GlassCard(
        modifier,
        shape = RoundedCornerShape(18.dp),
        tint = if (selected) color else null,
        borderBrush = if (selected) androidx.compose.ui.graphics.SolidColor(color) else null,
        onClick = onClick
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(emoji, fontSize = 22.sp)
            Column {
                Text(
                    label,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (selected) color else TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle != null) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
            }
        }
    }
}
