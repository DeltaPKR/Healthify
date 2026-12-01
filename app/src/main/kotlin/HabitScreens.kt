package com.healthify.app.ui.habits

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.healthify.app.data.db.HabitEntity
import com.healthify.app.habits.HabitMath
import com.healthify.app.habits.HabitRepository
import com.healthify.app.sound.Sfx
import com.healthify.app.sound.Sounds
import com.healthify.app.time.DayClock
import com.healthify.app.ui.calendar.MonthGrid
import com.healthify.app.ui.calendar.MonthHeader
import com.healthify.app.ui.calendar.WeekdayRow
import com.healthify.app.ui.calendar.spokenDate
import com.healthify.app.ui.snack.Snacks
import com.healthify.app.ui.theme.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

/** Every habit: the active ones in order, then the archived ones. */
@Composable
fun HabitListScreen(repo: HabitRepository, onBack: () -> Unit, onOpen: (Long) -> Unit) {
    val all by remember { repo.allFlow() }.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    var adding by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TabHeader("Habits", kicker = "Your own checklist", onBack = onBack) {
                GlassIconButton(Icons.Rounded.Add, "Add a habit", { adding = true }, tint = Green)
            }
        },
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0)
    ) { pad ->
        val list = all ?: return@Scaffold
        val active = list.filter { it.archivedOn == null }
        val archived = list.filter { it.archivedOn != null }
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (active.isEmpty()) GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(26.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("✅", fontSize = 38.sp)
                    Spacer(Modifier.height(10.dp))
                    Text("No habits yet", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Add the small things you want to do most days. They show up on Home to tick off, and stay on this phone.",
                        style = MaterialTheme.typography.bodyMedium, color = TextMuted, textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(16.dp))
                    GlowButton("Add a habit", { adding = true }, height = 52.dp)
                }
            }
            active.forEachIndexed { i, h ->
                GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), onClick = { onOpen(h.id) }) {
                    Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconOrb(h.tint) { Text(h.emoji, fontSize = 20.sp) }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(h.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(HabitMath.schedule(h), style = MaterialTheme.typography.bodySmall, color = TextMuted)
                        }
                        IconButton(onClick = { haptics.tick(); scope.launch { repo.move(h, -1) } }, enabled = i > 0) {
                            Icon(Icons.Rounded.KeyboardArrowUp, "Move ${h.name} up", tint = if (i > 0) TextMuted else TextDim)
                        }
                        IconButton(onClick = { haptics.tick(); scope.launch { repo.move(h, 1) } }, enabled = i < active.lastIndex) {
                            Icon(Icons.Rounded.KeyboardArrowDown, "Move ${h.name} down", tint = if (i < active.lastIndex) TextMuted else TextDim)
                        }
                    }
                }
            }
            if (archived.isNotEmpty()) {
                Text("ARCHIVED", style = MaterialTheme.typography.labelSmall, color = TextMuted, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
                archived.forEach { h ->
                    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), onClick = { onOpen(h.id) }) {
                        Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(h.emoji, fontSize = 20.sp)
                            Spacer(Modifier.width(12.dp))
                            Text(h.name, style = MaterialTheme.typography.titleSmall, color = TextMuted, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            TextButton(onClick = { scope.launch { repo.unarchive(h) } }) { Text("Bring back", color = Green) }
                        }
                    }
                }
            }
            Text(
                "Habits are yours alone: they don't change your score or your streak, and never leave this phone.",
                style = MaterialTheme.typography.bodySmall, color = TextDim, modifier = Modifier.padding(4.dp)
            )
            Spacer(Modifier.height(LocalBottomBarClearance.current + 8.dp))
        }
    }
    if (adding) HabitEditor(repo, null, onDone = { adding = false })
}

