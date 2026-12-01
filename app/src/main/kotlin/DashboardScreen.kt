@file:OptIn(ExperimentalTextApi::class)

package com.healthify.app.ui.dashboard

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import com.healthify.app.data.db.CheckInEntity
import com.healthify.app.data.db.MealEntryEntity
import com.healthify.app.data.db.UserEntity
import com.healthify.app.data.db.WorkoutSessionEntity
import com.healthify.app.data.repository.AppRepository
import com.healthify.app.data.repository.LogRepository
import com.healthify.app.firebase.FirebaseSync
import com.healthify.app.health.HealthConnectManager
import com.healthify.app.logs.ActivityType
import com.healthify.app.logs.LogSource
import com.healthify.app.logs.MealQuality
import com.healthify.app.logs.MealType
import com.healthify.app.nutrition.totals
import com.healthify.app.fern.Appearance
import com.healthify.app.fern.FernSpecies
import com.healthify.app.focus.FocusArea
import com.healthify.app.score.HealthScore
import com.healthify.app.sound.Sounds
import com.healthify.app.streak.StreakRepository
import com.healthify.app.streak.StreakSnapshot
import com.healthify.app.time.DayClock
import com.healthify.app.tips.TipInput
import com.healthify.app.tips.Tips
import com.healthify.app.ui.fern.FernCard
import com.healthify.app.ui.fern.FernIntroDialog
import com.healthify.app.ui.fern.FernSheet
import com.healthify.app.ui.logs.ActivityLogDialog
import com.healthify.app.ui.logs.MealLogDialog
import com.healthify.app.ui.profile.UnitsReviewCard
import com.healthify.app.ui.theme.*
import com.healthify.app.units.UnitsReview
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

// ═══════════════════════════════════════════════════════════════════════════
// VIEW MODEL
// ═══════════════════════════════════════════════════════════════════════════

