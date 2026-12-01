package com.healthify.app.ui.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.healthify.app.data.db.CheckInEntity
import com.healthify.app.data.db.UserEntity
import com.healthify.app.data.repository.AppRepository
import com.healthify.app.history.HistoryRepository
import com.healthify.app.history.Patterns
import com.healthify.app.insights.InsightsMath
import com.healthify.app.insights.WindowStats
import com.healthify.app.streak.StreakMath
import com.healthify.app.streak.StreakRepository
import com.healthify.app.time.DayClock
import com.healthify.app.time.Weeks
import com.healthify.app.ui.charts.ChartColors
import com.healthify.app.ui.charts.ChartPoint
import com.healthify.app.ui.charts.LineChart
import com.healthify.app.ui.charts.Moods
import com.healthify.app.ui.history.describeDay
import com.healthify.app.ui.theme.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Looking back: the last week in detail, a month as a calendar, a year in
 * pixels. Every day on it opens that day's page.
 */
@Composable
fun InsightsScreen(
    repo: AppRepository,
    history: HistoryRepository,
    streakRepo: StreakRepository,
    onBack: () -> Unit,
    onOpenDay: (LocalDate) -> Unit,
    onOpenJournal: () -> Unit,
    onOpenWorkouts: () -> Unit,
) {
    // Flows, so a new check-in shows at once: the pager keeps this page
    // composed across tab swipes. Null until the first emission, so the
    // empty state never flashes for a user who does have history.
    val allCheckIns by repo.getAllCheckIns().collectAsState(initial = null)
    val user by repo.getUser().collectAsState(initial = null)
    val snap by remember { streakRepo.snapshots() }.collectAsState(initial = null)
    val todayIso by remember { DayClock.todayIsoFlow() }.collectAsState(DayClock.todayIso())
    val today = remember(todayIso) { LocalDate.parse(todayIso) }
    var range by rememberSaveable { mutableStateOf(InsightsRange.WEEK) }

    Scaffold(
        topBar = {
            Column {
                TabHeader("Insights", kicker = "Your trends", onBack = onBack)
                if (allCheckIns?.isNotEmpty() == true) Segments(
                    InsightsRange.entries.map { it to it.label }, range, { range = it },
                    Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp)
                )
            }
        },
        containerColor = Color.Transparent,
        // The floating nav + LocalBottomBarClearance own the bottom inset.
        contentWindowInsets = WindowInsets(0)
    ) { pad ->
        val all = allCheckIns ?: return@Scaffold
        if (all.isEmpty()) {
            EmptyInsights(pad)
            return@Scaffold
        }
        val first = remember(all) { runCatching { LocalDate.parse(all.last().date) }.getOrDefault(today).coerceAtMost(today) }
        val bridged = remember(snap) { snap?.streak?.bridged.orEmpty().toSet() }

        key(range) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(pad)
                    .verticalScroll(rememberTabScrollState())
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                when (range) {
                    InsightsRange.WEEK  -> WeekInsights(all, user, history, today, onOpenDay)
                    InsightsRange.MONTH -> MonthInsights(history, user, today, first, bridged, onOpenDay)
                    InsightsRange.YEAR  -> YearInsights(history, user, today, first, bridged, onOpenDay)
                }
                LinkCard("📝", "Journal", "Your notes and tags, searchable", onOpenJournal)
                LinkCard("🏋️", "Workouts", "Every workout and activity", onOpenWorkouts)
                Spacer(Modifier.height(LocalBottomBarClearance.current + 8.dp))
            }
        }
    }
}

