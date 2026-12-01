package com.healthify.app.ui.insights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.healthify.app.data.db.UserEntity
import com.healthify.app.history.HistoryMath
import com.healthify.app.history.HistoryRepository
import com.healthify.app.history.Pattern
import com.healthify.app.history.Patterns
import com.healthify.app.history.Span
import com.healthify.app.history.SpanStats
import com.healthify.app.journal.DayTags
import com.healthify.app.sound.Sfx
import com.healthify.app.sound.Sounds
import com.healthify.app.ui.calendar.MonthGrid
import com.healthify.app.ui.calendar.MonthHeader
import com.healthify.app.ui.calendar.WeekdayRow
import com.healthify.app.ui.charts.ChartColors
import com.healthify.app.ui.charts.HeatLegend
import com.healthify.app.ui.charts.MonthColumns
import com.healthify.app.ui.charts.MoodMix
import com.healthify.app.ui.charts.Moods
import com.healthify.app.ui.history.describeDay
import com.healthify.app.ui.theme.*
import com.healthify.app.units.UnitSystem
import com.healthify.app.units.Units
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val DayName = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
private val MonthName = DateTimeFormatter.ofPattern("MMMM", Locale.US)

enum class InsightsRange(val label: String) { WEEK("Week"), MONTH("Month"), YEAR("Year") }

/** A row of choices of which one is on. */
@Composable
fun <T> Segments(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier, accent: Color = Green) {
    val haptics = rememberHaptics()
    val shape = RoundedCornerShape(100.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(GlassFillTop)
            .border(1.dp, GlassBorderTop, shape)
            .padding(4.dp)
            .selectableGroup()
    ) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(shape)
                    .background(if (on) accent.copy(alpha = 0.2f) else Color.Transparent)
                    .selectable(selected = on, role = Role.Tab) { if (!on) { haptics.tick(); onSelect(value) } }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) accent else TextMuted, maxLines = 1)
            }
        }
    }
}

