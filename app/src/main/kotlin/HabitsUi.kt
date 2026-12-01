package com.healthify.app.ui.habits

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.healthify.app.HealthifyApp
import com.healthify.app.data.db.HabitEntity
import com.healthify.app.habits.HabitColor
import com.healthify.app.habits.HabitDay
import com.healthify.app.habits.HabitMath
import com.healthify.app.habits.HabitOnDay
import com.healthify.app.habits.HabitRepository
import com.healthify.app.sound.Pitch
import com.healthify.app.sound.Sfx
import com.healthify.app.sound.Sounds
import com.healthify.app.time.DayClock
import com.healthify.app.ui.logs.TimeField
import com.healthify.app.ui.notifications.DayChips
import com.healthify.app.ui.profile.SwitchRow
import com.healthify.app.ui.theme.*
import com.healthify.app.ui.workout.Stepper
import kotlinx.coroutines.launch

val HabitEntity.tint: Color get() = Color(HabitColor.of(color).argb)

/** "done" / "1 of 3" for TalkBack. */
private fun HabitOnDay.state(): String = if (done) "done" else if (habit.target > 1) "$count of ${habit.target}" else "not done"

/**
 * Plays what a tick sounds like: a note that climbs with every habit done
 * that day, and the chime when none is left.
 */
private fun tickSound(before: List<HabitOnDay>, tapped: HabitOnDay, newCount: Int) {
    val done = newCount >= tapped.habit.target
    when {
        newCount == 0 -> Sounds.play(Sfx.REMOVE)
        done && before.all { it.done || it.habit.id == tapped.habit.id } -> Sounds.play(Sfx.GOAL)
        else -> Sounds.play(Sfx.TICK, Pitch.step(before.count { it.done }))
    }
}

/** The habits due on [date]. Null until the first read. */
@Composable
fun rememberHabits(repo: HabitRepository, date: String): State<List<HabitOnDay>?> =
    remember(date) { repo.dayFlow(date) }.collectAsState(initial = null)

/**
 * Home's checklist. Without habits it's a small invitation that can be put
 * away for good; the Habits page stays reachable from Profile.
 */
@Composable
fun HabitsCard(
    repo: HabitRepository,
    date: String,
    onOpenHabit: (Long) -> Unit,
    onOpenAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val list by rememberHabits(repo, date)
    val active by remember { repo.activeFlow() }.collectAsState(initial = null)
    var adding by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(HealthifyApp.PREFS_FILE, Context.MODE_PRIVATE) }
    var dismissed by remember { mutableStateOf(prefs.getBoolean(KEY_INVITE_DISMISSED, false)) }

    val habits = list ?: return
    val all = active ?: return
    when {
        habits.isNotEmpty() -> HabitList(repo, date, habits, onOpenHabit, onOpenAll, modifier) { adding = true }
        all.isEmpty() && !dismissed -> InviteCard(
            onAdd = { adding = true },
            onDismiss = {
                dismissed = true
                prefs.edit().putBoolean(KEY_INVITE_DISMISSED, true).apply()
            },
            modifier = modifier
        )
    }
    if (adding) HabitEditor(repo, null, onDone = { adding = false })
}

private const val KEY_INVITE_DISMISSED = "habits_invite_dismissed"

@Composable
private fun InviteCard(onAdd: () -> Unit, onDismiss: () -> Unit, modifier: Modifier) {
    GlassCard(modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), onClick = onAdd) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconOrb(Teal) { Text("✅", fontSize = 20.sp) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Build a habit", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text("Vitamins, reading, getting outside: your own checklist, right here.",
                    style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }
            IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "Not now", tint = TextMuted) }
        }
    }
}

@Composable
private fun HabitList(
    repo: HabitRepository,
    date: String,
    habits: List<HabitOnDay>,
    onOpenHabit: (Long) -> Unit,
    onOpenAll: () -> Unit,
    modifier: Modifier,
    onAdd: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val done = habits.count { it.done }
    val all = done == habits.size
    GlassCard(modifier.fillMaxWidth(), tint = if (all) Green else null) {
        Column(Modifier.padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClickLabel = "Open your habits", role = Role.Button, onClick = onOpenAll)
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("HABITS", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (all) "All done ✨" else "$done of ${habits.size}",
                        style = MaterialTheme.typography.labelMedium, color = if (all) Green else TextMuted
                    )
                    Icon(Icons.Rounded.ChevronRight, null, tint = TextDim, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onAdd) { Icon(Icons.Rounded.Add, "Add a habit", tint = Green) }
            }
            habits.forEach { h ->
                HabitRow(h, onOpen = { onOpenHabit(h.habit.id) }) {
                    haptics.confirm()
                    tickSound(habits, h, HabitMath.nextCount(h.habit, h.count))
                    scope.launch { repo.tap(h.habit, date) }
                }
            }
        }
    }
}