@Composable
private fun ColumnScope.WeekInsights(
    all: List<CheckInEntity>,
    user: UserEntity?,
    history: HistoryRepository,
    today: LocalDate,
    onOpenDay: (LocalDate) -> Unit,
) {
    // Real date windows: the last 7 days vs the 7 before, however many
    // check-ins they hold. The trend plots the last 14 days, or the last 14
    // check-ins when the user hasn't checked in lately.
    val checkIns = remember(all, today) { InsightsMath.window(all, today.minusDays(6), today) }
    val previous = remember(all, today) { InsightsMath.window(all, today.minusDays(13), today.minusDays(7)) }
    val trend    = remember(all, today) {
        InsightsMath.window(all, today.minusDays(13), today).sortedBy { it.date }
            .takeIf { it.size >= 2 } ?: all.take(14).reversed()
    }
    val recent   = remember(all) { all.take(7) }
    // This calendar week, for the mood strip.
    val weekCheckIns = remember(all, today) {
        val start = Weeks.startOf(today)
        InsightsMath.window(all, start, start.plusDays(6))
    }
    val span by remember(today) { history.spanFlow(today.minusDays(Patterns.DAYS - 1), today) }.collectAsState(initial = null)
    val patterns = remember(span, user) { span?.let { Patterns.find(it, user) }.orEmpty() }

    val week     = InsightsMath.stats(checkIns)
    val avgScore = week.avgScore ?: 0f
    val prevAvg  = InsightsMath.stats(previous).avgScore
    val bestDay  = (checkIns.ifEmpty { recent }).maxByOrNull { it.wellnessScore }
    fun open(iso: String) { runCatching { LocalDate.parse(iso) }.getOrNull()?.let(onOpenDay) }

    TrendCard(trend, avgScore, prevAvg, week.count, Modifier.staggeredEnter(0))

    // Four across normally; 2 × 2 at large font scales.
    val stats = listOf(
        listOf("⭐", "Score", week.avgScore?.roundToInt()?.toString() ?: "—") to Green,
        listOf("🚶", "Steps", week.avgSteps?.let(::compact) ?: "—") to StepsTint,
        listOf("💧", "Water", week.avgWater?.let { "%.1f".format(it) } ?: "—") to Sky,
        listOf("🌙", "Sleep", week.avgSleep?.let { "%.1fh".format(it) } ?: "—") to Lavender
    )
    val perRow = if (LocalDensity.current.fontScale > 1.3f) 2 else 4
    Column(Modifier.staggeredEnter(1), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        stats.chunked(perRow).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (t, c) -> StatTile(Modifier.weight(1f), t[0], t[1], t[2], c) }
            }
        }
    }

    user?.let { u -> StreakCard(u, all.size, Modifier.staggeredEnter(2)) }

    GlassCard(Modifier.fillMaxWidth().staggeredEnter(3)) {
        Column(Modifier.padding(18.dp)) {
            Text("MOOD THIS WEEK", style = MaterialTheme.typography.labelSmall, color = TextMuted)
            Spacer(Modifier.height(14.dp))
            WeekMoodStrip(weekCheckIns, today, onOpenDay)
        }
    }

    PatternsCard(patterns, Modifier.staggeredEnter(4))

    user?.let { u -> GoalCard(u, week, Modifier.staggeredEnter(5)) }

    bestDay?.let { best -> BestDayCard(best, { open(best.date) }, Modifier.staggeredEnter(6)) }

    Text(
        "RECENT CHECK-INS",
        style = MaterialTheme.typography.labelSmall,
        color = TextMuted,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
    )
    recent.forEachIndexed { i, ci -> RecentRow(ci, { open(ci.date) }, Modifier.staggeredEnter(7 + i)) }
}

private val StepsTint = Color(0xFF5BF5C4)

private fun compact(n: Int): String =
    if (n >= 10_000) "%.1fk".format(n / 1000f) else "%,d".format(n)

private fun scoreColor(score: Int): Color = when {
    score >= 75 -> Green
    score >= 55 -> Sky
    else        -> Lavender
}

private fun friendlyDate(iso: String, pattern: String = "EEE, MMM d"): String {
    val d = runCatching { LocalDate.parse(iso) }.getOrNull() ?: return iso
    val today = DayClock.today()
    return when (d) {
        today              -> "Today"
        today.minusDays(1) -> "Yesterday"
        else               -> d.format(DateTimeFormatter.ofPattern(pattern, Locale.US))
    }
}

