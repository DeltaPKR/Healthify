package com.healthify.app.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.healthify.app.score.HealthScore
import com.healthify.app.ui.theme.*

/** One line of the score sheet: a part of the score and what would add to it. */
data class ScoreRow(
    val part: HealthScore.Part,
    /** What it's made of, e.g. "3 of 8 glasses". */
    val detail: String,
    /** The button that adds to it, or null when there's nothing to do. */
    val action: String?,
    val onAction: () -> Unit,
)

private val RowColors = mapOf(
    "Water" to Sky, "Steps" to Green, "Sleep" to Lavender,
    "Mood" to Gold, "Food" to Amber, "Day" to Rose
)

/** Where a day's score comes from, part by part, with the next thing to do for each. */
@Composable
fun ScoreSheet(score: Int, rows: List<ScoreRow>, onDismiss: () -> Unit, title: String = "Today's score", note: String? = null) {
    GlassDialog(onDismiss = onDismiss, accent = Green) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = Green)
                Spacer(Modifier.height(4.dp))
                Text(
                    when {
                        score >= 80 -> "A great day"
                        score >= 60 -> "Going well"
                        score > 0   -> "Building up"
                        else        -> "Nothing in yet"
                    },
                    style = MaterialTheme.typography.headlineSmall, color = TextPrimary
                )
            }
            Text("$score", style = MaterialTheme.typography.displayLarge.copy(fontSize = 40.sp), color = TextPrimary)
        }
        Spacer(Modifier.height(16.dp))
        rows.forEach { PartRow(it) }
        Spacer(Modifier.height(6.dp))
        Text(
            note ?: "It adds up to 100: water, steps, sleep and mood are worth 20 each, food and the day 10.",
            style = MaterialTheme.typography.bodySmall, color = TextDim
        )
        Spacer(Modifier.height(18.dp))
        GlowButton("Done", onDismiss, height = 52.dp)
    }
}

@Composable
private fun PartRow(row: ScoreRow) {
    val color = RowColors[row.part.label] ?: Green
    val fill by rememberSweep(row.part.points.toFloat() / row.part.max, durationMs = 700)
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(row.part.emoji, fontSize = 18.sp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(row.part.label, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Text(row.detail, style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }
            if (row.action != null) {
                Text(
                    row.action,
                    style = MaterialTheme.typography.labelLarge,
                    color = color,
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .clickable(role = Role.Button, onClick = row.onAction)
                        .background(color.copy(alpha = 0.12f))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
                Spacer(Modifier.width(10.dp))
            }
            Text(
                "${row.part.points}/${row.part.max}",
                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = TABULAR),
                color = if (row.part.points >= row.part.max) color else TextMuted,
                textAlign = TextAlign.End,
                modifier = Modifier.widthIn(min = 44.dp)
            )
        }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.08f))) {
            if (fill > 0.001f) Box(
                Modifier.fillMaxHeight().fillMaxWidth(fill.coerceIn(0f, 1f)).clip(RoundedCornerShape(3.dp)).background(color)
            )
        }
    }
}
