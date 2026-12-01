package com.healthify.app.ui.move

import android.text.format.DateFormat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.healthify.app.data.db.WorkoutSessionEntity
import com.healthify.app.data.repository.LogRepository
import com.healthify.app.health.WorkoutHealthSync
import com.healthify.app.logs.ActivityType
import com.healthify.app.logs.LogSource
import com.healthify.app.logs.WEEKLY_ACTIVE_MINUTES_TARGET
import com.healthify.app.logs.WeeklyGoal
import com.healthify.app.sound.Sfx
import com.healthify.app.sound.Sounds
import com.healthify.app.time.DayClock
import com.healthify.app.ui.calendar.DayNavigator
import com.healthify.app.ui.calendar.spokenDate
import com.healthify.app.ui.food.dayLabel
import com.healthify.app.ui.logs.ActivityLogDialog
import com.healthify.app.ui.snack.Snacks
import com.healthify.app.ui.theme.*
import com.healthify.app.ui.workout.routineMeta
import com.healthify.app.workout.Routine
import com.healthify.app.workout.WorkoutMath
import com.healthify.app.workout.WorkoutRepository
import com.healthify.app.Entitlements
import com.healthify.app.Feature
import kotlinx.coroutines.launch
import com.healthify.app.time.Weeks
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Locale

private val StepsTint = Color(0xFF5BF5C4)
private val ShortDay = DateTimeFormatter.ofPattern("MMM d", Locale.US)

/** How far back the week and the day's activities go. */
private const val MAX_DAYS_BACK = 365

/**
 * Steps against the goal, workouts (routines, the exercise library and a
 * workout in progress), this week's active minutes and today's
 * activities. [stepsToday] comes from Home's view model (Health Connect
 * when connected, otherwise the check-in), so both tabs show one number.
 */