data class DashboardUiState(
    val user: UserEntity?   = null,
    /** Today's check-in (wellness day) — feeds the rings and the score. */
    val todayCheckIn: CheckInEntity? = null,
    val waterToday: Int     = 0,
    val mealsToday: List<MealEntryEntity> = emptyList(),
    val activeMinutesToday: Int = 0,
    val stepsToday: Int     = 0,
    val sleepHours: Float   = 0f,
    /** Health Connect or the check-in supplied a value; false shows "—", not 0. */
    val stepsKnown: Boolean = false,
    val sleepKnown: Boolean = false,
    /** Streak, fern and week, derived from the check-ins. */
    val streak: StreakSnapshot? = null,
    val aiTip: String       = "",
    val healthScore: Int    = 0,
    val healthConnectAvailable: Boolean = false,
    /**
     * Health Connect is installed AND the user has granted the two read
     * permissions. When it is available but not connected the dashboard
     * shows a card offering to connect, so the feature is always reachable
     * even for a user who dismissed the first-launch prompt.
     */
    val healthConnectConnected: Boolean = false,
    /** Today has no check-in yet; with one, the check-in is an edit. */
    val canCheckIn: Boolean = true,
    /** False until the first data lands — the UI waits so defaults never flash. */
    val loaded: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModel(
    private val repo: AppRepository,
    private val logRepo: LogRepository,
    private val healthConnectManager: HealthConnectManager,
    private val streakRepo: StreakRepository,
) : ViewModel() {

    var uiState by mutableStateOf(DashboardUiState())
        private set

    /** Today's rows from Room: cheap, re-read on every change. */
    private data class Local(
        val user: UserEntity?,
        val checkIn: CheckInEntity?,
        val water: Int,
        val meals: List<MealEntryEntity>,
        val workouts: List<WorkoutSessionEntity>,
    )

    /**
     * Health Connect: a binder call that can take a second. Refreshed by
     * [load] — on resume and after a check-in — never by a water tap.
     */
    private data class Slow(
        val hcAvailable: Boolean = false,
        val hcConnected: Boolean = false,
        val hcSteps: Int = 0,
        val hcSleep: Float = 0f,
        val hcStepsKnown: Boolean = false,
        val hcSleepKnown: Boolean = false,
    )

    private val slow = MutableStateFlow<Slow?>(null)
    private var loadJob: Job? = null
    private var lastBackfill = 0L

    init {
        // Today's Room rows (re-keyed when the day rolls over at 04:00), the
        // Health Connect snapshot and the streak. Room re-emits on every
        // write to a table, even a no-op one, so the triple is de-duplicated
        // (data-class equality) to keep a write in publish() from looping.
        viewModelScope.launch {
            DayClock.todayIsoFlow()
                .flatMapLatest { today ->
                    combine(
                        repo.getUser(),
                        repo.getCheckInForDateFlow(today),
                        logRepo.waterTotalFlow(today),
                        logRepo.mealsFlow(today),
                        logRepo.workoutsFlow(today),
                    ) { u, ci, water, meals, workouts -> Local(u, ci, water, meals, workouts) }
                }
                .combine(slow.filterNotNull()) { local, s -> local to s }
                .combine(streakRepo.snapshots()) { (local, s), snap -> Triple(local, s, snap) }
                .distinctUntilChanged()
                .collectLatest { (local, s, snap) -> publish(local, s, snap) }
        }
    }

    fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            // First paint comes from the local DB alone. A cold Health Connect
            // binder can take a second or two to answer; the rings then glide
            // from the checked-in values to the live ones instead of the page
            // sitting empty.
            if (slow.value == null) slow.value = Slow()
            streakRepo.refreshCache()
            val healthData = healthConnectManager.readAll()
            slow.value = Slow(
                hcAvailable  = healthData.isAvailable,
                // Installed AND granted. Drives the "Connect Health Connect" card.
                hcConnected  = healthData.isAvailable && healthConnectManager.hasAllPermissions(),
                hcSteps      = healthData.stepsToday,
                hcSleep      = healthData.sleepLastNightHours,
                hcStepsKnown = healthData.stepsKnown,
                hcSleepKnown = healthData.sleepKnown,
            )
            if (healthData.isAvailable) backfillRecent()
        }
    }

    /**
     * Steps keep counting after the check-in, and watches sync late. The
     * last two days' check-ins take Health Connect's final numbers, so
     * Insights doesn't keep a day's 8 PM count. At most every half hour.
     */
    private suspend fun backfillRecent() {
        val now = SystemClock.elapsedRealtime()
        if (lastBackfill != 0L && now - lastBackfill < BACKFILL_EVERY_MS) return
        lastBackfill = now
        val user = repo.getUserOnce()
        for (back in 1L..2L) {
            val day = DayClock.today().minusDays(back)
            val row = repo.checkInFor(day) ?: continue
            val data = healthConnectManager.readFor(day)
            val steps = if (data.stepsKnown) data.stepsToday else row.steps
            val sleep = if (data.sleepKnown) data.sleepLastNightHours else row.sleepHours
            if (steps == row.steps && sleep == row.sleepHours) continue
            val updated = row.copy(steps = steps, sleepHours = sleep)
            val scored = updated.copy(wellnessScore = HealthScore.of(updated, user))
            repo.updateLiveMetrics(scored.date, steps, sleep, scored.wellnessScore)
            viewModelScope.launch { FirebaseSync.syncCheckIn(scored) }
        }
    }

    private suspend fun publish(l: Local, s: Slow, snap: StreakSnapshot) {
        val ci = l.checkIn
        // Health Connect wins when it actually has data; otherwise what the
        // user entered during check-in, so a 0-reading from HC doesn't wipe
        // out manually entered sleep/steps.
        val steps = if (s.hcStepsKnown) s.hcSteps else (ci?.steps ?: 0)
        val sleep = if (s.hcSleepKnown) s.hcSleep else (ci?.sleepHours ?: 0f)
        val stepsKnown = s.hcStepsKnown || (ci?.steps ?: 0) > 0
        val sleepKnown = s.hcSleepKnown || (ci != null && ci.sleepHours > 0f)
        // Before the check-in, food comes from the meals logged so far.
        val food  = ci?.foodQuality ?: MealQuality.forDay(l.meals.map { it.quality })?.key
        val score = HealthScore.compute(ci, steps, sleep, l.user, water = l.water, food = food)

        // Steps keep climbing after the check-in: write the live values into
        // today's row so Insights and Profile match home, and the row still
        // reproduces its own score.
        if (ci != null && (ci.wellnessScore != score || ci.steps != steps || ci.sleepHours != sleep)) {
            repo.updateLiveMetrics(ci.date, steps, sleep, score)
            val synced = ci.copy(steps = steps, sleepHours = sleep, wellnessScore = score)
            viewModelScope.launch { FirebaseSync.syncCheckIn(synced) }
        }

        val tip = Tips.pick(
            TipInput(
                steps      = steps,
                stepsKnown = stepsKnown,
                sleep      = sleep,
                sleepKnown = sleepKnown,
                stepGoal   = l.user?.stepGoal ?: 10_000,
                water      = l.water,
                waterGoal  = (l.user?.waterGoalGlasses ?: 8).coerceAtLeast(1),
                checkIn    = ci,
                focus      = FocusArea.parse(l.user?.goals),
                hour       = DayClock.localTime().hour,
                dayIndex   = snap.today.toEpochDay(),
            )
        )

        uiState = DashboardUiState(
            user                   = l.user,
            todayCheckIn           = ci,
            waterToday             = l.water,
            mealsToday             = l.meals,
            activeMinutesToday     = l.workouts.filter { it.endedAt != null }.sumOf { it.durationMin },
            stepsToday             = steps,
            sleepHours             = sleep,
            stepsKnown             = stepsKnown,
            sleepKnown             = sleepKnown,
            streak                 = snap,
            aiTip                  = tip,
            healthScore            = score,
            healthConnectAvailable = s.hcAvailable,
            healthConnectConnected = s.hcConnected,
            canCheckIn             = ci == null,
            loaded                 = true
        )
    }

    // ── Quick log ────────────────────────────────────────────────────────────
    fun changeWater(delta: Int) = viewModelScope.launch { logRepo.changeWater(delta, LogSource.HOME) }

    fun saveMeal(type: MealType, name: String, quality: MealQuality) = viewModelScope.launch {
        logRepo.saveMeal(null, type, name, quality)
    }

    fun logActivity(type: ActivityType, minutes: Int) = viewModelScope.launch {
        logRepo.logActivity(type, minutes)
    }

    /** Changes only the fern's look; locked species can't be chosen. */
    fun chooseSpecies(species: FernSpecies) = viewModelScope.launch {
        val snap = uiState.streak ?: return@launch
        if (species !in snap.fern.unlocked) return@launch
        val current = Appearance.parse(snap.user?.appearance)
        repo.setAppearance(current.copy(species = species.key).toJson())
    }

    class Factory(
        val repo: AppRepository,
        val logRepo: LogRepository,
        val healthConnectManager: HealthConnectManager,
        val streakRepo: StreakRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(c: Class<T>) =
            DashboardViewModel(repo, logRepo, healthConnectManager, streakRepo) as T
    }

    private companion object {
        const val BACKFILL_EVERY_MS = 30L * 60 * 1000
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// SCREEN
// ═══════════════════════════════════════════════════════════════════════════

// Ring colours (outer → inner). `end` is also the legend accent.
private val WaterStart = Color(0xFF2F8BFF)
private val WaterEnd   = Color(0xFF6FD6FF)
private val StepsStart = Color(0xFF0DB888)
private val StepsEnd   = Color(0xFF5BF5C4)
private val SleepStart = Color(0xFF7C5CF5)
private val SleepEnd   = Color(0xFFC4B5FD)

@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onNavigateCheckIn: () -> Unit,
    onCheckInYesterday: () -> Unit,
    onNavigateProfile: () -> Unit,
    onConnectHealthConnect: () -> Unit = {},
    /** The Health Connect card was put away for a while. */
    healthCardSnoozed: Boolean = false,
    onDismissHealthCard: () -> Unit = {},
    /** Notifications are off for the app: offer to turn reminders on. */
    remindersOff: Boolean = false,
    onTurnOnReminders: () -> Unit = {},
    onDismissReminders: () -> Unit = {},
    /** First open after updating from 1.4: introduce the fern once. */
    showFernIntro: Boolean = false,
    onFernIntroSeen: () -> Unit = {},
) {
    val s = viewModel.uiState
    var showMealDialog by remember { mutableStateOf(false) }
    var showActivityDialog by remember { mutableStateOf(false) }
    var showFernSheet by remember { mutableStateOf(false) }

    // Refresh on resume — picks up changes from CheckIn, Profile, Notifications
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.load()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // Steps tick up while the page is open.
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(HEALTH_REFRESH_MS)
                viewModel.load()
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
    // Hold the page until real data arrives: the staggered entrance then
    // plays with the user's numbers instead of swapping in over defaults.
    if (s.loaded) Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberTabScrollState())
            .statusBarsPadding()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        DashHeader(
            name     = s.user?.name,
            onAvatar = onNavigateProfile,
            modifier = Modifier.staggeredEnter(0)
        )

        val unitsReviewPending by UnitsReview.pending.collectAsState()
        if (unitsReviewPending) {
            UnitsReviewCard(
                onReview = onNavigateProfile,
                modifier = Modifier.padding(horizontal = 20.dp).staggeredEnter(1)
            )
        }

        RingsCard(s, Modifier.staggeredEnter(1))

        QuickLogRow(
            water          = s.waterToday,
            waterGoal      = (s.user?.waterGoalGlasses ?: 8).coerceAtLeast(1),
            mealCount      = s.mealsToday.size,
            mealKcal       = if (s.user?.countCalories == true) s.mealsToday.totals().kcal else null,
            activeMinutes  = s.activeMinutesToday,
            onWater        = viewModel::changeWater,
            onMeal         = { showMealDialog = true },
            onActivity     = { showActivityDialog = true },
            modifier       = Modifier.staggeredEnter(2)
        )

        s.streak?.let { snap ->
            FernCard(
                snap               = snap,
                onOpen             = { showFernSheet = true },
                onCheckInYesterday = onCheckInYesterday,
                modifier           = Modifier.staggeredEnter(3)
            )
        }

        CheckInCard(
            checkedIn = s.todayCheckIn != null,
            onClick   = onNavigateCheckIn,
            modifier  = Modifier.staggeredEnter(4)
        )

        if (remindersOff) {
            RemindersOffCard(onTurnOnReminders, onDismissReminders, Modifier.staggeredEnter(5))
        }

        if (s.aiTip.isNotEmpty()) {
            TipCard(s.aiTip, Modifier.staggeredEnter(5))
        }

        // ── Health Connect connect prompt ───────────────────────────────
        // Shown whenever Health Connect is installed but the two read
        // permissions are not granted — including for a user who
        // dismissed the first-launch rationale. Tapping it re-opens that
        // same rationale, so there is always an in-app route to the
        // feature and the steps/sleep rings are never silently empty.
        if (s.healthConnectAvailable && !s.healthConnectConnected && !healthCardSnoozed) {
            ConnectHealthConnectCard(onConnectHealthConnect, onDismissHealthCard, Modifier.staggeredEnter(6))
        }

        Spacer(Modifier.height(LocalBottomBarClearance.current + 8.dp))
    }

    if (showMealDialog) {
        MealLogDialog(
            existing    = null,
            initialType = MealType.forHour(DayClock.localTime().hour),
            onSave      = { type, name, quality, _ ->
                viewModel.saveMeal(type, name, quality)
                showMealDialog = false
            },
            onDelete    = null,
            onDismiss   = { showMealDialog = false }
        )
    }
    if (showActivityDialog) {
        ActivityLogDialog(
            existing  = null,
            onSave    = { type, minutes ->
                viewModel.logActivity(type, minutes)
                showActivityDialog = false
            },
            onDelete  = null,
            onDismiss = { showActivityDialog = false }
        )
    }
    val snap = s.streak
    if (showFernSheet && snap != null) {
        FernSheet(snap, onChoose = viewModel::chooseSpecies, onDismiss = { showFernSheet = false })
    }
    if (showFernIntro && snap != null && s.loaded) {
        FernIntroDialog(snap, onDismiss = onFernIntroSeen)
    }

    // Status-bar scrim: cards scrolling up fade out under the clock/icons.
    Box(
        Modifier
            .fillMaxWidth()
            .windowInsetsTopHeight(WindowInsets.statusBars)
            .background(Brush.verticalGradient(listOf(BgDark.copy(alpha = 0.85f), BgDark.copy(alpha = 0.4f))))
    )
    }
}

