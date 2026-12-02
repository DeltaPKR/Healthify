package com.healthify.app.ui.fern

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.healthify.app.fern.FernCanvas
import com.healthify.app.fern.FernModel
import com.healthify.app.fern.FernPot
import com.healthify.app.fern.FernSpecies
import com.healthify.app.fern.FernStage
import com.healthify.app.fern.FernState
import com.healthify.app.fern.drawPotAlone
import com.healthify.app.sound.Sfx
import com.healthify.app.sound.Sounds
import com.healthify.app.streak.StreakMath
import com.healthify.app.streak.StreakSnapshot
import com.healthify.app.streak.StreakStatus
import com.healthify.app.ui.theme.*
import com.healthify.app.time.Weeks
import kotlinx.coroutines.launch
import com.healthify.app.ui.calendar.spokenDate
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.random.Random

/** Accent for the streak's state; shared by the card and the celebration. */
fun streakAccent(snap: StreakSnapshot): Color = when (snap.streak.status) {
    StreakStatus.DONE_TODAY -> if (snap.streak.current >= 7) Gold else Green
    StreakStatus.PENDING    -> if (snap.streak.current >= 2) Amber else Green
    StreakStatus.GRACE      -> Sky
    StreakStatus.BROKEN     -> Lavender
    StreakStatus.NONE       -> Green
}

/** The one line under the streak count: what's true and what to do next. */
fun streakStatusLine(snap: StreakSnapshot): String {
    val s = snap.streak
    return when (s.status) {
        StreakStatus.NONE       -> "Check in and your fern sprouts 🌱"
        StreakStatus.DONE_TODAY -> StreakMath.message(s.current)
        StreakStatus.PENDING    ->
            if (s.current >= 2) "Check in today to keep your ${s.current}-day streak"
            else "Check in today to grow your fern"
        StreakStatus.GRACE      -> "Missed yesterday? You can still check in for it until noon"
        StreakStatus.BROKEN     -> {
            val on = s.lostOn?.let { " on " + it.format(DateTimeFormatter.ofPattern("MMM d", Locale.US)) } ?: ""
            "Your ${s.lostStreak}-day streak ended$on. Today's check-in starts a new one."
        }
    }
}

/**
 * Home's streak card: the fern, the streak, its status and the week. Replaces
 * the 1.4 flame card. Tapping it opens the fern sheet.
 */
