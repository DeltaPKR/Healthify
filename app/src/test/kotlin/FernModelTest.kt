package com.healthify.app.fern

import com.healthify.app.streak.StreakHistory
import com.healthify.app.streak.StreakMath
import com.healthify.app.streak.StreakState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.abs

class FernModelTest {

    private val today = LocalDate.of(2026, 11, 10)
    private fun d(offset: Int): LocalDate = today.plusDays(offset.toLong())
    private fun days(range: IntRange) = range.map { d(it) }.toSet()

    private fun streak(checkIns: Set<LocalDate>, grace: Boolean = false): StreakState =
        StreakMath.replay(StreakHistory(checkIns), today, grace)

    private fun input(
        checkIns: Set<LocalDate>,
        hour: Int = 10,
        grace: Boolean = false,
        workouts: Int = 0,
        healthy: Int = 0,
        appearance: Appearance = Appearance(),
    ): FernInput {
        val s = streak(checkIns, grace)
        val sorted = checkIns.filter { !it.isAfter(today) }.sorted()
        return FernInput(
            totalCheckIns = sorted.size,
            checkInsLast28 = sorted.count { !it.isBefore(today.minusDays(27)) },
            streak = s,
            today = today,
            hour = hour,
            previousCheckIn = sorted.lastOrNull { it.isBefore(today) },
            firstCheckIn = sorted.firstOrNull(),
            progress = FernProgress(sorted.size, s.longest, workouts, healthy),
            appearance = appearance,
        )
    }

    @Test fun stagesFollowLifetimeCheckIns() {
        assertEquals(FernStage.SPORE, FernStage.of(0))
        assertEquals(FernStage.SPROUT, FernStage.of(1))
        assertEquals(FernStage.SPROUT, FernStage.of(2))
        assertEquals(FernStage.SEEDLING, FernStage.of(3))
        assertEquals(FernStage.YOUNG, FernStage.of(7))
        assertEquals(FernStage.LEAFY, FernStage.of(14))
        assertEquals(FernStage.LUSH, FernStage.of(30))
        assertEquals(FernStage.GRAND, FernStage.of(60))
        assertEquals(FernStage.MAJESTIC, FernStage.of(100))
        assertEquals(FernStage.ANCIENT, FernStage.of(200))
        assertEquals(FernStage.EVERGREEN, FernStage.of(365))
        assertEquals(FernStage.EVERGREEN, FernStage.of(5000))
    }

    @Test fun describeReadsRightAtAnyHour() {
        assertEquals("Spore, ready to sprout", FernModel.describe(FernModel.state(input(emptySet()))))
        assertEquals("Seedling, thirsty", FernModel.describe(FernModel.state(input(days(-3..-1), hour = 21))))
        assertEquals("Seedling, thriving", FernModel.describe(FernModel.state(input(days(-2..0)))))
    }

    @Test fun missedDaysDroopButNeverShrink() {
        val before = FernModel.state(input(days(-20..-1)))
        val after = FernModel.state(input(days(-20..-10)))
        assertEquals(FernStage.of(20), before.stage)
        assertEquals(FernStage.of(11), after.stage)
        assertTrue(after.vigor < before.vigor)
        // Same check-in count, gone for a week: same size, lower vigor.
        val gone = FernModel.state(input(days(-27..-8)))
        assertEquals(before.stage, gone.stage)
        assertEquals(FernMood.RESTING, gone.mood)
    }

    @Test fun vigorTable() {
        assertEquals(1f, FernModel.state(input(days(-3..0))).vigor)
        assertEquals(FernMood.THRIVING, FernModel.state(input(days(-3..0))).mood)
        assertEquals(0.9f, FernModel.state(input(days(-3..-1), hour = 9)).vigor)
        assertEquals(0.82f, FernModel.state(input(days(-3..-1), hour = 19)).vigor)
        assertEquals(0.7f, FernModel.state(input(days(-5..-2), grace = true)).vigor)
        assertEquals(0.55f, FernModel.state(input(days(-6..-3))).vigor)
        assertEquals(0.45f, FernModel.state(input(days(-9..-5))).vigor)
        assertEquals(0.35f, FernModel.state(input(days(-20..-10))).vigor)
    }

    @Test fun aFreezeCoveredDayCountsAsCoveredAndFrosts() {
        // 7 days earns a freeze; yesterday missed after noon is bridged.
        val s = FernModel.state(input(days(-8..-2), hour = 14))
        assertTrue(s.frost)
        assertEquals(0.9f, s.vigor)
        val done = FernModel.state(input(days(-8..-2) + d(0)))
        assertFalse(done.frost)
    }

    @Test fun revivesAfterThreeDaysAway() {
        assertTrue(FernModel.state(input(days(-10..-4) + d(0))).reviving)
        assertTrue(FernModel.state(input(days(-10..-3) + d(0))).reviving)
        assertFalse(FernModel.state(input(days(-10..-2) + d(0))).reviving)
        assertFalse(FernModel.state(input(days(-10..-4))).reviving)
    }