/** A card with a title in small capitals. */
@Composable
internal fun TitledCard(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    GlassCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            Text(title.uppercase(Locale.US), style = MaterialTheme.typography.labelSmall, color = TextMuted)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

/** A row that opens another page of the app. */
@Composable
internal fun LinkCard(emoji: String, title: String, detail: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    GlassCard(modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), onClick = onClick) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(emoji, fontSize = 22.sp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = TextDim, modifier = Modifier.size(20.dp))
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// PATTERNS
// ═══════════════════════════════════════════════════════════════════════════

@Composable
fun PatternsCard(patterns: List<Pattern>, modifier: Modifier = Modifier) {
    if (patterns.isEmpty()) return
    TitledCard("What goes with your mood", modifier) {
        patterns.forEach { p ->
            val up = p.delta > 0
            val color = if (up) Green else Coral
            Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(p.emoji, fontSize = 22.sp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.label, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text(
                        "%.1f of 5 on %d days, %.1f on %d others".format(p.withAvg, p.withDays, p.withoutAvg, p.withoutDays),
                        style = MaterialTheme.typography.bodySmall, color = TextMuted
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    "${if (up) "▲" else "▼"} ${"%.1f".format(abs(p.delta))}",
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = TABULAR),
                    color = TextPrimary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(color.copy(alpha = 0.16f))
                        .border(1.dp, color.copy(alpha = 0.4f), RoundedCornerShape(100.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
        Text(
            "From your last ${Patterns.DAYS} days. A pattern, not proof.",
            style = MaterialTheme.typography.bodySmall, color = TextDim
        )
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// MONTH
// ═══════════════════════════════════════════════════════════════════════════

/** A month as a calendar of scores or moods, and what it added up to. */
@Composable
fun MonthInsights(
    history: HistoryRepository,
    user: UserEntity?,
    today: LocalDate,
    /** The first day with a check-in; nothing to look at before it. */
    first: LocalDate,
    bridged: Set<LocalDate>,
    onOpenDay: (LocalDate) -> Unit,
) {
    var stored by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    val month = remember(stored, today) { YearMonth.parse(stored).coerceIn(YearMonth.from(first), YearMonth.from(today)) }
    var byMood by rememberSaveable { mutableStateOf(false) }
    val from = month.minusMonths(1).atDay(1)
    val span by remember(month) { history.spanFlow(from, month.atEndOfMonth()) }.collectAsState(initial = null)
    // The month before comes along to compare with.
    val shown = span?.takeIf { it.from == from }

    GlassCard(Modifier.fillMaxWidth().staggeredEnter(0)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            MonthHeader(
                month,
                canBack = month > YearMonth.from(first), canNext = month < YearMonth.from(today),
                onBack = { stored = month.minusMonths(1).toString() }, onNext = { stored = month.plusMonths(1).toString() }
            )
            Segments(listOf(false to "Score", true to "Mood"), byMood, { byMood = it }, Modifier.padding(vertical = 6.dp))
            Spacer(Modifier.height(6.dp))
            WeekdayRow()
            Spacer(Modifier.height(6.dp))
            MonthGrid(month) { day -> DayCell(day, today, shown, byMood, day in bridged) { onOpenDay(day) } }
            Spacer(Modifier.height(14.dp))
            HeatLegend(byMood, Modifier.align(Alignment.CenterHorizontally))
            Spacer(Modifier.height(4.dp))
        }
    }
    if (shown == null) return
    val now = remember(shown, today) { HistoryMath.stats(shown, month.atDay(1), month.atEndOfMonth(), today) }
    val prev = remember(shown, today) { HistoryMath.stats(shown, from, from.plusMonths(1).minusDays(1), today) }
    StatGrid(now, prev.takeIf { it.checkIns >= 3 }, from.format(MonthName).take(3), user, Modifier.staggeredEnter(1))
    if (now.moods.sum() > 0) TitledCard("Moods", Modifier.staggeredEnter(2)) { MoodMix(now.moods) }
    if (now.tags.isNotEmpty()) TitledCard("What shaped it", Modifier.staggeredEnter(3)) { TagCounts(now.tags.take(8)) }
}

@Composable
private fun DayCell(day: LocalDate, today: LocalDate, span: Span?, byMood: Boolean, frozen: Boolean, onClick: () -> Unit) {
    val ci = span?.checkIns?.get(day)
    val mood = ci?.moodScore?.takeIf { it in 0..4 }
    val future = day.isAfter(today)
    val noted = span?.entries?.get(day)?.note?.isNotEmpty() == true
    val shape = RoundedCornerShape(10.dp)
    val fill = when {
        ci == null            -> Color.Transparent
        byMood && mood != null -> ChartColors.Mood[mood].copy(alpha = 0.55f)
        byMood                -> Color.Transparent
        else                  -> ChartColors.score(ci.wellnessScore)
    }
    val edge = when {
        day == today             -> Color.White.copy(alpha = 0.8f)
        frozen                   -> Sky.copy(alpha = 0.6f)
        fill != Color.Transparent -> Color.Transparent
        future                   -> Color.Transparent
        else                     -> Color.White.copy(alpha = 0.10f)
    }
    val described = describeDay(day, ci?.wellnessScore, mood) + (if (frozen) ", covered by a streak freeze" else "") + (if (noted) ", has a note" else "")
    Box(
        Modifier
            .fillMaxSize()
            .clip(shape)
            .background(fill)
            .border(if (day == today) 1.5.dp else 1.dp, edge, shape)
            .then(if (future) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick))
            .clearAndSetSemantics { contentDescription = described },
        contentAlignment = Alignment.Center
    ) {
        if (byMood && mood != null) Text(Moods.face(mood), fontSize = 18.sp.capped())
        else Text(
            if (frozen && ci == null) "❄" else "${day.dayOfMonth}",
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = TABULAR, fontSize = 13.sp.capped()),
            fontWeight = if (day == today) FontWeight.ExtraBold else FontWeight.SemiBold,
            color = when {
                frozen && ci == null           -> Sky
                ci != null && !byMood          -> ChartColors.inkOnScore(ci.wellnessScore)
                future                         -> TextDim.copy(alpha = 0.5f)
                else                           -> TextMuted
            }
        )
        if (noted) Box(
            Modifier.align(Alignment.TopEnd).padding(4.dp).size(5.dp).clip(CircleShape)
                .background(if (ci != null && !byMood) ChartColors.inkOnScore(ci.wellnessScore) else Teal)
        )
    }
}

/** The month's numbers, each against the month before. */
@Composable
private fun StatGrid(now: SpanStats, prev: SpanStats?, prevName: String, user: UserEntity?, modifier: Modifier = Modifier) {
    fun delta(a: Float?, b: Float?, step: Float, format: (Float) -> String): String? {
        if (prev == null || a == null || b == null) return null
        val d = a - b
        return if (abs(d) < step) "Same as $prevName" else "${if (d > 0) "▲" else "▼"} ${format(abs(d))} vs $prevName"
    }
    val metric = UnitSystem.of(user?.unitSystem)
    val cells = listOf(
        Stat("⭐", "Average score", now.avgScore?.roundToInt()?.toString() ?: "—", delta(now.avgScore, prev?.avgScore, 0.5f) { "%.0f".format(it) }),
        Stat("✅", "Check-ins", "${now.checkIns} of ${now.days}", "Longest run ${now.longestRun}"),
        Stat("🌙", "Sleep a night", now.avgSleep?.let { "${Units.plain(it, 1)} h" } ?: "—", delta(now.avgSleep, prev?.avgSleep, 0.1f) { "${Units.plain(it, 1)} h" }),
        Stat("🚶", "Steps a day", now.avgSteps?.let { "%,d".format(it) } ?: "—", delta(now.avgSteps?.toFloat(), prev?.avgSteps?.toFloat(), 50f) { "%,d".format(it.roundToInt()) }),
        Stat("💧", "Water a day", now.avgWater?.let { "${Units.plain(it, 1)} glasses" } ?: "—",
            delta(now.avgWater, prev?.avgWater, 0.1f) { Units.plain(it, 1) }
                ?: now.avgWater?.let { Units.formatVolume((it * (user?.glassMl ?: 250)).roundToInt(), metric) }),
        Stat("🏃", "Active time", minutes(now.activeMin), if (now.workouts == 1) "1 activity" else "${now.workouts} activities"),
    ) + listOfNotNull(
        Stat("🌱", "Habits done", "${now.habitsDone} of ${now.habitsDue}", "${100 * now.habitsDone / now.habitsDue.coerceAtLeast(1)}%").takeIf { now.habitsDue > 0 },
        Stat("📝", "Notes", "${now.notes}", null).takeIf { now.habitsDue > 0 || now.notes > 0 },
    )
    StatTiles(cells, modifier)
}

private data class Stat(val emoji: String, val label: String, val value: String, val detail: String?)

@Composable
private fun StatTiles(cells: List<Stat>, modifier: Modifier = Modifier) {
    val perRow = if (LocalDensity.current.fontScale > 1.5f) 1 else 2
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        cells.chunked(perRow).forEach { row ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { s ->
                    GlassCard(Modifier.weight(1f).fillMaxHeight().semantics(mergeDescendants = true) {}, shape = RoundedCornerShape(18.dp)) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(s.emoji, fontSize = 15.sp)
                                Spacer(Modifier.width(7.dp))
                                Text(s.label, style = MaterialTheme.typography.labelMedium, color = TextMuted, maxLines = 1)
                            }
                            Spacer(Modifier.height(5.dp))
                            Text(s.value, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = TABULAR), color = TextPrimary, maxLines = 1)
                            if (s.detail != null) Text(s.detail, style = MaterialTheme.typography.bodySmall, color = TextDim, maxLines = 1)
                        }
                    }
                }
                if (row.size < perRow) Spacer(Modifier.weight(1f))
            }
        }
    }
}

