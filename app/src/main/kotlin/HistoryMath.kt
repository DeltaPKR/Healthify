package com.healthify.app.history

import com.healthify.app.habits.HabitMath
import com.healthify.app.journal.DayTags
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** What a stretch of days adds up to; averages are null where nothing was recorded. */
data class SpanStats(
    /** Days of the stretch that have happened. */
    val days: Int,
    val checkIns: Int,
    val avgScore: Float?,
    /** 1–5. */
    val avgMood: Float?,
    val avgSleep: Float?,
    val avgSteps: Int?,
    /** Glasses a day, over the days checked in: a day nobody opened the app isn't a dry one. */
    val avgWater: Float?,
    val glasses: Int,
    val activeMin: Int,
    val workouts: Int,
    val habitsDone: Int,
    val habitsDue: Int,
    val notes: Int,
    /** How many days had each mood, worst to best. */
    val moods: List<Int>,
    /** Tag keys by how often they were used. */
    val tags: List<Pair<String, Int>>,
    /** The most check-in days in a row inside the stretch. */
    val longestRun: Int,
)

/** Sums over a [Span]. Pure. */
object HistoryMath {

    fun stats(span: Span, from: LocalDate, to: LocalDate, today: LocalDate): SpanStats {
        val last = minOf(to, today)
        val days = if (last.isBefore(from)) 0 else ChronoUnit.DAYS.between(from, last).toInt() + 1
        fun <T> Map<LocalDate, T>.here() = filterKeys { !it.isBefore(from) && !it.isAfter(last) }
        val checkIns = span.checkIns.here()
        val rows = checkIns.values
        val moods = rows.map { it.moodScore }.filter { it in 0..4 }
        val sleep = rows.map { it.sleepHours }.filter { it > 0f }
        val steps = rows.map { it.steps }.filter { it > 0 }
        var done = 0
        var due = 0
        span.habits.forEach { h ->
            val counts = span.habitCounts[h.id].orEmpty()
            var d = from
            while (!d.isAfter(last)) {
                if (HabitMath.isDue(h, d)) {
                    due++
                    if ((counts[d] ?: 0) >= h.target) done++
                }
                d = d.plusDays(1)
            }
        }
        val entries = span.entries.here().values
        return SpanStats(
            days       = days,
            checkIns   = rows.size,
            avgScore   = rows.takeIf { it.isNotEmpty() }?.map { it.wellnessScore }?.average()?.toFloat(),
            avgMood    = moods.takeIf { it.isNotEmpty() }?.average()?.toFloat()?.plus(1f),
            avgSleep   = sleep.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
            avgSteps   = steps.takeIf { it.isNotEmpty() }?.average()?.toInt(),
            avgWater   = rows.takeIf { it.isNotEmpty() }?.map { it.waterGlasses }?.average()?.toFloat(),
            glasses    = span.water.here().values.sum(),
            activeMin  = span.activeMin.here().values.sum(),
            workouts   = span.workouts.here().values.sum(),
            habitsDone = done,
            habitsDue  = due,
            notes      = entries.count { it.note.isNotEmpty() },
            moods      = (0..4).map { m -> moods.count { it == m } },
            tags       = entries.flatMap { DayTags.parse(it.tags) }.groupingBy { it }.eachCount()
                .toList().sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first }),
            longestRun = longestRun(checkIns.keys),
        )
    }

    /** Average score of each month of [year]; null for months without a check-in. */
    fun monthlyScores(span: Span, year: Int): List<Float?> = (1..12).map { m ->
        val month = YearMonth.of(year, m)
        span.checkIns.filterKeys { YearMonth.from(it) == month }.values
            .takeIf { it.isNotEmpty() }?.map { it.wellnessScore }?.average()?.toFloat()
    }

    /** The most days in a row in [days]. */
    fun longestRun(days: Set<LocalDate>): Int {
        var best = 0
        var run = 0
        var prev: LocalDate? = null
        for (d in days.sorted()) {
            run = if (prev != null && prev.plusDays(1) == d) run + 1 else 1
            best = maxOf(best, run)
            prev = d
        }
        return best
    }

    /** Which of the five steps of the score ramp [score] falls on. */
    fun scoreStep(score: Int): Int = when {
        score < 40 -> 0
        score < 55 -> 1
        score < 70 -> 2
        score < 85 -> 3
        else       -> 4
    }
}

/** Finding things in the journal. Pure. */
object JournalSearch {

    /** The entries with every word of [query] in the note or a tag's name, and [tag] if one is chosen. */
    fun filter(items: List<JournalItem>, query: String, tag: String?): List<JournalItem> {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return items.filter { item ->
            (tag == null || item.tags.any { it.equals(tag, ignoreCase = true) }) && (words.isEmpty() || run {
                val text = (item.note + " " + item.tags.joinToString(" ") { DayTags.label(it) }).lowercase()
                words.all { it in text }
            })
        }
    }

    /** The tags used, most used first, ignoring case. */
    fun tags(items: List<JournalItem>): List<String> =
        items.flatMap { it.tags }.groupBy { it.lowercase() }.values
            .sortedWith(compareByDescending<List<String>> { it.size }.thenBy { it.first() })
            .map { it.first() }
}