@Composable
fun MoveScreen(
    logRepo: LogRepository,
    workoutRepo: WorkoutRepository,
    healthSync: WorkoutHealthSync,
    stepsToday: Int,
    /** False when nothing supplied a step count: shown as "—", never as 0. */
    stepsKnown: Boolean,
    stepGoal: Int,
    healthConnected: Boolean,
    showCalories: Boolean,
    onBack: () -> Unit,
    onOpenRoutine: (String) -> Unit,
    onNewRoutine: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenWorkout: (Long) -> Unit,
    onOpenSummary: (Long) -> Unit,
    onOpenHistory: () -> Unit,
) {
    val todayIso by remember { DayClock.todayIsoFlow() }.collectAsState(DayClock.todayIso())
    val today = remember(todayIso) { LocalDate.parse(todayIso) }
    var daysBack by rememberSaveable { mutableIntStateOf(0) }
    val day = remember(today, daysBack) { today.minusDays(daysBack.toLong()) }
    val date = DayClock.iso(day)
    val weekStart = remember(day) { Weeks.startOf(day) }
    val workouts by remember(date) { logRepo.workoutsFlow(date) }.collectAsState(initial = null)
    val lastDone by remember { workoutRepo.lastDoneFlow() }.collectAsState(initial = emptyMap())
    val context = LocalContext.current
    var weeklyGoal by remember { mutableIntStateOf(WeeklyGoal.read(context)) }
    val week by remember(weekStart) {
        logRepo.minutesByDayFlow(DayClock.iso(weekStart), DayClock.iso(weekStart.plusDays(6)))
    }.collectAsState(initial = emptyList())
    val routines by remember { workoutRepo.routinesFlow() }.collectAsState(initial = emptyList())
    val active by remember { workoutRepo.activeSessionFlow() }.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<WorkoutSessionEntity?>(null) }
    var showSettings by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TabHeader("Move", kicker = "Today's activity", onBack = onBack) {
                GlassIconButton(Icons.Rounded.Tune, "Move settings", { showSettings = true }, tint = Sky)
            }
        },
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0)
    ) { pad ->
        val list = workouts ?: return@Scaffold
        val minutesByDate = week.associate { it.date to it.minutes }
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberTabScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            active?.let { ActiveWorkoutCard(it, onResume = { onOpenWorkout(it.id) }) }
            StepsCard(stepsToday, stepsKnown, stepGoal.coerceAtLeast(1), healthConnected, Modifier.staggeredEnter(0))
            WorkoutsCard(
                routines      = routines,
                lastDone      = lastDone,
                today         = today,
                onOpen        = onOpenRoutine,
                onNew         = onNewRoutine,
                onEmpty       = { scope.launch { onOpenWorkout(workoutRepo.start(null)) } },
                onLibrary     = onOpenLibrary,
                modifier      = Modifier.staggeredEnter(1)
            )
            WeekCard(
                weekStart     = weekStart,
                today         = today,
                selected      = day,
                goal          = weeklyGoal,
                minutesByDate = minutesByDate,
                canBack       = daysBack + 7 <= MAX_DAYS_BACK,
                onDay         = { daysBack = ChronoUnit.DAYS.between(it, today).toInt() },
                onHistory     = onOpenHistory,
                modifier      = Modifier.staggeredEnter(2)
            )
            DayCard(
                workouts     = list.filter { it.endedAt != null },
                label        = dayLabel(date, todayIso),
                daysBack     = daysBack,
                today        = today,
                onDaysBack   = { daysBack = it },
                showCalories = showCalories,
                onAdd        = { adding = true },
                onEdit       = { w -> if (w.source == LogSource.WORKOUT) onOpenSummary(w.id) else editing = w },
                modifier     = Modifier.staggeredEnter(3)
            )
            Spacer(Modifier.height(LocalBottomBarClearance.current + 8.dp))
        }
    }

    if (showSettings) MoveSettingsDialog(
        healthSync,
        weeklyGoal = weeklyGoal,
        onWeeklyGoal = { weeklyGoal = it; WeeklyGoal.save(context, it) },
        onDismiss = { showSettings = false }
    )
    if (adding) {
        ActivityLogDialog(
            existing  = null,
            date      = date,
            onSave    = { type, minutes, startedAt ->
                scope.launch {
                    val saved = logRepo.logActivity(type, minutes, date, startedAt)
                    Snacks.undo("${type.label} logged · $minutes min", type.emoji) { logRepo.deleteWorkout(saved) }
                }
                adding = false
            },
            onDelete  = null,
            onDismiss = { adding = false }
        )
    }
    editing?.let { w ->
        ActivityLogDialog(
            existing  = w,
            date      = w.date,
            onSave    = { type, minutes, startedAt ->
                scope.launch { logRepo.updateActivity(w, type, minutes, startedAt) }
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
private fun StepsCard(steps: Int, known: Boolean, goal: Int, healthConnected: Boolean, modifier: Modifier = Modifier) {
    val progress by animateFloatAsState((steps.toFloat() / goal).coerceIn(0f, 1f), tween(900), label = "steps")
    GlassCard(modifier.fillMaxWidth(), tint = StepsTint) {
        Column(Modifier.padding(18.dp)) {
            Text("STEPS TODAY", style = MaterialTheme.typography.labelSmall, color = TextMuted)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(if (known) "%,d".format(steps) else "—", style = MaterialTheme.typography.displayLarge.copy(fontSize = 36.sp, lineHeight = 44.sp),
                    color = TextPrimary)
                Text("  / %,d".format(goal), style = MaterialTheme.typography.titleMedium, color = TextMuted,
                    modifier = Modifier.padding(bottom = 6.dp))
            }
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
                    .background(Color.White.copy(alpha = 0.10f))
            ) {
                Box(
                    Modifier.fillMaxHeight().fillMaxWidth(progress).clip(RoundedCornerShape(4.dp))
                        .background(Brush.horizontalGradient(listOf(Color(0xFF0DB888), StepsTint)))
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                when {
                    steps >= goal -> "Goal reached — every extra step is a bonus 🏆"
                    !known && !healthConnected -> "Connect Health Connect on Home to count steps automatically."
                    !known        -> "No steps from Health Connect yet today. A short walk gets things going."
                    else          -> "%,d to go. A 10-minute walk is about 1,000 steps.".format(goal - steps)
                },
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
        }
    }
}

/** A week's active minutes against the goal. Tapping a bar shows that day's activities below. */
@Composable
private fun WeekCard(
    weekStart: LocalDate,
    today: LocalDate,
    selected: LocalDate,
    goal: Int,
    minutesByDate: Map<String, Int>,
    canBack: Boolean,
    onDay: (LocalDate) -> Unit,
    onHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val total = minutesByDate.values.sum()
    val days = (0..6).map { weekStart.plusDays(it.toLong()) }
    val thisWeek = Weeks.startOf(today)
    // Bars scale to the busiest day, but never below a daily share of the
    // weekly target so one 10-minute walk doesn't fill its bar.
    val scale = maxOf(minutesByDate.values.maxOrNull() ?: 0, goal / 5)
    val haptics = rememberHaptics()
    GlassCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when (weekStart) {
                        thisWeek               -> "THIS WEEK"
                        thisWeek.minusWeeks(1) -> "LAST WEEK"
                        else                   -> "WEEK OF " + weekStart.format(ShortDay).uppercase(Locale.US)
                    },
                    style = MaterialTheme.typography.labelSmall, color = TextMuted, modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { onDay(selected.minusWeeks(1)) }, enabled = canBack, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous week", tint = if (canBack) TextPrimary else TextDim)
                }
                val canNext = weekStart < thisWeek
                IconButton(onClick = { onDay(minOf(selected.plusWeeks(1), today)) }, enabled = canNext, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next week", tint = if (canNext) TextPrimary else TextDim)
                }
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text("$total", style = MaterialTheme.typography.headlineLarge.copy(fontFeatureSettings = TABULAR),
                    color = Green)
                Text(" / $goal active minutes" + if (total >= goal) " ✓" else "", style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted, modifier = Modifier.padding(bottom = 4.dp))
            }
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth().height(96.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                days.forEach { d ->
                    val minutes = minutesByDate[DayClock.iso(d)] ?: 0
                    val isSelected = d == selected
                    val isFuture = d.isAfter(today)
                    val label = d.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.US)
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(10.dp))
                            .then(if (isFuture) Modifier else Modifier.clickable(role = Role.Button) { haptics.tick(); onDay(d) })
                            .clearAndSetSemantics {
                                contentDescription = "${spokenDate(d)}: $minutes minutes"
                                this.selected = isSelected
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        val frac = (minutes.toFloat() / scale).coerceIn(0f, 1f)
                        Box(
                            Modifier
                                .weight(1f, fill = false)
                                .fillMaxWidth()
                                .fillMaxHeight(frac.coerceAtLeast(0.04f))
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (minutes > 0) SolidColor(if (isSelected) Green else Green.copy(alpha = 0.5f))
                                    else Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.08f)))
                                )
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(label, style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) Green else if (d == today) TextPrimary else TextMuted)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClickLabel = "Open your workout history", onClick = onHistory)
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("🗓️", fontSize = 18.sp)
                Spacer(Modifier.width(12.dp))
                Text("All workouts and activities", style = MaterialTheme.typography.bodyLarge, color = TextPrimary, modifier = Modifier.weight(1f))
                Icon(Icons.Rounded.ChevronRight, null, tint = TextDim, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** One activity or workout: what, how long, when. [detail] leads the second line when given. */
@Composable
internal fun ActivityRow(w: WorkoutSessionEntity, showCalories: Boolean, detail: String? = null, onClick: () -> Unit) {
    val context = LocalContext.current
    val timeFormat = remember { DateFormat.getTimeFormat(context) }
    val type = ActivityType.of(w.activityType)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClickLabel = if (w.source == LogSource.WORKOUT) "Open workout" else "Edit activity", onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconOrb(Green, size = 40.dp) { Text(type.emoji, fontSize = 18.sp) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(w.title.ifBlank { type.label }, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Text(
                listOfNotNull(
                    detail,
                    "${w.durationMin} min",
                    timeFormat.format(Date(w.startedAt)),
                    w.kcalEstimate?.takeIf { showCalories }?.let { "≈ ${it.toInt()} kcal" }
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = TextDim, modifier = Modifier.size(20.dp))
    }
}

/** A day's activities, with a way to other days. */
@Composable
private fun DayCard(
    workouts: List<WorkoutSessionEntity>,
    label: String,
    daysBack: Int,
    today: LocalDate,
    onDaysBack: (Int) -> Unit,
    showCalories: Boolean,
    onAdd: () -> Unit,
    onEdit: (WorkoutSessionEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    GlassCard(modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 18.dp)) {
            DayNavigator(label, daysBack, MAX_DAYS_BACK, today, Green, onDaysBack)
            if (workouts.isEmpty()) {
                Text(
                    if (daysBack == 0) "No activity logged yet. Walks, yoga, the gym — it all counts." else "Nothing logged this day.",
                    style = MaterialTheme.typography.bodyMedium, color = TextMuted, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                )
            }
            workouts.forEach { w -> ActivityRow(w, showCalories) { onEdit(w) } }
            Spacer(Modifier.height(12.dp))
            GlowButton("Log activity", onAdd, height = 52.dp)
        }
    }
}

/** A workout started but not finished: resume it from here. */
@Composable
private fun ActiveWorkoutCard(session: WorkoutSessionEntity, onResume: () -> Unit) {
    val minutes = ((System.currentTimeMillis() - session.startedAt) / 60_000).toInt()
    GlassCard(Modifier.fillMaxWidth(), tint = Gold, glow = Gold, onClick = onResume) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            IconOrb(Gold, size = 48.dp) { Text("⏱️", fontSize = 22.sp) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("WORKOUT IN PROGRESS", style = MaterialTheme.typography.labelSmall, color = Gold)
                Text(session.title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text(
                    if (minutes < 1) "Started just now" else "Started ${WorkoutMath.shortDuration(minutes * 60)} ago",
                    style = MaterialTheme.typography.bodySmall, color = TextMuted
                )
            }
            Text("Resume", style = MaterialTheme.typography.titleSmall, color = Gold)
        }
    }
}

/** Routines to start (yours first), a blank workout, and the exercise library. */
@Composable
private fun WorkoutsCard(
    routines: List<Routine>,
    /** Routine ref → the day it was last done. */
    lastDone: Map<String, String>,
    today: LocalDate,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onEmpty: () -> Unit,
    onLibrary: () -> Unit,
    modifier: Modifier = Modifier
) {
    GlassCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 18.dp)) {
            Text("WORKOUTS", style = MaterialTheme.typography.labelSmall, color = TextMuted, modifier = Modifier.padding(horizontal = 18.dp))
            Spacer(Modifier.height(10.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(routines, key = { it.ref }) { r -> RoutineTile(r, lastDone[r.ref]?.let { lastDoneLabel(it, today) }) { onOpen(r.ref) } }
                if (Entitlements.has(Feature.CUSTOM_ROUTINES)) item { ActionTile("➕", "New routine", onNew) }
                item { ActionTile("📝", "Empty workout", onEmpty) }
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClickLabel = "Open the exercise library", onClick = onLibrary)
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("📚", fontSize = 18.sp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Exercise library", style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
                    Text("Over 850 exercises, how-tos and your records", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = TextDim, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** "today", "yesterday", "Tue", "Nov 12". */
private fun lastDoneLabel(iso: String, today: LocalDate): String? {
    val d = runCatching { LocalDate.parse(iso) }.getOrNull() ?: return null
    return when (ChronoUnit.DAYS.between(d, today)) {
        0L      -> "today"
        1L      -> "yesterday"
        in 2..6 -> d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.US)
        else    -> d.format(ShortDay)
    }
}

@Composable
private fun RoutineTile(r: Routine, lastDone: String?, onClick: () -> Unit) {
    GlassCard(Modifier.width(150.dp).height(132.dp), shape = RoundedCornerShape(20.dp), tint = if (r.custom) Gold else Green, onClick = onClick) {
        Column(Modifier.padding(14.dp).fillMaxHeight()) {
            Text(r.emoji, fontSize = 24.sp)
            Spacer(Modifier.height(8.dp))
            Text(r.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            Text(
                listOfNotNull("~${r.estimatedMinutes} min", lastDone ?: "yours".takeIf { r.custom }).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium, color = if (r.custom) Gold else TextMuted, maxLines = 1
            )
        }
    }
}

@Composable
private fun ActionTile(emoji: String, label: String, onClick: () -> Unit) {
    GlassCard(Modifier.width(120.dp).height(132.dp), shape = RoundedCornerShape(20.dp), onClick = onClick) {
        Column(Modifier.padding(14.dp).fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(emoji, fontSize = 24.sp)
            Spacer(Modifier.height(8.dp))
            Text(label, style = MaterialTheme.typography.titleSmall, color = TextMuted,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}
