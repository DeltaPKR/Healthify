package com.healthify.app.fern

import com.healthify.app.streak.StreakState
import com.healthify.app.streak.StreakStatus
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Growth stage, set by lifetime check-ins. It never shrinks: missed days
 * make the fern droop, they never undo growth.
 */
enum class FernStage(val label: String, val minCheckIns: Int, val fronds: Int) {
    SPORE("Spore", 0, 0),
    SPROUT("Sprout", 1, 1),
    SEEDLING("Seedling", 3, 2),
    YOUNG("Young fern", 7, 3),
    LEAFY("Leafy", 14, 5),
    LUSH("Lush", 30, 7),
    GRAND("Grand", 60, 9),
    MAJESTIC("Majestic", 100, 11),
    ANCIENT("Ancient", 200, 13),
    EVERGREEN("Evergreen", 365, 15);

    val next: FernStage? get() = entries.getOrNull(ordinal + 1)

    companion object {
        fun of(checkIns: Int): FernStage = entries.last { checkIns >= it.minCheckIns }
    }
}

enum class FernMood(val label: String) {
    THRIVING("thriving"),
    THIRSTY("thirsty"),
    DROOPY("a little droopy"),
    RESTING("resting"),
}

/** What a species or a pot needs; all milestone unlocks, none paid. */
data class FernProgress(
    val totalCheckIns: Int,
    val longestStreak: Int,
    val finishedWorkouts: Int,
    val healthyDays: Int,
    /** Habit days done, all habits together. */
    val habitDays: Int = 0,
    /** Days with a note. */
    val notes: Int = 0,
    /** Check-ins with sleep at or over the goal. */
    val goalNights: Int = 0,
)

/** What the fern sits in. Each one is earned with something the app asks of you, never bought. */
enum class FernPot(val key: String, val label: String, val requirement: String) {
    CLASSIC("classic", "Glass", "Your first pot"),
    TERRACOTTA("terracotta", "Clay", "Tick off 30 habit days"),
    STONEWARE("stoneware", "Stone", "Write 10 notes"),
    MOSSY("mossy", "Moss", "Log 25 workouts or activities"),
    MOON("moon", "Moon", "Sleep your goal 14 nights");

    fun isUnlocked(p: FernProgress): Boolean = when (this) {
        CLASSIC    -> true
        TERRACOTTA -> p.habitDays >= 30
        STONEWARE  -> p.notes >= 10
        MOSSY      -> p.finishedWorkouts >= 25
        MOON       -> p.goalNights >= 14
    }

    companion object {
        fun byKey(key: String?): FernPot? = entries.firstOrNull { it.key == key }
        fun unlocked(p: FernProgress): Set<FernPot> = entries.filter { it.isUnlocked(p) }.toSet()
    }
}

enum class FernSpecies(val key: String, val label: String, val requirement: String) {
    BOSTON("boston", "Boston fern", "Your first fern"),
    MAIDENHAIR("maidenhair", "Maidenhair", "Reach a 7-day streak"),
    BIRDS_NEST("birds_nest", "Bird's-nest", "Check in 30 times"),
    LADY("lady", "Lady fern", "Reach a 21-day streak"),
    STAGHORN("staghorn", "Staghorn", "Finish 10 workouts or activities"),
    PAINTED("painted", "Japanese painted", "Have 20 healthy days"),
    SILVER("silver", "Silver fern", "Reach a 60-day streak"),
    TREE("tree", "Tree fern", "Check in 365 times or reach a 100-day streak");

    fun isUnlocked(p: FernProgress): Boolean = when (this) {
        BOSTON     -> true
        MAIDENHAIR -> p.longestStreak >= 7
        BIRDS_NEST -> p.totalCheckIns >= 30
        LADY       -> p.longestStreak >= 21
        STAGHORN   -> p.finishedWorkouts >= 10
        PAINTED    -> p.healthyDays >= 20
        SILVER     -> p.longestStreak >= 60
        TREE       -> p.totalCheckIns >= 365 || p.longestStreak >= 100
    }

    companion object {
        fun byKey(key: String?): FernSpecies? = entries.firstOrNull { it.key == key }
        fun unlocked(p: FernProgress): Set<FernSpecies> = entries.filter { it.isUnlocked(p) }.toSet()
    }
}

/**
 * How unlocks are earned. Only [Milestone] exists today; a paid tier could
 * later add items with an [Entitlement] unlock. Existing unlocks never move
 * behind payment.
 */
