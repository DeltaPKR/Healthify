package com.healthify.app.ui.history

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.healthify.app.data.db.DayEntryEntity
import com.healthify.app.data.db.MealEntryEntity
import com.healthify.app.data.db.WorkoutSessionEntity
import com.healthify.app.data.repository.AppRepository
import com.healthify.app.data.repository.LogRepository
import com.healthify.app.nutrition.Portion
import com.healthify.app.habits.HabitRepository
import com.healthify.app.health.HealthConnectManager
import com.healthify.app.health.HealthData
import com.healthify.app.history.DayPage
import com.healthify.app.history.HistoryRepository
import com.healthify.app.journal.DayTags
import com.healthify.app.logs.ActivityType
import com.healthify.app.logs.LogSource
import com.healthify.app.logs.MealQuality
import com.healthify.app.logs.MealType
import com.healthify.app.score.HealthScore
import com.healthify.app.sound.Sfx
import com.healthify.app.sound.Sounds
import com.healthify.app.streak.StreakRepository
import com.healthify.app.streak.StreakSnapshot
import com.healthify.app.time.DayClock
import com.healthify.app.ui.calendar.DayNavigator
import com.healthify.app.ui.charts.ChartColors
import com.healthify.app.ui.charts.Moods
import com.healthify.app.ui.dashboard.ScoreRow
import com.healthify.app.ui.dashboard.ScoreSheet
import com.healthify.app.ui.food.WaterCard
import com.healthify.app.ui.food.dayLabel
import com.healthify.app.ui.food.qualityColor
import com.healthify.app.ui.habits.HabitChips
import com.healthify.app.ui.habits.rememberHabits
import com.healthify.app.ui.journal.NoteField
import com.healthify.app.ui.journal.TagPicker
import com.healthify.app.ui.journal.tagLine
import com.healthify.app.ui.logs.ActivityLogDialog
import com.healthify.app.ui.logs.MealLogDialog
import com.healthify.app.ui.logs.SleepDialog
import com.healthify.app.ui.logs.StepsDialog
import com.healthify.app.ui.logs.WaterSheet
import com.healthify.app.ui.snack.Snacks
import com.healthify.app.ui.theme.*
import com.healthify.app.units.Units
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Locale

private val FullDate = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US)
private val ShortDate = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
private val StepsTint = Color(0xFF5BF5C4)

/** Health Connect is asked about today and this many days before; older days have their final numbers. */
private const val LIVE_DAYS = 2L

private enum class DayDialog { WATER, SLEEP, STEPS, NOTE, MEAL_SLOT, ACTIVITY, SCORE }

/**
 * One day and everything on it, all of it editable: what the check-in said,
 * a note and tags, water, sleep, steps, habits, meals and activities. A
 * missed day can't be checked in from here; only its logs can be added to.
 */
