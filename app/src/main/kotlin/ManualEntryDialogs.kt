package com.healthify.app.ui.logs

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.healthify.app.sound.Sfx
import com.healthify.app.sound.Sounds
import com.healthify.app.ui.theme.*
import com.healthify.app.units.Decimals
import com.healthify.app.units.Units
import kotlin.math.roundToInt

// Sleep and steps typed in by hand, any time of day and for any day. The
// check-in starts from them. Only offered where Health Connect has no value.

private val StepsTint = Color(0xFF5BF5C4)

/** Hours slept. [onConnect] is offered while Health Connect could fill this in by itself. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SleepDialog(
    current: Float?,
    goal: Float,
    title: String,
    onSave: (Float) -> Unit,
    onDismiss: () -> Unit,
    onConnect: (() -> Unit)? = null,
) {
    var hours by remember { mutableFloatStateOf(current ?: goal.coerceIn(4f, 12f)) }
    val haptics = rememberHaptics()
    fun set(h: Float) { if (h != hours) haptics.tick(); hours = h.coerceIn(0.5f, 14f) }

    GlassDialog(onDismiss = onDismiss, accent = Lavender) {
        Text("SLEEP", style = MaterialTheme.typography.labelSmall, color = Lavender)
        Spacer(Modifier.height(4.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { set(hours - 0.5f) }) { Icon(Icons.Rounded.Remove, "Half an hour less", tint = TextPrimary) }
            Text(
                "${Units.plain(hours, 1)} h",
                style = MaterialTheme.typography.displayLarge.copy(fontSize = 40.sp, lineHeight = 46.sp),
                color = Lavender, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { set(hours + 0.5f) }) { Icon(Icons.Rounded.Add, "Half an hour more", tint = TextPrimary) }
        }
        Slider(
            value = hours,
            onValueChange = { set((it * 2).roundToInt() / 2f) },
            valueRange = 0.5f..14f,
            modifier = Modifier.semantics { contentDescription = "Hours of sleep" },
            colors = SliderDefaults.colors(
                thumbColor = Lavender, activeTrackColor = Lavender, inactiveTrackColor = Color.White.copy(alpha = 0.10f)
            )
        )
        Text(
            "Your goal is ${Units.plain(goal, 1)} h", style = MaterialTheme.typography.bodySmall, color = TextMuted,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
        )
        ConnectLink(onConnect, "Have Health Connect fill this in")
        Spacer(Modifier.height(20.dp))
        SaveRow(
            canClear = current != null, accent = Lavender, enabled = true,
            onClear = { haptics.tick(); Sounds.play(Sfx.REMOVE); onSave(0f) },
            onDismiss = onDismiss,
            onSave = { haptics.confirm(); Sounds.play(Sfx.POP); onSave(hours) }
        )
    }
}

/** A step count typed in or guessed in quarters of the goal. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StepsDialog(
    current: Int?,
    goal: Int,
    title: String,
    onSave: (Int) -> Unit,
    onDismiss: () -> Unit,
    onConnect: (() -> Unit)? = null,
) {
    var text by remember { mutableStateOf(current?.toString().orEmpty()) }
    val haptics = rememberHaptics()
    val focus = LocalFocusManager.current
    val value = text.toIntOrNull() ?: 0

    GlassDialog(onDismiss = onDismiss, accent = StepsTint) {
        Text("STEPS", style = MaterialTheme.typography.labelSmall, color = StepsTint)
        Spacer(Modifier.height(4.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = text,
            onValueChange = { text = Decimals.digits(it, 6) },
            placeholder = { Text("0", color = TextDim) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = glassFieldColors(StepsTint)
        )
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            (1..5).map { (goal * it / 4f / 100f).roundToInt() * 100 }.distinct().forEach { guess ->
                GlassChip("%,d".format(guess), selected = value == guess, onClick = {
                    haptics.tick(); focus.clearFocus(); text = guess.toString()
                }, color = StepsTint)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("Your goal is %,d".format(goal), style = MaterialTheme.typography.bodySmall, color = TextMuted)
        ConnectLink(onConnect, "Have Health Connect count them")
        Spacer(Modifier.height(20.dp))
        SaveRow(
            canClear = current != null, accent = StepsTint, enabled = value > 0,
            onClear = { haptics.tick(); Sounds.play(Sfx.REMOVE); onSave(0) },
            onDismiss = onDismiss,
            onSave = { haptics.confirm(); Sounds.play(Sfx.POP); onSave(value) }
        )
    }
}

@Composable
private fun ConnectLink(onConnect: (() -> Unit)?, text: String) {
    if (onConnect == null) return
    Spacer(Modifier.height(6.dp))
    TextButton(onClick = onConnect, modifier = Modifier.fillMaxWidth()) { Text("🔗  $text", color = Sky) }
}

@Composable
private fun SaveRow(
    canClear: Boolean,
    accent: Color,
    enabled: Boolean,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (canClear) GhostButton("Clear", onClear, Modifier.weight(1f), color = Coral)
        else GhostButton("Cancel", onDismiss, Modifier.weight(1f))
        GlowButton("Save", onSave, Modifier.weight(1f), accent = accent, enabled = enabled, height = 52.dp)
    }
}
