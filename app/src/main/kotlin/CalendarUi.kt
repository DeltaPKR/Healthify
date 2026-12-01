package com.healthify.app.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.healthify.app.time.Weeks
import com.healthify.app.ui.theme.*
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Month grids. Pure. */
object CalendarMath {
    /** The month's days in rows of seven, padded with nulls to whole weeks. */
    fun cells(month: YearMonth, first: DayOfWeek): List<LocalDate?> {
        val lead = Math.floorMod(month.atDay(1).dayOfWeek.value - first.value, 7)
        val days = List<LocalDate?>(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
        return days + List(Math.floorMod(-days.size, 7)) { null }
    }
}

private val MonthTitle = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)
private val FullDate = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US)

/** A date for TalkBack, e.g. "Tuesday, December 1". */
fun spokenDate(date: LocalDate): String = date.format(FullDate)

/** "December 2026" between arrows; an arrow that would leave the range is dimmed. */
@Composable
fun MonthHeader(month: YearMonth, canBack: Boolean, canNext: Boolean, onBack: () -> Unit, onNext: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, enabled = canBack) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous month", tint = if (canBack) TextPrimary else TextDim)
        }
        Text(
            month.format(MonthTitle), style = MaterialTheme.typography.titleMedium, color = TextPrimary,
            textAlign = TextAlign.Center, modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onNext, enabled = canNext) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next month", tint = if (canNext) TextPrimary else TextDim)
        }
    }
}

/** The weekday letters over a month grid, in the region's order. */
@Composable
fun WeekdayRow(first: DayOfWeek = Weeks.first()) {
    Row(Modifier.fillMaxWidth()) {
        Weeks.order(first).forEach { d ->
            Text(
                d.getDisplayName(TextStyle.NARROW, Locale.US),
                style = MaterialTheme.typography.labelMedium, color = TextDim,
                textAlign = TextAlign.Center, modifier = Modifier.weight(1f)
            )
        }
    }
}

/** A month of equal square cells; [cell] draws one day inside its square. */
@Composable
fun MonthGrid(
    month: YearMonth,
    modifier: Modifier = Modifier,
    first: DayOfWeek = Weeks.first(),
    gap: Dp = 4.dp,
    cell: @Composable BoxScope.(LocalDate) -> Unit,
) {
    val weeks = remember(month, first) { CalendarMath.cells(month, first).chunked(7) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) {
        weeks.forEach { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                week.forEach { day ->
                    Box(Modifier.weight(1f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                        if (day != null) cell(day)
                    }
                }
            }
        }
    }
}

/** Picks a day between [min] and [max]. Days in [marked] carry a dot. */
@Composable
fun DatePickDialog(
    selected: LocalDate,
    min: LocalDate,
    max: LocalDate,
    accent: Color,
    onPick: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
    title: String = "Go to a day",
    marked: Set<LocalDate> = emptySet(),
) {
    var month by remember { mutableStateOf(YearMonth.from(selected)) }
    val haptics = rememberHaptics()
    GlassDialog(onDismiss = onDismiss, accent = accent) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Spacer(Modifier.height(10.dp))
        MonthHeader(
            month,
            canBack = month > YearMonth.from(min),
            canNext = month < YearMonth.from(max),
            onBack = { month = month.minusMonths(1) },
            onNext = { month = month.plusMonths(1) }
        )
        WeekdayRow()
        Spacer(Modifier.height(6.dp))
        MonthGrid(month) { day ->
            val enabled = day in min..max
            val chosen = day == selected
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(if (chosen) accent.copy(alpha = 0.22f) else Color.Transparent)
                    .border(1.dp, if (chosen) accent else if (day == max) Color.White.copy(alpha = 0.18f) else Color.Transparent, CircleShape)
                    .clickable(enabled = enabled, role = Role.Button) { haptics.tick(); onPick(day) }
                    .semantics { contentDescription = spokenDate(day) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "${day.dayOfMonth}",
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = TABULAR),
                    color = if (!enabled) TextDim else if (chosen) accent else TextPrimary,
                    fontWeight = if (chosen || day == max) FontWeight.ExtraBold else FontWeight.SemiBold
                )
                if (day in marked) Box(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp).size(4.dp).clip(CircleShape)
                        .background(accent.copy(alpha = 0.8f))
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton("Cancel", onDismiss, Modifier.weight(1f))
            GlowButton("Today", { onPick(max) }, Modifier.weight(1f), accent = accent, height = 52.dp)
        }
    }
}

/**
 * "Tuesday, Dec 1" between arrows, for pages about one day. Tapping the
 * label opens [DatePickDialog]. [daysBack] counts from today.
 */
@Composable
fun DayNavigator(
    label: String,
    daysBack: Int,
    maxDaysBack: Int,
    today: LocalDate,
    accent: Color,
    onDaysBack: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /** Days with something on them, dotted in the calendar. */
    marked: Set<LocalDate> = emptySet(),
) {
    var picking by remember { mutableStateOf(false) }
    val canBack = daysBack < maxDaysBack
    val canNext = daysBack > 0
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onDaysBack(daysBack + 1) }, enabled = canBack) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous day", tint = if (canBack) TextPrimary else TextDim)
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Text(
                label, style = MaterialTheme.typography.titleMedium, color = TextPrimary, textAlign = TextAlign.Center,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClickLabel = "Pick a day", role = Role.Button) { picking = true }
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            )
        }
        IconButton(onClick = { onDaysBack(daysBack - 1) }, enabled = canNext) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next day", tint = if (canNext) TextPrimary else TextDim)
        }
    }
    if (picking) DatePickDialog(
        selected = today.minusDays(daysBack.toLong()),
        min = today.minusDays(maxDaysBack.toLong()),
        max = today,
        accent = accent,
        onPick = { picking = false; onDaysBack(java.time.temporal.ChronoUnit.DAYS.between(it, today).toInt()) },
        onDismiss = { picking = false },
        marked = marked
    )
}