    @Test fun growsWhenTodayCrossesAStage() {
        assertTrue(FernModel.state(input(days(-6..0))).growing)       // 7th check-in → Young
        assertFalse(FernModel.state(input(days(-7..0))).growing)      // 8th
        assertFalse(FernModel.state(input(days(-7..-1))).growing)     // not today
    }

    @Test fun lockedSpeciesFallsBackToBoston() {
        val locked = FernModel.state(input(days(-2..0), appearance = Appearance(species = "tree")))
        assertEquals(FernSpecies.BOSTON, locked.species)
        val ok = FernModel.state(input(days(-6..0), appearance = Appearance(species = "maidenhair")))
        assertEquals(FernSpecies.MAIDENHAIR, ok.species)
        val junk = FernModel.state(input(days(-2..0), appearance = Appearance(species = "nope")))
        assertEquals(FernSpecies.BOSTON, junk.species)
    }

    @Test fun potsAreEarnedByWhatTheAppAsksFor() {
        fun pots(habits: Int = 0, notes: Int = 0, workouts: Int = 0, nights: Int = 0) =
            FernPot.unlocked(FernProgress(0, 0, workouts, 0, habitDays = habits, notes = notes, goalNights = nights))
        assertEquals(setOf(FernPot.CLASSIC), pots())
        assertEquals(setOf(FernPot.CLASSIC), pots(habits = 29, notes = 9, workouts = 24, nights = 13))
        assertEquals(FernPot.entries.toSet(), pots(habits = 30, notes = 10, workouts = 25, nights = 14))
        assertEquals(setOf(FernPot.CLASSIC, FernPot.MOON), pots(nights = 14))
    }

    @Test fun aLockedOrUnknownPotFallsBackToGlass() {
        val locked = FernModel.state(input(days(-2..0), appearance = Appearance(pot = "moon")))
        assertEquals(FernPot.CLASSIC, locked.pot)
        val junk = FernModel.state(input(days(-2..0), appearance = Appearance(pot = "gold")))
        assertEquals(FernPot.CLASSIC, junk.pot)
        assertEquals(setOf(FernPot.CLASSIC), junk.pots)
    }

    @Test fun potKeysStayStable() {
        // Stored in users.appearance: renaming one would reset someone's pot.
        assertEquals(listOf("classic", "terracotta", "stoneware", "mossy", "moon"), FernPot.entries.map { it.key })
        assertEquals(Appearance.DEFAULT_POT, FernPot.CLASSIC.key)
    }

    @Test fun speciesUnlockThresholds() {
        fun unlocked(total: Int = 0, longest: Int = 0, workouts: Int = 0, healthy: Int = 0) =
            FernSpecies.unlocked(FernProgress(total, longest, workouts, healthy))
        assertEquals(setOf(FernSpecies.BOSTON), unlocked())
        assertTrue(FernSpecies.MAIDENHAIR in unlocked(longest = 7))
        assertFalse(FernSpecies.MAIDENHAIR in unlocked(longest = 6))
        assertTrue(FernSpecies.BIRDS_NEST in unlocked(total = 30))
        assertTrue(FernSpecies.LADY in unlocked(longest = 21))
        assertTrue(FernSpecies.STAGHORN in unlocked(workouts = 10))
        assertTrue(FernSpecies.PAINTED in unlocked(healthy = 20))
        assertTrue(FernSpecies.SILVER in unlocked(longest = 60))
        assertTrue(FernSpecies.TREE in unlocked(total = 365))
        assertTrue(FernSpecies.TREE in unlocked(longest = 100))
        assertFalse(FernSpecies.TREE in unlocked(total = 364, longest = 99))
    }

    @Test fun nextUnlockIsTheFirstLockedInOrder() {
        assertEquals(FernSpecies.MAIDENHAIR, FernModel.state(input(days(-2..0))).nextUnlock)
        assertEquals(FernSpecies.BIRDS_NEST, FernModel.state(input(days(-6..0))).nextUnlock)
    }

    @Test fun fullnessStaysInBounds() {
        assertEquals(0.8f, FernModel.state(input(emptySet())).fullness)
        assertEquals(1f, FernModel.state(input(days(-27..0))).fullness)
        assertEquals(1f, FernModel.state(input(days(-60..0))).fullness)
        val half = FernModel.state(input(days(-13..0))).fullness
        assertEquals(0.9f, half, 0.001f)
    }

    @Test fun seedPrefersAppearanceThenFirstCheckIn() {
        assertEquals(42L, FernModel.state(input(days(-2..0), appearance = Appearance(seed = 42L))).seed)
        assertEquals(d(-2).toEpochDay(), FernModel.state(input(days(-2..0))).seed)
        assertEquals(1L, FernModel.state(input(emptySet())).seed)
    }