sealed interface Unlock {
    data class Milestone(val species: FernSpecies) : Unlock
    data class Entitlement(val feature: String) : Unlock
}

data class FernInput(
    val totalCheckIns: Int,
    val checkInsLast28: Int,
    val streak: StreakState,
    val today: LocalDate,
    /** Local hour now (0–23). */
    val hour: Int,
    /** The last check-in before today, for the revive moment. */
    val previousCheckIn: LocalDate?,
    val firstCheckIn: LocalDate?,
    val progress: FernProgress,
    val appearance: Appearance,
)

data class FernState(
    val stage: FernStage,
    val fronds: Int,
    /** 0.8–1.0: scales frond length and leaflet density with recent consistency. */
    val fullness: Float,
    /** 0.35–1.0: 1 stands tall, lower droops. */
    val vigor: Float,
    val mood: FernMood,
    /** Yesterday was covered by a streak freeze and today isn't done yet. */
    val frost: Boolean,
    /** Checked in today after three or more days away. */
    val reviving: Boolean,
    /** Today's check-in grew it into a new stage. */
    val growing: Boolean,
    val species: FernSpecies,
    val unlocked: Set<FernSpecies>,
    /** The first locked species, in display order, and what it needs. */
    val nextUnlock: FernSpecies?,
    /** Check-ins until the next stage; 0 at the last one. */
    val toNextStage: Int,
    val seed: Long,
    val pot: FernPot = FernPot.CLASSIC,
    val pots: Set<FernPot> = setOf(FernPot.CLASSIC),
)

object FernModel {

    fun state(input: FernInput): FernState {
        val streak = input.streak
        val stage = FernStage.of(input.totalCheckIns)
        val doneToday = streak.status == StreakStatus.DONE_TODAY

        val (vigor, mood) = when {
            input.totalCheckIns == 0 -> 1f to FernMood.THIRSTY
            doneToday -> 1f to FernMood.THRIVING
            else -> when (daysSinceCovered(streak, input.today)) {
                0L, 1L -> (if (input.hour >= 18) 0.82f else 0.9f) to FernMood.THIRSTY
                2L     -> 0.7f to FernMood.DROOPY
                3L     -> 0.55f to FernMood.DROOPY
                in 4L..6L -> 0.45f to FernMood.DROOPY
                else   -> 0.35f to FernMood.RESTING
            }
        }

        val yesterday = input.today.minusDays(1)
        val unlocked = FernSpecies.unlocked(input.progress)
        val chosen = FernSpecies.byKey(input.appearance.species)
        val pots = FernPot.unlocked(input.progress)
        val previous = input.previousCheckIn

        return FernState(
            stage       = stage,
            fronds      = stage.fronds,
            fullness    = 0.8f + 0.2f * (input.checkInsLast28.coerceIn(0, 28) / 28f),
            vigor       = vigor,
            mood        = mood,
            frost       = !doneToday && yesterday in streak.bridged,
            reviving    = doneToday && previous != null &&
                          ChronoUnit.DAYS.between(previous, input.today) >= 3,
            growing     = doneToday && input.totalCheckIns > 0 &&
                          FernStage.of(input.totalCheckIns - 1) != stage,
            species     = chosen?.takeIf { it in unlocked } ?: FernSpecies.BOSTON,
            unlocked    = unlocked,
            nextUnlock  = FernSpecies.entries.firstOrNull { it !in unlocked },
            toNextStage = stage.next?.let { it.minCheckIns - input.totalCheckIns } ?: 0,
            seed        = input.appearance.seed.takeIf { it != 0L }
                          ?: input.firstCheckIn?.toEpochDay()?.takeIf { it != 0L }
                          ?: 1L,
            pot         = FernPot.byKey(input.appearance.pot)?.takeIf { it in pots } ?: FernPot.CLASSIC,
            pots        = pots,
        )
    }

    /** Days since the last check-in or freeze-covered day. */
    private fun daysSinceCovered(streak: StreakState, today: LocalDate): Long {
        val last = listOfNotNull(streak.lastCheckIn, streak.bridged.maxOrNull()).maxOrNull()
            ?: return Long.MAX_VALUE
        return ChronoUnit.DAYS.between(last, today)
    }

    /** One line for TalkBack and the card subtitle, e.g. "Lush, thriving". */
    fun describe(state: FernState): String =
        if (state.stage == FernStage.SPORE) "${state.stage.label}, ready to sprout"
        else "${state.stage.label}, ${state.mood.label}"
}