// ── Wellness trend ───────────────────────────────────────────────────────────
@Composable
private fun TrendCard(points: List<CheckInEntity>, avg: Float, prevAvg: Float?, count: Int, modifier: Modifier = Modifier) {
    val shown by rememberCountUp(avg.roundToInt(), durationMs = 1100, delayMs = 200)
    GlassCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("WELLNESS TREND", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            shown.toString(),
                            style = MaterialTheme.typography.displayLarge.copy(fontSize = 40.sp),
                            color = TextPrimary
                        )
                        Text(
                            if (count > 0) " avg · last 7 days ($count)" else " · no check-ins in 7 days",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextMuted,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                }
                if (prevAvg != null) {
                    val d = (avg - prevAvg).roundToInt()
                    val up = d >= 0
                    val c = if (up) Green else Coral
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(c.copy(alpha = 0.16f))
                            .border(1.dp, c.copy(alpha = 0.4f), RoundedCornerShape(100.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            "${if (up) "▲" else "▼"} ${kotlin.math.abs(d)} vs prior",
                            style = MaterialTheme.typography.labelMedium,
                            color = c
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            val scores = points.map { it.wellnessScore }
            LineChart(
                points = points.map { ChartPoint(friendlyDate(it.date), it.wellnessScore.toFloat()) },
                description = "Wellness score over ${points.size} check-ins, latest ${scores.lastOrNull() ?: 0}, " +
                    "lowest ${scores.minOrNull() ?: 0}, highest ${scores.maxOrNull() ?: 0}",
                modifier = Modifier.fillMaxWidth().height(160.dp),
                min = ((scores.minOrNull() ?: 0) - 15).coerceAtLeast(0).let { it - it % 10 }.toFloat(),
                max = 100f
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(friendlyDate(points.first().date, "MMM d"), style = MaterialTheme.typography.bodySmall)
                if (points.size > 1) {
                    Text(friendlyDate(points.last().date, "MMM d"), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (points.size < 3) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Check in daily and this line grows into your trend.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
        }
    }
}

// ── Tiles & cards ────────────────────────────────────────────────────────────
@Composable
private fun StatTile(modifier: Modifier, icon: String, label: String, value: String, color: Color) {
    GlassCard(modifier, shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 12.dp)) {
            Text(icon, fontSize = 18.sp)
            Spacer(Modifier.height(4.dp))
            Text(
                value,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = TABULAR),
                color = color,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Text(label, style = MaterialTheme.typography.labelMedium, color = TextMuted, maxLines = 1)
        }
    }
}

@Composable
private fun StreakCard(u: UserEntity, totalCheckIns: Int, modifier: Modifier = Modifier) {
    val accent = when {
        u.currentStreak == 0 -> Green
        u.currentStreak < 7  -> Amber
        else                 -> Gold
    }
    GlassCard(modifier.fillMaxWidth(), tint = accent) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            FlameBadge(StreakMath.badge(u.currentStreak), accent, lively = u.currentStreak > 0)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        u.currentStreak.toString(),
                        style = MaterialTheme.typography.headlineLarge.copy(fontFeatureSettings = TABULAR),
                        color = accent
                    )
                    Text(
                        " day streak",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
                Text(
                    "Longest ${u.longestStreak} · $totalCheckIns check-ins in total",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
        }
    }
}

@Composable
private fun GoalCard(u: UserEntity, week: WindowStats, modifier: Modifier = Modifier) {
    GlassCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("GOAL PROGRESS · 7-DAY AVG", style = MaterialTheme.typography.labelSmall, color = TextMuted)
            // No data isn't zero: a goal with nothing behind it shows a dash.
            GoalRow(0, "💧", "Water", week.avgWater ?: 0.0, u.waterGoalGlasses.toDouble(),
                "${week.avgWater?.let { "%.1f".format(it) } ?: "—"} / ${u.waterGoalGlasses} gl", Sky)
            GoalRow(1, "🚶", "Steps", week.avgSteps?.toDouble() ?: 0.0, u.stepGoal.toDouble(),
                "${week.avgSteps?.let { "%,d".format(it) } ?: "—"} / ${"%,d".format(u.stepGoal)}", StepsTint)
            GoalRow(2, "🌙", "Sleep", week.avgSleep ?: 0.0, u.sleepGoalHours.toDouble(),
                "${week.avgSleep?.let { "%.1f".format(it) } ?: "—"} / ${"%.1f".format(u.sleepGoalHours)}h", Lavender)
        }
    }
}

@Composable
private fun GoalRow(
    index: Int,
    emoji: String,
    label: String,
    current: Double,
    goal: Double,
    display: String,
    color: Color
) {
    val pct = if (goal > 0) (current / goal).coerceIn(0.0, 1.0).toFloat() else 0f
    val fill by rememberSweep(pct, durationMs = 1000, delayMs = 300L + index * 120L)
    Column {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(emoji, fontSize = 16.sp)
                Text(label, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                if (pct >= 1f) Text("✓", style = MaterialTheme.typography.titleSmall, color = color)
            }
            Text(display, style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(Color.White.copy(alpha = 0.07f))
        ) {
            if (fill > 0.001f) {
                Box(
                    Modifier
                        .fillMaxWidth(fill)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(5.dp))
                        .background(Brush.horizontalGradient(listOf(color.copy(alpha = 0.55f), color)))
                )
            }
        }
    }
}

