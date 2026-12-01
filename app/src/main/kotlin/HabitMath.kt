package com.healthify.app.habits

import com.healthify.app.data.db.HabitEntity
import java.time.LocalDate

/** The colours a habit can have; stored by key. */
enum class HabitColor(val key: String, val argb: Long) {
    GREEN("green", 0xFF1AD9A0),
    SKY("sky", 0xFF5EC4FF),
    LAVENDER("lavender", 0xFFA78BFA),
    GOLD("gold", 0xFFFFD166),
    CORAL("coral", 0xFFFF7B6E),
    ROSE("rose", 0xFFF472B6),
    TEAL("teal", 0xFF2DD4BF),
    AMBER("amber", 0xFFFFA24C);

    companion object {
        fun of(key: String?): HabitColor = entries.firstOrNull { it.key == key } ?: GREEN
    }
}

/** A habit to start from. Emoji old enough for Android 8. */
data class HabitTemplate(val emoji: String, val name: String, val color: HabitColor, val target: Int = 1, val weekdays: Boolean = false)

/** One day of a habit. */
data class HabitDay(val date: LocalDate, val due: Boolean, val count: Int, val done: Boolean)

/** A habit due on the day being shown, with how far it got and the six days before. */
data class HabitOnDay(val habit: HabitEntity, val count: Int, val week: List<HabitDay>) {
    val done: Boolean get() = count >= habit.target
}

data class HabitStats(
    /** Due days done in a row, up to today (today only counts once done). */
    val current: Int,
    val best: Int,
    /** Share of due days done in the last 30 days, 0–100; null before the first one. */
    val rate30: Int?,
    /** Days done, all time. */
    val total: Int,
)

/** What a habit's days add up to. Pure. */
object HabitMath {
    const val MAX_ACTIVE = 12
    const val MAX_TARGET = 10
    const val MAX_NAME = 40

    val TEMPLATES = listOf(
        HabitTemplate("💊", "Vitamins", HabitColor.GOLD),
        HabitTemplate("📖", "Read 20 minutes", HabitColor.SKY),
        HabitTemplate("🧘", "Meditate", HabitColor.LAVENDER),
        HabitTemplate("🌳", "Get outside", HabitColor.GREEN),
        HabitTemplate("🙆", "Stretch", HabitColor.TEAL),
        HabitTemplate("📵", "No phone in bed", HabitColor.LAVENDER),
        HabitTemplate("🦷", "Floss", HabitColor.SKY),
        HabitTemplate("✍️", "Write a line", HabitColor.ROSE),
        HabitTemplate("🍎", "Eat fruit", HabitColor.CORAL, target = 2),
        HabitTemplate("📞", "Call someone", HabitColor.AMBER),
        HabitTemplate("🎸", "Practise", HabitColor.AMBER),
        HabitTemplate("📚", "Study", HabitColor.GOLD, weekdays = true),
    )

    val EMOJI = listOf(
        "💊", "📖", "🧘", "🌳", "🙆", "📵", "🦷", "✍️", "🍎", "📞", "🎸", "📚",
        "🏃", "🚴", "🏊", "💪", "🥗", "☕", "🚭", "🛏️", "☀️", "🌙", "🎨", "🐕",
        "🌱", "💧", "🎧", "💰", "🙏", "❤️",
    )

    fun days(stored: String): Set<Int> =
        stored.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..7 }.toSet()

    fun store(days: Set<Int>): String = days.sorted().joinToString(",")

    /** Whether the habit was asked for on [date]: on its weekdays, from its first day until it was archived. */
    fun isDue(h: HabitEntity, date: LocalDate): Boolean {
        val iso = date.toString()
        return iso >= h.createdOn && (h.archivedOn == null || iso < h.archivedOn) && date.dayOfWeek.value in days(h.days)
    }

    /** The count after a tap: one more, and from done back to nothing. */
    fun nextCount(h: HabitEntity, count: Int): Int = if (count >= h.target) 0 else count + 1

    fun day(h: HabitEntity, date: LocalDate, counts: Map<LocalDate, Int>): HabitDay {
        val count = counts[date] ?: 0
        return HabitDay(date, isDue(h, date), count, count >= h.target)
    }

    /** The seven days up to and including [last]. */
    fun week(h: HabitEntity, last: LocalDate, counts: Map<LocalDate, Int>): List<HabitDay> =
        (6L downTo 0L).map { day(h, last.minusDays(it), counts) }

    fun stats(h: HabitEntity, counts: Map<LocalDate, Int>, today: LocalDate): HabitStats {
        val start = runCatching { LocalDate.parse(h.createdOn) }.getOrNull() ?: today
        var run = 0
        var best = 0
        var d = start
        while (!d.isAfter(today)) {
            if (isDue(h, d)) {
                val done = (counts[d] ?: 0) >= h.target
                // Today isn't over: not done yet isn't a miss.
                if (done) run++ else if (d != today) run = 0
                best = maxOf(best, run)
            }
            d = d.plusDays(1)
        }
        val recent = (0L..29L).map { today.minusDays(it) }
            .filter { isDue(h, it) && (it != today || (counts[it] ?: 0) >= h.target) }
        return HabitStats(
            current = run,
            best    = best,
            rate30  = recent.takeIf { it.isNotEmpty() }?.let { days ->
                Math.round(100f * days.count { (counts[it] ?: 0) >= h.target } / days.size)
            },
            total   = counts.values.count { it >= h.target },
        )
    }

    /** "Every day", "Weekdays", "3 days a week". */
    fun schedule(h: HabitEntity): String {
        val days = days(h.days)
        val often = when {
            days.size == 7                   -> "Every day"
            days == setOf(1, 2, 3, 4, 5)     -> "Weekdays"
            days == setOf(6, 7)              -> "Weekends"
            days.size == 1                   -> "Once a week"
            else                             -> "${days.size} days a week"
        }
        return if (h.target > 1) "$often · ${h.target}× a day" else often
    }
}