@Composable
fun FernCard(
    snap: StreakSnapshot,
    onOpen: () -> Unit,
    onCheckInYesterday: () -> Unit,
    onOpenDay: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = snap.streak
    val accent = streakAccent(snap)
    val shown by rememberCountUp(s.current, durationMs = 900, delayMs = 300)
    val described = buildString {
        append("Your fern: ${FernModel.describe(snap.fern)}. ")
        append("${s.current}-day streak")
        if (s.freezes > 0) append(", ${s.freezes} streak freeze${if (s.freezes > 1) "s" else ""}")
        append(". Best ${s.longest}. ${streakStatusLine(snap)}")
    }

    GlassCard(modifier.fillMaxWidth().padding(horizontal = 20.dp), tint = accent, onClick = onOpen) {
        Column(Modifier.padding(start = 10.dp, end = 18.dp, top = 12.dp, bottom = 18.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clearAndSetSemantics { contentDescription = described }
            ) {
                FernCanvas(snap.fern, Modifier.size(width = 112.dp, height = 128.dp))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            shown.toString(),
                            style = MaterialTheme.typography.headlineLarge.copy(fontFeatureSettings = TABULAR),
                            color = accent,
                            maxLines = 1,
                            softWrap = false
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "day streak",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            modifier = Modifier.padding(bottom = 4.dp),
                            maxLines = 1
                        )
                    }
                    Text(
                        streakStatusLine(snap),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (s.freezes > 0) Pill("❄ ${s.freezes}", Sky)
                        Pill("BEST ${s.longest}", TextMuted)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            FernWeek(snap, accent, onOpenDay)
            if (s.graceDay != null) {
                Spacer(Modifier.height(14.dp))
                GhostButton(
                    "Check in for yesterday · until 12:00",
                    onCheckInYesterday,
                    Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun Pill(text: String, color: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(100.dp))
            .padding(horizontal = 9.dp, vertical = 3.dp)
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
    }
}

/**
 * This week's "don't break the chain" row. Checked-in days are filled and joined;
 * a day a streak freeze covered gets a frost ring; yesterday pulses while it
 * can still be checked in, today while it's still to do.
 */
@Composable
private fun FernWeek(snap: StreakSnapshot, accent: Color, onOpenDay: (LocalDate) -> Unit) {
    val today  = snap.today
    val days   = Weeks.days(today)
    val dates  = snap.checkIns.mapNotNull { runCatching { LocalDate.parse(it.date) }.getOrNull() }.toSet()
    val bridged = snap.streak.bridged.toSet()
    val done   = days.map { it in dates }
    val pulse  = rememberBreath(1500, "weekPulse")
    val dot    = 30.dp

    Box(Modifier.fillMaxWidth()) {
        Canvas(Modifier.matchParentSize()) {
            val cell = size.width / 7f
            val cy   = dot.toPx() / 2f
            val r    = dot.toPx() / 2f
            for (i in 0 until 6) {
                val a = done[i] || days[i] in bridged
                val b = done[i + 1] || days[i + 1] in bridged
                if (a && b) {
                    drawLine(
                        color = accent.copy(alpha = 0.8f),
                        start = Offset(cell * (i + 0.5f) + r - 2f, cy),
                        end   = Offset(cell * (i + 1.5f) - r + 2f, cy),
                        strokeWidth = 4.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            days.forEachIndexed { i, d ->
                val isToday  = d == today
                val isFuture = d.isAfter(today)
                val isGrace  = d == snap.streak.graceDay
                val described = spokenDate(d) + when {
                    done[i]      -> ", checked in"
                    d in bridged -> ", covered by a streak freeze"
                    isFuture     -> ""
                    isGrace      -> ", can still be checked in"
                    else         -> ", no check-in"
                }
                Column(
                    Modifier
                        .weight(1f)
                        .then(
                            if (isFuture) Modifier
                            // No ripple: it would be cut to the dot's column.
                            else Modifier.clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { onOpenDay(d) }
                        )
                        .clearAndSetSemantics { contentDescription = described },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(Modifier.size(dot), contentAlignment = Alignment.Center) {
                        when {
                            done[i] -> Box(
                                Modifier
                                    .fillMaxSize()
                                    .circleGlow(accent, 10.dp) { 0.55f }
                                    .clip(CircleShape)
                                    .background(Brush.linearGradient(listOf(accent, lerp(accent, Color.White, 0.35f)))),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Check, null, tint = Color(0xFF0A1220), modifier = Modifier.size(17.dp))
                            }
                            d in bridged -> Box(
                                Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape)
                                    .background(Sky.copy(alpha = 0.14f))
                                    .border(1.5.dp, Sky.copy(alpha = 0.7f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) { Text("❄", fontSize = 13.sp, color = Sky) }
                            isToday || isGrace -> Canvas(Modifier.fillMaxSize()) {
                                val c = if (isGrace) Sky else accent
                                val a = 0.35f + 0.65f * pulse.value
                                drawCircle(c.copy(alpha = 0.10f * a), size.minDimension / 2f)
                                drawCircle(c.copy(alpha = a), size.minDimension / 2f - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
                                drawCircle(c.copy(alpha = a), 3.dp.toPx())
                            }
                            else -> Box(
                                Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = if (isFuture) 0.03f else 0.05f))
                                    .border(1.dp, Color.White.copy(alpha = if (isFuture) 0.06f else 0.12f), CircleShape)
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        d.dayOfWeek.name.take(1),
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            isToday  -> accent
                            isFuture -> TextDim
                            else     -> TextMuted
                        },
                        fontWeight = if (isToday) FontWeight.ExtraBold else FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

/**
 * The fern up close: its stage, what grows it next, and the species the
 * user has unlocked. Choosing a species only changes the look.
 */
@Composable
fun FernSheet(
    snap: StreakSnapshot,
    onChoose: (FernSpecies) -> Unit,
    onChoosePot: (FernPot) -> Unit,
    onDismiss: () -> Unit,
) {
    val fern = snap.fern
    val haptics = rememberHaptics()
    val reduced = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    // Touch the fern and it rustles, rocking about its pot.
    val rock = remember { Animatable(0f) }
    GlassDialog(onDismiss = onDismiss, accent = Green) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            FernCanvas(
                fern,
                Modifier
                    .size(190.dp)
                    .graphicsLayer {
                        rotationZ = rock.value
                        transformOrigin = TransformOrigin(0.5f, 0.92f)
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = "Rustle the leaves"
                    ) {
                        haptics.tick()
                        Sounds.play(Sfx.RUSTLE, 0.92f + Random.nextFloat() * 0.2f)
                        if (!reduced) scope.launch {
                            rock.snapTo(0f)
                            rock.animateTo(0f, spring(dampingRatio = 0.18f, stiffness = 220f), initialVelocity = 130f)
                        }
                    },
                description = "Your fern: ${FernModel.describe(fern)}"
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "${fern.stage.label} · ${fern.species.label}",
            style = MaterialTheme.typography.headlineSmall,
            color = TextPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(4.dp))
        Text(
            fernGrowthLine(fern),
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Sky.copy(alpha = 0.08f))
                .border(1.dp, Sky.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("❄", fontSize = 20.sp, color = Sky)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "${snap.streak.freezes} of ${StreakMath.MAX_FREEZES} streak freezes",
                    style = MaterialTheme.typography.titleSmall, color = TextPrimary
                )
                Text(
                    "Every ${StreakMath.FREEZE_EVERY} days in a row earns one. Miss a day and one covers it by itself.",
                    style = MaterialTheme.typography.bodySmall, color = TextMuted
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        Text("SPECIES", style = MaterialTheme.typography.labelSmall, color = TextMuted)
        Spacer(Modifier.height(8.dp))
        FernSpecies.entries.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { sp ->
                    SpeciesTile(
                        fern = fern,
                        species = sp,
                        unlocked = sp in fern.unlocked,
                        selected = sp == fern.species,
                        onClick = { onChoose(sp) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        fern.nextUnlock?.let {
            Text(
                "Next: ${it.label} — ${it.requirement.replaceFirstChar { c -> c.lowercase() }}",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
        }
        Spacer(Modifier.height(18.dp))
        Text("POTS", style = MaterialTheme.typography.labelSmall, color = TextMuted)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FernPot.entries.forEach { pot ->
                PotTile(pot, unlocked = pot in fern.pots, selected = pot == fern.pot, onClick = { haptics.tick(); onChoosePot(pot) }, modifier = Modifier.weight(1f))
            }
        }
        FernPot.entries.firstOrNull { it !in fern.pots }?.let {
            Spacer(Modifier.height(8.dp))
            Text(
                "Next pot: ${it.label} — ${it.requirement.replaceFirstChar { c -> c.lowercase() }}",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Your fern grows with every check-in. Miss a few days and it droops — it never dies.",
            style = MaterialTheme.typography.bodySmall,
            color = TextDim
        )
        Spacer(Modifier.height(18.dp))
        GlowButton("Done", onDismiss, accent = Green)
    }
}

fun fernGrowthLine(fern: FernState): String {
    val next = fern.stage.next
    return when {
        next == null -> "Fully grown. Every check-in keeps it lush."
        fern.toNextStage == 1 -> "1 more check-in to ${next.label.lowercase()}"
        else -> "${fern.toNextStage} more check-ins to ${next.label.lowercase()}"
    }
}

/** A pot to pick; a locked one says what earns it. */
@Composable
private fun PotTile(pot: FernPot, unlocked: Boolean, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .clip(shape)
            .background(if (selected) Green.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.04f))
            .border(1.dp, if (selected) Green.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.08f), shape)
            .clickable(enabled = unlocked, onClickLabel = "Choose the ${pot.label.lowercase()} pot", onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = if (unlocked) "${pot.label} pot" else "${pot.label} pot, locked. ${pot.requirement}"
                this.selected = selected
            }
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            if (unlocked) {
                // The pot alone, enlarged around where it sits in the fern frame.
                Canvas(Modifier.fillMaxSize()) {
                    val pivot = Offset(size.width / 2f, size.height * 0.855f)
                    translate(top = size.height * (0.5f - 0.855f)) {
                        scale(2.4f, pivot) { drawPotAlone(pot) }
                    }
                }
            } else {
                Icon(Icons.Rounded.Lock, contentDescription = null, tint = TextDim, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(pot.label, style = MaterialTheme.typography.labelSmall, color = if (unlocked) TextPrimary else TextDim, maxLines = 1)
    }
}

@Composable
private fun SpeciesTile(
    fern: FernState,
    species: FernSpecies,
    unlocked: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    val preview = fern.copy(
        species = species, vigor = 1f, frost = false,
        stage = if (fern.stage < FernStage.YOUNG) FernStage.YOUNG else fern.stage,
    )
    Column(
        modifier
            .clip(shape)
            .background(if (selected) Green.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.04f))
            .border(1.dp, if (selected) Green.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.08f), shape)
            .clickable(enabled = unlocked, onClickLabel = "Choose ${species.label}", onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
            if (unlocked) {
                FernCanvas(preview, Modifier.fillMaxSize(), showPot = false)
            } else {
                Icon(Icons.Rounded.Lock, contentDescription = "Locked", tint = TextDim, modifier = Modifier.size(20.dp))
            }
        }
        Text(
            species.label,
            style = MaterialTheme.typography.labelSmall,
            color = if (unlocked) TextPrimary else TextDim,
            maxLines = 2,
            textAlign = TextAlign.Center
        )
    }
}

/** Once, for people updating from 1.4: their check-ins already grew a fern. */
@Composable
fun FernIntroDialog(snap: StreakSnapshot, onDismiss: () -> Unit) {
    val total = snap.checkIns.size
    GlassDialog(onDismiss = onDismiss, accent = Green) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            FernCanvas(snap.fern, Modifier.size(170.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text("Meet your fern", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Spacer(Modifier.height(6.dp))
        Text(
            "It grew from your $total check-in${if (total == 1) "" else "s"}. Check in each day and it keeps " +
                "growing, with new species to unlock along the way. Miss a few days and it droops — it never dies.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "New too: a day now runs until 4 AM, you can check in for yesterday until noon, " +
                "and every 7 days in a row earns a streak freeze that covers a missed day.",
            style = MaterialTheme.typography.bodySmall,
            color = TextDim
        )
        Spacer(Modifier.height(20.dp))
        GlowButton("Lovely", onDismiss, accent = Green)
    }
}
