package com.healthify.app.ui.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.healthify.app.history.HistoryMath
import com.healthify.app.ui.theme.*
import kotlin.math.roundToInt

/**
 * Colours that carry values. The score ramp is one hue, dim to bright; moods
 * run from a warm pole to a cool one through a neutral middle. Lightness
 * steps and contrast were checked on the app's surface; where a colour alone
 * would have to tell moods apart, a face or a legend goes with it.
 */
object ChartColors {
    val Score = listOf(0xFF1D5A50, 0xFF1B7A66, 0xFF1A9B7D, 0xFF19BC90, 0xFF3BE8B0).map { Color(it) }
    val Mood  = listOf(0xFFFF8A7A, 0xFFB4625F, 0xFF566176, 0xFF4C86B8, 0xFF5EC4FF).map { Color(it) }
    val Grid  = Color(0x14FFFFFF)
    private val DarkInk = Color(0xFF06121C)

    fun score(score: Int): Color = Score[HistoryMath.scoreStep(score)]

    /** Text inside a cell filled with [score]'s colour. */
    fun inkOnScore(score: Int): Color = if (HistoryMath.scoreStep(score) >= 2) DarkInk else TextPrimary
}

/** Mood answers, worst to best. */
object Moods {
    val Faces = listOf("😢", "😕", "😐", "🙂", "😄")
    val Names = listOf("Terrible", "Not great", "Okay", "Good", "Amazing")
    fun face(mood: Int): String = Faces.getOrElse(mood) { "—" }
    fun name(mood: Int): String? = Names.getOrNull(mood)
}

data class ChartPoint(
    /** Shown when the point is picked, e.g. "Tue, Nov 24". */
    val label: String,
    val value: Float,
)

private val Axis = 32.dp
private val Pad = 10.dp

/**
 * A line over time. Tapping picks the nearest point and shows its value and
 * date; otherwise the newest one is marked. Draws itself in left to right the
 * first time it's on screen.
 */
