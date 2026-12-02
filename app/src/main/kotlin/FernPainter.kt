package com.healthify.app.fern

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.healthify.app.ui.theme.LocalReducedMotion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private data class FernPalette(val leafBase: Color, val leafTip: Color, val stem: Color)

private val Olive   = Color(0xFF9A9A55)
private val Trunk   = Color(0xFF6E5442)
private val TrunkHi = Color(0xFF8E6E55)
private val Soil    = Color(0xFF2A211E)
private val Frost   = Color(0xFFD4F4FF)

private fun palette(species: FernSpecies) = when (species) {
    FernSpecies.BOSTON     -> FernPalette(Color(0xFF0FA37F), Color(0xFF3BE8B0), Color(0xFF138A66))
    FernSpecies.MAIDENHAIR -> FernPalette(Color(0xFF55C46B), Color(0xFF9BE89A), Color(0xFF7A5C6E))
    FernSpecies.BIRDS_NEST -> FernPalette(Color(0xFF5DBB4A), Color(0xFFA6E36E), Color(0xFF3F8F3A))
    FernSpecies.LADY       -> FernPalette(Color(0xFF5CC47E), Color(0xFFB4EFA0), Color(0xFF3E9A5E))
    FernSpecies.STAGHORN   -> FernPalette(Color(0xFF6F9F7C), Color(0xFFB5D6B9), Color(0xFF557A60))
    FernSpecies.PAINTED    -> FernPalette(Color(0xFF8E7CC3), Color(0xFFD5DEE6), Color(0xFF7A5C8E))
    FernSpecies.SILVER     -> FernPalette(Color(0xFF2FAF7E), Color(0xFFDDE8EC), Color(0xFF1F8A60))
    FernSpecies.TREE       -> FernPalette(Color(0xFF2FAE6E), Color(0xFF7FE0A4), Color(0xFF2E7F55))
}

/** Low vigor drifts towards olive, never brown: a resting fern, not a dying one. */
private fun Color.wilt(vigor: Float) = lerp(this, Olive, ((1f - vigor) * 0.55f).coerceIn(0f, 1f))

/** Maps the skeleton's unit box onto the largest centred square. */
private class Frame(size: Size) {
    val side = min(size.width, size.height)
    private val ox = (size.width - side) / 2f
    private val oy = (size.height - side) / 2f
    fun o(p: P) = Offset(ox + p.x * side, oy + p.y * side)
    fun l(v: Float) = v * side
}

/**
 * Draws the fern. [sway] (−1…1) rocks each frond about its base; [unfurl]
 * (0…1) uncurls the newest frond, for the moment a check-in grows one.
 */
fun DrawScope.drawFern(
    skeleton: FernSkeleton,
    vigor: Float,
    frost: Boolean = false,
    sway: Float = 0f,
    unfurl: Float = 1f,
    showPot: Boolean = true,
    pot: FernPot = FernPot.CLASSIC,
) {
    val fr = Frame(size)
    val pal = palette(skeleton.species)
    if (skeleton.hasTrunk) drawTrunk(fr, skeleton.crown)
    if (skeleton.fronds.isEmpty()) drawSprout(fr, pal)

    val newest = skeleton.fronds.lastOrNull()
    skeleton.fronds.forEachIndexed { i, f ->
        val swayDeg = sway * (1.2f + 2.2f * f.age) * (if (i % 2 == 0) 1f else 0.75f)
        val pivot = fr.o(f.base)
        rotate(swayDeg, pivot) {
            if (f === newest && unfurl < 1f) {
                val k = 0.3f + 0.7f * unfurl
                scale(k, pivot) { drawFrond(fr, f, skeleton.species, pal, vigor, alpha = 0.35f + 0.65f * unfurl) }
                val tip = fr.o(f.base + (f.tip - f.base) * k)
                drawCoil(tip, fr.l(0.035f) * (1f - unfurl), pal.leafTip.wilt(vigor), fr.l(f.stem))
            } else {
                drawFrond(fr, f, skeleton.species, pal, vigor)
            }
        }
    }
    if (frost) drawFrost(fr, skeleton)
    if (showPot) drawPot(fr, pot) else drawSoil(fr)
}

/** A pot on its own, as the fern would sit in it, for the picker. */
fun DrawScope.drawPotAlone(pot: FernPot) {
    val fr = Frame(size)
    drawPot(fr, pot)
}