/** One habit: how it's going, its months (tap a day to correct it), and what can be done with it. */
@Composable
fun HabitDetailScreen(repo: HabitRepository, habitId: Long, onBack: () -> Unit) {
    val habit by remember(habitId) { repo.byIdFlow(habitId) }.collectAsState(initial = null)
    val counts by remember(habitId) { repo.countsFlow(habitId) }.collectAsState(initial = emptyMap())
    val todayIso by remember { DayClock.todayIsoFlow() }.collectAsState(DayClock.todayIso())
    val today = LocalDate.parse(todayIso)
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var editing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val h = habit

    Scaffold(
        topBar = {
            TabHeader(h?.name ?: "Habit", kicker = h?.let { HabitMath.schedule(it) }, onBack = onBack) {
                if (h != null && h.archivedOn == null) GlassIconButton(Icons.Rounded.Edit, "Edit habit", { editing = true }, tint = h.tint)
            }
        },
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0)
    ) { pad ->
        if (h == null) return@Scaffold
        val stats = remember(h, counts, today) { HabitMath.stats(h, counts, today) }
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            GlassCard(Modifier.fillMaxWidth(), tint = h.tint) {
                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconOrb(h.tint, size = 56.dp) { Text(h.emoji, fontSize = 26.sp) }
                    Spacer(Modifier.width(8.dp))
                    Figure("${stats.current}", "in a row", h.tint, Modifier.weight(1f))
                    Figure("${stats.best}", "best", TextPrimary, Modifier.weight(1f))
                    Figure(stats.rate30?.let { "$it%" } ?: "—", "30 days", TextPrimary, Modifier.weight(1f))
                    Figure("${stats.total}", if (stats.total == 1) "day" else "days", TextPrimary, Modifier.weight(1f))
                }
            }

            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    val first = YearMonth.from(minOf(LocalDate.parse(h.createdOn), counts.keys.minOrNull() ?: today))
                    MonthHeader(
                        month, canBack = month > first, canNext = month < YearMonth.from(today),
                        onBack = { month = month.minusMonths(1) }, onNext = { month = month.plusMonths(1) }
                    )
                    WeekdayRow()
                    Spacer(Modifier.height(6.dp))
                    MonthGrid(month) { day ->
                        val d = HabitMath.day(h, day, counts)
                        val future = day.isAfter(today)
                        // Days before it began or after it was archived show what was
                        // done, but only days it was due can be corrected.
                        val editable = d.due && !future
                        Box(
                            Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                                .background(
                                    if (d.count > 0) h.tint.copy(alpha = 0.18f + 0.72f * (d.count.toFloat() / h.target).coerceAtMost(1f))
                                    else Color.White.copy(alpha = if (editable) 0.05f else 0f)
                                )
                                .border(
                                    1.dp,
                                    if (day == today) h.tint else if (editable && !d.done) Color.White.copy(alpha = 0.12f) else Color.Transparent,
                                    CircleShape
                                )
                                .clickable(enabled = editable, role = Role.Checkbox) {
                                    haptics.tick()
                                    val next = HabitMath.nextCount(h, d.count)
                                    Sounds.play(if (next == 0) Sfx.REMOVE else Sfx.TICK)
                                    scope.launch { repo.tap(h, DayClock.iso(day)) }
                                }
                                .semantics {
                                    contentDescription = spokenDate(day) + ": " + when {
                                        d.done      -> "done"
                                        d.count > 0 -> "${d.count} of ${h.target}"
                                        !d.due      -> "not due"
                                        future      -> "to come"
                                        else        -> "not done"
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "${day.dayOfMonth}", style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = TABULAR),
                                color = if (d.done) Color(0xFF06121C) else if (editable || d.count > 0) TextPrimary else TextDim
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Forgot to tick one? Tap the day.", style = MaterialTheme.typography.bodySmall, color = TextDim,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
            }

            if (h.archivedOn == null) GhostButton("Archive · keeps its history", {
                haptics.tick()
                scope.launch {
                    val reminder = repo.reminderMinutes(h)
                    repo.archive(h)
                    Snacks.undo("${h.name} archived", "📦") { repo.save(h, reminder) }
                    onBack()
                }
            }) else GhostButton("Bring it back", { haptics.tick(); scope.launch { repo.unarchive(h) } }, color = Green)
            GhostButton("Delete habit and history", {
                haptics.tick()
                Sounds.play(Sfx.REMOVE)
                scope.launch {
                    val gone = repo.delete(h)
                    Snacks.undo("${h.name} deleted", "🗑️") { repo.restore(gone) }
                    onBack()
                }
            }, color = Coral)
            Spacer(Modifier.height(LocalBottomBarClearance.current + 8.dp))
        }
    }
    if (editing && h != null) HabitEditor(repo, h, onDone = { editing = false })
}

@Composable
private fun Figure(value: String, label: String, color: Color, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = TABULAR), color = color, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp), color = TextMuted, maxLines = 1)
    }
}