private const val HEALTH_REFRESH_MS = 2L * 60 * 1000

// ── Header ───────────────────────────────────────────────────────────────────
@Composable
private fun DashHeader(name: String?, onAvatar: () -> Unit, modifier: Modifier = Modifier) {
    val tod = rememberTimeOfDay()
    val greeting = when (tod) {
        TimeOfDay.MORNING -> "Good morning"
        TimeOfDay.DAY     -> "Good afternoon"
        TimeOfDay.EVENING -> "Good evening"
        TimeOfDay.NIGHT   -> "Good night"
    }
    Row(
        modifier.fillMaxWidth().padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // weight(1f) caps the column at "row width minus avatar" so
        // a long display name doesn't push the avatar off-screen on
        // 320dp devices or at 200% font scale.
        Column(Modifier.weight(1f)) {
            Text(
                DayClock.today().format(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US)).uppercase(Locale.US),
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    greeting,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(6.dp))
                GreetingGlyph(tod)
            }
            Text(
                name?.ifBlank { null } ?: "Friend",
                style = MaterialTheme.typography.headlineLarge.copy(brush = BrandGradient, fontSize = 32.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Avatar(name, onAvatar)
    }
}

/** Sun turns slowly by day; the moon drifts gently at night. */
@Composable
private fun GreetingGlyph(tod: TimeOfDay) {
    val reduced = LocalReducedMotion.current
    val glyph = when (tod) {
        TimeOfDay.MORNING -> "☀️"
        TimeOfDay.DAY     -> "🌤️"
        TimeOfDay.EVENING -> "🌙"
        TimeOfDay.NIGHT   -> "✨"
    }
    val t = if (reduced) remember { mutableFloatStateOf(0f) } else
        rememberInfiniteTransition(label = "glyph").animateFloat(
            0f, 1f, infiniteRepeatable(tween(4000, easing = EaseInOutSine), RepeatMode.Reverse), label = "glyphT"
        )
    Text(
        glyph,
        fontSize = 18.sp,
        modifier = Modifier.graphicsLayer {
            rotationZ    = (t.value - 0.5f) * 16f
            translationY = (t.value - 0.5f) * 4f * density
        }
    )
}

@Composable
private fun Avatar(name: String?, onClick: () -> Unit) {
    val spin = rememberInfiniteTransition(label = "avatarRing").let {
        if (LocalReducedMotion.current) remember { mutableFloatStateOf(0f) }
        else it.animateFloat(0f, 360f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "avatarSpin")
    }
    Box(
        Modifier
            .size(54.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = "Open profile", onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            rotate(spin.value) {
                drawCircle(
                    Brush.sweepGradient(listOf(Green, Sky, Lavender, Green)),
                    radius = size.minDimension / 2f - 1.5.dp.toPx(),
                    style = Stroke(2.dp.toPx())
                )
            }
        }
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(Color(0xFF16263D), Color(0xFF0E1829)))),
            contentAlignment = Alignment.Center
        ) {
            Text(
                name?.firstOrNull()?.uppercase() ?: "🙂",
                style = MaterialTheme.typography.titleLarge.copy(brush = BrandGradient, fontSize = 20.sp)
            )
        }
    }
}