    @Test fun toNextStage() {
        assertEquals(2, FernModel.state(input(days(-4..0))).toNextStage)   // 5 → Young at 7
        assertEquals(0, FernModel.state(input(days(-400..0))).toNextStage)
    }
}

class FernSkeletonTest {

    private fun shape(
        species: FernSpecies = FernSpecies.BOSTON,
        stage: FernStage = FernStage.LUSH,
        vigor: Float = 1f,
        seed: Long = 7L,
    ) = FernShape(species, stage, fullness = 1f, vigor = vigor, seed = seed)

    @Test fun deterministic() {
        assertEquals(FernSkeletons.build(shape()), FernSkeletons.build(shape()))
    }

    @Test fun seedMakesEachFernUnique() {
        assertNotEquals(FernSkeletons.build(shape(seed = 1L)), FernSkeletons.build(shape(seed = 2L)))
    }

    @Test fun frondCountMatchesStage() {
        FernStage.entries.forEach { stage ->
            assertEquals(stage.fronds, FernSkeletons.build(shape(stage = stage)).fronds.size)
        }
        assertEquals(3, FernSkeletons.build(shape(FernSpecies.BIRDS_NEST, FernStage.SPROUT)).fronds.size)
        assertTrue(FernSkeletons.build(shape(stage = FernStage.SPORE)).fronds.isEmpty())
    }

    @Test fun strapWidthIsFiniteAndNeverNegative() {
        for (species in listOf(FernSpecies.BIRDS_NEST, FernSpecies.STAGHORN)) for (forked in listOf(false, true)) {
            (0..200).forEach { i ->
                val w = FernSkeletons.strapProfile(i / 200f, species, forked)
                assertTrue("$species forked=$forked t=${i / 200f}: $w", w.isFinite() && w >= 0f)
            }
        }
    }

    @Test fun lowerVigorBendsTipsFurther() {
        fun meanTipBend(vigor: Float) = FernSkeletons.build(shape(vigor = vigor)).fronds.map { f ->
            abs(FernSkeletons.headingAt(f.base, f.c1, f.c2, f.tip, 1f))
        }.average()
        val tall = meanTipBend(1f)
        val tired = meanTipBend(0.7f)
        val resting = meanTipBend(0.35f)
        assertTrue("$tall < $tired", tall < tired)
        assertTrue("$tired < $resting", tired < resting)
    }

    @Test fun everythingIsFiniteAndInsideTheBox() {
        for (species in FernSpecies.entries) for (stage in FernStage.entries) for (vigor in listOf(1f, 0.6f, 0.35f)) {
            val s = FernSkeletons.build(shape(species, stage, vigor, seed = stage.ordinal * 31L + 5))
            val pts = mutableListOf(s.crown)
            fun collect(f: Frond) {
                pts += listOf(f.base, f.c1, f.c2, f.tip)
                f.leaflets.forEach { pts += it.at + FernSkeletons.dir(it.heading) * it.length }
                f.forks.forEach(::collect)
            }
            s.fronds.forEach(::collect)
            pts.forEach { p ->
                assertTrue("$species $stage $vigor $p", p.x.isFinite() && p.y.isFinite())
                assertTrue("$species $stage $vigor $p", p.x in 0f..1f && p.y in 0f..1f)
            }
        }
    }

    @Test fun birdsNestHasStrapsNotLeaflets() {
        val s = FernSkeletons.build(shape(FernSpecies.BIRDS_NEST))
        assertTrue(s.fronds.all { it.leaflets.isEmpty() && it.blade > 0f })
    }

    @Test fun staghornForks() {
        val s = FernSkeletons.build(shape(FernSpecies.STAGHORN))
        assertTrue(s.fronds.all { it.forks.size == 2 && it.forks.all { b -> b.forks.isEmpty() } })
    }

    @Test fun treeFernHasATrunk() {
        val s = FernSkeletons.build(shape(FernSpecies.TREE))
        assertTrue(s.hasTrunk)
        assertTrue(s.crown.y < FernSkeletons.BASE.y)
        assertFalse(FernSkeletons.build(shape(FernSpecies.TREE, FernStage.SPORE)).hasTrunk)
    }
}

class AppearanceTest {

    @Test fun roundTrip() {
        val a = Appearance(species = "maidenhair", pot = "terracotta", seed = 123456789L)
        assertEquals(a, Appearance.parse(a.toJson()))
    }

    @Test fun anythingUnreadableGivesDefaults() {
        assertEquals(Appearance(), Appearance.parse(null))
        assertEquals(Appearance(), Appearance.parse(""))
        assertEquals(Appearance(), Appearance.parse("not json"))
        assertEquals(Appearance(), Appearance.parse("[]"))
        assertEquals(Appearance(seed = 5L), Appearance.parse("""{"seed":5}"""))
        assertEquals(Appearance(), Appearance.parse("""{"species":"","pot":""}"""))
    }
}