@Composable
fun DayDetailScreen(
    startDate: String,
    history: HistoryRepository,
    repo: AppRepository,
    logRepo: LogRepository,
    habitRepo: HabitRepository,
    streakRepo: StreakRepository,
    healthConnect: HealthConnectManager,
    onBack: () -> Unit,
    onCheckIn: (String) -> Unit,
    onAddFood: (MealType, String) -> Unit,
    onOpenWorkout: (Long) -> Unit,
) {
    val todayIso by remember { DayClock.todayIsoFlow() }.collectAsState(DayClock.todayIso())
    val today = remember(todayIso) { LocalDate.parse(todayIso) }
    var iso by rememberSaveable { mutableStateOf(startDate) }
    val date = remember(iso, today) { runCatching { LocalDate.parse(iso) }.getOrDefault(today).coerceAtMost(today) }
    val page by remember(date) { history.dayFlow(date) }.collectAsState(initial = null)
    val snap by remember { streakRepo.snapshots() }.collectAsState(initial = null)
    val marked by remember {
        repo.getAllCheckIns().map { all -> all.mapNotNull { runCatching { LocalDate.parse(it.date) }.getOrNull() }.toSet() }
    }.collectAsState(initial = emptySet())
    val live by produceState<HealthData?>(null, date, today) {
        value = null
        if (!date.isBefore(today.minusDays(LIVE_DAYS))) value = healthConnect.readFor(date)
    }
    val habits by rememberHabits(habitRepo, DayClock.iso(date))
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    var dialog by remember { mutableStateOf<DayDialog?>(null) }
    var meal by remember { mutableStateOf<MealEntryEntity?>(null) }
    var activity by remember { mutableStateOf<WorkoutSessionEntity?>(null) }

    Scaffold(
        topBar = {
            TabHeader(
                dayLabel(DayClock.iso(date), todayIso).substringBefore(','),
                kicker = if (date == today) "Your day" else "Looking back",
                onBack = onBack
            )
        },
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0)
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            val first = marked.minOrNull() ?: today
            DayNavigator(
                label       = date.format(FullDate),
                daysBack    = ChronoUnit.DAYS.between(date, today).toInt(),
                maxDaysBack = ChronoUnit.DAYS.between(minOf(first, today.minusDays(365), date), today).toInt(),
                today       = today,
                accent      = Green,
                onDaysBack  = { iso = DayClock.iso(today.minusDays(it.toLong())) },
                marked      = marked
            )
            val p = page?.takeIf { it.date == date } ?: return@Column
            val u = p.user
            val sleep = live?.takeIf { it.sleepKnown }?.sleepLastNightHours ?: p.sleep
            val steps = live?.takeIf { it.stepsKnown }?.stepsToday ?: p.steps

            CheckInCard(p, snap, today, onCheckIn = { onCheckIn(DayClock.iso(date)) }, onScore = { dialog = DayDialog.SCORE })

            NoteCard(p.entry, onEdit = { dialog = DayDialog.NOTE })

            if (u != null) WaterCard(
                glasses = p.water,
                user    = u,
                onOpen  = { dialog = DayDialog.WATER },
                onChange = { by ->
                    haptics.tick()
                    Sounds.water(p.water, p.water + by, u.waterGoalGlasses.coerceAtLeast(1))
                    scope.launch { logRepo.changeWater(by, LogSource.HOME, p.date.toString()) }
                }
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricCard(
                    "🌙", "Sleep", sleep?.let { "${Units.plain(it, 1)} h" },
                    u?.let { "Goal ${Units.plain(it.sleepGoalHours, 1)} h" }, Lavender,
                    fromHealth = live?.sleepKnown == true, Modifier.weight(1f)
                ) { dialog = DayDialog.SLEEP }
                MetricCard(
                    "🚶", "Steps", steps?.let { "%,d".format(it) },
                    u?.let { "Goal %,d".format(it.stepGoal) }, StepsTint,
                    fromHealth = live?.stepsKnown == true, Modifier.weight(1f)
                ) { dialog = DayDialog.STEPS }
            }

            if (!habits.isNullOrEmpty()) GlassCard(Modifier.fillMaxWidth()) {
                HabitChips(habitRepo, p.date.toString(), Modifier.padding(18.dp))
            }

            MealsCard(p.meals, u?.countCalories == true, onAdd = { dialog = DayDialog.MEAL_SLOT }, onEdit = { meal = it })

            ActivitiesCard(
                p.workouts, u?.countCalories == true,
                onAdd  = { dialog = DayDialog.ACTIVITY },
                onOpen = { if (it.source == LogSource.WORKOUT) onOpenWorkout(it.id) else activity = it }
            )
            Spacer(Modifier.height(LocalBottomBarClearance.current + 8.dp))
        }
    }

    val p = page?.takeIf { it.date == date }
    val close = { dialog = null }
    when (dialog) {
        null -> Unit
        DayDialog.WATER -> WaterSheet(iso(date), logRepo, repo, onDismiss = close)
        DayDialog.SLEEP -> SleepDialog(
            current = p?.sleep, goal = p?.user?.sleepGoalHours ?: 8f,
            title = if (date == today) "How long did you sleep?" else "How long did you sleep that night?",
            onSave = { h -> close(); scope.launch { typed(logRepo, iso(date), p, sleep = h) } },
            onDismiss = close
        )
        DayDialog.STEPS -> StepsDialog(
            current = p?.steps, goal = p?.user?.stepGoal ?: 10_000,
            title = if (date == today) "How many steps so far?" else "How many steps that day?",
            onSave = { n -> close(); scope.launch { typed(logRepo, iso(date), p, steps = n) } },
            onDismiss = close
        )
        DayDialog.NOTE -> NoteDialog(p?.entry, logRepo, onDismiss = close) { note, tags ->
            close()
            scope.launch { logRepo.setNote(iso(date), note, tags) }
        }
        DayDialog.MEAL_SLOT -> SlotDialog(onDismiss = close) { type -> close(); onAddFood(type, iso(date)) }
        DayDialog.ACTIVITY -> ActivityLogDialog(
            existing = null, date = iso(date), onDelete = null, onDismiss = close,
            onSave = { type, minutes, startedAt ->
                close()
                scope.launch {
                    val saved = logRepo.logActivity(type, minutes, iso(date), startedAt)
                    Snacks.undo("${type.label} logged · $minutes min", type.emoji) { logRepo.deleteWorkout(saved) }
                }
            }
        )
        DayDialog.SCORE -> p?.checkIn?.let { ci ->
            ScoreSheet(
                score = ci.wellnessScore,
                rows = scoreRows(p),
                onDismiss = close,
                title = if (date == today) "Today's score" else date.format(ShortDate),
                note = "Your goals were different then, so the parts don't add up to it exactly."
                    .takeIf { HealthScore.of(ci, p.user) != ci.wellnessScore }
            )
        }
    }
    meal?.let { m ->
        MealLogDialog(
            existing    = m,
            initialType = MealType.of(m.mealType),
            onSave      = { t, name, quality, grams, loggedAt ->
                val resized = if (grams != null) Portion.rescale(m, grams) else m
                val timed = if (loggedAt != null) resized.copy(loggedAt = loggedAt) else resized
                scope.launch { logRepo.saveMeal(timed, t, name, quality) }
                meal = null
            },
            onDelete    = {
                Sounds.play(Sfx.REMOVE)
                scope.launch {
                    logRepo.deleteMeal(m)
                    Snacks.undo("${m.name.ifBlank { "Meal" }} deleted", "🗑️") { logRepo.restoreMeal(m) }
                }
                meal = null
            },
            onDismiss   = { meal = null }
        )
    }
    activity?.let { w ->
        ActivityLogDialog(
            existing  = w,
            date      = w.date,
            onSave    = { type, minutes, startedAt ->
                scope.launch { logRepo.updateActivity(w, type, minutes, startedAt) }
                activity = null
            },
            onDelete  = {
                Sounds.play(Sfx.REMOVE)
                scope.launch {
                    logRepo.deleteWorkout(w)
                    Snacks.undo("${ActivityType.of(w.activityType).label} deleted", "🗑️") { logRepo.restoreActivity(w) }
                }
                activity = null
            },
            onDismiss = { activity = null }
        )
    }
}

