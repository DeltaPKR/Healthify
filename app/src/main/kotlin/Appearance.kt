package com.healthify.app.fern

import org.json.JSONObject

/**
 * How the user's fern looks, stored as JSON in users.appearance (v6).
 * [seed] shapes the fern's fronds and is made once per install, so no two
 * ferns grow alike; it travels with the database (backups included).
 */
data class Appearance(
    val species: String = FernSpecies.BOSTON.key,
    val pot: String = DEFAULT_POT,
    val seed: Long = 0L,
) {
    fun toJson(): String = JSONObject()
        .put("species", species)
        .put("pot", pot)
        .put("seed", seed)
        .toString()

    companion object {
        const val DEFAULT_POT = "classic"

        /** Never throws: anything unreadable falls back to the defaults. */
        fun parse(json: String?): Appearance {
            if (json.isNullOrBlank()) return Appearance()
            return try {
                val o = JSONObject(json)
                Appearance(
                    species = o.optString("species", FernSpecies.BOSTON.key).ifBlank { FernSpecies.BOSTON.key },
                    pot     = o.optString("pot", DEFAULT_POT).ifBlank { DEFAULT_POT },
                    seed    = o.optLong("seed", 0L),
                )
            } catch (e: Exception) {
                Appearance()
            }
        }
    }
}
