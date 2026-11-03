package com.healthify.app.fern

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** A point in the fern's unit box: x and y in 0–1, y grows downward. */
data class P(val x: Float, val y: Float) {
    operator fun plus(o: P) = P(x + o.x, y + o.y)
    operator fun minus(o: P) = P(x - o.x, y - o.y)
    operator fun times(k: Float) = P(x * k, y * k)
}

/** One leaflet (pinna): starts at [at], points along [heading] (degrees, 0 = up). */
data class Leaflet(val at: P, val heading: Float, val length: Float, val width: Float)

/** One frond: its stem (rachis) is the cubic Bézier base → c1 → c2 → tip. */
data class Frond(
    val base: P,
    val c1: P,
    val c2: P,
    val tip: P,
    /** Stem stroke width. */
    val stem: Float,
    /** Half-width of a strap leaf (bird's-nest, staghorn); 0 for leaflets. */
    val blade: Float,
    val leaflets: List<Leaflet>,
    /** Staghorn branches growing from [tip]. */
    val forks: List<Frond>,
    /** 0 = newest (centre), 1 = oldest (outermost). */
    val age: Float,
)

data class FernSkeleton(
    val species: FernSpecies,
    val stage: FernStage,
    /** Back to front: oldest first, newest last. */
    val fronds: List<Frond>,
    /** Where the fronds grow from (the soil, or a tree fern's crown). */
    val crown: P,
    /** Tree fern only: the trunk runs from [FernSkeletons.BASE] up to [crown]. */
    val hasTrunk: Boolean,
)

/** Everything that changes the fern's shape. Colour and frost are style. */
data class FernShape(
    val species: FernSpecies,
    val stage: FernStage,
    val fullness: Float,
    val vigor: Float,
    val seed: Long,
) {
    companion object {
        fun of(state: FernState) = FernShape(state.species, state.stage, state.fullness, state.vigor, state.seed)
    }
}

/**
 * Procedural fern geometry. Pure and deterministic: the same [FernShape]
 * always gives the same skeleton, so the fern only changes when the user's
 * data does. JVM-tested; [drawFern] turns it into paths.
 */
object FernSkeletons {
    /** Soil line; the pot sits below it. */
    val BASE = P(0.5f, 0.78f)
    private const val MARGIN = 0.04f

    private class Params(
        val pairs: Int,
        val leafLen: Float,
        val leafWidth: Float,
        val blade: Float,
        val forks: Boolean,
        val arch: Float,
        val lengthScale: Float,
        val stem: Float,
    )

    private fun params(s: FernSpecies) = when (s) {
        FernSpecies.BOSTON     -> Params(14, 0.17f, 0.30f, 0f, false, 1.0f, 1.0f, 0.010f)
        FernSpecies.MAIDENHAIR -> Params(7, 0.12f, 0.95f, 0f, false, 0.8f, 0.85f, 0.006f)
        FernSpecies.BIRDS_NEST -> Params(0, 0f, 0f, 0.11f, false, 0.6f, 0.85f, 0.008f)
        FernSpecies.LADY       -> Params(18, 0.15f, 0.22f, 0f, false, 0.9f, 1.0f, 0.008f)
        FernSpecies.STAGHORN   -> Params(0, 0f, 0f, 0.07f, true, 0.7f, 0.85f, 0.008f)
        FernSpecies.PAINTED    -> Params(16, 0.14f, 0.26f, 0f, false, 0.9f, 0.95f, 0.008f)
        FernSpecies.SILVER     -> Params(14, 0.16f, 0.28f, 0f, false, 1.0f, 1.0f, 0.010f)
        FernSpecies.TREE       -> Params(16, 0.15f, 0.26f, 0f, false, 1.1f, 0.9f, 0.010f)
    }

    fun build(shape: FernShape): FernSkeleton {
        val n = shape.stage.fronds
        val p = params(shape.species)
        val rnd = Random(shape.seed)
        // Square root: the first stages grow visibly, so a new fern doesn't
        // look lost in its pot; later stages add fronds more than length.
        val growth = sqrt(shape.stage.ordinal / (FernStage.entries.size - 1f))
        val droop = 1f - shape.vigor.coerceIn(0f, 1f)
        val tree = shape.species == FernSpecies.TREE && n > 0
        val crown = if (tree) P(BASE.x, BASE.y - (0.10f + 0.16f * growth)) else BASE
        // Bird's-nest leaves are wide straps: never fewer than three once there's a leaf.
        val count = if (shape.species == FernSpecies.BIRDS_NEST && n > 0) maxOf(n, 3) else n
        val spread = (18f + 9f * (count - 1)).coerceAtMost(82f)

        val fronds = (0 until count).map { i ->
            val f = if (count == 1) 0f else i / (count - 1f) * 2f - 1f
            val theta = f * spread + (rnd.nextFloat() - 0.5f) * 8f
            val age = abs(f)
            val side = if (f == 0f) (if (rnd.nextBoolean()) 1f else -1f) else sign(f)
            val length = (0.30f + 0.28f * growth) * shape.fullness * p.lengthScale *
                (0.8f + 0.25f * age) * (0.92f + rnd.nextFloat() * 0.16f)
            val startHeading = theta * 0.55f + side * droop * 22f * age
            val endHeading = (theta + side * (12f + 28f * age) * p.arch +
                side * droop * 95f * (0.4f + 0.6f * age)).coerceIn(-155f, 155f)
            frond(crown, length, startHeading, endHeading, age, p, droop, branch = true)
        }.sortedByDescending { it.age }

        return fit(FernSkeleton(shape.species, shape.stage, fronds, crown, tree))
    }