private fun iso(date: LocalDate): String = DayClock.iso(date)

/** Sleep or steps typed in for a day, with a way back. */
private suspend fun typed(logRepo: LogRepository, date: String, before: DayPage?, sleep: Float? = null, steps: Int? = null) {
    logRepo.setTyped(date, sleep, steps)
    val text = when {
        sleep != null && sleep > 0f -> "Sleep: ${Units.plain(sleep, 1)} h"
        sleep != null               -> "Sleep cleared"
        (steps ?: 0) > 0            -> "Steps: %,d".format(steps)
        else                        -> "Steps cleared"
    }
    Snacks.undo(text, if (sleep != null) "🌙" else "🚶") {
        logRepo.setTyped(date, sleep = sleep?.let { before?.sleep ?: 0f }, steps = steps?.let { before?.steps ?: 0 })
    }
}

/** What each part of a past score came from. Nothing to do about it here, so no buttons. */
private fun scoreRows(p: DayPage): List<ScoreRow> {
    val ci = p.checkIn ?: return emptyList()
    val u = p.user
    return HealthScore.parts(ci, ci.steps, ci.sleepHours, u).map { part ->
        val detail = when (part.label) {
            "Water" -> "${ci.waterGlasses} of ${u?.waterGoalGlasses ?: 8} glasses"
            "Steps" -> if (ci.steps > 0) "%,d of %,d".format(ci.steps, u?.stepGoal ?: 10_000) else "Not known"
            "Sleep" -> if (ci.sleepHours > 0f) "${Units.plain(ci.sleepHours, 1)} of ${Units.plain(u?.sleepGoalHours ?: 8f, 1)} h" else "Not known"
            "Mood"  -> Moods.name(ci.moodScore) ?: "Not answered"
            "Food"  -> MealQuality.entries.firstOrNull { it.key == ci.foodQuality }?.label ?: "Not answered"
            else    -> if (ci.dayRating > 0) "Rated ${ci.dayRating} of 5" else "Not rated"
        }
        ScoreRow(part, detail, null) {}
    }
}

