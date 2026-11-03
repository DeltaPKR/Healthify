package com.healthify.app.time

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The single answer to "which day is it?" for logs, check-ins, steps and
 * streaks: the [WellnessDay] that contains now (04:00 rollover). The only
 * place that reads the system clock and zone; everything else asks here.
 */
object DayClock {
    private val ISO: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    /**
     * Debug builds only: shifts "now" for time-travel QA (Profile → Debug).
     * Release builds never set it.
     */
    @Volatile var testOffsetMs: Long = 0L

    fun now(): Instant = Instant.now().plusMillis(testOffsetMs)
    fun zone(): ZoneId = ZoneId.systemDefault()
    fun localTime(): LocalTime = now().atZone(zone()).toLocalTime()

    fun today(): LocalDate = WellnessDay.dayOf(now(), zone())
    fun todayIso(): String = iso(today())
    fun iso(date: LocalDate): String = date.format(ISO)

    /** True while yesterday can still be checked in (see [WellnessDay.graceOpen]). */
    fun graceOpen(): Boolean = WellnessDay.graceOpen(today(), zone(), now())

    /** Emits today's ISO date now and again whenever the day rolls over. */
    fun todayIsoFlow(): Flow<String> = flow {
        while (true) {
            emit(todayIso())
            delay(30_000L)
        }
    }.distinctUntilChanged()

    fun phase(): DayPhase = DayPhase(today(), graceOpen(), localTime().hour >= EVENING_HOUR)

    /** [phase], re-emitted when it changes: at 04:00, noon and 18:00. */
    fun phaseFlow(): Flow<DayPhase> = flow {
        while (true) {
            emit(phase())
            delay(30_000L)
        }
    }.distinctUntilChanged()

    const val EVENING_HOUR = 18
}

/** The parts of "now" that change what the streak and fern show. */
data class DayPhase(val today: LocalDate, val graceOpen: Boolean, val evening: Boolean)
