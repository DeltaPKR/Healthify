package com.healthify.app.history

import com.healthify.app.data.db.UserEntity
import com.healthify.app.habits.HabitMath
import com.healthify.app.journal.DayTags
import com.healthify.app.units.Units
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/** Something that came up together with better or worse moods. */
data class Pattern(
    val emoji: String,
    val label: String,
    /** Average mood (1–5) on the days with it and on the days without. */
    val withAvg: Float,
    val withoutAvg: Float,
    val withDays: Int,
    val withoutDays: Int,
) {
    val delta: Float get() = withAvg - withoutAvg
}

/**
 * What goes with the user's good days, from their own check-ins. The outcome
 * is mood, never the score: the score is computed from the same sleep, steps
 * and water it would be compared against. Careful on purpose: enough days on
 * both sides, a difference worth mentioning, and no claim of a cause.
 */
object Patterns {
    const val DAYS = 90L
    const val MIN_DAYS = 14
    const val MIN_SIDE = 5
    const val MIN_DELTA = 0.3f
    const val MAX = 5
    private const val ACTIVE_MIN = 10

    fun find(span: Span, user: UserEntity?): List<Pattern> {
        val moods: Map<LocalDate, Float> = buildMap {
            span.checkIns.forEach { (d, ci) -> if (ci.moodScore in 0..4) put(d, ci.moodScore + 1f) }
        }
        if (moods.size < MIN_DAYS) return emptyList()
        val sleepGoal = user?.sleepGoalHours ?: 8f
        val stepGoal = user?.stepGoal ?: 10_000
        val waterGoal = user?.waterGoalGlasses ?: 8
        val found = mutableListOf<Pattern?>()

        // Days without a value for something say nothing about it.
        found += compare("🌙", "Sleeping ${Units.plain(sleepGoal, 1)} h or more", moods) { d ->
            span.checkIns[d]?.sleepHours?.takeIf { it > 0f }?.let { it >= sleepGoal }
        }
        found += compare("🚶", "Reaching your step goal", moods) { d ->
            span.checkIns[d]?.steps?.takeIf { it > 0 }?.let { it >= stepGoal }
        }
        found += compare("💧", "Reaching your water goal", moods) { d -> (span.checkIns[d]?.waterGlasses ?: 0) >= waterGoal }
        found += compare("🏃", "Moving $ACTIVE_MIN minutes or more", moods) { d -> (span.activeMin[d] ?: 0) >= ACTIVE_MIN }

        // A tag is only missing on days that were tagged at all. The user's
        // own tags count as one however they were capitalised.
        val tags = span.entries.mapValues { (_, e) -> DayTags.parse(e.tags) }.filterValues { it.isNotEmpty() }
        val lower = tags.mapValues { (_, t) -> t.map { it.lowercase() }.toSet() }
        tags.values.flatten().distinctBy { it.lowercase() }.forEach { key ->
            found += compare(DayTags.emoji(key), DayTags.label(key), moods) { d -> lower[d]?.let { key.lowercase() in it } }
        }
        span.habits.forEach { h ->
            val counts = span.habitCounts[h.id].orEmpty()
            found += compare(h.emoji, h.name, moods) { d ->
                if (HabitMath.isDue(h, d)) (counts[d] ?: 0) >= h.target else null
            }
        }
        // Strongest first; a difference seen over more days counts for more.
        return found.filterNotNull()
            .sortedByDescending { abs(it.delta) * sqrt(min(it.withDays, it.withoutDays).toFloat()) }
            .take(MAX)
    }

    private fun compare(emoji: String, label: String, moods: Map<LocalDate, Float>, has: (LocalDate) -> Boolean?): Pattern? {
        val with = mutableListOf<Float>()
        val without = mutableListOf<Float>()
        moods.forEach { (d, mood) ->
            when (has(d)) {
                true  -> with += mood
                false -> without += mood
                null  -> Unit
            }
        }
        if (with.size < MIN_SIDE || without.size < MIN_SIDE) return null
        val p = Pattern(emoji, label, with.average().toFloat(), without.average().toFloat(), with.size, without.size)
        return p.takeIf { abs(it.delta) >= MIN_DELTA }
    }
}
