package com.healthify.app.notifications

import com.healthify.app.data.db.ReminderEntity
import com.healthify.app.data.db.ReminderKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderSetupTest {

    private fun choices(water: Boolean = false, movement: Boolean = false, windDown: Boolean = false) =
        ReminderChoices(checkInHour = 20, checkInMinute = 30, water = water, movement = movement, windDown = windDown)

    @Test fun freshInstallGetsJustTheCheckIn() {
        val plan = ReminderSetup.plan(choices(), emptyList())
        assertEquals(1, plan.size)
        val ci = plan.single()
        assertEquals(ReminderKind.CHECKIN, ci.kind)
        assertEquals(0, ci.id)
        assertEquals(20, ci.hourOfDay)
        assertEquals(30, ci.minute)
        assertTrue(ci.enabled)
    }

    @Test fun focusPresetsAddTheirReminders() {
        val plan = ReminderSetup.plan(choices(water = true, movement = true, windDown = true), emptyList())
        assertEquals(5, plan.count { it.category == "water" })
        assertEquals(1, plan.count { it.category == "movement" })
        assertEquals(1, plan.count { it.label == "Wind Down" })
    }

    @Test fun redoingOnboardingUpdatesTheCheckInInPlace() {
        val existing = listOf(
            ReminderEntity(id = 7, label = "Daily Check-in", hourOfDay = 18, kind = ReminderKind.CHECKIN,
                repeatDays = "1,2,3,4,5", enabled = false),
        )
        val ci = ReminderSetup.plan(choices(), existing).single()
        assertEquals(7, ci.id)
        assertEquals(20, ci.hourOfDay)
        assertEquals("1,2,3,4,5", ci.repeatDays)
        assertTrue(ci.enabled)
    }

    @Test fun neverDuplicatesASetTheUserAlreadyHas() {
        val existing = listOf(
            ReminderEntity(id = 1, label = "Water", category = "water"),
            ReminderEntity(id = 2, label = "Stretch", category = "movement"),
            ReminderEntity(id = 3, label = "Wind Down", category = "wellness"),
            ReminderEntity(id = 4, label = "Daily Check-in", kind = ReminderKind.CHECKIN),
        )
        val plan = ReminderSetup.plan(choices(water = true, movement = true, windDown = true), existing)
        assertEquals(listOf(4), plan.map { it.id })
    }
}
