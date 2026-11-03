package com.healthify.app.health

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.healthify.app.time.DayClock
import com.healthify.app.time.WellnessDay
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Steps and sleep for one wellness day. A value is "known" only when Health
 * Connect actually returned data for it; zero with no source behind it is
 * unknown, so the app never scolds someone for sleep it can't see.
 */
data class HealthData(
    val stepsToday: Int = 0,
    val sleepLastNightHours: Float = 0f,
    val isAvailable: Boolean = false,
    val stepsKnown: Boolean = false,
    val sleepKnown: Boolean = false,
)

/**
 * One metric per Health Connect read permission the app declares.
 *
 * This is the single source of truth for the permission rationale: the
 * pre-permission screen renders it, and the Play Console Health Apps
 * Declaration copy in `docs/PLAY_CONSOLE.md` is kept in sync with it.
 * Adding an entry here without a screen that renders the value is what
 * gets an app rejected for "Excessive data access for declared feature".
 */
data class HealthPermissionRationale(
    val emoji: String,
    val dataType: String,
    /** Where the value is shown, and what it is used for. */
    val purpose: String
)

class HealthConnectManager(private val context: Context) {

    // Cached once available. Until then every access re-checks, so a user
    // who installs or updates Health Connect mid-session can use it
    // without restarting the app.
    @Volatile private var cachedClient: HealthConnectClient? = null
    private val client: HealthConnectClient?
        get() = cachedClient ?: try {
            if (sdkStatus() == HealthConnectClient.SDK_AVAILABLE)
                HealthConnectClient.getOrCreate(context).also { cachedClient = it }
            else null
        } catch (e: Exception) { null }

    val isAvailable: Boolean get() = client != null

    /** [HealthConnectClient.getSdkStatus], or unavailable if even that fails. */
    fun sdkStatus(): Int = try {
        HealthConnectClient.getSdkStatus(context)
    } catch (e: Exception) { HealthConnectClient.SDK_UNAVAILABLE }

    /**
     * Health Connect is missing or out of date but can be installed from
     * Google Play (Android 13 and lower).
     */
    val canInstall: Boolean
        get() = sdkStatus() == HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED

    /**
     * MINIMUM SCOPE — read-only, exactly the two data types the dashboard
     * renders. Every entry here has a matching read function below, a
     * matching card on the dashboard, and a matching entry in
     * [permissionRationales]. Keep those four in lockstep.
     *
     * The one write permission (exercise, 1.4.1) is not part of this set:
     * it's requested on its own from Move settings ([WorkoutHealthSync]),
     * so the Home connect card still only asks for steps and sleep.
     *
     * Heart rate, distance and active calories were declared in the
     * manifest up to 1.0.14 without ever being read; they were removed in
     * 1.0.15 to satisfy the Health Connect "Minimum Scope" requirement.
     */
    val requiredPermissions = setOf(
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getReadPermission(SleepSessionRecord::class),
    )

    /** User-facing explanation shown before the system permission sheet. */
    val permissionRationales = listOf(
        HealthPermissionRationale(
            emoji    = "👟",
            dataType = "Steps",
            purpose  = "Shows today's step count on your dashboard against your " +
                       "daily step goal, and feeds your daily wellness score."
        ),
        HealthPermissionRationale(
            emoji    = "😴",
            dataType = "Sleep",
            purpose  = "Shows how long you slept last night on your dashboard, " +
                       "and feeds the same daily wellness score."
        ),
    )

    suspend fun hasAllPermissions(): Boolean = grantedPermissions().containsAll(requiredPermissions)

    /** Every Health Connect permission granted to the app; empty if unavailable. */
    suspend fun grantedPermissions(): Set<String> {
        val c = client ?: return emptySet()
        return try {
            c.permissionController.getGrantedPermissions().also { Log.d(TAG, "granted permissions: $it") }
        } catch (e: Exception) {
            Log.e(TAG, "getGrantedPermissions failed", e)
            emptySet()
        }
    }

