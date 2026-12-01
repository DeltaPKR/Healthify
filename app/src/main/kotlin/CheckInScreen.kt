package com.healthify.app.ui.checkin

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.healthify.app.data.db.CheckInEntity
import com.healthify.app.data.db.UserEntity
import com.healthify.app.data.repository.AppRepository
import com.healthify.app.data.repository.LogRepository
import com.healthify.app.firebase.FirebaseSync
import com.healthify.app.habits.HabitRepository
import com.healthify.app.health.HealthConnectManager
import com.healthify.app.health.HealthData
import com.healthify.app.journal.DayTags
import com.healthify.app.logs.LogSource
import com.healthify.app.logs.MealQuality
import com.healthify.app.analytics.Analytics
import com.healthify.app.analytics.Event
import com.healthify.app.score.HealthScore
import com.healthify.app.sound.Pitch
import com.healthify.app.sound.Sfx
import com.healthify.app.sound.Sounds
import com.healthify.app.streak.StreakMath
import com.healthify.app.streak.StreakRepository
import com.healthify.app.streak.StreakStatus
import com.healthify.app.time.DayClock
import com.healthify.app.time.WellnessDay
import com.healthify.app.ui.habits.HabitChips
import com.healthify.app.ui.journal.NoteField
import com.healthify.app.ui.journal.TagPicker
import com.healthify.app.ui.snack.Snacks
import com.healthify.app.ui.theme.*
import com.healthify.app.units.Decimals
import com.healthify.app.units.UnitSystem
import com.healthify.app.units.Units
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

private data class Mood(val emoji: String, val label: String, val color: Color)

private val MOODS = listOf(
    Mood("😢", "Terrible",  Coral),
    Mood("😕", "Not great", Amber),
    Mood("😐", "Okay",      Gold),
    Mood("🙂", "Good",      Green),
    Mood("😄", "Amazing",   Sky)
)

private data class Food(val key: String, val emoji: String, val label: String)

private val FOODS = listOf(
    Food("well", "🥗", "Ate well"),
    Food("ok",   "🍽️", "Decent"),
    Food("poor", "🍕", "Not great"),
    Food("skip", "😕", "Skipped")
)

/** Health Connect still fills in this many past days; older ones keep what was saved. */
private const val HEALTH_DAYS_BACK = 2L

/** How long a tapped answer is shown before the next question slides in. */
private const val ADVANCE_MS = 450L
private const val ADVANCE_AFTER_STARS_MS = 1_000L

/**
 * The daily check-in for one wellness day: today; yesterday while its grace
 * is open (until noon), when [day] names it; or any past day that already
 * has a check-in, to edit it.
 */
@Composable
fun CheckInScreen(
    repo: AppRepository,
    logRepo: LogRepository,
    healthConnect: HealthConnectManager,
    streakRepo: StreakRepository,
    habitRepo: HabitRepository,
    day: String? = null,
    onComplete: () -> Unit,
    onBack: () -> Unit
) {
    // Which day this is for is settled once, so the screen doesn't change
    // subject when the clock passes 04:00 or noon while it's open.
    var targetIso by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        if (targetIso != null) return@LaunchedEffect
        val requested = day?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        targetIso = DayClock.iso(
            WellnessDay.checkInDay(
                requested  = requested,
                today      = DayClock.today(),
                graceOpen  = DayClock.graceOpen(),
                hasCheckIn = requested != null && repo.hasCheckIn(requested)
            )
        )
    }
    val target = targetIso?.let { LocalDate.parse(it) } ?: return
    CheckIn(repo, logRepo, healthConnect, streakRepo, habitRepo, target, onComplete, onBack)
}