// ── Cards ────────────────────────────────────────────────────────────────────

/** The check-in: its score and answers, or why there isn't one. */
@Composable
private fun CheckInCard(p: DayPage, snap: StreakSnapshot?, today: LocalDate, onCheckIn: () -> Unit, onScore: () -> Unit) {
    val ci = p.checkIn
    if (ci != null) {
        val color = ChartColors.score(ci.wellnessScore)
        GlassCard(Modifier.fillMaxWidth(), tint = color, onClick = onScore) {
            Column(Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("WELLNESS SCORE", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        Text("${ci.wellnessScore}", style = MaterialTheme.typography.displayLarge.copy(fontSize = 52.sp, lineHeight = 60.sp), color = TextPrimary)
                    }
                    Text(Moods.face(ci.moodScore), fontSize = 46.sp)
                }
                Spacer(Modifier.height(6.dp))
                val food = MealQuality.entries.firstOrNull { it.key == ci.foodQuality }
                Text(
                    listOfNotNull(
                        Moods.name(ci.moodScore)?.let { "Mood: ${it.lowercase()}" },
                        food?.let { "Food: ${it.label.lowercase()}" },
                        ci.dayRating.takeIf { it > 0 }?.let { "Day: $it of 5" }
                    ).joinToString("  ·  "),
                    style = MaterialTheme.typography.bodyMedium, color = TextMuted
                )
                Spacer(Modifier.height(14.dp))
                GhostButton("Edit check-in", onCheckIn, Modifier.fillMaxWidth())
            }
        }
        return
    }
    val bridged = snap?.streak?.bridged.orEmpty()
    val firstDay = snap?.checkIns?.lastOrNull()?.date
    val (emoji, title, body) = when {
        p.date == today -> Triple("🌿", "Not checked in yet", "Your check-in gives the day its score.")
        p.date == snap?.streak?.graceDay -> Triple("⏳", "Not too late", "Yesterday can still be checked in until 12:00.")
        p.date in bridged -> Triple("❄️", "Covered by a streak freeze", "You didn't check in, and your streak carried on.")
        firstDay == null || p.date.toString() < firstDay -> Triple("🌱", "Before your first check-in", "You can still add a note or log things for this day.")
        else -> Triple("🍂", "No check-in this day", "A missed day can't be checked in later, but you can add a note or log things.")
    }
    val canCheckIn = p.date == today || p.date == snap?.streak?.graceDay
    GlassCard(Modifier.fillMaxWidth(), tint = if (p.date in bridged) Sky else null) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconOrb(if (p.date in bridged) Sky else Green, size = 52.dp) { Text(emoji, fontSize = 24.sp) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(body, style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
            }
            if (canCheckIn) {
                Spacer(Modifier.height(14.dp))
                GlowButton(if (p.date == today) "Check in" else "Check in for yesterday", onCheckIn, height = 52.dp)
            }
        }
    }
}

