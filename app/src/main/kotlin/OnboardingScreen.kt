@file:OptIn(ExperimentalTextApi::class)

package com.healthify.app.ui.onboarding

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.healthify.app.HealthifyApp
import com.healthify.app.KEY_FERN_INTRO_SEEN
import com.healthify.app.ui.dashboard.WhatsNew
import com.healthify.app.KEY_HC_PERMS_ASKED
import com.healthify.app.KEY_NOTIF_PERM_ASKED
import com.healthify.app.analytics.Analytics
import com.healthify.app.analytics.Event
import com.healthify.app.data.db.ReminderKind
import com.healthify.app.data.db.UserEntity
import com.healthify.app.data.repository.AppRepository
import com.healthify.app.fern.FernCanvas
import com.healthify.app.fern.FernMood
import com.healthify.app.fern.FernSpecies
import com.healthify.app.fern.FernStage
import com.healthify.app.fern.FernState
import com.healthify.app.firebase.FirebaseSync
import com.healthify.app.focus.FocusArea
import com.healthify.app.health.HealthConnectManager
import com.healthify.app.notifications.ReminderChoices
import com.healthify.app.notifications.ReminderSetup
import com.healthify.app.ui.notifications.TimeStepper
import com.healthify.app.ui.theme.*
import com.healthify.app.units.BodyMetricsInput
import com.healthify.app.units.UnitSystem
import com.healthify.app.units.Units
import kotlinx.coroutines.launch

// ═══════════════════════════════════════════════════════════════════════════
// VIEW MODEL
// ═══════════════════════════════════════════════════════════════════════════

enum class OnboardingStep { WELCOME, FOCUS, TARGETS, ABOUT, REMINDERS, NOTIFICATIONS, HEALTH }