@Composable
private fun HabitRow(h: HabitOnDay, onOpen: () -> Unit, onTick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClickLabel = "Open ${h.habit.name}", onClick = onOpen)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconOrb(h.habit.tint, size = 40.dp) { Text(h.habit.emoji, fontSize = 18.sp) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                h.habit.name, style = MaterialTheme.typography.titleSmall,
                color = if (h.done) TextMuted else TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(5.dp))
            WeekDots(h.week, h.habit.tint)
        }
        Spacer(Modifier.width(8.dp))
        HabitTick(h, onTick)
    }
}

/** The last seven days: filled when done, a ring when missed, a speck when it wasn't due. */
@Composable
fun WeekDots(week: List<HabitDay>, color: Color, modifier: Modifier = Modifier, size: Dp = 8.dp) {
    val doneDays = week.count { it.done }
    Row(
        modifier.clearAndSetSemantics { contentDescription = "$doneDays of the last 7 days" },
        horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        week.forEachIndexed { i, d ->
            Canvas(Modifier.size(size)) {
                val r = this.size.minDimension / 2f
                when {
                    d.done  -> drawCircle(color, r)
                    !d.due  -> drawCircle(Color.White.copy(alpha = 0.14f), r * 0.35f)
                    // Today isn't missed yet.
                    i == week.lastIndex -> drawCircle(color.copy(alpha = 0.7f), r - 0.75.dp.toPx(), style = Stroke(1.5.dp.toPx()))
                    else    -> drawCircle(Color.White.copy(alpha = 0.18f), r - 0.5.dp.toPx(), style = Stroke(1.dp.toPx()))
                }
            }
        }
    }
}

/** The round tick: a ring that fills with the count, and a check once done. */
@Composable
fun HabitTick(h: HabitOnDay, onClick: () -> Unit, size: Dp = 40.dp) {
    val color = h.habit.tint
    val fill by animateFloatAsState(
        (h.count.toFloat() / h.habit.target).coerceIn(0f, 1f), spring(dampingRatio = 0.7f, stiffness = 300f), label = "habitFill"
    )
    val pop by animateFloatAsState(if (h.done) 1f else 0.86f, spring(dampingRatio = 0.4f, stiffness = 500f), label = "habitPop")
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(
                onClickLabel = if (h.done) "Undo ${h.habit.name}" else "Mark ${h.habit.name} done",
                role = Role.Checkbox, onClick = onClick
            )
            .semantics { contentDescription = h.habit.name; stateDescription = h.state() },
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.size(size).graphicsLayer { scaleX = pop; scaleY = pop }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val sw = 2.5.dp.toPx()
                if (h.done) drawCircle(color)
                else {
                    val arc = Size(this.size.width - sw, this.size.height - sw)
                    drawArc(Color.White.copy(alpha = 0.16f), 0f, 360f, false, Offset(sw / 2, sw / 2), arc, style = Stroke(sw))
                    if (fill > 0f) drawArc(color, -90f, 360f * fill, false, Offset(sw / 2, sw / 2), arc, style = Stroke(sw, cap = StrokeCap.Round))
                }
            }
            if (h.done) Icon(Icons.Rounded.Check, null, tint = Color(0xFF06121C), modifier = Modifier.size(size * 0.55f))
            else if (h.habit.target > 1) Text(
                "${h.count}/${h.habit.target}", style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp.capped(1.1f)),
                color = TextMuted, maxLines = 1
            )
        }
    }
}

