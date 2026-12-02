package com.healthify.app.nav

import org.junit.Assert.assertEquals
import org.junit.Test

class DeepLinksTest {

    @Test fun everyDestinationRoundTripsByName() {
        Dest.entries.forEach { assertEquals(it, Dest.of(it.name)) }
    }

    @Test fun unknownOrMissingGoesHome() {
        assertEquals(Dest.HOME, Dest.of(null))
        assertEquals(Dest.HOME, Dest.of(""))
        assertEquals(Dest.HOME, Dest.of("check_in"))
        assertEquals(Dest.HOME, Dest.of("DELETE_EVERYTHING"))
    }

    @Test fun shortcutsUseKnownDestinations() {
        // The names res/xml/shortcuts.xml passes as the "dest" extra.
        listOf("CHECK_IN", "MEAL_ADD", "WORKOUT_START").forEach {
            assertEquals(it, Dest.of(it).name)
        }
    }

    @Test fun oldDestinationsKeepTheirPlace() {
        // Request codes of posted notifications and pinned shortcuts come from the order.
        assertEquals(
            listOf("HOME", "CHECK_IN", "CHECK_IN_YESTERDAY", "FOOD", "MOVE", "INSIGHTS", "REMINDERS", "WATER_ADD", "WORKOUT_START"),
            Dest.entries.map { it.name }.take(9)
        )
    }
}