class OnboardingViewModel(
    private val repo: AppRepository,
    private val context: Context,
    private val hc: HealthConnectManager,
) : ViewModel() {

    var step by mutableStateOf(OnboardingStep.WELCOME)
    var name by mutableStateOf("")
    val focus = mutableStateListOf<FocusArea>()
    // Daily targets: the rings and the score measure against these.
    var waterGoal by mutableIntStateOf(8)
    var stepGoal  by mutableIntStateOf(10_000)
    var sleepGoal by mutableFloatStateOf(8f)
    // Optional. Only the calorie estimate uses them, when the user opts in.
    // Age is a free-text field (matches heightCm/weightKg). Parsed back to
    // Int in finish(). Empty string means "user hasn't entered one yet".
    var age  by mutableStateOf("")
    var gender by mutableStateOf("")
    val body = BodyMetricsInput()
    // Reminders.
    var checkInHour   by mutableIntStateOf(ReminderSetup.DEFAULT_CHECKIN_HOUR)
    var checkInMinute by mutableIntStateOf(0)
    var waterReminders by mutableStateOf(false)
    var moveReminder   by mutableStateOf(false)
    var windDown       by mutableStateOf(false)
    var isLoading  by mutableStateOf(false)
    var hcConnected by mutableStateOf(false)

    /** The permission steps only appear when they can do something. */
    var steps by mutableStateOf(OnboardingStep.entries.take(5))
        private set

    // Snapshot of the row at VM creation; finish() copies onto this so streak
    // counters and the fern's look are preserved when onboarding is redone.
    private var existing: UserEntity? = null

    init {
        viewModelScope.launch {
            val user = repo.getUserOnce()
            existing = user
            if (user != null) {
                if (user.name.isNotEmpty())   name     = user.name
                if (user.age > 0)             age      = user.age.toString()
                if (user.gender.isNotEmpty()) gender   = user.gender
                body.reset(UnitSystem.of(user.unitSystem), user.heightCm, user.weightKg)
                focus.addAll(FocusArea.parse(user.goals))
                waterGoal = user.waterGoalGlasses
                stepGoal  = user.stepGoal
                sleepGoal = user.sleepGoalHours
            }
            repo.findReminderByKind(ReminderKind.CHECKIN)?.let {
                checkInHour = it.hourOfDay
                checkInMinute = it.minute
            }
            val needNotif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            hcConnected = hc.isAvailable && hc.hasAllPermissions()
            val needHc = hc.isAvailable && !hcConnected
            steps = OnboardingStep.entries.filter {
                when (it) {
                    OnboardingStep.NOTIFICATIONS -> needNotif
                    OnboardingStep.HEALTH        -> needHc
                    else                         -> true
                }
            }
        }
    }

    val isLast: Boolean get() = step == steps.last()

    fun next() {
        val i = steps.indexOf(step)
        if (i in 0 until steps.lastIndex) step = steps[i + 1]
        // Leaving focus: preset the reminders that match it.
        if (step == OnboardingStep.TARGETS && i == steps.indexOf(OnboardingStep.FOCUS)) {
            waterReminders = FocusArea.WATER in focus
            moveReminder = FocusArea.MOVE in focus
            windDown = FocusArea.SLEEP in focus
        }
    }

    fun back() {
        val i = steps.indexOf(step)
        if (i > 0) step = steps[i - 1]
    }

    fun toggleFocus(f: FocusArea) { if (f in focus) focus.remove(f) else focus.add(f) }

    fun finish(onComplete: () -> Unit) = viewModelScope.launch {
        isLoading = true
        // Copy onto the existing row when present so we don't reset streaks /
        // the fern's look the user accumulated since first onboarding.
        val base = existing ?: UserEntity()
        val updated = base.copy(
            id                 = 0,
            name               = name.ifBlank { "Friend" },
            age                = age.toIntOrNull()?.coerceIn(0, 120) ?: 0,
            gender             = gender,
            // Always metric in storage; out-of-range input counts as unknown.
            heightCm           = Units.validHeightCm(body.heightCmValue()),
            weightKg           = Units.validWeightKg(body.weightKgValue()),
            unitSystem         = body.unit.key,
            // Health conditions are no longer asked (1.5.0).
            conditions         = "",
            goals              = FocusArea.store(focus.toSet()),
            waterGoalGlasses   = waterGoal,
            stepGoal           = stepGoal,
            sleepGoalHours     = sleepGoal,
            onboardingComplete = true,
        )
        repo.saveUser(updated)
        ReminderSetup.apply(
            context, repo,
            ReminderChoices(checkInHour, checkInMinute, waterReminders, moveReminder, windDown)
        )
        val prefs = context.getSharedPreferences(HealthifyApp.PREFS_FILE, Context.MODE_PRIVATE)
        // They met their fern on the welcome step; no Home intro needed.
        prefs.edit().putBoolean(KEY_FERN_INTRO_SEEN, true).apply()
        // Everything is new to them: no "What's new".
        WhatsNew.markSeen(context)
        val notificationsOn = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        Analytics.log(Event.OnboardingComplete(focus.size, notificationsOn, hcConnected))
        isLoading = false
        onComplete()
        FirebaseSync.syncUser(updated)
    }

    fun markNotificationsAsked() {
        context.getSharedPreferences(HealthifyApp.PREFS_FILE, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_NOTIF_PERM_ASKED, true).apply()
    }

    fun onHealthResult() = viewModelScope.launch {
        context.getSharedPreferences(HealthifyApp.PREFS_FILE, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_HC_PERMS_ASKED, true).apply()
        hcConnected = hc.hasAllPermissions()
    }

    class Factory(
        private val repo: AppRepository,
        private val context: Context,
        private val hc: HealthConnectManager,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>) =
            OnboardingViewModel(repo, context.applicationContext, hc) as T
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// SCREEN
// ═══════════════════════════════════════════════════════════════════════════

/** The fern every new user starts with: a fiddlehead just out of the soil. */
private val SPORE_FERN = FernState(
    stage = FernStage.SPORE, fronds = 0, fullness = 0.8f, vigor = 1f, mood = FernMood.THIRSTY,
    frost = false, reviving = false, growing = false, species = FernSpecies.BOSTON,
    unlocked = setOf(FernSpecies.BOSTON), nextUnlock = FernSpecies.MAIDENHAIR, toNextStage = 1, seed = 1L,
)

@Composable
fun OnboardingScreen(viewModel: OnboardingViewModel, hc: HealthConnectManager, onComplete: () -> Unit) {
    val vm = viewModel
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (vm.isLast) vm.finish(onComplete) else vm.next()
    }
    val hcLauncher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        vm.onHealthResult()
        if (vm.isLast) vm.finish(onComplete) else vm.next()
    }

    // Transparent: the app-wide aurora shows through.
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding()
                .padding(24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            Spacer(Modifier.height(32.dp))
            // Progress dots
            Row(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val current = vm.steps.indexOf(vm.step)
                repeat(vm.steps.size) { i ->
                    val active = i == current
                    val done   = i < current
                    val width by animateDpAsState(
                        if (active) 28.dp else 8.dp,
                        spring(dampingRatio = 0.6f, stiffness = 400f),
                        label = "dot$i"
                    )
                    val color by animateColorAsState(
                        when {
                            active -> Green
                            done   -> Green.copy(alpha = 0.45f)
                            else   -> TextDim
                        },
                        label = "dotColor$i"
                    )
                    Box(
                        Modifier
                            .padding(horizontal = 4.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(color)
                            .width(width)
                            .height(8.dp)
                    )
                }
            }
            Spacer(Modifier.height(28.dp))

            AnimatedContent(
                targetState = vm.step,
                transitionSpec = {
                    fadeIn() + slideInHorizontally { it / 4 } togetherWith
                            fadeOut() + slideOutHorizontally { -it / 4 }
                },
                label = "onboard_step"
            ) { s ->
                when (s) {
                    OnboardingStep.WELCOME       -> StepWelcome(vm)
                    OnboardingStep.FOCUS         -> StepFocus(vm)
                    OnboardingStep.TARGETS       -> StepTargets(vm)
                    OnboardingStep.ABOUT         -> StepAbout(vm)
                    OnboardingStep.REMINDERS     -> StepReminders(vm)
                    OnboardingStep.NOTIFICATIONS -> StepNotifications()
                    OnboardingStep.HEALTH        -> StepHealth(hc)
                }
            }

            Spacer(Modifier.height(32.dp))

            // CTA button: the permission steps ask; everything else moves on.
            when (vm.step) {
                OnboardingStep.NOTIFICATIONS -> GlowButton(
                    text = "Allow notifications",
                    onClick = {
                        vm.markNotificationsAsked()
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    },
                    loading = vm.isLoading
                )
                OnboardingStep.HEALTH -> GlowButton(
                    text = "Connect Health Connect",
                    onClick = { hcLauncher.launch(hc.requiredPermissions) },
                    accent = Sky,
                    loading = vm.isLoading
                )
                else -> GlowButton(
                    text    = if (vm.isLast) "Let's grow 🌱" else "Continue →",
                    onClick = { if (vm.isLast) vm.finish(onComplete) else vm.next() },
                    loading = vm.isLoading
                )
            }
            if (vm.step == OnboardingStep.NOTIFICATIONS || vm.step == OnboardingStep.HEALTH) {
                TextButton(
                    onClick = { if (vm.isLast) vm.finish(onComplete) else vm.next() },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Not now", color = TextMuted) }
            }

            if (vm.step != vm.steps.first()) {
                TextButton(onClick = { vm.back() }, modifier = Modifier.fillMaxWidth()) {
                    Text("← Back", color = TextMuted)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun StepWelcome(vm: OnboardingViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.size(150.dp).radialGlow(Green, alpha = 0.3f, scale = 1.1f)) {
                FernCanvas(SPORE_FERN, Modifier.fillMaxSize(), description = "Your fern, just sprouting")
            }
        }
        Text(
            buildAnnotatedString {
                append("Welcome to\n")
                withStyle(SpanStyle(brush = BrandGradient)) { append("Fernday") }
                append("!")
            },
            style = MaterialTheme.typography.headlineLarge.copy(fontSize = 38.sp, lineHeight = 44.sp)
        )
        Text(
            "This is your fern. Check in each day and it grows — miss a few and it droops, " +
                "but it never dies.",
            color = TextMuted
        )
        OBLabel("What should we call you?")
        OutlinedTextField(
            value = vm.name, onValueChange = { vm.name = it },
            placeholder = { Text("Your name", color = TextDim) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = textFieldColors()
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepFocus(vm: OnboardingViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text("What matters to you? 🎯", style = MaterialTheme.typography.headlineLarge)
        Text("Pick any. Your daily tips and suggested reminders follow what you choose.", color = TextMuted)
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FocusArea.entries.forEach { f ->
                Chip("${f.emoji} ${f.label}", f in vm.focus) { vm.toggleFocus(f) }
            }
        }
    }
}

@Composable
private fun StepTargets(vm: OnboardingViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text("Daily targets 🎚️", style = MaterialTheme.typography.headlineLarge)
        Text("Your rings and score measure against these. Change them any time in Profile.", color = TextMuted)
        TargetStepper(
            "💧 Water", "${vm.waterGoal} glasses",
            onMinus = { vm.waterGoal = (vm.waterGoal - 1).coerceAtLeast(3) },
            onPlus  = { vm.waterGoal = (vm.waterGoal + 1).coerceAtMost(16) },
        )
        TargetStepper(
            "🚶 Steps", "%,d".format(vm.stepGoal),
            onMinus = { vm.stepGoal = (vm.stepGoal - 1_000).coerceAtLeast(2_000) },
            onPlus  = { vm.stepGoal = (vm.stepGoal + 1_000).coerceAtMost(25_000) },
        )
        TargetStepper(
            "🌙 Sleep", "%.1f h".format(vm.sleepGoal),
            onMinus = { vm.sleepGoal = (vm.sleepGoal - 0.5f).coerceAtLeast(5f) },
            onPlus  = { vm.sleepGoal = (vm.sleepGoal + 0.5f).coerceAtMost(10f) },
        )
    }
}

@Composable
private fun TargetStepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    val haptics = rememberHaptics()
    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyMedium, color = TextMuted)
                Text(value, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = TABULAR), color = TextPrimary)
            }
            RoundButton("−", "Less $label") { haptics.tick(); onMinus() }
            Spacer(Modifier.width(10.dp))
            RoundButton("+", "More $label") { haptics.tick(); onPlus() }
        }
    }
}