/** The same habits as chips, for the check-in's summary and the day page. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HabitChips(repo: HabitRepository, date: String, modifier: Modifier = Modifier) {
    val list by rememberHabits(repo, date)
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val habits = list.orEmpty()
    if (habits.isEmpty()) return
    Column(modifier) {
        Text("HABITS · ${habits.count { it.done }} OF ${habits.size}", style = MaterialTheme.typography.labelSmall, color = TextMuted)
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            habits.forEach { h ->
                GlassChip(
                    h.habit.name + if (h.habit.target > 1) " ${h.count}/${h.habit.target}" else if (h.done) " ✓" else "",
                    selected = h.done, color = h.habit.tint, leading = h.habit.emoji,
                    modifier = Modifier.semantics { stateDescription = h.state() },
                    onClick = {
                        haptics.confirm()
                        tickSound(habits, h, HabitMath.nextCount(h.habit, h.count))
                        scope.launch { repo.tap(h.habit, date) }
                    }
                )
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// EDITOR
// ═══════════════════════════════════════════════════════════════════════════

/** Adds ([existing] null) or edits a habit. Calls [onDone] when saved or closed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HabitEditor(repo: HabitRepository, existing: HabitEntity?, onDone: () -> Unit) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var emoji by remember { mutableStateOf(existing?.emoji ?: HabitMath.EMOJI.first()) }
    var color by remember { mutableStateOf(HabitColor.of(existing?.color)) }
    var days by remember { mutableStateOf(existing?.let { HabitMath.days(it.days) } ?: (1..7).toSet()) }
    var target by remember { mutableIntStateOf(existing?.target ?: 1) }
    var remind by remember { mutableStateOf(false) }
    var at by remember { mutableIntStateOf(9 * 60) }
    var loaded by remember { mutableStateOf(existing == null) }
    var started by remember { mutableStateOf(existing != null) }
    val active by remember { repo.activeFlow() }.collectAsState(initial = emptyList())
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val tint = Color(color.argb)

    LaunchedEffect(Unit) {
        if (existing != null) {
            repo.reminderMinutes(existing)?.let { remind = true; at = it }
            loaded = true
        }
    }

    if (existing == null && active.size >= HabitMath.MAX_ACTIVE) {
        GlassDialog(onDismiss = onDone, accent = Teal) {
            IconOrb(Teal, size = 56.dp) { Text("✅", fontSize = 26.sp) }
            Spacer(Modifier.height(16.dp))
            Text("That's ${HabitMath.MAX_ACTIVE} habits", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
            Spacer(Modifier.height(8.dp))
            Text("A short list is a list you'll do. Archive one first, and its history stays.",
                style = MaterialTheme.typography.bodyMedium, color = TextMuted)
            Spacer(Modifier.height(20.dp))
            GlowButton("Got it", onDone, accent = Teal, height = 52.dp)
        }
        return
    }

    GlassDialog(onDismiss = onDone, accent = tint) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (existing == null) "NEW HABIT" else "EDIT HABIT", style = MaterialTheme.typography.labelSmall, color = tint)
                Spacer(Modifier.height(4.dp))
                Text(name.ifBlank { "A small daily thing" }, style = MaterialTheme.typography.headlineSmall, color = TextPrimary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconOrb(tint, size = 52.dp) { Text(emoji, fontSize = 24.sp) }
        }

        if (!started) {
            Spacer(Modifier.height(18.dp))
            FieldLabel("Start from")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HabitMath.TEMPLATES.filter { t -> active.none { it.name.equals(t.name, ignoreCase = true) } }.forEach { t ->
                    GlassChip(t.name, selected = false, leading = t.emoji, color = Color(t.color.argb), onClick = {
                        haptics.tick()
                        name = t.name; emoji = t.emoji; color = t.color; target = t.target
                        days = if (t.weekdays) (1..5).toSet() else (1..7).toSet()
                        started = true
                    })
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        FieldLabel("Name")
        OutlinedTextField(
            value = name, onValueChange = { name = it.take(HabitMath.MAX_NAME); if (it.isNotBlank()) started = true },
            placeholder = { Text("e.g. Read 20 minutes", color = TextDim) },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            shape = RoundedCornerShape(16.dp), colors = glassFieldColors(tint)
        )

        Spacer(Modifier.height(16.dp))
        FieldLabel("Icon")
        HabitMath.EMOJI.chunked(6).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                row.forEach { e ->
                    val sel = e == emoji
                    Box(
                        Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (sel) tint.copy(alpha = 0.22f) else GlassFillBottom)
                            .border(1.dp, if (sel) tint else GlassBorderTop.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                            .clickable(role = Role.RadioButton) { haptics.tick(); emoji = e },
                        contentAlignment = Alignment.Center
                    ) { Text(e, fontSize = 20.sp) }
                }
                repeat(6 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }

        Spacer(Modifier.height(8.dp))
        FieldLabel("Colour")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            HabitColor.entries.forEach { c ->
                val sel = c == color
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .border(2.dp, if (sel) Color(c.argb) else Color.Transparent, CircleShape)
                        .clickable(role = Role.RadioButton, onClickLabel = c.key) { haptics.tick(); color = c },
                    contentAlignment = Alignment.Center
                ) { Box(Modifier.size(if (sel) 24.dp else 28.dp).clip(CircleShape).background(Color(c.argb))) }
            }
        }

        Spacer(Modifier.height(18.dp))
        FieldLabel("Days")
        DayChips(selected = days, accent = tint) { d -> days = if (d in days) days - d else days + d }
        if (days.isEmpty()) Text("Pick at least one day", style = MaterialTheme.typography.bodySmall, color = Coral,
            modifier = Modifier.padding(top = 8.dp))

        Spacer(Modifier.height(10.dp))
        Stepper(
            "Times a day", "$target",
            onMinus = { haptics.tick(); target = (target - 1).coerceAtLeast(1) },
            onPlus = { haptics.tick(); target = (target + 1).coerceAtMost(HabitMath.MAX_TARGET) }
        )

        Spacer(Modifier.height(6.dp))
        SwitchRow("🔔 Remind me", "Quiet once it's done", remind, { remind = it })
        if (remind) {
            Spacer(Modifier.height(8.dp))
            TimeField("At", at / 60, at % 60, tint) { h, m -> at = h * 60 + m }
        }

        Spacer(Modifier.height(22.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton("Cancel", onDone, Modifier.weight(1f))
            GlowButton(
                if (existing == null) "Add" else "Save",
                {
                    haptics.confirm()
                    Sounds.play(Sfx.POP)
                    val habit = (existing ?: HabitEntity(name = name, emoji = emoji, color = color.key, createdOn = DayClock.todayIso()))
                        .copy(name = name.trim(), emoji = emoji, color = color.key, days = HabitMath.store(days), target = target)
                    scope.launch {
                        repo.save(habit, at.takeIf { remind })
                        onDone()
                    }
                },
                Modifier.weight(1f), accent = tint, enabled = loaded && name.isNotBlank() && days.isNotEmpty(), height = 52.dp
            )
        }
    }
}