private fun minutes(min: Int): String = when {
    min < 60      -> "$min min"
    min % 60 == 0 -> "${min / 60} h"
    min < 600     -> "${min / 60} h ${min % 60} m"
    else          -> "${(min / 60f).roundToInt()} h"
}

/** Tags with how often they came up, as bars of one colour. */
@Composable
private fun TagCounts(tags: List<Pair<String, Int>>) {
    val max = tags.maxOf { it.second }.coerceAtLeast(1)
    tags.forEach { (key, n) ->
        Row(
            Modifier.fillMaxWidth().padding(vertical = 4.dp).clearAndSetSemantics { contentDescription = "${DayTags.label(key)}: $n ${if (n == 1) "day" else "days"}" },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(DayTags.emoji(key), fontSize = 16.sp)
            Spacer(Modifier.width(10.dp))
            Text(DayTags.label(key), style = MaterialTheme.typography.bodyMedium, color = TextPrimary, maxLines = 1, modifier = Modifier.width(112.dp))
            Box(Modifier.weight(1f).height(10.dp)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(n.toFloat() / max).clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)).background(Teal.copy(alpha = 0.75f)))
            }
            Text(
                "$n", style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = TABULAR), color = TextMuted,
                textAlign = TextAlign.End, modifier = Modifier.width(30.dp)
            )
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// YEAR
// ═══════════════════════════════════════════════════════════════════════════