// ── Hero: activity rings ─────────────────────────────────────────────────────
@Composable
private fun RingsCard(s: DashboardUiState, modifier: Modifier = Modifier) {
    val waterGoal = (s.user?.waterGoalGlasses ?: 8).coerceAtLeast(1)
    val stepGoal  = (s.user?.stepGoal ?: 10_000).coerceAtLeast(1)
    val sleepGoal = (s.user?.sleepGoalHours ?: 8f).coerceAtLeast(0.5f)
    val water     = s.waterToday

    val waterP = water.toFloat() / waterGoal
    val stepsP = s.stepsToday.toFloat() / stepGoal
    val sleepP = s.sleepHours / sleepGoal

    GlassCard(modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 18.dp, start = 12.dp, end = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.radialGlow(scoreColor(s.healthScore), alpha = if (s.todayCheckIn != null) 0.14f else 0.06f, scale = 1.05f)) {
                ActivityRings(
                    rings = listOf(
                        RingSpec(waterP, WaterStart, WaterEnd),
                        RingSpec(stepsP, StepsStart, StepsEnd),
                        RingSpec(sleepP, SleepStart, SleepEnd)
                    ),
                    score = s.healthScore,
                    description = "Health score ${s.healthScore}. " +
                        "Water $water of $waterGoal glasses. " +
                        "Steps ${s.stepsToday} of $stepGoal. " +
                        "Sleep ${"%.1f".format(s.sleepHours)} of ${"%.1f".format(sleepGoal)} hours."
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                when {
                    s.todayCheckIn == null && s.healthScore == 0 -> "Log water or check in to fill your rings ✨"
                    s.todayCheckIn == null -> "Today so far — check in to complete it ✨"
                    s.healthScore >= 80    -> "You're crushing it today! 💪"
                    s.healthScore >= 60    -> "Good progress — keep going! 🌱"
                    else                   -> "Every step counts. You've got this 💙"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = TextMuted,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth()) {
                RingLegend("Water", "$water/$waterGoal", waterP, WaterEnd)
                // Unknown isn't zero: no step or sleep source shows a dash and
                // where to fill it in, never a 0% to feel bad about.
                RingLegend(
                    "Steps", if (s.stepsKnown) compactSteps(s.stepsToday) else "—", stepsP, StepsEnd,
                    caption = if (s.stepsKnown) null else if (s.healthConnectAvailable) "Connect" else "At check-in"
                )
                RingLegend(
                    "Sleep", if (s.sleepKnown) "%.1fh".format(s.sleepHours) else "—", sleepP, SleepEnd,
                    caption = if (s.sleepKnown) null else if (s.healthConnectAvailable) "Connect" else "At check-in"
                )
            }
        }
    }
}