    /**
     * Writes [records], replacing earlier copies with the same client
     * record id and a lower version. Throws on failure so the caller can
     * retry later.
     */
    suspend fun insert(records: List<Record>) {
        val c = checkNotNull(client) { "Health Connect unavailable" }
        c.insertRecords(records)
    }

    /** Deletes the app's exercise session written with [clientRecordId]. Throws on failure. */
    suspend fun deleteExerciseSession(clientRecordId: String) {
        val c = checkNotNull(client) { "Health Connect unavailable" }
        c.deleteRecords(ExerciseSessionRecord::class, recordIdsList = emptyList(), clientRecordIdsList = listOf(clientRecordId))
    }

    companion object { private const val TAG = "HealthConnect" }

    /**
     * Steps for wellness [day] ([WellnessDay.stepsWindow]: 04:00 → 04:00, or
     * → now while it runs). Aggregated, so a phone and a watch counting the
     * same walk aren't added twice. Null when unreadable (no permission,
     * no client, error).
     */
    private suspend fun readSteps(day: LocalDate): Long? {
        val c = client ?: return null
        val (start, end) = WellnessDay.stepsWindow(day, DayClock.zone(), DayClock.now())
        if (!end.isAfter(start)) return 0L
        return try {
            val result = c.aggregate(
                AggregateRequest(
                    metrics         = setOf(StepsRecord.COUNT_TOTAL),
                    timeRangeFilter = TimeRangeFilter.between(start, end)
                )
            )
            (result[StepsRecord.COUNT_TOTAL] ?: 0L)
                .also { Log.d(TAG, "readSteps($day): $it ($start → $end)") }
        } catch (e: Exception) {
            Log.e(TAG, "readSteps failed", e)
            null
        }
    }

    /**
     * Sleep for wellness [day]: the night before it
     * ([WellnessDay.sleepWindow]: previous 18:00 → 18:00). Covers standard
     * sleepers, late risers and night-shift workers whose main session ends
     * in the afternoon. Sessions are clipped to the window and summed. Null
     * when unreadable; zero when readable but nothing was recorded.
     */
    private suspend fun readSleep(day: LocalDate): Float? {
        val c = client ?: return null
        val (start, end) = WellnessDay.sleepWindow(day, DayClock.zone(), DayClock.now())
        if (!end.isAfter(start)) return 0f
        return try {
            val request = ReadRecordsRequest(
                recordType      = SleepSessionRecord::class,
                timeRangeFilter = TimeRangeFilter.between(start, end)
            )
            val totalMillis = c.readRecords(request).records.sumOf { rec ->
                val s = if (rec.startTime.isBefore(start)) start else rec.startTime
                val e = if (rec.endTime.isAfter(end)) end else rec.endTime
                maxOf(0L, ChronoUnit.MILLIS.between(s, e))
            }
            Log.d(TAG, "readSleep($day): ${totalMillis / 3_600_000f}h ($start → $end)")
            totalMillis / 3_600_000f
        } catch (e: Exception) {
            Log.e(TAG, "readSleep failed", e)
            null
        }
    }

    /**
     * Steps and sleep for wellness [day] in one call. On-demand only — the
     * app never polls Health Connect in the background.
     */
    suspend fun readFor(day: LocalDate): HealthData {
        if (!isAvailable) return HealthData(isAvailable = false)
        val steps = readSteps(day)
        val sleep = readSleep(day)
        return HealthData(
            stepsToday          = (steps ?: 0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            sleepLastNightHours = sleep ?: 0f,
            isAvailable         = true,
            stepsKnown          = (steps ?: 0L) > 0L,
            sleepKnown          = (sleep ?: 0f) > 0f,
        )
    }

    /** [readFor] today. */
    suspend fun readAll(): HealthData = readFor(DayClock.today())
}