@Composable
fun LineChart(
    points: List<ChartPoint>,
    description: String,
    modifier: Modifier = Modifier,
    color: Color = Green,
    /** The scale's ends; null = around the data. */
    min: Float? = null,
    max: Float? = null,
    format: (Float) -> String = { "%.0f".format(it) },
) {
    if (points.isEmpty()) return
    val reveal by rememberSweep(1f, durationMs = 1300, delayMs = 200)
    val measurer = rememberTextMeasurer()
    val valueStyle = MaterialTheme.typography.labelLarge.copy(color = TextPrimary, fontWeight = FontWeight.Bold)
    val noteStyle = MaterialTheme.typography.labelMedium.copy(color = TextMuted)
    val tickStyle = MaterialTheme.typography.labelMedium.copy(color = TextDim)
    var picked by remember(points) { mutableStateOf<Int?>(null) }

    val values = points.map { it.value }
    val spread = (values.max() - values.min()).coerceAtLeast(0.0001f)
    val lo = min ?: (values.min() - spread * 0.25f).coerceAtLeast(0f)
    val hi = max ?: (values.max() + spread * 0.15f)

    Canvas(
        modifier
            .clearAndSetSemantics { contentDescription = description }
            .pointerInput(points) {
                detectTapGestures { at ->
                    val pad = Pad.toPx()
                    val w = size.width - Axis.toPx()
                    val i = if (points.size == 1) 0
                        else ((at.x - pad) / (w - 2 * pad) * (points.size - 1)).roundToInt().coerceIn(0, points.lastIndex)
                    picked = if (picked == i) null else i
                }
            }
    ) {
        val w = size.width - Axis.toPx()
        val top = 34.dp.toPx()
        val bottom = size.height - 8.dp.toPx()
        fun y(v: Float) = bottom - ((v - lo) / (hi - lo).coerceAtLeast(0.0001f)).coerceIn(0f, 1f) * (bottom - top)
        val pad = Pad.toPx()
        val n = points.size
        val xs = if (n == 1) listOf(w / 2f) else List(n) { i -> pad + i * (w - 2 * pad) / (n - 1) }
        val ys = values.map(::y)

        // Hairlines at the ends and the middle, with their values on the right.
        for (k in 0..2) {
            val v = lo + (hi - lo) * k / 2f
            val gy = y(v)
            drawLine(ChartColors.Grid, Offset(0f, gy), Offset(w, gy), 1.dp.toPx())
            val t = measurer.measure(format(v), tickStyle)
            drawText(t, topLeft = Offset(size.width - t.size.width, gy - t.size.height / 2f))
        }

        val revealX = w * reveal
        if (n >= 2) {
            val line = smoothPath(xs, ys)
            val area = Path().apply { addPath(line); lineTo(xs.last(), bottom); lineTo(xs.first(), bottom); close() }
            clipRect(right = revealX) {
                drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.16f), color.copy(alpha = 0f)), startY = top, endY = bottom))
                drawPath(line, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }

        val i = picked ?: (n - 1)
        if (xs[i] <= revealX + 1f) {
            val c = Offset(xs[i], ys[i])
            if (picked != null) drawLine(Color.White.copy(alpha = 0.22f), Offset(c.x, 22.dp.toPx()), Offset(c.x, bottom), 1.dp.toPx())
            drawCircle(BgDark, 7.dp.toPx(), c)
            drawCircle(color, 5.dp.toPx(), c)
            val value = measurer.measure(format(values[i]), valueStyle)
            if (picked != null) {
                // The picked point reads along the top, clear of the line.
                val note = measurer.measure(points[i].label, noteStyle)
                val gap = 6.dp.toPx()
                val total = value.size.width + gap + note.size.width
                val x = (c.x - total / 2f).coerceIn(0f, (w - total).coerceAtLeast(0f))
                drawText(value, topLeft = Offset(x, 0f))
                drawText(note, topLeft = Offset(x + value.size.width + gap, (value.size.height - note.size.height) / 2f))
            } else {
                // Over the point, or under it when the line comes down from above.
                val x = (c.x - value.size.width / 2f).coerceIn(0f, (w - value.size.width).coerceAtLeast(0f))
                val below = c.y + 10.dp.toPx()
                val falling = n >= 2 && ys[n - 2] < c.y && below + value.size.height <= size.height
                drawText(value, topLeft = Offset(x, if (falling) below else (c.y - 12.dp.toPx() - value.size.height).coerceAtLeast(0f)))
            }
        }
    }
}

/** Catmull-Rom through every point, as cubic Béziers. */
private fun smoothPath(xs: List<Float>, ys: List<Float>): Path = Path().apply {
    moveTo(xs[0], ys[0])
    for (i in 0 until xs.size - 1) {
        val x0 = xs.getOrElse(i - 1) { xs[i] };  val y0 = ys.getOrElse(i - 1) { ys[i] }
        val x1 = xs[i];                          val y1 = ys[i]
        val x2 = xs[i + 1];                      val y2 = ys[i + 1]
        val x3 = xs.getOrElse(i + 2) { x2 };     val y3 = ys.getOrElse(i + 2) { y2 }
        // Control points stay between the segment's own ends, so the curve
        // never shows a value that wasn't there.
        val low = minOf(y1, y2)
        val high = maxOf(y1, y2)
        cubicTo(
            x1 + (x2 - x0) / 6f, (y1 + (y2 - y0) / 6f).coerceIn(low, high),
            x2 - (x3 - x1) / 6f, (y2 - (y3 - y1) / 6f).coerceIn(low, high),
            x2, y2
        )
    }
}