// ── Quick log: water / meal / activity, any time of day ─────────────────────
@Composable
private fun QuickLogRow(
    water: Int,
    waterGoal: Int,
    mealCount: Int,
    /** Today's kcal when the user counts calories, else null (no numbers). */
    mealKcal: Int?,
    activeMinutes: Int,
    onWater: (Int) -> Unit,
    onMeal: () -> Unit,
    onActivity: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberHaptics()
    Row(
        modifier.fillMaxWidth().padding(horizontal = 20.dp).height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Water: +1 is the whole tile; the small − undoes the last glass.
        GlassCard(
            Modifier.weight(1f).fillMaxHeight(),
            shape = RoundedCornerShape(20.dp),
            tint = WaterEnd,
            onClick = { haptics.tick(); Sounds.water(water, water + 1, waterGoal); onWater(1) }
        ) {
            Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("💧", fontSize = 20.sp)
                    Spacer(Modifier.weight(1f))
                    if (water > 0) {
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .clickable(onClickLabel = "Remove a glass") {
                                    haptics.tick()
                                    Sounds.water(water, water - 1, waterGoal)
                                    onWater(-1)
                                },
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Rounded.Remove, "Remove a glass", tint = TextMuted, modifier = Modifier.size(18.dp)) }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "$water/$waterGoal",
                    style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = TABULAR),
                    color = TextPrimary,
                    maxLines = 1
                )
                Text("+1 glass", style = MaterialTheme.typography.labelMedium, color = WaterEnd, maxLines = 1)
            }
        }
        QuickLogTile(
            emoji = "🍽️",
            value = when {
                mealKcal != null && mealCount > 0 -> "%,d".format(mealKcal)
                mealCount == 0 -> "Meal"
                else -> "$mealCount"
            },
            caption = when {
                mealKcal != null && mealCount > 0 -> "kcal · add"
                mealCount == 0 -> "Log a meal"
                mealCount == 1 -> "meal · add"
                else -> "meals · add"
            },
            color = Gold,
            onClick = { haptics.tick(); onMeal() },
            modifier = Modifier.weight(1f)
        )
        QuickLogTile(
            emoji = "🏃",
            value = if (activeMinutes == 0) "Move" else "${activeMinutes}m",
            caption = if (activeMinutes == 0) "Log activity" else "active · add",
            color = StepsEnd,
            onClick = { haptics.tick(); onActivity() },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun QuickLogTile(
    emoji: String,
    value: String,
    caption: String,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    GlassCard(modifier.fillMaxHeight(), shape = RoundedCornerShape(20.dp), tint = color, onClick = onClick) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Box(Modifier.height(32.dp), contentAlignment = Alignment.CenterStart) { Text(emoji, fontSize = 20.sp) }
            Spacer(Modifier.height(4.dp))
            Text(
                value,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = TABULAR),
                color = TextPrimary,
                maxLines = 1
            )
            Text(caption, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun scoreColor(score: Int): Color = when {
    score >= 80 -> Green
    score >= 60 -> Sky
    else        -> Lavender
}

private fun compactSteps(steps: Int): String =
    if (steps >= 10_000) "%.1fk".format(steps / 1000f) else "%,d".format(steps)

@Composable
private fun RowScope.RingLegend(label: String, value: String, progress: Float, color: Color, caption: String? = null) {
    val done = progress >= 1f
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(6.dp))
            Text(label.uppercase(Locale.US), style = MaterialTheme.typography.labelSmall, color = TextMuted, maxLines = 1)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            value,
            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = TABULAR),
            color = TextPrimary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            caption ?: if (done) "✓ Goal" else "${(progress.coerceIn(0f, 1f) * 100).roundToInt()}%",
            style = MaterialTheme.typography.labelMedium,
            color = if (caption != null) TextMuted else color,
            maxLines = 1
        )
    }
}

