package com.healthify.app.notifications

import android.content.Context
import com.healthify.app.data.db.ReminderEntity
import com.healthify.app.data.db.ReminderKind
import com.healthify.app.data.repository.AppRepository
import kotlinx.coroutines.flow.first

/** What onboarding asked about reminders. */
data class ReminderChoices(
    val checkInHour: Int,
    val checkInMinute: Int,
    val water: Boolean,
    val movement: Boolean,
    val windDown: Boolean,
)

/**
 * Turns onboarding's answers into reminder rows. Re-running onboarding
 * updates the check-in reminder in place (same row, same kind) and only
 * adds the other sets when the user has none of that type yet.
 */
object ReminderSetup {
    const val CHECKIN_LABEL = "Daily Check-in"
    const val DEFAULT_CHECKIN_HOUR = 20
    private const val EVERY_DAY = "1,2,3,4,5,6,7"
    private val WATER_HOURS = listOf(9, 11, 13, 15, 17)

    /** Rows to save (new ones have id 0). Pure. */
    fun plan(choices: ReminderChoices, existing: List<ReminderEntity>): List<ReminderEntity> {
        val out = mutableListOf<ReminderEntity>()
        val checkIn = existing.firstOrNull { it.kind == ReminderKind.CHECKIN }
        out += (checkIn ?: ReminderEntity(
            label = CHECKIN_LABEL, emoji = "❤️", category = "wellness", kind = ReminderKind.CHECKIN,
            repeatDays = EVERY_DAY,
        )).copy(hourOfDay = choices.checkInHour, minute = choices.checkInMinute, enabled = true)

        if (choices.water && existing.none { it.category == "water" }) {
            WATER_HOURS.forEach { h ->
                out += ReminderEntity(label = "Drink Water", emoji = "💧", hourOfDay = h, minute = 0,
                    category = "water", repeatDays = EVERY_DAY)
            }
        }
        if (choices.movement && existing.none { it.category == "movement" }) {
            out += ReminderEntity(label = "Morning Walk", emoji = "🚶", hourOfDay = 7, minute = 30,
                category = "movement", repeatDays = "1,2,3,4,5")
        }
        if (choices.windDown && existing.none { it.kind.isEmpty() && it.label == "Wind Down" }) {
            out += ReminderEntity(label = "Wind Down", emoji = "🌙", hourOfDay = 22, minute = 0,
                category = "wellness", repeatDays = EVERY_DAY)
        }
        return out
    }

    /** Saves [plan]'s rows and arms their alarms. */
    suspend fun apply(context: Context, repo: AppRepository, choices: ReminderChoices) {
        plan(choices, repo.getAllReminders().first()).forEach { r ->
            if (r.id != 0) NotificationScheduler.cancel(context, r)
            val id = repo.saveReminder(r).toInt()
            val saved = if (r.id == 0) r.copy(id = id) else r
            if (saved.enabled) NotificationScheduler.schedule(context, saved)
        }
    }
}