    private fun frond(
        origin: P, length: Float, h0: Float, h1: Float, age: Float,
        p: Params, droop: Float, branch: Boolean,
    ): Frond {
        // A staghorn frond ends at its fork; two branches carry on from there.
        val forked = p.forks && branch
        val own = if (forked) length * 0.6f else length
        val end = if (forked) (h0 + h1) / 2f else h1
        val hm = (h0 + end) / 2f
        val c1 = origin + dir(h0) * (own * 0.38f)
        val c2 = c1 + dir(hm) * (own * 0.34f)
        val tip = c2 + dir(end) * (own * 0.28f)
        val forks = if (!forked) emptyList() else listOf(-1f, 1f).map { s ->
            val heading = end + s * 26f
            frond(tip, length * 0.45f, heading, heading + s * 14f + sign(end) * droop * 40f,
                age, p, droop, branch = false)
        }
        return Frond(
            base = origin, c1 = c1, c2 = c2, tip = tip,
            stem = p.stem,
            blade = p.blade * own,
            leaflets = if (p.pairs == 0) emptyList() else leaflets(origin, c1, c2, tip, own, p, droop),
            forks = forks,
            age = age,
        )
    }

    private fun leaflets(b: P, c1: P, c2: P, tip: P, length: Float, p: Params, droop: Float): List<Leaflet> {
        val out = ArrayList<Leaflet>(p.pairs * 2)
        for (j in 0 until p.pairs) {
            val t = 0.14f + 0.82f * j / (p.pairs - 1f)
            val at = bezier(b, c1, c2, tip, t)
            val heading = headingAt(b, c1, c2, tip, t)
            // Short near the base, longest in the lower third, tapering to the tip.
            val taper = (1f - t).pow(0.55f) * (0.55f + 0.45f * min(1f, t * 3.5f)) / 0.83f
            val len = length * p.leafLen * taper
            for (side in SIDES) {
                out += Leaflet(at, heading + side * (58f + droop * 25f), len, len * p.leafWidth)
            }
        }
        return out
    }

    /**
     * Half-width of a strap leaf at [t] along its stem, as a fraction of
     * [Frond.blade]: a forked staghorn frond widens into its fork, antlers
     * taper, bird's-nest blades swell with a wavy edge. Never negative:
     * float sin(π) is a hair below zero, its pow(0.8f) is NaN, and one NaN
     * point erases the whole leaf.
     */
    fun strapProfile(t: Float, species: FernSpecies, forked: Boolean): Float = when {
        forked -> 0.35f + 0.65f * t
        species == FernSpecies.STAGHORN -> (1f - t).coerceAtLeast(0f).pow(0.7f)
        else -> sin(PI.toFloat() * t.pow(0.8f)).coerceAtLeast(0f).pow(0.8f) * (1f + 0.08f * sin(t * 28f))
    }

    /** Scales everything about [BASE] until it fits the unit box with a margin. */
    private fun fit(s: FernSkeleton): FernSkeleton {
        val pts = ArrayList<P>()
        fun collect(f: Frond) {
            pts += listOf(f.base, f.c1, f.c2, f.tip)
            f.leaflets.forEach { pts += it.at + dir(it.heading) * it.length }
            f.forks.forEach(::collect)
        }
        s.fronds.forEach(::collect)
        pts += s.crown
        if (pts.isEmpty()) return s
        var k = 1f
        for (pt in pts) {
            val d = pt - BASE
            if (d.x > 0f) k = min(k, (1f - MARGIN - BASE.x) / d.x)
            if (d.x < 0f) k = min(k, (MARGIN - BASE.x) / d.x)
            if (d.y < 0f) k = min(k, (MARGIN - BASE.y) / d.y)
            if (d.y > 0f) k = min(k, (1f - MARGIN - BASE.y) / d.y)
        }
        if (k >= 1f) return s
        fun sp(pt: P) = BASE + (pt - BASE) * k
        fun sf(f: Frond): Frond = f.copy(
            base = sp(f.base), c1 = sp(f.c1), c2 = sp(f.c2), tip = sp(f.tip),
            stem = f.stem * k, blade = f.blade * k,
            leaflets = f.leaflets.map { it.copy(at = sp(it.at), length = it.length * k, width = it.width * k) },
            forks = f.forks.map(::sf),
        )
        return s.copy(fronds = s.fronds.map(::sf), crown = sp(s.crown))
    }

    private val SIDES = floatArrayOf(-1f, 1f)

    /** Unit vector for a heading in degrees: 0 = up, 90 = right. */
    fun dir(headingDeg: Float): P {
        val r = Math.toRadians(headingDeg.toDouble())
        return P(sin(r).toFloat(), -cos(r).toFloat())
    }

    fun bezier(p0: P, p1: P, p2: P, p3: P, t: Float): P {
        val u = 1f - t
        val a = u * u * u
        val b = 3f * u * u * t
        val c = 3f * u * t * t
        val d = t * t * t
        return P(a * p0.x + b * p1.x + c * p2.x + d * p3.x, a * p0.y + b * p1.y + c * p2.y + d * p3.y)
    }

    /** Heading (degrees) of the curve's tangent at [t]. */
    fun headingAt(p0: P, p1: P, p2: P, p3: P, t: Float): Float {
        val u = 1f - t
        val dx = 3f * u * u * (p1.x - p0.x) + 6f * u * t * (p2.x - p1.x) + 3f * t * t * (p3.x - p2.x)
        val dy = 3f * u * u * (p1.y - p0.y) + 6f * u * t * (p2.y - p1.y) + 3f * t * t * (p3.y - p2.y)
        return Math.toDegrees(atan2(dx.toDouble(), (-dy).toDouble())).toFloat()
    }
}
