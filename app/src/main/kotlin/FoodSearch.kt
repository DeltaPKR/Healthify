package com.healthify.app.food

import com.healthify.app.data.db.MealEntryEntity
import com.healthify.app.units.Decimals

/** A food the user describes themselves; nutrients per 100 g, null when not given. */
data class CustomFood(
    val name: String,
    val kcal100: Float? = null,
    val protein100: Float? = null,
    val carbs100: Float? = null,
    val fat100: Float? = null,
) {
    companion object {
        /** From typed fields: anything blank or impossible counts as not given. */
        fun of(name: String, kcal: String, protein: String, carbs: String, fat: String): CustomFood {
            fun grams(s: String) = Decimals.parse(s)?.takeIf { it in 0f..100f }
            return CustomFood(
                name.trim(), Decimals.parse(kcal)?.takeIf { it in 0f..900f }, grams(protein), grams(carbs), grams(fat)
            )
        }
    }
}

/** Matching what's typed against what was logged before. Pure. */
object FoodSearch {

    /** Every word of [query] appears in the meal's name; a short query matches everything. */
    fun matching(meals: List<MealEntryEntity>, query: String): List<MealEntryEntity> {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (query.trim().length < 2) return meals
        return meals.filter { m -> m.name.lowercase().let { name -> words.all { it in name } } }
    }

    /** [query] when it's a barcode typed in: 8 to 14 digits and nothing else. */
    fun barcode(query: String): String? =
        query.filterNot { it == ' ' || it == '-' }.takeIf { it.length in 8..14 && it.all(Char::isDigit) }
}