@Composable
private fun RoundButton(symbol: String, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(GlassFillTop)
            .border(1.dp, GlassBorderTop, CircleShape)
            .clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(symbol, style = MaterialTheme.typography.titleLarge, color = Green) }
}

@Composable
private fun StepAbout(vm: OnboardingViewModel) {
    val body = vm.body
    val isMetric = body.unit == UnitSystem.METRIC
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Text("About you 👋", style = MaterialTheme.typography.headlineLarge)
        Text(
            "All optional. Only used for a calorie estimate, if you turn calorie counting on.",
            color = TextMuted
        )
        OBLabel("Age")
        OutlinedTextField(
            value = vm.age,
            onValueChange = { input -> vm.age = input.filter { it.isDigit() }.take(3) },
            placeholder = { Text("e.g. 28", color = TextDim) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = textFieldColors()
        )
        OBLabel("Gender")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Male", "Female", "Non-binary", "Skip").forEach { g ->
                val sel = vm.gender == g
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (sel) GreenDim else GlassFillTop)
                        .border(1.dp, if (sel) Green else GlassBorderTop, RoundedCornerShape(12.dp))
                        .clickable { vm.gender = g }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) { Text(g, style = MaterialTheme.typography.bodySmall, color = if (sel) Green else TextMuted) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            UnitSystem.entries.forEach { u ->
                val sel = body.unit == u
                Box(
                    Modifier
                        .weight(1f).clip(RoundedCornerShape(10.dp))
                        .background(if (sel) GreenDim else GlassFillTop)
                        .border(1.dp, if (sel) Green else GlassBorderTop, RoundedCornerShape(10.dp))
                        .clickable { body.switchUnit(u) }
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center
                ) { Text(u.key.replaceFirstChar { it.uppercase() }, color = if (sel) Green else TextMuted) }
            }
        }
        OBLabel("Height")
        if (isMetric) {
            BodyField(body.heightCm, body::onHeightCm, "e.g. 175", "cm", KeyboardType.Decimal, Modifier.fillMaxWidth())
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BodyField(body.heightFt, body::onHeightFt, "5", "ft", KeyboardType.Number, Modifier.weight(1f))
                BodyField(body.heightIn, body::onHeightIn, "10", "in", KeyboardType.Number, Modifier.weight(1f))
            }
        }
        OBLabel("Weight")
        BodyField(
            body.weight, body::onWeight,
            if (isMetric) "e.g. 70" else "e.g. 154",
            if (isMetric) "kg" else "lb",
            KeyboardType.Decimal, Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun StepReminders(vm: OnboardingViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Your reminders ⏰", style = MaterialTheme.typography.headlineLarge)
        Text("When should we nudge you to check in? Evenings work best.", color = TextMuted)
        TimeStepper(
            hour = vm.checkInHour,
            minute = vm.checkInMinute,
            accent = Green,
            onHourChange = { vm.checkInHour = it },
            onMinuteChange = { vm.checkInMinute = it }
        )
        ReminderToggle("💧 Water", "Five nudges, 9:00–17:00. Quiet once you hit your goal.", vm.waterReminders) {
            vm.waterReminders = it
        }
        ReminderToggle("🚶 Morning walk", "Weekdays at 7:30.", vm.moveReminder) { vm.moveReminder = it }
        ReminderToggle("🌙 Wind down", "Every night at 22:00.", vm.windDown) { vm.windDown = it }
        Text("You can change all of these later in Reminders.", style = MaterialTheme.typography.bodySmall, color = TextDim)
    }
}