private fun DrawScope.drawFrond(
    fr: Frame, f: Frond, species: FernSpecies, pal: FernPalette, vigor: Float, alpha: Float = 1f,
) {
    val base = fr.o(f.base)
    val tip = fr.o(f.tip)
    val leaf = Brush.linearGradient(listOf(pal.leafBase.wilt(vigor), pal.leafTip.wilt(vigor)), base, tip)
    val stem = pal.stem.wilt(vigor)
    if (f.blade > 0f) {
        drawPath(strap(fr, f, species), leaf, alpha = alpha)
        drawPath(rachis(fr, f), stem, alpha = alpha * 0.55f, style = Stroke(fr.l(f.stem) * 0.7f, cap = StrokeCap.Round))
        f.forks.forEach { drawFrond(fr, it, species, pal, vigor, alpha) }
        return
    }
    drawPath(rachis(fr, f), stem, alpha = alpha, style = Stroke(fr.l(f.stem), cap = StrokeCap.Round))
    val leaves = Path()
    val round = species == FernSpecies.MAIDENHAIR
    f.leaflets.forEach { addLeaflet(leaves, fr, it, round) }
    drawPath(leaves, leaf, alpha = alpha)
    if (species == FernSpecies.SILVER) {
        // Silver fern: pale tips on the outer third of each leaflet.
        val tips = Path()
        f.leaflets.forEach { addLeaflet(tips, fr, it.copy(at = it.at + FernSkeletons.dir(it.heading) * (it.length * 0.6f), length = it.length * 0.4f, width = it.width * 0.6f), false) }
        drawPath(tips, Color(0xFFE6EEF2).wilt(vigor), alpha = alpha * 0.8f)
    }
}

private fun rachis(fr: Frame, f: Frond): Path = Path().apply {
    val b = fr.o(f.base); val c1 = fr.o(f.c1); val c2 = fr.o(f.c2); val t = fr.o(f.tip)
    moveTo(b.x, b.y)
    cubicTo(c1.x, c1.y, c2.x, c2.y, t.x, t.y)
}

private fun addLeaflet(path: Path, fr: Frame, l: Leaflet, round: Boolean) {
    val a = fr.o(l.at)
    val d = FernSkeletons.dir(l.heading)
    val n = FernSkeletons.dir(l.heading + 90f)
    val len = fr.l(l.length)
    val w = fr.l(l.width) * (if (round) 0.85f else 0.62f)
    val m = if (round) 0.6f else 0.45f
    val tipX = a.x + d.x * len; val tipY = a.y + d.y * len
    val midX = a.x + d.x * len * m; val midY = a.y + d.y * len * m
    path.moveTo(a.x, a.y)
    path.quadraticBezierTo(midX + n.x * w, midY + n.y * w, tipX, tipY)
    path.quadraticBezierTo(midX - n.x * w, midY - n.y * w, a.x, a.y)
    path.close()
}

/** A strap leaf around the stem: bird's-nest blades (wavy) and staghorn antlers. */
private fun strap(fr: Frame, f: Frond, species: FernSpecies): Path {
    val steps = 20
    val left = ArrayList<Offset>(steps + 1)
    val right = ArrayList<Offset>(steps + 1)
    val forkedMain = f.forks.isNotEmpty()
    for (i in 0..steps) {
        val t = i / steps.toFloat()
        val c = FernSkeletons.bezier(f.base, f.c1, f.c2, f.tip, t)
        val n = FernSkeletons.dir(FernSkeletons.headingAt(f.base, f.c1, f.c2, f.tip, t) + 90f)
        val w = f.blade * FernSkeletons.strapProfile(t, species, forkedMain)
        left += fr.o(c + n * w)
        right += fr.o(c - n * w)
    }
    return Path().apply {
        moveTo(left[0].x, left[0].y)
        for (i in 1..steps) lineTo(left[i].x, left[i].y)
        for (i in steps downTo 0) lineTo(right[i].x, right[i].y)
        close()
    }
}

private fun DrawScope.drawTrunk(fr: Frame, crown: P) {
    val bottom = fr.o(FernSkeletons.BASE)
    val top = fr.o(crown)
    val w = fr.l(0.045f)
    drawLine(Trunk, bottom, top, strokeWidth = w, cap = StrokeCap.Round)
    // Old frond scars, for texture.
    val rings = 6
    for (i in 1 until rings) {
        val y = bottom.y + (top.y - bottom.y) * i / rings
        drawLine(TrunkHi, Offset(bottom.x - w * 0.35f, y), Offset(bottom.x + w * 0.35f, y - w * 0.15f), strokeWidth = fr.l(0.006f), cap = StrokeCap.Round)
    }
}

/** A spore stage fern: a single fiddlehead just out of the soil. */
private fun DrawScope.drawSprout(fr: Frame, pal: FernPalette) {
    val base = fr.o(FernSkeletons.BASE)
    val top = Offset(base.x, base.y - fr.l(0.10f))
    drawLine(pal.stem, base, top, strokeWidth = fr.l(0.012f), cap = StrokeCap.Round)
    drawCoil(top, fr.l(0.035f), pal.leafTip, fr.l(0.012f))
}