@Composable
private fun NoteCard(entry: DayEntryEntity?, onEdit: () -> Unit) {
    val note = entry?.note.orEmpty()
    val tags = remember(entry?.tags) { DayTags.parse(entry?.tags) }
    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), tint = Teal.takeIf { note.isNotEmpty() || tags.isNotEmpty() }, onClick = onEdit) {
        Row(Modifier.padding(18.dp), verticalAlignment = if (note.isEmpty() && tags.isEmpty()) Alignment.CenterVertically else Alignment.Top) {
            Text("📝", fontSize = 22.sp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                if (note.isEmpty() && tags.isEmpty()) {
                    Text("Add a note or tags", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text("What shaped the day? Stays on this phone.", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                } else {
                    if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
                    if (note.isNotEmpty() && tags.isNotEmpty()) Spacer(Modifier.height(8.dp))
                    if (tags.isNotEmpty()) Text(tagLine(tags), style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
            }
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Rounded.Edit, "Edit note and tags", tint = TextDim, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun MetricCard(
    emoji: String, label: String, value: String?, goal: String?, color: Color,
    fromHealth: Boolean, modifier: Modifier, onClick: () -> Unit,
) {
    GlassCard(modifier, shape = RoundedCornerShape(22.dp), tint = color, onClick = if (fromHealth) null else onClick) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(emoji, fontSize = 18.sp)
                Spacer(Modifier.width(8.dp))
                Text(label, style = MaterialTheme.typography.titleSmall, color = TextMuted)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                value ?: "—",
                style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = TABULAR),
                color = TextPrimary, maxLines = 1
            )
            Text(
                if (fromHealth) "Health Connect" else if (value == null) "Add by hand" else goal.orEmpty(),
                style = MaterialTheme.typography.bodySmall, color = if (!fromHealth && value == null) color else TextDim, maxLines = 1
            )
        }
    }
}

/** A card's heading with a "+" that adds to it. */
@Composable
private fun AddHeader(title: String, action: String, accent: Color, onAdd: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.labelSmall, color = TextMuted, modifier = Modifier.weight(1f))
        Row(
            Modifier
                .clip(RoundedCornerShape(100.dp))
                .clickable(onClickLabel = action, role = Role.Button, onClick = onAdd)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Add, null, tint = accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("Add", style = MaterialTheme.typography.labelLarge, color = accent)
        }
    }
}

@Composable
private fun LogRow(emoji: String, title: String, detail: String, dot: Color?, label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClickLabel = label, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(emoji, fontSize = 20.sp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
        if (dot != null) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(8.dp))
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = TextDim, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun MealsCard(meals: List<MealEntryEntity>, counting: Boolean, onAdd: () -> Unit, onEdit: (MealEntryEntity) -> Unit) {
    val context = LocalContext.current
    val time = remember { DateFormat.getTimeFormat(context) }
    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(start = 18.dp, end = 12.dp, top = 8.dp, bottom = 12.dp)) {
            AddHeader("MEALS", "Add a meal", Gold, onAdd)
            if (meals.isEmpty()) Text("Nothing logged.", style = MaterialTheme.typography.bodyMedium, color = TextDim, modifier = Modifier.padding(bottom = 6.dp))
            meals.forEach { m ->
                val type = MealType.of(m.mealType)
                val quality = MealQuality.of(m.quality)
                LogRow(
                    type.emoji,
                    m.name.ifBlank { quality?.label ?: "Meal" },
                    listOfNotNull(
                        type.label,
                        time.format(Date(m.loggedAt)),
                        m.kcal?.takeIf { counting }?.let { "${it.toInt()} kcal" }
                    ).joinToString(" · "),
                    qualityColor(quality), "Edit meal"
                ) { onEdit(m) }
            }
        }
    }
}

