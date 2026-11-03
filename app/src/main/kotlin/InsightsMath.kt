package com.healthify.app.insights

import com.healthify.app.data.db.CheckInEntity
import java.time.LocalDate

/** Averages over one date window; null where the window has no data for it. */
data class WindowStats(
    val count: Int,
    val avgScore: Float?,
    /** Over days with steps recorded; a day with no step source isn't a 0. */
    val avgSteps: Int?,
    val avgWater: Double?,
    /** Over days with sleep recorded. */
    val avgSleep: Double?,
)

/**
 * Insights' numbers over real date windows ("last 7 days"), not "the last
 * 7 check-ins" however far apart they were. Pure.
 */
object InsightsMath {

    /** Check-ins dated [from]..[to], inclusive. */
    fun window(all: List<CheckInEntity>, from: LocalDate, to: LocalDate): List<CheckInEntity> {
        val lo = from.toString()
        val hi = to.toString()
        return all.filter { it.date in lo..hi }
    }

    fun stats(rows: List<CheckInEntity>): WindowStats {
        val steps = rows.map { it.steps }.filter { it > 0 }
        val sleep = rows.map { it.sleepHours }.filter { it > 0f }
        return WindowStats(
            count    = rows.size,
            avgScore = rows.takeIf { it.isNotEmpty() }?.map { it.wellnessScore }?.average()?.toFloat(),
            avgSteps = steps.takeIf { it.isNotEmpty() }?.average()?.toInt(),
            avgWater = rows.takeIf { it.isNotEmpty() }?.map { it.waterGlasses }?.average(),
            avgSleep = sleep.takeIf { it.isNotEmpty() }?.map { it.toDouble() }?.average(),
        )
    }
}