/** A fiddlehead coil sitting on [at]. */
private fun DrawScope.drawCoil(at: Offset, radius: Float, color: Color, stroke: Float) {
    if (radius <= 0.5f) return
    val path = Path()
    val steps = 36
    val turns = 1.6f
    for (i in 0..steps) {
        val t = i / steps.toFloat()
        val ang = PI.toFloat() * 0.5f + t * turns * 2f * PI.toFloat()
        val r = radius * (1f - 0.85f * t)
        val x = at.x + cos(ang) * r
        val y = at.y - radius + sin(ang) * r
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round))
}

/** Frost sparkles on some leaflet tips: yesterday was covered by a streak freeze. */
private fun DrawScope.drawFrost(fr: Frame, skeleton: FernSkeleton) {
    val r = fr.l(0.012f)
    val w = fr.l(0.004f)
    var i = 0
    fun spark(p: P) {
        val c = fr.o(p)
        drawLine(Frost, Offset(c.x - r, c.y), Offset(c.x + r, c.y), strokeWidth = w, cap = StrokeCap.Round, alpha = 0.9f)
        drawLine(Frost, Offset(c.x, c.y - r), Offset(c.x, c.y + r), strokeWidth = w, cap = StrokeCap.Round, alpha = 0.9f)
    }
    skeleton.fronds.forEach { f ->
        spark(f.tip)
        f.leaflets.forEach { l -> if (i++ % 7 == 0) spark(l.at + FernSkeletons.dir(l.heading) * l.length) }
    }
    if (skeleton.fronds.isEmpty()) spark(FernSkeletons.BASE + P(0f, -0.14f))
}

private fun DrawScope.drawSoil(fr: Frame) {
    val c = fr.o(FernSkeletons.BASE)
    val w = fr.l(0.30f); val h = fr.l(0.035f)
    drawOval(Soil, Offset(c.x - w / 2f, c.y - h / 2f), Size(w, h))
}

/** The usual tapered pot: straight sides, a rounded foot. */
private fun potBody(fr: Frame, top: Float): Path = Path().apply {
    val a = fr.o(P(0.345f, top + 0.018f)); val b = fr.o(P(0.655f, top + 0.018f))
    val c = fr.o(P(0.615f, 0.955f)); val d = fr.o(P(0.385f, 0.955f))
    moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(c.x, c.y)
    quadraticBezierTo((c.x + d.x) / 2f, c.y + fr.l(0.012f), d.x, d.y)
    close()
}