// ── Check-in CTA ─────────────────────────────────────────────────────────────
/**
 * Before today's check-in: the glowing call to action. After it: a quiet
 * card that reopens the check-in to edit it — there is no lock any more.
 */
@Composable
private fun CheckInCard(
    checkedIn: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (checkedIn) {
        GlassCard(modifier.fillMaxWidth().padding(horizontal = 20.dp), tint = Lavender, onClick = onClick) {
            Row(
                Modifier.padding(18.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconOrb(Lavender) { Icon(Icons.Rounded.Check, null, tint = Lavender) }
                Column(Modifier.weight(1f)) {
                    Text("Checked in today", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(
                        "Tap to change an answer",
                        style = MaterialTheme.typography.bodySmall,
                        color = Lavender
                    )
                }
                Icon(Icons.Rounded.Edit, contentDescription = "Edit today's check-in", tint = Lavender)
            }
        }
        return
    }

    val shape = RoundedCornerShape(24.dp)
    val breath = rememberBreath(2800, "cta")
    val heart  = rememberBreath(700, "ctaHeart")
    val ink    = Color(0xFF04140E)
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .graphicsLayer {
                val s = 1f + 0.012f * breath.value
                scaleX = s; scaleY = s
            }
            .glow(Green, 26.dp, shape) { 0.28f + 0.3f * breath.value }
            .clip(shape)
            .background(Brush.linearGradient(listOf(Green, Teal, Sky)))
            .shimmer()
            .clickable(onClickLabel = "Start daily check-in", onClick = onClick)
    ) {
        Row(
            Modifier.padding(horizontal = 18.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Favorite, null, tint = ink,
                    modifier = Modifier.size(24.dp).graphicsLayer {
                        val s = 1f + 0.12f * heart.value * heart.value
                        scaleX = s; scaleY = s
                    }
                )
            }
            Column(Modifier.weight(1f)) {
                Text("Daily check-in", style = MaterialTheme.typography.titleLarge, color = ink)
                Text(
                    "How are you feeling today? · 1 min",
                    style = MaterialTheme.typography.bodySmall,
                    color = ink.copy(alpha = 0.75f)
                )
            }
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(ink.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = ink, modifier = Modifier.size(20.dp))
            }
        }
    }
}

