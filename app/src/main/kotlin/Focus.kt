package com.healthify.app.focus

/**
 * What the user wants Fernday to help with, picked in onboarding and stored
 * in users.goals as comma-separated keys. Tips, reminder presets and the
 * Profile chips read it.
 */
enum class FocusArea(val key: String, val label: String, val emoji: String) {
    WATER("water", "Hydration", "💧"),
    SLEEP("sleep", "Sleep", "🌙"),
    MOVE("move", "Movement", "🚶"),
    MOOD("mood", "Mood & stress", "😊"),
    FOOD("food", "Eating well", "🥗"),
    STRENGTH("strength", "Strength", "💪");

    companion object {
        /**
         * Reads users.goals: today's keys, or the free-text chip labels that
         * onboarding stored up to 1.4.2 ("Drink more water", "Reduce stress").
         */
        fun parse(stored: String?): Set<FocusArea> =
            stored.orEmpty().split(',').mapNotNull { fromToken(it.trim()) }.toSet()

        fun store(set: Set<FocusArea>): String =
            entries.filter { it in set }.joinToString(",") { it.key }

        private fun fromToken(token: String): FocusArea? {
            if (token.isEmpty()) return null
            entries.firstOrNull { it.key == token }?.let { return it }
            val s = token.lowercase()
            return when {
                "water" in s || "hydrat" in s -> WATER
                "sleep" in s -> SLEEP
                "muscle" in s || "strength" in s || "strong" in s -> STRENGTH
                listOf("active", "move", "step", "exercise", "fit", "walk").any { it in s } -> MOVE
                listOf("stress", "mood", "mental", "anxi", "calm", "mindful").any { it in s } -> MOOD
                listOf("eat", "diet", "food", "nutrition", "weight").any { it in s } -> FOOD
                else -> null
            }
        }
    }
}
