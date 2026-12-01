package com.healthify.app.ui.journal

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.healthify.app.journal.DayTags
import com.healthify.app.journal.Tag
import com.healthify.app.sound.Sfx
import com.healthify.app.sound.Sounds
import com.healthify.app.ui.theme.*

const val MAX_NOTE = 500

/** Tag chips: the built-in ones, the user's own ([custom]) and a way to add more. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagPicker(
    selected: Set<String>,
    custom: List<String>,
    onChange: (Set<String>) -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = Teal,
) {
    val haptics = rememberHaptics()
    var adding by remember { mutableStateOf(false) }
    // Tags picked just now that aren't in the list yet still need a chip.
    val keys = remember(custom, selected) {
        (Tag.entries.map { it.key } + custom + selected).distinct()
    }
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        keys.forEach { key ->
            GlassChip(
                DayTags.label(key),
                selected = key in selected,
                onClick = {
                    haptics.tick()
                    Sounds.play(Sfx.TAP)
                    onChange(DayTags.toggle(selected, key))
                },
                color = accent,
                leading = DayTags.emoji(key)
            )
        }
        GlassChip("Add your own", selected = false, onClick = { adding = true }, leading = "＋")
    }
    if (adding) AddTagDialog(
        onAdd = { key -> adding = false; if (key !in selected) onChange(DayTags.toggle(selected, key)) },
        onDismiss = { adding = false }
    )
}

@Composable
private fun AddTagDialog(onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    fun submit() { DayTags.custom(text)?.let(onAdd) }
    GlassDialog(onDismiss = onDismiss, accent = Teal) {
        Text("YOUR TAG", style = MaterialTheme.typography.labelSmall, color = Teal)
        Spacer(Modifier.height(4.dp))
        Text("Add a tag", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(DayTags.MAX_LABEL) },
            placeholder = { Text("e.g. Piano", color = TextDim) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = glassFieldColors(Teal)
        )
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton("Cancel", onDismiss, Modifier.weight(1f))
            GlowButton("Add", { submit() }, Modifier.weight(1f), accent = Teal, enabled = DayTags.custom(text) != null, height = 52.dp)
        }
    }
}

/** A day's note: a few lines, kept on the phone. */
@Composable
fun NoteField(value: String, onValue: (String) -> Unit, modifier: Modifier = Modifier, accent: Color = Teal) {
    OutlinedTextField(
        value = value,
        onValueChange = { onValue(it.take(MAX_NOTE)) },
        placeholder = { Text("A line about the day, if you like", color = TextDim) },
        minLines = 3,
        maxLines = 8,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = glassFieldColors(accent),
        supportingText = {
            Text(
                if (value.length > MAX_NOTE - 80) "${value.length} / $MAX_NOTE" else "🔒 Notes and tags stay on this phone",
                style = MaterialTheme.typography.bodySmall,
                color = TextDim
            )
        }
    )
}

/** One line of a day's tags: "🌳 Outdoors  ·  💼 Work". */
fun tagLine(tags: Set<String>): String = tags.joinToString("  ·  ") { "${DayTags.emoji(it)} ${DayTags.label(it)}" }
