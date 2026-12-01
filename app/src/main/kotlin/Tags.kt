package com.healthify.app.journal

/**
 * What can shape a day. Emoji are all old enough for Android 8. Nothing
 * here asks about cycles or diagnoses, and tags never leave the phone.
 */
enum class Tag(val key: String, val emoji: String, val label: String) {
    WORK("work", "💼", "Work"),
    STUDY("study", "📚", "Study"),
    FAMILY("family", "❤️", "Family"),
    FRIENDS("friends", "👫", "Friends"),
    SOCIAL("social", "🎉", "Going out"),
    ALONE("alone", "🛋️", "Time alone"),
    OUTDOORS("outdoors", "🌳", "Outdoors"),
    HOBBY("hobby", "🎨", "Hobby"),
    MUSIC("music", "🎵", "Music"),
    CHORES("chores", "🏠", "Chores"),
    TRAVEL("travel", "✈️", "Travel"),
    SCREENS("screens", "📱", "Screen time"),
    LATE_NIGHT("late_night", "🌃", "Late night"),
    CAFFEINE("caffeine", "☕", "Caffeine"),
    ALCOHOL("alcohol", "🍷", "Alcohol"),
    STRESS("stress", "😰", "Stress"),
    CALM("calm", "🍃", "Calm"),
    SICK("sick", "🤒", "Sick"),
    PAIN("pain", "🤕", "Pain"),
    WEATHER("weather", "🌧️", "Bad weather");

    companion object {
        fun of(key: String): Tag? = entries.firstOrNull { it.key == key }
    }
}

/**
 * A day's tags as day_entries.tags stores them: keys joined with '|', where
 * a key is a [Tag.key] or "c:" plus the label of a tag the user made. The
 * user's own tags need no table; they're learned from the days that have them.
 */
object DayTags {
    private const val CUSTOM = "c:"
    const val MAX_LABEL = 20
    const val MAX_PER_DAY = 12

    fun parse(stored: String?): Set<String> =
        stored.orEmpty().split('|').map { it.trim() }.filterTo(LinkedHashSet()) { it.isNotEmpty() && it != CUSTOM }

    fun store(tags: Set<String>): String = tags.joinToString("|")

    /** [tag] on or off; a full day takes no more. */
    fun toggle(tags: Set<String>, tag: String): Set<String> = when {
        tag in tags              -> tags - tag
        tags.size >= MAX_PER_DAY -> tags
        else                     -> tags + tag
    }

    /** The key for a label someone typed: an existing tag's if it names one; null when blank. */
    fun custom(typed: String): String? {
        val label = typed.replace('|', ' ').trim().replace(Regex("\\s+"), " ").take(MAX_LABEL).trim()
        if (label.isEmpty()) return null
        Tag.entries.firstOrNull { it.label.equals(label, ignoreCase = true) }?.let { return it.key }
        return CUSTOM + label.replaceFirstChar { it.uppercase() }
    }

    fun isCustom(key: String): Boolean = key.startsWith(CUSTOM)

    fun label(key: String): String = Tag.of(key)?.label ?: key.removePrefix(CUSTOM)

    fun emoji(key: String): String = Tag.of(key)?.emoji ?: "🏷️"

    /** The user's own tags in [storedDays], most used first, ignoring case. */
    fun customIn(storedDays: List<String>): List<String> =
        storedDays.flatMap { parse(it) }.filter(::isCustom)
            .groupBy { it.lowercase() }.values
            .sortedByDescending { it.size }
            .map { it.first() }
}