@Composable
private fun BestDayCard(best: CheckInEntity, onClick: () -> Unit, modifier: Modifier = Modifier) {
    GlassCard(modifier.fillMaxWidth(), tint = Gold, onClick = onClick) {
        Row(Modifier.padding(18.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(56.dp)
                    .radialGlow(Gold, alpha = 0.35f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Brush.linearGradient(listOf(Gold, Amber))),
                contentAlignment = Alignment.Center
            ) { Text("🏆", fontSize = 28.sp) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("BEST RECENT DAY", style = MaterialTheme.typography.labelSmall, color = Gold)
                Text(friendlyDate(best.date, "EEEE, MMM d"), style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text(
                    "Wellness score ${best.wellnessScore} · ${Moods.face(best.moodScore)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
        }
    }
}

@Composable
private fun RecentRow(ci: CheckInEntity, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = scoreColor(ci.wellnessScore)
    GlassCard(modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), onClick = onClick) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(Moods.face(ci.moodScore), fontSize = 22.sp)
            Column(Modifier.weight(1f)) {
                Text(friendlyDate(ci.date), style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("💧 ${ci.waterGlasses}", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                    if (ci.sleepHours > 0f) Text("🌙 %.1fh".format(ci.sleepHours), style = MaterialTheme.typography.bodySmall, color = TextMuted)
                    if (ci.steps > 0) Text("🚶 ${compact(ci.steps)}", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.copy(alpha = 0.16f))
                    .border(1.dp, c.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    ci.wellnessScore.toString(),
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = TABULAR),
                    color = c
                )
            }
        }
    }
}

@Composable
private fun EmptyInsights(pad: PaddingValues) {
    val breath = rememberBreath(2600, "emptyFloat")
    Box(
        Modifier
            .fillMaxSize()
            .padding(pad)
            .padding(horizontal = 24.dp)
            .padding(bottom = LocalBottomBarClearance.current),
        contentAlignment = Alignment.Center
    ) {
        GlassCard(Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(28.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier
                        .size(96.dp)
                        .radialGlow(Green, alpha = 0.3f)
                        .graphicsLayerTranslate { (breath.value - 0.5f) * 8f },
                    contentAlignment = Alignment.Center
                ) { Text("📈", fontSize = 52.sp) }
                Spacer(Modifier.height(12.dp))
                Text("Your trends start here", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Log a daily check-in and your wellness trend, averages, streak, mood and goal progress fill in here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

/** Vertical float driven at draw time (dp). */
private fun Modifier.graphicsLayerTranslate(dy: () -> Float): Modifier =
    this.then(Modifier.graphicsLayer { translationY = dy() * density })

/**
 * This week's strip. Each logged day is a bubble tinted with that mood's
 * colour; empty days are quiet outlines. Today is highlighted so the user
 * can orient themselves on the strip. Tapping a day opens it.
 */
@Composable
private fun WeekMoodStrip(weekCheckIns: List<CheckInEntity>, today: LocalDate, onOpenDay: (LocalDate) -> Unit) {
    val byDate = weekCheckIns.associateBy { it.date }

    Row(Modifier.fillMaxWidth()) {
        Weeks.days(today).forEach { date ->
            val ci       = byDate[DayClock.iso(date)]
            val isToday  = date == today
            val isFuture = date.isAfter(today)
            val mood     = ci?.moodScore?.takeIf { it in 0..4 }
            val tint     = mood?.let { ChartColors.Mood[it] }
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .then(if (isFuture) Modifier else Modifier.clickable(role = Role.Button) { onOpenDay(date) })
                    .clearAndSetSemantics { contentDescription = describeDay(date, ci?.wellnessScore, mood) }
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(tint?.copy(alpha = 0.22f) ?: Color.White.copy(alpha = if (isFuture) 0.02f else 0.04f))
                        .border(
                            1.dp,
                            when {
                                tint != null -> tint.copy(alpha = 0.7f)
                                isToday      -> Green.copy(alpha = 0.6f)
                                else         -> Color.White.copy(alpha = if (isFuture) 0.05f else 0.1f)
                            },
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (mood != null) Text(Moods.face(mood), fontSize = 19.sp)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    date.dayOfWeek.name.take(1),
                    style = MaterialTheme.typography.labelMedium,
                    color = when {
                        isToday  -> Green
                        isFuture -> TextDim
                        else     -> TextMuted
                    },
                    fontWeight = if (isToday) FontWeight.ExtraBold else FontWeight.SemiBold
                )
            }
        }
    }
}