@Composable
private fun CheckIn(
    repo: AppRepository,
    logRepo: LogRepository,
    healthConnect: HealthConnectManager,
    streakRepo: StreakRepository,
    habitRepo: HabitRepository,
    target: LocalDate,
    onComplete: () -> Unit,
    onBack: () -> Unit
) {
    val scope   = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val context = LocalContext.current
    val targetIso = DayClock.iso(target)
    val words   = remember(target) { DayWords(target, DayClock.today()) }
    val isLate  = words.isYesterday

    // The answers: kept through rotation and process death, and picked up
    // again when the user closed a half-done check-in and comes back.
    val form = rememberSaveable(saver = CheckInForm.Saver) { CheckInDrafts.take(targetIso) ?: CheckInForm() }
    var untouched by remember { mutableStateOf<List<Any>?>(null) }
    var isSaving by remember { mutableStateOf(false) }
    var celebration by remember { mutableStateOf<CelebrationData?>(null) }

    // Probe Health Connect once: if it can't give us steps (unavailable, no
    // permission, or no source writing data), we ask the user manually. If
    // it has last night's sleep, the sleep question is skipped — the score
    // would use Health Connect's value anyway, so asking would be ignored.
    val asksHealthConnect = !target.isBefore(DayClock.today().minusDays(HEALTH_DAYS_BACK))
    var health by remember { mutableStateOf<HealthData?>(if (asksHealthConnect) null else HealthData()) }
    LaunchedEffect(Unit) { if (asksHealthConnect) health = healthConnect.readFor(target) }
    val sleepFromHc = health?.sleepKnown == true
    val askSteps    = health?.stepsKnown == false

    // Pre-fill from what was logged through the day, or from the saved
    // check-in when this is an edit. Water edits here are a change to the
    // log (applied on save), not a separate number; the food answer starts
    // from the logged meals and can be overridden.
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val logged = logRepo.waterTotal(targetIso)
        val saved = repo.checkInFor(target)
        if (form.prefilled) {
            // Restored or resumed: keep the answers, catch up with the log.
            form.rebaseWater(logged)
            form.editing = saved != null
        } else {
            form.loggedWater = logged
            form.water = logged
            val meals = logRepo.mealsFor(targetIso)
            form.loggedMeals = meals.size
            MealQuality.forDay(meals.map { it.quality })?.let { form.food = it.key }
            val entry = logRepo.entry(targetIso)
            form.note = entry?.note.orEmpty()
            form.tags = DayTags.parse(entry?.tags)
            if (saved != null) {
                form.editing = true
                form.mood = saved.moodScore
                if (saved.foodQuality.isNotEmpty()) form.food = saved.foodQuality
                if (saved.sleepHours > 0f) form.sleep = saved.sleepHours
                form.rating = saved.dayRating
                form.steps = saved.steps
                // An edit opens on the answers; tap the one to change.
                form.question = Question.SUMMARY
            }
            entry?.sleepHours?.let { form.sleep = it; form.sleepTyped = true }
            entry?.steps?.let { form.steps = it }
            form.prefilled = true
            untouched = form.answers()
        }
        ready = true
    }

    // The user's own goals: the water glass fills toward what they signed up
    // for, and the steps question quotes their step goal.
    var user by remember { mutableStateOf<UserEntity?>(null) }
    var customTags by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) {
        user = repo.getUserOnce()
        customTags = DayTags.customIn(logRepo.allTags())
    }
    val waterGoal = (user?.waterGoalGlasses ?: 8).coerceAtLeast(1)

    val questions = CheckInFlow.questions(askSleep = !sleepFromHc, askSteps = askSteps)
    val step      = CheckInFlow.indexOf(questions, form.question)
    val current   = questions[step]
    val total     = questions.size - 1          // SUMMARY isn't counted

    fun canProceed() = when (current) {
        Question.MOOD   -> form.mood >= 0
        Question.RATING -> form.rating > 0
        else            -> true
    }

    fun goNext() {
        if (!canProceed()) return
        Sounds.play(Sfx.STEP, Pitch.step(step))
        form.question = CheckInFlow.next(questions, current, form.fromSummary)
        form.fromSummary = false
    }

    // Picking a face, a plate or a star is the whole answer: move on by
    // itself after a moment. Not under TalkBack, where the screen changing
    // on its own loses the reader's place.
    val touchExploration = remember {
        (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager)?.isTouchExplorationEnabled == true
    }
    var advancing by remember { mutableStateOf<Job?>(null) }
    fun autoAdvance(afterMs: Long = ADVANCE_MS) {
        advancing?.cancel()
        if (touchExploration) return
        val asked = form.question
        advancing = scope.launch {
            delay(afterMs)
            if (form.question == asked && !isSaving) goNext()
        }
    }

    /** Closing half-way keeps the answers for when the user comes back today. */
    fun leave() {
        advancing?.cancel()
        if (ready && form.answers() != untouched) CheckInDrafts.keep(targetIso, form) else CheckInDrafts.clear(targetIso)
        onBack()
    }

    fun save() {
        advancing?.cancel()
        scope.launch {
            isSaving = true
            val now = if (asksHealthConnect) healthConnect.readFor(target) else HealthData()
            // Health Connect wins when it has data; otherwise what the user
            // entered — the same preference the dashboard applies, so the
            // score revealed below is exactly the one home shows next.
            val effectiveSteps = if (now.stepsKnown) now.stepsToday else form.steps
            val effectiveSleep = if (now.sleepKnown) now.sleepLastNightHours else form.sleep
            val profile = repo.getUserOnce()
            val before = streakRepo.snapshot()
            val editing = form.editing
            // The persistence work below MUST complete even if the user
            // presses back during the saving spinner (which destroys the
            // composable and cancels `scope`). Without NonCancellable a
            // back-press could interrupt the Room upsert and the check-in
            // is silently lost. The Firebase calls inside also become
            // uncancellable, but they only `await()` queued writes that
            // Firestore will retry anyway, so the extra latency is OK.
            withContext(NonCancellable) {
                // The water log is the source of truth: apply this answer to it
                // as a change, then store the log's total (which also counts any
                // glass added from a notification while this screen was open).
                val waterTotal = logRepo.changeWater(form.water - form.loggedWater, LogSource.CHECKIN, targetIso)
                form.loggedWater = waterTotal
                form.water = waterTotal
                // Store the sleep that was scored, so HealthScore.of(row)
                // reproduces this exact score later.
                val draft = CheckInEntity(
                    date          = targetIso,
                    moodScore     = form.mood,
                    waterGlasses  = waterTotal,
                    foodQuality   = form.food,
                    sleepHours    = effectiveSleep,
                    dayRating     = form.rating,
                    steps         = effectiveSteps,
                    timestamp     = System.currentTimeMillis()
                )
                val parts = HealthScore.parts(draft, effectiveSteps, effectiveSleep, profile)
                val ci = draft.copy(wellnessScore = parts.sumOf { it.points }.coerceIn(0, 100))
                repo.saveCheckIn(ci)
                // What was typed outlives the check-in: Home shows it too.
                logRepo.setTyped(
                    targetIso,
                    sleep = if (now.sleepKnown) null else form.sleep,
                    steps = if (now.stepsKnown) null else form.steps
                )
                logRepo.setNote(targetIso, form.note, form.tags)
                CheckInDrafts.clear(targetIso)
                FirebaseSync.syncCheckIn(ci)
                val after = streakRepo.refreshCache()
                val s = after.streak
                val grew = !editing && s.current > before.streak.current
                Analytics.log(Event.CheckInComplete(late = isLate, edit = editing, streak = s.current))
                if (editing) {
                    // Nothing grew, so no show: say what changed and go back.
                    Sounds.play(Sfx.POP)
                    Snacks.show("Check-in updated · score ${ci.wellnessScore}", "✅")
                } else {
                    form.done = true
                    // Show the reward moment; "Done" (or back) returns to the
                    // dashboard, which picks up the new check-in from Room.
                    celebration = CelebrationData(
                        score          = ci.wellnessScore,
                        parts          = parts,
                        streak         = s.current,
                        previousStreak = if (before.streak.alive) before.streak.current else 0,
                        isNewBest      = grew && s.current > 1 && s.current > before.streak.longest,
                        isHealthyDay   = HealthScore.isHealthyDay(ci, profile),
                        isMilestone    = grew && StreakMath.isMilestone(s.current),
                        fern           = after.fern,
                        lostStreak     = if (before.streak.status == StreakStatus.BROKEN) before.streak.lostStreak else 0,
                        bestBefore     = before.streak.longest,
                        earnedFreeze   = s.freezes > before.streak.freezes,
                        // Freezes the open gap was provisionally holding are now spent.
                        usedFreeze     = s.alive && before.streak.lastCheckIn
                                             ?.let { last -> before.streak.bridged.any { it.isAfter(last) } } == true,
                        newSpecies     = (after.fern.unlocked - before.fern.unlocked).firstOrNull(),
                        grewStage      = after.fern.stage > before.fern.stage,
                        revived        = after.fern.reviving,
                        late           = isLate,
                    )
                }
            }
            isSaving = false
            if (editing) onComplete()
        }
    }

    // ── Aurora tint follows the question (and the chosen mood) ─────────────
    val accent = when {
        celebration != null           -> Green
        else -> when (current) {
            Question.MOOD    -> MOODS.getOrNull(form.mood)?.color ?: Green
            Question.WATER   -> Sky
            Question.FOOD    -> Gold
            Question.SLEEP   -> Lavender
            Question.RATING  -> Gold
            Question.STEPS   -> Green
            Question.NOTE    -> Teal
            Question.SUMMARY -> Teal
        }
    }
    LaunchedEffect(accent) { Aurora.tint = accent }
    DisposableEffect(Unit) { onDispose { Aurora.tint = null } }

    // System back steps to the previous question instead of dropping the
    // whole check-in; on the celebration it simply finishes.
    BackHandler(enabled = !isSaving) {
        advancing?.cancel()
        if (celebration != null) onComplete()
        else {
            val previous = CheckInFlow.back(questions, current, form.fromSummary, form.editing)
            if (previous == null) leave() else { form.question = previous; form.fromSummary = false }
        }
    }

    celebration?.let {
        CelebrationScreen(it, onDone = onComplete)
        return
    }
    // Rotated during the celebration: it's saved, so just finish.
    if (form.done) {
        LaunchedEffect(Unit) { onComplete() }
        return
    }

    // A few ms of DB reads; showing the questions before them would flash
    // the defaults and then jump to the logged values.
    if (!ready) return

    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .imePadding()
    ) {
        // ── Top bar ─────────────────────────────────────────────────────
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            GlassIconButton(Icons.Rounded.Close, "Close check-in", ::leave)
            SegmentedProgress(current = step, total = total, accent = accent, modifier = Modifier.weight(1f))
            Text(
                if (step < total) "${step + 1}/$total" else "✓",
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = TABULAR),
                color = TextMuted
            )
        }
        val banner = words.banner(form.editing)
            ?: "Picking up where you left off".takeIf { form.resumed && step < total }
        if (banner != null) {
            Text(
                banner,
                style = MaterialTheme.typography.labelLarge,
                color = if (words.isToday) Lavender else Sky,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
        }

        // ── Question ─────────────────────────────────────────────────────
        AnimatedContent(
            targetState = current,
            transitionSpec = {
                val forward = targetState > initialState
                (fadeIn(tween(300, delayMillis = 60)) +
                    slideInHorizontally(tween(420, easing = EaseOutCubic)) { if (forward) it / 4 else -it / 4 } +
                    scaleIn(tween(420, easing = EaseOutCubic), initialScale = 0.96f)) togetherWith
                    (fadeOut(tween(160)) +
                        slideOutHorizontally(tween(320)) { if (forward) -it / 5 else it / 5 })
            },
            label = "ci_step",
            modifier = Modifier.weight(1f)
        ) { q ->
            // Shown question number skips questions that aren't asked.
            val n = questions.indexOf(q) + 1
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 8.dp)
            ) {
                when (q) {
                    Question.MOOD   -> QMood(n, form.mood, words) { form.mood = it; autoAdvance() }
                    Question.WATER  -> QWater(n, form.water, waterGoal, form.loggedWater, words,
                        volume = user?.let { Units.formatVolume(form.water * it.glassMl, UnitSystem.of(it.unitSystem)) }
                    ) { form.water = it }
                    Question.FOOD   -> QFood(n, form.food, form.loggedMeals, words) {
                        form.food = it
                        // Skipped meals show a word of advice; leave time to read it.
                        if (it == "skip") advancing?.cancel() else autoAdvance()
                    }
                    Question.SLEEP  -> QSleep(n, form.sleep, user?.sleepGoalHours ?: 8f, form.sleepTyped) { form.sleep = it }
                    Question.RATING -> QRating(n, form.rating, words) { form.rating = it; autoAdvance(ADVANCE_AFTER_STARS_MS) }
                    Question.STEPS  -> QSteps(n, form.steps, user?.stepGoal ?: 10_000, words) { form.steps = it }
                    Question.NOTE   -> QNote(n, form, customTags, words)
                    Question.SUMMARY -> QSummary(
                        form = form,
                        waterGoal = waterGoal,
                        sleep = if (sleepFromHc) health?.sleepLastNightHours ?: 0f else form.sleep,
                        sleepEditable = !sleepFromHc,
                        steps = if (askSteps) form.steps else health?.stepsToday ?: 0,
                        stepsEditable = askSteps,
                        words = words,
                        onEdit = { form.fromSummary = true; form.question = it },
                        // Ticked right here: habits save by themselves, apart from the answers.
                        habits = { HabitChips(habitRepo, targetIso, Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 12.dp)) }
                    )
                }
            }
        }

        // ── Bottom button ─────────────────────────────────────────────────
        Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp)) {
            if (current != Question.SUMMARY) {
                GlowButton(
                    text = when {
                        form.fromSummary -> "Done"
                        current == Question.NOTE && form.note.isBlank() && form.tags.isEmpty() -> "Skip"
                        step == total - 1 -> "Finish ✨"
                        else -> "Next"
                    },
                    onClick = { advancing?.cancel(); haptics.tick(); goNext() },
                    accent  = accent,
                    enabled = canProceed()
                )
            } else {
                GlowButton(
                    text    = if (form.editing) "Save changes" else "Save check-in",
                    onClick = { haptics.confirm(); save() },
                    accent  = Green,
                    // A draft resumed on the summary can still lack an answer.
                    enabled = form.mood >= 0 && form.rating > 0,
                    loading = isSaving
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// CHROME
// ─────────────────────────────────────────────────────────────────────────────

/** One segment per question; the current one is part-filled. */
@Composable
private fun SegmentedProgress(current: Int, total: Int, accent: Color, modifier: Modifier = Modifier) {
    val color by animateColorAsState(accent, tween(500), label = "segColor")
    Row(modifier.height(6.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(total) { i ->
            val target = when {
                i < current  -> 1f
                i == current -> 0.35f
                else         -> 0f
            }
            val fill by animateFloatAsState(target, tween(450, easing = EaseOutCubic), label = "seg$i")
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color.White.copy(alpha = 0.10f))
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(fill)
                        .clip(RoundedCornerShape(3.dp))
                        .background(color)
                )
            }
        }
    }
}

@Composable
private fun QHeader(n: Int, color: Color, title: String, subtitle: String? = null) {
    Column(Modifier.fillMaxWidth()) {
        Text("QUESTION $n", style = MaterialTheme.typography.labelSmall, color = color)
        Spacer(Modifier.height(8.dp))
        Text(title, style = MaterialTheme.typography.headlineLarge)
        if (subtitle != null) {
            Spacer(Modifier.height(6.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = TextMuted)
        }
    }
}

/** Glass circle button that dips when pressed. */
@Composable
private fun RoundGlassButton(
    icon: ImageVector,
    description: String,
    accent: Color,
    enabled: Boolean,
    size: Dp = 66.dp,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.88f else 1f, spring(dampingRatio = 0.45f, stiffness = 700f), label = "rgbPress")
    Box(
        Modifier
            .size(size)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(GlassFillTop, GlassFillBottom)))
            .background(accent.copy(alpha = if (enabled) 0.14f else 0.03f))
            .border(1.dp, accent.copy(alpha = if (enabled) 0.45f else 0.12f), CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                enabled = enabled,
                role = Role.Button,
                onClickLabel = description,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = if (enabled) accent else TextDim, modifier = Modifier.size(size * 0.45f))
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// QUESTIONS
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun QMood(n: Int, selected: Int, words: DayWords, onSelect: (Int) -> Unit) {
    val haptics = rememberHaptics()
    val current = MOODS.getOrNull(selected)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        QHeader(n, current?.color ?: Green, words.mood)
        Spacer(Modifier.height(20.dp))

        // Big preview of the chosen face; pops in on every change. The glow
        // lives on the static box outside AnimatedContent and crossfades its
        // colour: inside, the fade-in renders through an offscreen layer the
        // size of the box, which cut the overhanging glow square mid-pop.
        val glowColor by animateColorAsState(current?.color ?: TextDim, tween(300), label = "moodGlow")
        val glowAlpha by animateFloatAsState(if (current != null) 0.5f else 0.12f, tween(300), label = "moodGlowA")
        Box(
            Modifier.size(160.dp).radialGlow(glowColor, alpha = glowAlpha),
            contentAlignment = Alignment.Center
        ) {
            AnimatedContent(
                targetState = selected,
                transitionSpec = {
                    (scaleIn(spring(dampingRatio = 0.45f, stiffness = 380f), initialScale = 0.4f) + fadeIn(tween(150))) togetherWith
                        (scaleOut(tween(150), targetScale = 0.6f) + fadeOut(tween(150)))
                },
                label = "moodBig"
            ) { sel ->
                val m = MOODS.getOrNull(sel)
                Text(
                    m?.emoji ?: "🙂",
                    fontSize = 88.sp,
                    modifier = Modifier.graphicsLayer { alpha = if (m != null) 1f else 0.3f }
                )
            }
        }
        Text(
            current?.label ?: "Tap the face that fits",
            style = MaterialTheme.typography.titleLarge,
            color = current?.color ?: TextMuted
        )
        Spacer(Modifier.height(28.dp))

        Row(Modifier.fillMaxWidth()) {
            MOODS.forEachIndexed { i, m ->
                val sel = i == selected
                val scale by animateFloatAsState(if (sel) 1.16f else 1f, spring(dampingRatio = 0.4f, stiffness = 500f), label = "mood$i")
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(56.dp)
                            .graphicsLayer { scaleX = scale; scaleY = scale }
                            .then(if (sel) Modifier.circleGlow(m.color, 14.dp) { 0.6f } else Modifier)
                            .clip(CircleShape)
                            .background(
                                if (sel) Brush.linearGradient(listOf(m.color.copy(alpha = 0.5f), m.color.copy(alpha = 0.18f)))
                                else Brush.verticalGradient(listOf(GlassFillTop, GlassFillBottom))
                            )
                            .border(1.5.dp, if (sel) m.color else GlassBorderTop, CircleShape)
                            .clickable(role = Role.RadioButton) { haptics.confirm(); Sounds.play(Sfx.TAP, Pitch.step(i)); onSelect(i) }
                            .semantics { contentDescription = m.label; this.selected = sel },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(m.emoji, fontSize = 27.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun QWater(n: Int, value: Int, goal: Int, logged: Int, words: DayWords, volume: String?, onValue: (Int) -> Unit) {
    // Allow logging more than the goal — cap at goal+4 (or 12, whichever is
    // larger), and never below what's already logged.
    val maxValue = maxOf(goal + 4, 12, logged)
    val haptics  = rememberHaptics()
    val scope    = rememberCoroutineScope()
    val splash   = remember { Animatable(0f) }
    val hit      = value >= goal

    fun bump() = scope.launch {
        splash.snapTo(1f)
        splash.animateTo(0f, tween(1300, easing = EaseOutCubic))
    }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        QHeader(
            n, Sky, "How much water ${words.on}?",
            if (logged > 0) "You logged $logged ${if (logged == 1) "glass" else "glasses"} ${words.then}. Adjust if you missed any."
            else null
        )
        Spacer(Modifier.height(22.dp))
        Box(Modifier.radialGlow(if (hit) Green else Sky, alpha = 0.22f, scale = 1.2f)) {
            WaterGlass(
                fill = value.toFloat() / goal,
                splash = { splash.value },
                modifier = Modifier.size(width = 150.dp, height = 200.dp)
            )
        }
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                value.toString(),
                style = MaterialTheme.typography.displayLarge,
                color = if (hit) Green else Sky
            )
            Text(
                " / $goal",
                style = MaterialTheme.typography.headlineSmall,
                color = TextMuted,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }
        Text(
            if (volume != null && value > 0) "glasses · $volume" else "glasses",
            style = MaterialTheme.typography.bodySmall
        )
        // Fixed-height slot: the chip appearing must not push the +/- buttons
        // down between two taps.
        val chip by animateFloatAsState(if (hit) 1f else 0f, spring(dampingRatio = 0.4f, stiffness = 400f), label = "goalChip")
        Box(Modifier.height(44.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .graphicsLayer {
                        alpha = chip.coerceIn(0f, 1f)
                        scaleX = 0.4f + 0.6f * chip
                        scaleY = 0.4f + 0.6f * chip
                    }
                    .clip(RoundedCornerShape(100.dp))
                    .background(GreenDim)
                    .border(1.dp, Green.copy(alpha = 0.4f), RoundedCornerShape(100.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text("🎉 Goal hit!", style = MaterialTheme.typography.labelLarge, color = Green)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(36.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundGlassButton(Icons.Rounded.Remove, "One glass less", TextPrimary, enabled = value > 0) {
                haptics.tick(); Sounds.water(value, value - 1, goal); onValue(value - 1)
            }
            RoundGlassButton(Icons.Rounded.Add, "One more glass", Sky, enabled = value < maxValue) {
                if (value + 1 == goal) haptics.confirm() else haptics.tick()
                Sounds.water(value, value + 1, goal)
                onValue(value + 1)
                bump()
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("Your goal: $goal glasses per day", style = MaterialTheme.typography.bodySmall)
    }
}

/**
 * A glass that fills to [fill] (value / goal) with a two-layer animated
 * wave and rising bubbles. [splash] (0..1, read at draw time) kicks the
 * wave height up briefly after each added glass. Turns green past the goal.
 */
@Composable
private fun WaterGlass(fill: Float, splash: () -> Float, modifier: Modifier = Modifier) {
    val level by animateFloatAsState(fill.coerceIn(0f, 1f), spring(dampingRatio = 0.55f, stiffness = 55f), label = "waterLevel")
    val over = fill >= 1f
    val top by animateColorAsState(if (over) Color(0xFF5BF5C4) else Color(0xFF7FDBFF), tween(600), label = "liqTop")
    val bottom by animateColorAsState(if (over) Color(0xFF0DB888) else Color(0xFF2F7BFF), tween(600), label = "liqBottom")
    val phase = if (LocalReducedMotion.current) remember { mutableFloatStateOf(0.25f) } else
        rememberInfiniteTransition(label = "wave").animateFloat(
            0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "wavePhase"
        )
    val bubbles = remember {
        val rnd = Random(11)
        List(8) { floatArrayOf(0.12f + rnd.nextFloat() * 0.76f, rnd.nextFloat(), 0.5f + rnd.nextFloat() * 0.8f, 1.5f + rnd.nextFloat() * 2.5f) }
    }

    Canvas(modifier.semantics { contentDescription = "Water glass ${(fill * 100).toInt()} percent full" }) {
        val w = size.width
        val h = size.height
        val glass = Path().apply {
            addRoundRect(
                RoundRect(
                    rect = Rect(0f, 0f, w, h),
                    topLeft = CornerRadius(14.dp.toPx()),
                    topRight = CornerRadius(14.dp.toPx()),
                    bottomRight = CornerRadius(42.dp.toPx()),
                    bottomLeft = CornerRadius(42.dp.toPx())
                )
            )
        }
        drawPath(glass, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.03f))))

        clipPath(glass) {
            if (level > 0.003f) {
                val usable  = h * 0.9f
                val surface = h - usable * level
                val t       = phase.value * 2f * PI.toFloat()
                val amp     = (4.dp.toPx() + 12.dp.toPx() * splash()) * (if (level >= 0.999f) 0.6f else 1f)
                drawPath(wave(w, h, surface - 3.dp.toPx(), amp * 0.8f, t + 2f, w * 0.85f), top.copy(alpha = 0.4f))
                drawPath(
                    wave(w, h, surface, amp, t, w * 1.15f),
                    Brush.verticalGradient(listOf(top, bottom), startY = surface, endY = h)
                )
                // Bubbles drift up through the liquid only.
                val depth = h - surface
                bubbles.forEach { b ->
                    val y = h - ((phase.value * b[2] + b[1]) % 1f) * depth
                    if (y > surface + 6.dp.toPx()) {
                        drawCircle(Color.White.copy(alpha = 0.35f), b[3].dp.toPx(), Offset(w * b[0], y))
                    }
                }
            }
        }
        // Rim, outline and a specular stripe so it reads as glass.
        drawPath(glass, Color.White.copy(alpha = 0.30f), style = Stroke(2.dp.toPx()))
        drawLine(
            Color.White.copy(alpha = 0.22f),
            start = Offset(w * 0.13f, h * 0.10f),
            end = Offset(w * 0.13f, h * 0.62f),
            strokeWidth = 5.dp.toPx(),
            cap = StrokeCap.Round
        )
        // Quarter marks on the right edge.
        for (k in 1..3) {
            val y = h - h * 0.9f * k / 4f
            drawLine(Color.White.copy(alpha = 0.2f), Offset(w - 16.dp.toPx(), y), Offset(w - 6.dp.toPx(), y), 2.dp.toPx(), StrokeCap.Round)
        }
    }
}

private fun wave(w: Float, h: Float, y0: Float, amp: Float, t: Float, wavelength: Float): Path = Path().apply {
    moveTo(0f, h)
    lineTo(0f, y0)
    var x = 0f
    while (x <= w) {
        lineTo(x, y0 + amp * sin(2f * PI.toFloat() * x / wavelength + t))
        x += 6f
    }
    lineTo(w, y0 + amp * sin(2f * PI.toFloat() * w / wavelength + t))
    lineTo(w, h)
    close()
}

@Composable
private fun QFood(n: Int, selected: String, fromMeals: Int, words: DayWords, onSelect: (String) -> Unit) {
    val haptics = rememberHaptics()
    Column(Modifier.fillMaxWidth()) {
        QHeader(
            n, Gold, if (words.isToday) "How was your nutrition?" else "How was your nutrition ${words.on}?",
            if (fromMeals > 0) "Based on the $fromMeals ${if (fromMeals == 1) "meal" else "meals"} you logged. Change it if it's off."
            else null
        )
        Spacer(Modifier.height(24.dp))
        FOODS.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { f ->
                    val sel = selected == f.key
                    val scale by animateFloatAsState(if (sel) 1.03f else 1f, spring(dampingRatio = 0.45f, stiffness = 500f), label = "food${f.key}")
                    val emojiScale by animateFloatAsState(if (sel) 1.2f else 1f, spring(dampingRatio = 0.35f, stiffness = 420f), label = "foodE${f.key}")
                    GlassCard(
                        modifier = Modifier
                            .weight(1f)
                            .height(120.dp)
                            .graphicsLayer { scaleX = scale; scaleY = scale }
                            .semantics { role = Role.RadioButton; this.selected = sel },
                        shape = RoundedCornerShape(22.dp),
                        tint = if (sel) Gold else null,
                        borderBrush = if (sel) SolidColor(Gold) else null,
                        onClick = { haptics.confirm(); Sounds.play(Sfx.TAP); onSelect(f.key) }
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            Column(
                                Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(f.emoji, fontSize = 36.sp, modifier = Modifier.graphicsLayer { scaleX = emojiScale; scaleY = emojiScale })
                                Spacer(Modifier.height(8.dp))
                                Text(f.label, style = MaterialTheme.typography.titleSmall, color = if (sel) Gold else TextMuted)
                            }
                            if (sel) {
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(10.dp)
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(Gold),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Check, null, tint = Color(0xFF1A1300), modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        AnimatedVisibility(visible = selected == "skip", enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), tint = Coral) {
                Text(
                    "⚠️ Skipping meals can disrupt your energy and mood. Even a small snack helps.",
                    Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Coral
                )
            }
        }
    }
}

@Composable
private fun QSleep(n: Int, value: Float, goal: Float, typed: Boolean, onValue: (Float) -> Unit) {
    val haptics = rememberHaptics()
    fun nudge(by: Float) { haptics.tick(); onValue((value + by).coerceIn(0f, 12f)) }
    val quality = when {
        value >= 7f -> "Great 🌟" to Green
        value >= 5f -> "Fair ⚡" to Gold
        else        -> "Poor 😴" to Coral
    }
    Column(Modifier.fillMaxWidth()) {
        QHeader(n, Lavender, "How long did you sleep?", if (typed) "Filled in from what you added earlier." else null)
        Spacer(Modifier.height(22.dp))
        NightSky(hours = value, modifier = Modifier.fillMaxWidth().height(200.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("%.1f".format(value), style = MaterialTheme.typography.displayLarge, color = TextPrimary)
                    Text(" hrs", style = MaterialTheme.typography.headlineSmall, color = TextMuted, modifier = Modifier.padding(bottom = 8.dp))
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(quality.second.copy(alpha = 0.18f))
                        .padding(horizontal = 14.dp, vertical = 5.dp)
                ) {
                    Text(quality.first, style = MaterialTheme.typography.labelLarge, color = quality.second)
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RoundGlassButton(Icons.Rounded.Remove, "Half an hour less", TextPrimary, enabled = value > 0f, size = 46.dp) { nudge(-0.5f) }
            Slider(
                value = value,
                onValueChange = { v -> if (v != value) haptics.tick(); onValue(v) },
                valueRange = 0f..12f,
                steps = 23,
                modifier = Modifier.weight(1f).semantics { contentDescription = "Hours of sleep" },
                colors = SliderDefaults.colors(
                    thumbColor = Lavender,
                    activeTrackColor = Lavender,
                    inactiveTrackColor = Color.White.copy(alpha = 0.10f),
                    activeTickColor = Color.Transparent,
                    inactiveTickColor = Color.Transparent
                )
            )
            RoundGlassButton(Icons.Rounded.Add, "Half an hour more", Lavender, enabled = value < 12f, size = 46.dp) { nudge(0.5f) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("0h", style = MaterialTheme.typography.bodySmall)
            Text("✓ ${"%.1f".format(goal).removeSuffix(".0")}h goal", style = MaterialTheme.typography.bodySmall, color = Green)
            Text("12h", style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * Night-sky card: stars appear as the hours go up, twinkling, under a
 * crescent moon that brightens with a fuller night. [content] sits centred.
 */
@Composable
private fun NightSky(hours: Float, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    val shown by animateFloatAsState((hours / 12f).coerceIn(0f, 1f), tween(500), label = "starsShown")
    val twinkle = if (LocalReducedMotion.current) remember { mutableFloatStateOf(0f) } else
        rememberInfiniteTransition(label = "twinkle").animateFloat(
            0f, 1f, infiniteRepeatable(tween(3000, easing = LinearEasing)), label = "tw"
        )
    val stars = remember {
        val rnd = Random(7)
        List(46) { floatArrayOf(rnd.nextFloat(), rnd.nextFloat() * 0.92f, 0.8f + rnd.nextFloat() * 1.6f, rnd.nextFloat() * 6.28f) }
    }
    Box(
        modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xCC1A1744), Color(0xCC0B1026))))
            .border(1.dp, Brush.verticalGradient(listOf(Lavender.copy(alpha = 0.35f), GlassBorderBottom)), shape),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val t = twinkle.value * 2f * PI.toFloat()
            stars.forEachIndexed { i, s ->
                val appear = ((shown * stars.size) - i).coerceIn(0f, 1f)
                if (appear > 0f) {
                    val a = appear * (0.55f + 0.45f * sin(t + s[3]))
                    drawCircle(Color.White.copy(alpha = a.coerceIn(0f, 1f)), s[2].dp.toPx(), Offset(w * s[0], h * s[1]))
                }
            }
            // Crescent moon: a disc minus an offset disc.
            val r = 22.dp.toPx()
            val c = Offset(w - 44.dp.toPx(), 42.dp.toPx())
            val moonAlpha = 0.45f + 0.55f * shown
            drawCircle(
                Brush.radialGradient(listOf(Color(0x55FFF1C1), Color.Transparent), center = c, radius = r * 3f),
                radius = r * 3f, center = c, alpha = moonAlpha
            )
            val moon = Path().apply { addOval(Rect(c, r)) }
            val bite = Path().apply { addOval(Rect(Offset(c.x - r * 0.55f, c.y - r * 0.3f), r * 0.95f)) }
            drawPath(Path.combine(PathOperation.Difference, moon, bite), Color(0xFFFFF1C1), alpha = moonAlpha)
        }
        content()
    }
}

@Composable
private fun QRating(n: Int, selected: Int, words: DayWords, onSelect: (Int) -> Unit) {
    val haptics = rememberHaptics()
    val msgs = listOf(
        "", "Rough day. Tomorrow is a fresh start 🌱", "Tough but you showed up 💙",
        "Solid day! Small wins add up 💪", "Really good! Keep shining ✨", "Incredible day! 🌟"
    )
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        QHeader(n, Gold, words.rate, words.rateHint)
        Spacer(Modifier.height(44.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (1..5).forEach { n ->
                val on = selected >= n
                val pop = remember { Animatable(1f) }
                LaunchedEffect(selected) {
                    if (on) {
                        delay((n - 1) * 60L)
                        pop.snapTo(0.55f)
                        pop.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 480f))
                    }
                }
                Box(
                    Modifier
                        .size(58.dp)
                        .then(if (on) Modifier.radialGlow(Gold, alpha = 0.35f) else Modifier)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.RadioButton,
                            onClickLabel = "$n star${if (n > 1) "s" else ""}"
                        ) { haptics.confirm(); Sounds.play(Sfx.TAP, Pitch.step(n - 1)); onSelect(n) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (on) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = "$n star${if (n > 1) "s" else ""}",
                        tint = if (on) Gold else TextDim,
                        modifier = Modifier
                            .size(50.dp)
                            .graphicsLayer { scaleX = pop.value; scaleY = pop.value }
                    )
                }
            }
        }
        Spacer(Modifier.height(32.dp))
        AnimatedContent(
            targetState = selected,
            transitionSpec = { (fadeIn(tween(250)) + slideInVertically { it / 3 }) togetherWith fadeOut(tween(150)) },
            label = "ratingMsg"
        ) { sel ->
            if (sel > 0) {
                GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), tint = Gold) {
                    Text(
                        msgs[sel],
                        Modifier.padding(16.dp).fillMaxWidth(),
                        style = MaterialTheme.typography.bodyLarge,
                        color = Gold,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                Text("Tap a star", style = MaterialTheme.typography.bodyMedium, color = TextMuted)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QSteps(n: Int, value: Int, goal: Int, words: DayWords, onValue: (Int) -> Unit) {
    val focus = LocalFocusManager.current
    val haptics = rememberHaptics()
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        QHeader(
            n, Green, "How many steps ${words.on}?",
            "We couldn't read your step count automatically. Enter it manually, or leave it at 0."
        )
        Spacer(Modifier.height(28.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text("%,d".format(value), style = MaterialTheme.typography.displayLarge, color = Green)
            Text(" steps", style = MaterialTheme.typography.headlineSmall, color = TextMuted, modifier = Modifier.padding(bottom = 8.dp))
        }
        Spacer(Modifier.height(14.dp))
        LinearProgressIndicator(
            progress = { (value.toFloat() / goal.coerceAtLeast(1)).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
            color = Green,
            trackColor = Color.White.copy(alpha = 0.10f)
        )
        Spacer(Modifier.height(20.dp))
        OutlinedTextField(
            value = if (value == 0) "" else value.toString(),
            onValueChange = { txt -> onValue(Decimals.digits(txt, 6).toIntOrNull() ?: 0) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            singleLine = true,
            placeholder = { Text("0") },
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Green,
                unfocusedBorderColor = GlassBorderTop,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
                focusedContainerColor = GlassFillTop,
                unfocusedContainerColor = GlassFillBottom,
                cursorColor = Green
            )
        )
        Spacer(Modifier.height(14.dp))
        // A guess is enough: quarters of the goal, one tap each.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            (1..5).map { (goal * it / 4f / 100f).roundToInt() * 100 }.distinct().forEach { guess ->
                GlassChip("%,d".format(guess), selected = value == guess, onClick = {
                    haptics.tick(); Sounds.play(Sfx.TAP); focus.clearFocus(); onValue(guess)
                })
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("Goal: %,d steps".format(goal), style = MaterialTheme.typography.bodySmall, color = TextDim)
    }
}

/** Optional: what the day was about, in tags and a line of text. */
@Composable
private fun QNote(n: Int, form: CheckInForm, customTags: List<String>, words: DayWords) {
    Column(Modifier.fillMaxWidth()) {
        QHeader(n, Teal, "What shaped ${words.name}?", "Pick any, or skip. Over time you'll see what goes with your good days.")
        Spacer(Modifier.height(20.dp))
        TagPicker(form.tags, customTags, { form.tags = it })
        Spacer(Modifier.height(18.dp))
        NoteField(form.note, { form.note = it })
        Spacer(Modifier.height(8.dp))
    }
}

/** Review before saving. Tapping a tile jumps back to that question. */
@Composable
private fun QSummary(
    form: CheckInForm, waterGoal: Int,
    sleep: Float, sleepEditable: Boolean,
    steps: Int, stepsEditable: Boolean,
    words: DayWords,
    onEdit: (Question) -> Unit,
    habits: @Composable () -> Unit
) {
    val m = MOODS.getOrNull(form.mood)
    val f = FOODS.firstOrNull { it.key == form.food }
    val tiles = listOf(
        SummaryTile(m?.emoji ?: "😊", "Mood", m?.label ?: "—", m?.color ?: Green, Question.MOOD),
        SummaryTile("💧", "Water", "${form.water} / $waterGoal", Sky, Question.WATER),
        SummaryTile(f?.emoji ?: "🍽️", "Food", f?.label ?: "—", Gold, Question.FOOD),
        SummaryTile("🌙", "Sleep", "%.1fh".format(sleep), Lavender, Question.SLEEP.takeIf { sleepEditable }),
        SummaryTile("⭐", "Day", if (form.rating > 0) "${form.rating} / 5" else "—", Gold, Question.RATING),
        SummaryTile("🚶", "Steps", if (steps > 0) "%,d".format(steps) else "—", Green, Question.STEPS.takeIf { stepsEditable })
    )
    val fromHealthConnect = buildList {
        if (!stepsEditable) add("steps")
        if (!sleepEditable) add("sleep")
    }
    Column(Modifier.fillMaxWidth()) {
        Text(if (form.editing) "YOUR ANSWERS" else "ALMOST DONE", style = MaterialTheme.typography.labelSmall, color = Teal)
        Spacer(Modifier.height(8.dp))
        Text("Here's ${words.name}", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(6.dp))
        Text("Tap anything to change it.", style = MaterialTheme.typography.bodyMedium, color = TextMuted)
        Spacer(Modifier.height(22.dp))
        tiles.chunked(2).forEachIndexed { r, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEachIndexed { c, t ->
                    GlassCard(
                        modifier = Modifier.weight(1f).staggeredEnter(r * 2 + c),
                        shape = RoundedCornerShape(20.dp),
                        tint = t.color,
                        onClick = t.editStep?.let { s -> { onEdit(s) } }
                    ) {
                        Row(
                            Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(t.emoji, fontSize = 24.sp)
                            Column(Modifier.weight(1f)) {
                                Text(t.label.uppercase(), style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                Text(
                                    t.value,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = t.color,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        GlassCard(
            modifier = Modifier.fillMaxWidth().staggeredEnter(6),
            shape = RoundedCornerShape(20.dp),
            tint = Teal,
            onClick = { onEdit(Question.NOTE) }
        ) {
            Row(
                Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("📝", fontSize = 24.sp)
                Column(Modifier.weight(1f)) {
                    Text("NOTE AND TAGS", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    val tags = form.tags.joinToString(" ") { DayTags.emoji(it) }
                    Text(
                        listOf(tags, form.note.trim()).filter { it.isNotEmpty() }.joinToString("  ").ifEmpty { "Nothing added" },
                        style = MaterialTheme.typography.titleMedium,
                        color = if (form.tags.isEmpty() && form.note.isBlank()) TextMuted else Teal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        habits()
        if (fromHealthConnect.isNotEmpty()) {
            Text(
                "🔗 ${fromHealthConnect.joinToString(" and ").replaceFirstChar { it.uppercase() }} " +
                    "from Health Connect",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
                modifier = Modifier.padding(start = 4.dp)
            )
        }
    }
}

private data class SummaryTile(
    val emoji: String,
    val label: String,
    val value: String,
    val color: Color,
    val editStep: Question?
)

