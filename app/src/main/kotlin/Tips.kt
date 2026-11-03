package com.healthify.app.tips

import com.healthify.app.data.db.CheckInEntity
import com.healthify.app.focus.FocusArea

data class TipInput(
    val steps: Int,
    /** Steps came from Health Connect or the check-in; false = no source, not zero. */
    val stepsKnown: Boolean,
    val sleep: Float,
    val sleepKnown: Boolean,
    val stepGoal: Int,
    val water: Int,
    val waterGoal: Int,
    val checkIn: CheckInEntity?,
    val focus: Set<FocusArea>,
    /** Local hour, 0–23. */
    val hour: Int,
    /** Rotates the evergreen tips day by day (epoch day). */
    val dayIndex: Long,
)

/**
 * The Home tip. Says only what the data supports: no "you slept under 6
 * hours" when sleep is unknown, no step nagging before the afternoon or
 * without a step source. Among tips that apply, the user's focus wins.
 */
object Tips {
    const val DEFAULT = "💡 You're doing well! Consistency is the key to lasting health. Keep it up."

    private val EVERGREEN = mapOf(
        FocusArea.WATER to "💧 A glass with every meal gets you halfway to your water goal.",
        FocusArea.SLEEP to "🌙 A steady bedtime does more for sleep than a long lie-in.",
        FocusArea.MOVE to "🚶 Short walks count. Ten minutes after a meal adds up fast.",
        FocusArea.MOOD to "😊 Two minutes of slow breathing — in for 4, out for 6 — can reset a busy mind.",
        FocusArea.FOOD to "🥗 Fill half the plate with vegetables first; the rest takes care of itself.",
        FocusArea.STRENGTH to "💪 Two short strength sessions a week keep muscles and joints happy.",
    )

    fun pick(i: TipInput): String {
        val apply = mutableListOf<Pair<FocusArea, String>>()
        if (i.sleepKnown && i.sleep < 6f)
            apply += FocusArea.SLEEP to "🌙 You slept under 6 hours. Even a 20-min nap can help recovery."
        if (i.checkIn != null && i.checkIn.moodScore in 0..1)
            apply += FocusArea.MOOD to "💙 Mood seems low today. A short walk outside can genuinely lift your spirits."
        if (i.checkIn?.foodQuality == "skip")
            apply += FocusArea.FOOD to "🥗 You mentioned skipping a meal. Try a light snack — your body needs fuel."
        val goal = i.stepGoal.coerceAtLeast(1)
        val pct = i.steps.toFloat() / goal
        if (i.stepsKnown) when {
            pct >= 1f -> apply += FocusArea.MOVE to "🏆 Step goal done for today. Lovely work!"
            pct >= 0.8f -> apply += FocusArea.MOVE to "🏆 You're at ${(pct * 100).toInt()}% of your step goal. Finish strong today!"
            pct < 0.3f && i.hour >= 14 ->
                apply += FocusArea.MOVE to "🚶 You're at ${(pct * 100).toInt()}% of your step goal. A 10-min walk after each meal adds up fast."
        }
        if (i.hour >= 15 && i.water * 2 < i.waterGoal)
            apply += FocusArea.WATER to "💧 ${i.water} of ${i.waterGoal} glasses so far. Keep a bottle in sight — it helps."

        if (apply.isNotEmpty()) {
            return (apply.firstOrNull { it.first in i.focus } ?: apply.first()).second
        }
        val pool = i.focus.mapNotNull { EVERGREEN[it] }
        return if (pool.isEmpty()) DEFAULT else pool[(i.dayIndex.mod(pool.size.toLong())).toInt()]
    }
}