// ── Reminders are off ────────────────────────────────────────────────────────
/** Notifications are blocked: reminders and the streak heads-up can't arrive. */
@Composable
private fun RemindersOffCard(onTurnOn: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    GlassCard(modifier.fillMaxWidth().padding(horizontal = 20.dp), tint = Gold) {
        Row(
            Modifier.padding(start = 16.dp, top = 16.dp, bottom = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            IconOrb(Gold) { Icon(Icons.Rounded.NotificationsActive, null, tint = Gold) }
            Column(Modifier.weight(1f).clickable(onClickLabel = "Turn on reminders", onClick = onTurnOn)) {
                Text("Turn on reminders", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text(
                    "Notifications are off, so check-in reminders and the evening " +
                        "heads-up before your streak ends can't reach you.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = "Not now", tint = TextMuted)
            }
        }
    }
}

/** Thin circular progress with content in the middle. */
@Composable
fun CountdownRing(
    progress: Float,
    color: Color,
    modifier: Modifier = Modifier,
    strokeWidth: androidx.compose.ui.unit.Dp = 3.dp,
    content: @Composable BoxScope.() -> Unit = {}
) {
    val p by rememberSweep(progress.coerceIn(0f, 1f), durationMs = 1100, delayMs = 300)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val sw = strokeWidth.toPx()
            val r = size.minDimension / 2f - sw / 2f
            drawCircle(color.copy(alpha = 0.16f), r, style = Stroke(sw))
            drawArc(
                color, -90f, 360f * p, false,
                topLeft = Offset(center.x - r, center.y - r),
                size = androidx.compose.ui.geometry.Size(r * 2, r * 2),
                style = Stroke(sw, cap = StrokeCap.Round)
            )
        }
        content()
    }
}

fun formatRemaining(ms: Long): String {
    if (ms <= 0) return "now"
    val totalSeconds = (ms / 1000L).toInt()
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return when {
        h > 0 && m > 0 -> "${h}h ${m}m"
        h > 0          -> "${h}h"
        m > 0          -> "${m}m"
        s > 0          -> "${s}s"
        else           -> "now"
    }
}

// ── Daily tip ────────────────────────────────────────────────────────────────
@Composable
private fun TipCard(tip: String, modifier: Modifier = Modifier) {
    // Tips lead with their own emoji ("🌙 You slept…"); lift it into the orb.
    val parts = tip.split(" ", limit = 2)
    val (icon, body) = if (parts.size == 2 && parts[0].length <= 4) parts[0] to parts[1] else "💡" to tip
    GlassCard(modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Row(Modifier.padding(18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconOrb(Gold) { Text(icon, fontSize = 20.sp) }
            Column(Modifier.weight(1f)) {
                Text("DAILY TIP", style = MaterialTheme.typography.labelSmall, color = Gold)
                Spacer(Modifier.height(4.dp))
                Text(body, style = MaterialTheme.typography.bodyMedium, color = Color(0xD9EDF5FF))
            }
        }
    }
}

// ── Health Connect connect card ──────────────────────────────────────────────
@Composable
private fun ConnectHealthConnectCard(onClick: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    GlassCard(modifier.fillMaxWidth().padding(horizontal = 20.dp), tint = Sky, onClick = onClick) {
        Row(
            Modifier.padding(start = 16.dp, top = 16.dp, bottom = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            IconOrb(Sky) { Icon(Icons.Rounded.Link, null, tint = Sky) }
            Column(Modifier.weight(1f)) {
                Text(
                    "Fill in steps and sleep automatically",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                Text(
                    "Connect Health Connect and your rings pick up " +
                    "today's steps and last night's sleep on their own.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = "Not now", tint = TextMuted)
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// BOTTOM NAV — floating glass pill with a raised check-in orb
// ═══════════════════════════════════════════════════════════════════════════

private val PillHeight   = 68.dp
private val OrbSize      = 60.dp
private val OrbOverhang  = 20.dp

/**
 * [selectedPage] is the settled tab (0 Home, 1 Food, 2 Move, 3 Insights).
 * [pagePosition] is the live pager position including swipe offset; the
 * selection pill follows it during a swipe. It is read in the layout
 * phase, so swiping never recomposes the nav.
 */
@Composable
fun DashBottomNav(
    selectedPage: Int,
    pagePosition: () -> Float,
    canCheckIn: Boolean,
    ready: Boolean,
    onHome: () -> Unit,
    onFood: () -> Unit,
    onCheckIn: () -> Unit,
    onMove: () -> Unit,
    onInsights: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberHaptics()
    val shape = RoundedCornerShape(28.dp)
    Box(
        modifier
            .fillMaxWidth()
            // Content scrolls under the nav; fade it out so card edges don't
            // peek through the gap around the floating pill.
            .background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to BgDark.copy(alpha = 0.75f), 1f to BgDark.copy(alpha = 0.95f)))
            .navigationBarsPadding()
            .padding(start = 14.dp, end = 14.dp, bottom = 10.dp)
            .height(PillHeight + OrbOverhang)
    ) {
        BoxWithConstraints(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(PillHeight)
                .glow(Color.Black, 18.dp, shape, alpha = 0.7f)
                .clip(shape)
                .background(Brush.verticalGradient(listOf(GlassChromeTop, GlassChromeBottom)))
                .border(1.dp, Brush.verticalGradient(listOf(GlassBorderTop, GlassBorderBottom)), shape)
        ) {
            val slot = maxWidth / 5
            val indicatorW = 56.dp
            val indicatorH = 34.dp
            // Indicator behind the icon, gliding with the pager. Pages 0,1
            // map to slots 0,1 and pages 2,3 to slots 3,4 (slot 2 is the orb).
            Box(
                Modifier
                    .offset {
                        val p = pagePosition()
                        val slotPos = if (p <= 1f) p else 1f + (p - 1f).coerceAtMost(1f) * 2f + (p - 2f).coerceAtLeast(0f)
                        IntOffset(
                            ((slot * slotPos) + (slot - indicatorW) / 2).roundToPx(),
                            9.dp.roundToPx()
                        )
                    }
                    .size(indicatorW, indicatorH)
                    .clip(RoundedCornerShape(17.dp))
                    .background(Brush.linearGradient(listOf(Green.copy(alpha = 0.26f), Sky.copy(alpha = 0.14f))))
            )
            Row(Modifier.fillMaxSize()) {
                NavItem(Icons.Rounded.Home, "Home", selectedPage == 0) { haptics.tick(); onHome() }
                NavItem(Icons.Rounded.Restaurant, "Food", selectedPage == 1) { haptics.tick(); onFood() }
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                    if (ready) Text(
                        if (canCheckIn) "Check-in" else "Done",
                        color = if (canCheckIn) Green else Lavender,
                        fontSize = 10.5.sp.capped(),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Visible,
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                }
                NavItem(Icons.AutoMirrored.Rounded.DirectionsRun, "Move", selectedPage == 2) { haptics.tick(); onMove() }
                NavItem(Icons.Rounded.Insights, "Insights", selectedPage == 3) { haptics.tick(); onInsights() }
            }
        }
        val orbAlpha by animateFloatAsState(if (ready) 1f else 0f, tween(400), label = "orbIn")
        CheckInOrb(
            canCheckIn = canCheckIn,
            onClick    = { haptics.confirm(); onCheckIn() },
            modifier   = Modifier
                .align(Alignment.TopCenter)
                .graphicsLayer {
                    alpha = orbAlpha
                    val s = 0.6f + 0.4f * orbAlpha
                    scaleX = s; scaleY = s
                    compositingStrategy = CompositingStrategy.ModulateAlpha // keep the glow round while fading
                }
        )
    }
}

@Composable
private fun RowScope.NavItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val tint by animateColorAsState(if (selected) Green else TextMuted, tween(250), label = "navTint")
    val lift by animateFloatAsState(if (selected) 1.12f else 1f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "navLift")
    Column(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .semantics { role = Role.Tab; this.selected = selected },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            icon, contentDescription = null, tint = tint,
            modifier = Modifier.size(24.dp).graphicsLayer { scaleX = lift; scaleY = lift }
        )
        Spacer(Modifier.height(4.dp))
        // Single line, and capped growth: at 200% font scale "Reminders"
        // would otherwise spill into the neighbouring slot.
        Text(
            label,
            color = tint,
            fontSize = 10.5.sp.capped(),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Visible
        )
    }
}

@Composable
private fun CheckInOrb(canCheckIn: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val breath = rememberBreath(2200, "orb")
    val heart  = rememberBreath(650, "orbHeart")
    val ink    = Color(0xFF04140E)
    Box(
        modifier
            .size(OrbSize)
            .then(
                if (canCheckIn) Modifier.circleGlow(Green, 18.dp) { 0.35f + 0.4f * breath.value }
                else Modifier.circleGlow(Color.Black, 12.dp) { 0.6f }
            )
            .clip(CircleShape)
            .background(
                if (canCheckIn) Brush.linearGradient(listOf(Green, Teal, Sky))
                else Brush.linearGradient(listOf(Color(0xFF1C2744), Color(0xFF121B30)))
            )
            .border(
                if (canCheckIn) 0.dp else 1.5.dp,
                if (canCheckIn) Color.Transparent else Lavender.copy(alpha = 0.5f),
                CircleShape
            )
            .clickable(onClickLabel = "Daily check-in", onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (canCheckIn) {
            Icon(
                Icons.Rounded.Favorite, contentDescription = "Daily check-in", tint = ink,
                modifier = Modifier.size(28.dp).graphicsLayer {
                    val s = 1f + 0.14f * heart.value * heart.value
                    scaleX = s; scaleY = s
                }
            )
        } else {
            Icon(Icons.Rounded.Check, contentDescription = "Checked in", tint = Lavender, modifier = Modifier.size(28.dp))
        }
    }
}