/** A year in pixels, its months against each other, and its totals. */
@Composable
fun YearInsights(
    history: HistoryRepository,
    user: UserEntity?,
    today: LocalDate,
    first: LocalDate,
    bridged: Set<LocalDate>,
    onOpenDay: (LocalDate) -> Unit,
) {
    var stored by rememberSaveable { mutableIntStateOf(today.year) }
    val year = stored.coerceIn(first.year, today.year)
    var byMood by rememberSaveable { mutableStateOf(false) }
    val from = LocalDate.of(year, 1, 1)
    val to = LocalDate.of(year, 12, 31)
    val span by remember(year) { history.spanFlow(from, to) }.collectAsState(initial = null)
    val shown = span?.takeIf { it.from == from }

    GlassCard(Modifier.fillMaxWidth().staggeredEnter(0)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val back = year > first.year
                val next = year < today.year
                IconButton(onClick = { stored = year - 1 }, enabled = back) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous year", tint = if (back) TextPrimary else TextDim)
                }
                Text("$year", style = MaterialTheme.typography.titleMedium, color = TextPrimary, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                IconButton(onClick = { stored = year + 1 }, enabled = next) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next year", tint = if (next) TextPrimary else TextDim)
                }
            }
            Segments(listOf(false to "Score", true to "Mood"), byMood, { byMood = it }, Modifier.padding(vertical = 6.dp))
            Spacer(Modifier.height(8.dp))
            YearPixels(year, today, first, shown, byMood, bridged, onOpenDay)
            Spacer(Modifier.height(12.dp))
            HeatLegend(byMood, Modifier.align(Alignment.CenterHorizontally))
            Spacer(Modifier.height(4.dp))
        }
    }
    if (shown == null) return
    val s = remember(shown, today) { HistoryMath.stats(shown, from, to, today) }
    val monthly = remember(shown) { HistoryMath.monthlyScores(shown, year) }
    TitledCard("Average score by month", Modifier.staggeredEnter(1)) {
        MonthColumns(monthly, 100f, Green, describe = { m, v -> "${java.time.Month.of(m + 1).getDisplayName(TextStyle.FULL, Locale.US)} ${v.roundToInt()}" })
    }
    val unit = UnitSystem.of(user?.unitSystem)
    StatTiles(
        listOfNotNull(
            Stat("✅", "Check-ins", "${s.checkIns}", "Longest run ${s.longestRun}"),
            Stat("⭐", "Average score", s.avgScore?.roundToInt()?.toString() ?: "—", s.avgMood?.let { "Mood %.1f of 5".format(it) }),
            Stat("💧", "Water", "%,d glasses".format(s.glasses), "%,d %s".format(
                if (unit == UnitSystem.METRIC) (s.glasses * (user?.glassMl ?: 250) / 1000f).roundToInt()
                else (s.glasses * (user?.glassMl ?: 250) / 3785.41f).roundToInt(),
                if (unit == UnitSystem.METRIC) "litres" else "gallons"
            )),
            Stat("🏃", "Active time", minutes(s.activeMin), if (s.workouts == 1) "1 activity" else "${s.workouts} activities"),
            Stat("🌙", "Sleep a night", s.avgSleep?.let { "${Units.plain(it, 1)} h" } ?: "—", null),
            Stat("🚶", "Steps a day", s.avgSteps?.let { "%,d".format(it) } ?: "—", null),
            Stat("🌱", "Habits done", "%,d".format(s.habitsDone), "of %,d".format(s.habitsDue)).takeIf { s.habitsDue > 0 },
            Stat("📝", "Notes", "${s.notes}", null).takeIf { s.notes > 0 },
        ),
        Modifier.staggeredEnter(2)
    )
    if (s.moods.sum() > 0) TitledCard("Moods", Modifier.staggeredEnter(3)) { MoodMix(s.moods) }
    if (s.tags.isNotEmpty()) TitledCard("What shaped it", Modifier.staggeredEnter(4)) { TagCounts(s.tags.take(8)) }
}