@Composable
private fun ReminderToggle(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), onClick = { onChange(!checked) }) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }
            Switch(
                checked = checked,
                onCheckedChange = onChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor  = androidx.compose.ui.graphics.Color.White,
                    checkedTrackColor  = Green,
                    uncheckedThumbColor = TextMuted,
                    uncheckedTrackColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.06f)
                )
            )
        }
    }
}

@Composable
private fun StepNotifications() {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Text("Stay on track 🔔", style = MaterialTheme.typography.headlineLarge)
        Text("Fernday needs permission to send the reminders you just picked:", color = TextMuted)
        Bullet("❤️", "Your evening check-in nudge — skipped on days you've checked in.")
        Bullet("🌿", "A heads-up at 21:30 when your streak is about to end. Only then.")
        Bullet("💧", "Any water, walk or wind-down reminders you turned on.")
        Text("No ads, no marketing. You can switch each one off later.", style = MaterialTheme.typography.bodySmall, color = TextDim)
    }
}

@Composable
private fun StepHealth(hc: HealthConnectManager) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Text("Fill in steps and sleep 🔗", style = MaterialTheme.typography.headlineLarge)
        Text(
            "Fernday can read two things from Health Connect, so your rings and score reflect what " +
                "you actually did instead of what you have to type in:",
            color = TextMuted
        )
        hc.permissionRationales.forEach { r -> Bullet(r.emoji, "${r.dataType}: ${r.purpose}") }
        Text(
            "Read-only. Your readings stay on this device; only the daily totals you check in with " +
                "are synced. You grant each type separately, and can revoke them any time.",
            style = MaterialTheme.typography.bodySmall,
            color = TextDim
        )
    }
}

@Composable
private fun Bullet(emoji: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconOrb(Green) { Text(emoji, fontSize = 18.sp) }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(if (selected) GreenDim else GlassFillTop)
            .border(1.dp, if (selected) Green else GlassBorderTop, RoundedCornerShape(100.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp)
    ) { Text(text, style = MaterialTheme.typography.bodySmall, color = if (selected) Green else TextMuted) }
}

@Composable
private fun BodyField(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    unit: String,
    keyboard: KeyboardType,
    modifier: Modifier
) {
    OutlinedTextField(
        value = value, onValueChange = onChange,
        placeholder = { Text(hint, color = TextDim) },
        suffix = { Text(unit, color = TextMuted) },
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        singleLine = true,
        modifier = modifier, shape = RoundedCornerShape(14.dp),
        colors = textFieldColors()
    )
}

@Composable
private fun OBLabel(text: String) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = TextMuted)
}

@Composable
private fun textFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor   = Green,
    unfocusedBorderColor = GlassBorderTop,
    focusedTextColor     = TextPrimary,
    unfocusedTextColor   = TextPrimary,
    cursorColor          = Green,
    focusedContainerColor   = GreenDim,
    unfocusedContainerColor = GlassFillBottom
)
