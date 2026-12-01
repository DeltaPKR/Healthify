package com.healthify.app.notifications

import com.healthify.app.data.db.ReminderEntity
import com.healthify.app.data.db.ReminderKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ReminderTimesTest {

    private fun hm(h: Int, m: Int = 0) = h * 60 + m

    @Test fun everyTwoHoursThroughTheDay() {
        assertEquals(listOf(9, 11, 13, 15, 17).map { hm(it) }, ReminderTimes.every(hm(9), hm(17), 120))
        assertEquals(listOf(hm(9), hm(10, 30), hm(12)), ReminderTimes.every(hm(9), hm(12, 45), 90))
    }

    @Test fun neverEmptyNeverMoreThanTwelve() {
        assertEquals(listOf(hm(9)), ReminderTimes.every(hm(9), hm(9), 60))
        assertEquals(listOf(hm(20)), ReminderTimes.every(hm(20), hm(8), 60))
        assertEquals(listOf(hm(9)), ReminderTimes.every(hm(9), hm(17), 0))
        assertEquals(ReminderTimes.MAX, ReminderTimes.every(0, hm(23, 59), 30).size)
    }

    @Test fun expandMakesOneRowPerTime() {
        val rows = ReminderTimes.expand(
            ReminderEntity(id = 5, label = "Drink Water", emoji = "💧", category = "water"), listOf(hm(9), hm(10, 30))
        )
        assertEquals(listOf(9 to 0, 10 to 30), rows.map { it.hourOfDay to it.minute })
        assertTrue(rows.all { it.id == 0 && it.label == "Drink Water" && it.category == "water" })
    }

    @Test fun stepLabels() {
        assertEquals("30 min", ReminderTimes.stepLabel(30))
        assertEquals("1 h", ReminderTimes.stepLabel(60))
        assertEquals("1½ h", ReminderTimes.stepLabel(90))
        assertEquals("15 min", ReminderTimes.stepLabel(15))
    }

    @Test fun alikeRemindersAreShownAsOne() {
        fun water(id: Int, h: Int, label: String = "Drink Water", days: String = "1,2,3,4,5,6,7") =
            ReminderEntity(id = id, label = label, emoji = "💧", category = "water", hourOfDay = h, repeatDays = days)
        val groups = ReminderGroup.of(
            listOf(
                water(3, 13), water(1, 9), water(2, 11, label = "drink water "),
                water(4, 10, days = "1,2,3"),
                ReminderEntity(id = 5, label = "Vitamins", emoji = "💊", category = "meds", hourOfDay = 8),
            )
        )
        assertEquals(listOf(listOf(5), listOf(1, 2, 3), listOf(4)), groups.map { g -> g.reminders.map { it.id } })
        assertFalse(groups.first().isSet)
        assertTrue(groups[1].isSet)
    }

    @Test fun remindersTheAppManagesAreNeverGrouped() {
        val groups = ReminderGroup.of(
            listOf(
                ReminderEntity(id = 1, label = "Daily Check-in", kind = ReminderKind.CHECKIN),
                ReminderEntity(id = 2, label = "Daily Check-in"),
                ReminderEntity(id = 3, label = "Read", kind = "habit:a"),
                ReminderEntity(id = 4, label = "Read", kind = "habit:b"),
            )
        )
        assertEquals(4, groups.size)
    }

    @Test fun aSetIsOnWhileAnyOfItIs() {
        fun r(id: Int, on: Boolean) = ReminderEntity(id = id, label = "Water", hourOfDay = id, enabled = on)
        assertTrue(ReminderGroup.of(listOf(r(1, false), r(2, true))).single().anyEnabled)
        assertFalse(ReminderGroup.of(listOf(r(1, false), r(2, false))).single().anyEnabled)
    }

    @Test fun aPauseEndsWithAWellnessDay() {
        val zone = ZoneId.of("Europe/Berlin")
        fun at(d: Int, h: Int) = LocalDateTime.of(2026, 12, d, h, 0).atZone(zone).toInstant()
        assertEquals(at(2, 4), ReminderPause.Length.TODAY.end(at(1, 15), zone))
        // 01:00 still belongs to the day before: "rest of today" ends at 04:00.
        assertEquals(at(2, 4), ReminderPause.Length.TODAY.end(at(2, 1), zone))
        assertEquals(at(4, 4), ReminderPause.Length.THREE_DAYS.end(at(1, 15), zone))
        assertEquals(at(8, 4), ReminderPause.Length.WEEK.end(at(1, 15), zone))
    }

    @Test fun waterRemindersShareOneNotification() {
        val water = ReminderEntity(id = 3, category = "water")
        assertEquals(NotificationScheduler.WATER_NOTIF_ID, NotificationScheduler.notifId(water))
        assertEquals(NotificationScheduler.notifId(water), NotificationScheduler.notifId(water.copy(id = 4)))
        assertEquals(7, NotificationScheduler.notifId(ReminderEntity(id = 7, category = "meds")))
        // A habit that happens to be filed under water keeps its own.
        assertEquals(8, NotificationScheduler.notifId(ReminderEntity(id = 8, category = "water", kind = "habit:x")))
    }

    @Test fun theTitleIsTheRemindersOwnName() {
        assertEquals("💊 Vitamin D", NotificationScheduler.title(ReminderEntity(label = "Vitamin D", emoji = "💊", category = "meds")))
        assertEquals("It's time.", NotificationScheduler.text(ReminderEntity(label = "Vitamin D", category = "meds")))
        // Wind Down is a wellness reminder too, and not a check-in.
        assertEquals("A moment for yourself.", NotificationScheduler.text(ReminderEntity(label = "Wind Down", category = "wellness")))
        assertTrue("check-in" in NotificationScheduler.text(ReminderEntity(label = "Daily Check-in", category = "wellness", kind = ReminderKind.CHECKIN)))
    }

    @Test fun theCheckInCanWaitLonger() {
        assertEquals(60, ReminderActionReceiver.snoozeMinutes(ReminderEntity(kind = ReminderKind.CHECKIN)))
        assertEquals(15, ReminderActionReceiver.snoozeMinutes(ReminderEntity(category = "meds")))
    }
}