@Composable
private fun ActivitiesCard(workouts: List<WorkoutSessionEntity>, counting: Boolean, onAdd: () -> Unit, onOpen: (WorkoutSessionEntity) -> Unit) {
    val context = LocalContext.current
    val time = remember { DateFormat.getTimeFormat(context) }
    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(start = 18.dp, end = 12.dp, top = 8.dp, bottom = 12.dp)) {
            AddHeader("ACTIVITIES", "Log an activity", Green, onAdd)
            if (workouts.isEmpty()) Text("Nothing logged.", style = MaterialTheme.typography.bodyMedium, color = TextDim, modifier = Modifier.padding(bottom = 6.dp))
            workouts.forEach { w ->
                val type = ActivityType.of(w.activityType)
                LogRow(
                    type.emoji,
                    w.title.ifBlank { type.label },
                    listOfNotNull(
                        "${w.durationMin} min",
                        time.format(Date(w.startedAt)),
                        w.kcalEstimate?.takeIf { counting }?.let { "≈ ${it.toInt()} kcal" }
                    ).joinToString(" · "),
                    null, if (w.source == LogSource.WORKOUT) "Open workout" else "Edit activity"
                ) { onOpen(w) }
            }
        }
    }
}

// ── Dialogs ──────────────────────────────────────────────────────────────────

@Composable
private fun NoteDialog(entry: DayEntryEntity?, logRepo: LogRepository, onDismiss: () -> Unit, onSave: (String, Set<String>) -> Unit) {
    var note by rememberSaveable { mutableStateOf(entry?.note.orEmpty()) }
    var stored by rememberSaveable { mutableStateOf(entry?.tags.orEmpty()) }
    val custom by produceState(emptyList<String>()) { value = DayTags.customIn(logRepo.allTags()) }
    val haptics = rememberHaptics()
    GlassDialog(onDismiss = onDismiss, accent = Teal) {
        Text("NOTE AND TAGS", style = MaterialTheme.typography.labelSmall, color = Teal)
        Spacer(Modifier.height(4.dp))
        Text("What shaped the day?", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Spacer(Modifier.height(16.dp))
        NoteField(note, { note = it })
        Spacer(Modifier.height(14.dp))
        TagPicker(DayTags.parse(stored), custom, { stored = DayTags.store(it) })
        Spacer(Modifier.height(22.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton("Cancel", onDismiss, Modifier.weight(1f))
            GlowButton("Save", { haptics.confirm(); Sounds.play(Sfx.POP); onSave(note, DayTags.parse(stored)) }, Modifier.weight(1f), accent = Teal, height = 52.dp)
        }
    }
}

/** Which meal is being added. */
@Composable
private fun SlotDialog(onDismiss: () -> Unit, onPick: (MealType) -> Unit) {
    GlassDialog(onDismiss = onDismiss, accent = Gold) {
        Text("ADD A MEAL", style = MaterialTheme.typography.labelSmall, color = Gold)
        Spacer(Modifier.height(4.dp))
        Text("Which meal?", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Spacer(Modifier.height(16.dp))
        MealType.entries.forEach { type ->
            GlassCard(Modifier.fillMaxWidth().padding(bottom = 10.dp), shape = RoundedCornerShape(18.dp), onClick = { onPick(type) }) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(type.emoji, fontSize = 22.sp)
                    Spacer(Modifier.width(12.dp))
                    Text(type.label, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                }
            }
        }
        GhostButton("Cancel", onDismiss, Modifier.fillMaxWidth())
    }
}

// ── A day as a cell ──────────────────────────────────────────────────────────

/** A day in a sentence, for TalkBack. */
internal fun describeDay(date: LocalDate, score: Int?, mood: Int?): String = buildString {
    append(date.format(FullDate))
    if (score != null) append(", score $score")
    Moods.name(mood ?: -1)?.let { append(", mood ${it.lowercase()}") }
    if (score == null) append(", no check-in")
}