private fun DrawScope.drawPot(fr: Frame, pot: FernPot) {
    val top = FernSkeletons.BASE.y
    drawSoil(fr)
    val topY = fr.o(P(0f, top)).y
    val footY = fr.o(P(0f, 0.96f)).y
    val rimTop = fr.o(P(0.325f, top - 0.012f))
    val rimSize = Size(fr.l(0.35f), fr.l(0.04f))
    val rimR = CornerRadius(fr.l(0.02f))
    val hair = fr.l(0.005f)
    when (pot) {
        // Frosted glass, to match the app's glass cards.
        FernPot.CLASSIC -> {
            val body = potBody(fr, top)
            drawPath(body, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.05f)), startY = topY, endY = footY))
            drawPath(body, Color.White.copy(alpha = 0.22f), style = Stroke(hair))
            drawRoundRect(Color.White.copy(alpha = 0.10f), rimTop, rimSize, rimR)
            drawRoundRect(Color.White.copy(alpha = 0.30f), rimTop, rimSize, rimR, style = Stroke(hair))
        }
        // Fired clay with a thick band at the top.
        FernPot.TERRACOTTA -> {
            val body = potBody(fr, top)
            drawPath(body, Brush.verticalGradient(listOf(Color(0xFFC8683F), Color(0xFF8F432A)), startY = topY, endY = footY))
            val shine = fr.o(P(0.39f, top + 0.05f))
            drawLine(Color.White.copy(alpha = 0.16f), shine, fr.o(P(0.405f, 0.92f)), fr.l(0.012f), StrokeCap.Round)
            val band = Size(fr.l(0.37f), fr.l(0.06f))
            val bandTop = fr.o(P(0.315f, top - 0.02f))
            drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFE08456), Color(0xFFB45A35)), startY = bandTop.y, endY = bandTop.y + band.height),
                bandTop, band, CornerRadius(fr.l(0.012f)))
            drawLine(Color(0xFF7A3720), Offset(bandTop.x + hair, bandTop.y + band.height), Offset(bandTop.x + band.width - hair, bandTop.y + band.height), hair * 1.4f)
        }
        // A round glazed belly with dark speckles.
        FernPot.STONEWARE -> {
            val body = Path().apply {
                val a = fr.o(P(0.36f, top + 0.012f)); val b = fr.o(P(0.64f, top + 0.012f))
                val c = fr.o(P(0.58f, 0.955f)); val d = fr.o(P(0.42f, 0.955f))
                val right = fr.o(P(0.72f, 0.89f)); val left = fr.o(P(0.28f, 0.89f))
                moveTo(a.x, a.y)
                lineTo(b.x, b.y)
                quadraticBezierTo(right.x, right.y, c.x, c.y)
                lineTo(d.x, d.y)
                quadraticBezierTo(left.x, left.y, a.x, a.y)
                close()
            }
            drawPath(body, Brush.verticalGradient(listOf(Color(0xFF9DB0C0), Color(0xFF55687A)), startY = topY, endY = footY))
            listOf(0.40f to 0.84f, 0.47f to 0.91f, 0.55f to 0.83f, 0.60f to 0.90f, 0.44f to 0.88f, 0.52f to 0.94f, 0.58f to 0.86f, 0.49f to 0.85f)
                .forEach { (x, y) -> drawCircle(Color(0xFF34404C).copy(alpha = 0.55f), fr.l(0.0065f), fr.o(P(x, y))) }
            drawRoundRect(Color(0xFFB7C6D2), rimTop + Offset(fr.l(0.015f), fr.l(0.008f)), Size(fr.l(0.32f), fr.l(0.028f)), rimR)
        }
        // Dark stone, its rim grown over with moss.
        FernPot.MOSSY -> {
            val body = potBody(fr, top)
            drawPath(body, Brush.verticalGradient(listOf(Color(0xFF46544D), Color(0xFF242D29)), startY = topY, endY = footY))
            drawRoundRect(Color(0xFF39453F), rimTop, rimSize, rimR)
            val moss = listOf(Color(0xFF4F8C42), Color(0xFF6FAE52), Color(0xFF87C463))
            for (i in 0..9) {
                val x = 0.335f + i * 0.0335f
                val r = fr.l(if (i % 3 == 1) 0.022f else 0.017f)
                drawCircle(moss[i % 3], r, fr.o(P(x, top - 0.006f + (i % 2) * 0.008f)))
            }
            drawCircle(moss[1], fr.l(0.014f), fr.o(P(0.37f, top + 0.045f)))
            drawCircle(moss[0], fr.l(0.011f), fr.o(P(0.62f, top + 0.06f)))
        }
        // Night blue with a crescent and a few stars.
        FernPot.MOON -> {
            val body = potBody(fr, top)
            drawPath(body, Brush.verticalGradient(listOf(Color(0xFF2C3A6B), Color(0xFF141B36)), startY = topY, endY = footY))
            drawPath(body, Color(0xFFB9C4E8).copy(alpha = 0.25f), style = Stroke(hair))
            val moon = fr.o(P(0.5f, 0.875f))
            val r = fr.l(0.034f)
            drawCircle(Color(0xFFF3E7B3), r, moon)
            drawCircle(Color(0xFF1F2A52), r * 0.86f, moon + Offset(r * 0.45f, -r * 0.2f))
            listOf(0.41f to 0.83f, 0.585f to 0.845f, 0.43f to 0.925f, 0.575f to 0.915f).forEach { (x, y) ->
                drawCircle(Color(0xFFF3E7B3).copy(alpha = 0.85f), fr.l(0.0045f), fr.o(P(x, y)))
            }
            drawRoundRect(Color(0xFF3A4A85), rimTop, rimSize, rimR)
            drawRoundRect(Color(0xFFB9C4E8).copy(alpha = 0.35f), rimTop, rimSize, rimR, style = Stroke(hair))
        }
    }
}

/**
 * The live fern: gently swaying unless motion is reduced. Paths are cached
 * per state and size; the sway is read in the draw phase, so it never
 * recomposes.
 */
@Composable
fun FernCanvas(
    state: FernState,
    modifier: Modifier = Modifier,
    vigor: Float = state.vigor,
    unfurl: () -> Float = { 1f },
    showPot: Boolean = true,
    description: String? = null,
) {
    val reduced = LocalReducedMotion.current
    val sway: State<Float> = if (reduced) remember { mutableFloatStateOf(0f) } else {
        rememberInfiniteTransition(label = "fern").animateFloat(
            initialValue = -1f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(3400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "sway",
        )
    }
    val shape = FernShape(state.species, state.stage, state.fullness, vigor, state.seed)
    val skeleton = remember(shape) { FernSkeletons.build(shape) }
    Spacer(
        modifier
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .drawWithCache {
                onDrawBehind {
                    drawFern(skeleton, vigor, state.frost, sway.value, unfurl(), showPot, state.pot)
                }
            }
    )
}