/** Twelve columns, January to December; a month without data has no bar. Tap one for its value. */
@Composable
fun MonthColumns(values: List<Float?>, max: Float, color: Color, describe: (month: Int, value: Float) -> String, modifier: Modifier = Modifier) {
    val grow by rememberSweep(1f, durationMs = 900, delayMs = 150)
    var picked by remember(values) { mutableStateOf<Int?>(null) }
    val measurer = rememberTextMeasurer()
    val valueStyle = MaterialTheme.typography.labelLarge.copy(color = TextPrimary, fontWeight = FontWeight.Bold)
    val letterStyle = MaterialTheme.typography.labelMedium.copy(color = TextMuted)
    val best = values.filterNotNull().maxOrNull()
    Canvas(
        modifier
            .fillMaxWidth()
            .height(136.dp)
            .clearAndSetSemantics { contentDescription = values.mapIndexedNotNull { i, v -> v?.let { describe(i, it) } }.joinToString(", ") }
            .pointerInput(values) {
                detectTapGestures { at ->
                    val i = (at.x / (size.width / 12f)).toInt().coerceIn(0, 11)
                    picked = if (picked == i || values[i] == null) null else i
                }
            }
    ) {
        val slot = size.width / 12f
        val top = 22.dp.toPx()
        val base = size.height - 22.dp.toPx()
        drawLine(ChartColors.Grid, Offset(0f, base), Offset(size.width, base), 1.dp.toPx())
        val barW = minOf(24.dp.toPx(), slot - 4.dp.toPx())
        values.forEachIndexed { i, v ->
            val cx = slot * (i + 0.5f)
            val letter = measurer.measure("JFMAMJJASOND"[i].toString(), letterStyle)
            drawText(letter, topLeft = Offset(cx - letter.size.width / 2f, base + 4.dp.toPx()))
            if (v == null) return@forEachIndexed
            val h = ((v / max).coerceIn(0f, 1f) * (base - top) * grow).coerceAtLeast(2.dp.toPx())
            val r = CornerRadius(4.dp.toPx())
            val bar = Path().apply {
                addRoundRect(RoundRect(Rect(Offset(cx - barW / 2f, base - h), Size(barW, h)), topLeft = r, topRight = r))
            }
            drawPath(bar, if (picked == null || picked == i) color else color.copy(alpha = 0.4f))
            // One label: the month that was tapped, or else the best one.
            if (if (picked != null) picked == i else v == best) {
                val label = measurer.measure("%.0f".format(v), valueStyle)
                drawText(
                    label,
                    topLeft = Offset(
                        (cx - label.size.width / 2f).coerceIn(0f, size.width - label.size.width),
                        base - h - label.size.height - 2.dp.toPx()
                    )
                )
            }
        }
    }
}

/** How many days had each mood: one bar in five parts, with the faces and counts under it. */
@Composable
fun MoodMix(counts: List<Int>, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        if (counts.sum() > 0) Row(
            Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(4.dp)),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            counts.forEachIndexed { i, n ->
                if (n > 0) Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(ChartColors.Mood[i]))
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth()) {
            counts.forEachIndexed { i, n ->
                Column(
                    Modifier.weight(1f).clearAndSetSemantics {
                        contentDescription = "${Moods.Names[i]}: $n ${if (n == 1) "day" else "days"}"
                    },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(Moods.Faces[i], style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(ChartColors.Mood[i]))
                        Spacer(Modifier.width(5.dp))
                        Text("$n", style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = TABULAR), color = if (n > 0) TextPrimary else TextDim)
                    }
                }
            }
        }
    }
}

/** What the colours of a heatmap mean. */
@Composable
fun HeatLegend(mood: Boolean, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        val style = MaterialTheme.typography.labelMedium
        Text(if (mood) Moods.Faces.first() else "Lower", style = style, color = if (mood) Color.White else TextMuted)
        Spacer(Modifier.width(3.dp))
        (if (mood) ChartColors.Mood else ChartColors.Score).forEach {
            Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(it))
        }
        Spacer(Modifier.width(3.dp))
        Text(if (mood) Moods.Faces.last() else "Higher score", style = style, color = if (mood) Color.White else TextMuted)
    }
}