/** Every day of a year as a cell: months across, days down. Tap one to see it, and again below to open it. */
@Composable
private fun YearPixels(
    year: Int, today: LocalDate, first: LocalDate, span: Span?, byMood: Boolean, bridged: Set<LocalDate>, onOpenDay: (LocalDate) -> Unit,
) {
    var picked by remember(year) { mutableStateOf<LocalDate?>(null) }
    val haptics = rememberHaptics()
    val measurer = rememberTextMeasurer()
    val letterStyle = MaterialTheme.typography.labelMedium.copy(color = TextMuted)
    val months = remember(year) { (1..12).map { YearMonth.of(year, it) } }
    val colors = remember(span, byMood) {
        span?.checkIns.orEmpty().mapValues { (_, ci) ->
            if (byMood) ChartColors.Mood.getOrNull(ci.moodScore) ?: Color.Transparent else ChartColors.score(ci.wellnessScore)
        }
    }
    val described = remember(span) {
        val n = span?.checkIns?.size ?: 0
        "$year in pixels: $n ${if (n == 1) "day" else "days"} checked in. Single days are in the month view."
    }
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(22.dp + 11.dp * 31)
            .clearAndSetSemantics { contentDescription = described }
            .pointerInput(year, today) {
                detectTapGestures { at ->
                    val top = 22.dp.toPx()
                    val col = (at.x / (size.width / 12f)).toInt().coerceIn(0, 11)
                    val row = ((at.y - top) / 11.dp.toPx()).toInt().coerceIn(0, 30)
                    val m = months[col]
                    val day = m.atDay((row + 1).coerceAtMost(m.lengthOfMonth()))
                    if (!day.isAfter(today)) {
                        haptics.tick()
                        picked = if (picked == day) null else day
                    }
                }
            }
    ) {
        val top = 22.dp.toPx()
        val gap = 2.dp.toPx()
        val cw = size.width / 12f
        val ch = 11.dp.toPx()
        val cell = Size(cw - gap, ch - gap)
        val r = CornerRadius(2.5.dp.toPx())
        months.forEachIndexed { c, m ->
            val letter = measurer.measure("JFMAMJJASOND"[c].toString(), letterStyle)
            drawText(letter, topLeft = Offset(cw * c + (cell.width - letter.size.width) / 2f, 0f))
            for (d in 1..m.lengthOfMonth()) {
                val day = m.atDay(d)
                val at = Offset(cw * c, top + ch * (d - 1))
                val color = colors[day]
                when {
                    color != null && color != Color.Transparent -> drawRoundRect(color, at, cell, r)
                    day in bridged       -> drawRoundRect(Sky.copy(alpha = 0.55f), at + Offset(0.5f, 0.5f), Size(cell.width - 1f, cell.height - 1f), r, style = Stroke(1.dp.toPx()))
                    // Not yet, or before there was anything to check in to.
                    day.isAfter(today) || day.isBefore(first) -> drawRoundRect(Color.White.copy(alpha = 0.025f), at, cell, r)
                    else                 -> drawRoundRect(Color.White.copy(alpha = 0.09f), at, cell, r)
                }
                if (day == picked) drawRoundRect(
                    Color.White, at - Offset(1.dp.toPx(), 1.dp.toPx()), Size(cell.width + 2.dp.toPx(), cell.height + 2.dp.toPx()),
                    CornerRadius(3.5.dp.toPx()), style = Stroke(1.5.dp.toPx())
                )
            }
        }
    }
    picked?.let { day ->
        val ci = span?.checkIns?.get(day)
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = 0.06f))
                .clickable(onClickLabel = "Open this day", role = Role.Button) { Sounds.play(Sfx.TAP); onOpenDay(day) }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(ci?.let { Moods.face(it.moodScore) } ?: if (day in bridged) "❄️" else "○", fontSize = 18.sp, color = Color.White)
            Spacer(Modifier.width(10.dp))
            Text(day.format(DayName), style = MaterialTheme.typography.titleSmall, color = TextPrimary, modifier = Modifier.weight(1f))
            Text(
                when {
                    ci != null     -> "Score ${ci.wellnessScore}"
                    day in bridged -> "Streak freeze"
                    else           -> "No check-in"
                },
                style = MaterialTheme.typography.bodyMedium, color = TextMuted
            )
            Icon(Icons.Rounded.ChevronRight, null, tint = TextDim, modifier = Modifier.size(20.dp))
        }
    }
}
