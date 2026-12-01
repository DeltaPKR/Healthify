package com.healthify.app.ui.notifications

import android.content.Context
import android.net.Uri
import android.os.PowerManager
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.content.Intent
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.healthify.app.data.db.ReminderKind
import com.healthify.app.notifications.StreakAlarm
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import com.healthify.app.data.db.ReminderEntity
import com.healthify.app.data.repository.AppRepository
import com.healthify.app.notifications.NotificationScheduler
import com.healthify.app.notifications.ReminderGroup
import com.healthify.app.notifications.ReminderPause
import com.healthify.app.notifications.ReminderTest
import com.healthify.app.notifications.ReminderTimes
import com.healthify.app.sound.Sfx
import com.healthify.app.sound.Sounds
import com.healthify.app.time.Weeks
import com.healthify.app.ui.logs.TimeField
import com.healthify.app.ui.profile.fernSwitchColors
import com.healthify.app.ui.snack.Snacks
import com.healthify.app.ui.theme.*
import kotlinx.coroutines.launch
import kotlin.math.abs

// ── Icon catalog -> (emoji, category) ────────────────────────────────────────
private data class IconChoice(val emoji: String, val category: String, val label: String)

private data class Category(val id: String, val emoji: String, val label: String)

private val CATEGORIES = listOf(
    Category("water",    "💧", "Water"),
    Category("meds",     "💊", "Meds"),
    Category("movement", "🏃", "Movement"),
    Category("wellness", "🧘", "Wellness"),
    Category("general",  "✨", "General")
)

private val ICON_CATALOG = listOf(
    IconChoice("💧", "water",    "Water"),
    IconChoice("☕", "water",    "Drink"),
    IconChoice("💊", "meds",     "Meds"),
    IconChoice("🩺", "meds",     "Health"),
    IconChoice("🏃", "movement", "Run"),
    IconChoice("🚶", "movement", "Walk"),
    IconChoice("💪", "movement", "Workout"),
    IconChoice("🧘", "wellness", "Meditate"),
    IconChoice("🌙", "wellness", "Sleep"),
    IconChoice("🛌", "wellness", "Rest"),
    IconChoice("❤️", "wellness", "Check-in"),
    IconChoice("🧠", "wellness", "Mental"),
    IconChoice("🥗", "general",  "Eat"),
    IconChoice("🍎", "general",  "Snack"),
    IconChoice("✨", "general",  "Self-care"),
    IconChoice("⏰", "general",  "Alarm"),
    IconChoice("🌿", "general",  "Habit"),
    IconChoice("🔔", "general",  "Other")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(repo: AppRepository, context: Context, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val reminders by repo.getAllReminders().collectAsState(emptyList())

    // The check-in reminder (reminders.kind = checkin) keeps its identity:
    // the user can change its time and days or switch it off, but not
    // rename or delete it, so the "already checked in → stay quiet" rule in
    // ReminderReceiver never loses the row it applies to.

    var showEditor by remember { mutableStateOf(false) }
    var editing    by remember { mutableStateOf<ReminderEntity?>(null) }
    var pausedUntil by remember { mutableLongStateOf(ReminderPause.until(context)) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }   // the expanded set of reminders

    fun setEnabled(reminder: ReminderEntity, on: Boolean) = scope.launch {
        repo.toggleReminder(reminder.id, on)
        if (on) NotificationScheduler.schedule(context, reminder.copy(enabled = true))
        else NotificationScheduler.cancel(context, reminder)
    }

    /** Deletes at once; Undo puts the same rows back and arms them again. */
    fun delete(reminders: List<ReminderEntity>) {
        Sounds.play(Sfx.REMOVE)
        scope.launch {
            reminders.forEach { NotificationScheduler.cancel(context, it); repo.deleteReminder(it) }
            Snacks.undo(
                if (reminders.size == 1) "${reminders.first().label} deleted" else "${reminders.size} reminders deleted",
                reminders.first().emoji
            ) {
                reminders.forEach { r ->
                    repo.saveReminder(r)
                    if (r.enabled) NotificationScheduler.schedule(context, r)
                }
            }
        }
    }

    // Re-checked on resume: the user may come back from system settings.
    var notificationsOn by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    var streakAlerts by remember { mutableStateOf(StreakAlarm.enabled(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationsOn = NotificationManagerCompat.from(context).areNotificationsEnabled()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val is24h = remember { DateFormat.is24HourFormat(context) }

    Scaffold(
        topBar = {
            TabHeader("Reminders", kicker = "Stay on track", onBack = onBack) {
                GlassIconButton(Icons.Default.Add, "Add reminder", {
                    editing = null
                    showEditor = true
                }, tint = Green)
            }
        },
        containerColor = Color.Transparent,
        // The floating nav + LocalBottomBarClearance own the bottom inset.
        contentWindowInsets = WindowInsets(0)
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ── Notifications blocked: nothing below can reach the user ──
            if (!notificationsOn) {
                GlassCard(Modifier.fillMaxWidth(), tint = Coral) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Notifications are off", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Text(
                            "Android is blocking Fernday's notifications, so these reminders can't reach you.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                        Spacer(Modifier.height(12.dp))
                        GhostButton("Open notification settings", {
                            context.startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }, Modifier.fillMaxWidth(), color = Coral)
                    }
                }
            }

            PauseCard(
                until    = pausedUntil,
                is24h    = is24h,
                onPause  = { pausedUntil = ReminderPause.pause(context, it) },
                onResume = { ReminderPause.resume(context); pausedUntil = 0L }
            )

            // ── Category summary ──────────────────────────────────────────
            val cats = reminders.groupBy { it.category }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(
                    "water"    to (Sky      to "💧"),
                    "meds"     to (Coral    to "💊"),
                    "wellness" to (Lavender to "🧘")
                ).forEach { (cat, pair) ->
                    val (color, icon) = pair
                    val count = cats[cat]?.count { it.enabled } ?: 0
                    GlassCard(Modifier.weight(1f), shape = RoundedCornerShape(20.dp), tint = color) {
                        Column(
                            Modifier.padding(14.dp).fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(icon, fontSize = 22.sp)
                            Text(count.toString(),
                                style = MaterialTheme.typography.headlineSmall, color = color)
                            Text(cat.replaceFirstChar { it.uppercase() },
                                style = MaterialTheme.typography.bodySmall, color = TextMuted,
                                maxLines = 1, softWrap = false,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            // ── Reminders list / empty state ──────────────────────────────
            if (reminders.isEmpty()) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.padding(28.dp).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("🔕", fontSize = 38.sp)
                        Text("No reminders yet",
                            style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                        Text(
                            "Tap + above to create your first reminder. We'll nudge you at the time you choose.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextMuted,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(6.dp))
                        GlowButton("+ Add reminder", onClick = {
                            editing = null
                            showEditor = true
                        })
                    }
                }
            } else {
                Text("YOUR REMINDERS",
                    style = MaterialTheme.typography.labelSmall, color = TextMuted,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp))

                ReminderGroup.of(reminders).forEach { group ->
                    val key = group.first.let { "${it.label}|${it.emoji}|${it.category}|${it.repeatDays}" }
                    if (group.isSet) ReminderSetCard(
                        group    = group,
                        is24h    = is24h,
                        expanded = open == key,
                        onExpand = { open = if (open == key) null else key },
                        onToggle = { on -> group.reminders.forEach { setEnabled(it, on) } },
                        onDelete = { delete(group.reminders) }
                    )
                    if (!group.isSet || open == key) group.reminders.forEach { reminder ->
                        ReminderCard(
                            reminder    = reminder,
                            badge       = when {
                                reminder.kind == ReminderKind.CHECKIN -> "CHECK-IN"
                                reminder.kind.isNotEmpty()            -> "HABIT"
                                else                                  -> null
                            },
                            is24h       = is24h,
                            onToggle    = { setEnabled(reminder, it) },
                            onEdit      = {
                                // Rows the app manages (the check-in, habits)
                                // open too, with their name, category and
                                // delete locked (lockedIdentity).
                                editing = reminder
                                showEditor = true
                            },
                            onDelete    = { delete(listOf(reminder)) },
                            modifier    = if (group.isSet) Modifier.padding(start = 20.dp) else Modifier
                        )
                    }
                }
            }

            // ── Smart nudges: the app's own, not reminder rows ────────────
            Text("SMART NUDGES",
                style = MaterialTheme.typography.labelSmall, color = TextMuted,
                modifier = Modifier.padding(start = 4.dp, top = 12.dp))
            GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    IconOrb(Gold) { Text("🌿", fontSize = 20.sp) }
                    Column(Modifier.weight(1f)) {
                        Text("Streak heads-up", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        Text(
                            "At ${formatTime(StreakAlarm.HOUR, StreakAlarm.MINUTE, is24h)}, only if you haven't " +
                                "checked in and a streak of 2+ days is at stake.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                    Switch(
                        checked = streakAlerts,
                        onCheckedChange = { on ->
                            streakAlerts = on
                            StreakAlarm.setEnabled(context, on)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor      = Color.White,
                            checkedTrackColor      = Green,
                            checkedBorderColor     = Color.Transparent,
                            uncheckedThumbColor    = TextMuted,
                            uncheckedTrackColor    = Color.White.copy(alpha = 0.06f),
                            uncheckedBorderColor   = Color.White.copy(alpha = 0.18f)
                        )
                    )
                }
            }

            if (notificationsOn) LateRemindersCard(context)

            Spacer(Modifier.height(32.dp))
            Spacer(Modifier.height(LocalBottomBarClearance.current))
        }
    }

    // ── Add / edit dialog ────────────────────────────────────────────────
    if (showEditor) {
        ReminderEditorDialog(
            initial = editing,
            lockedIdentity = editing?.kind?.isNotEmpty() == true,
            is24h = is24h,
            onDismiss = { showEditor = false },
            onSave = { results ->
                showEditor = false
                Sounds.play(Sfx.POP)
                val before = editing
                scope.launch {
                    // Cancel any prior alarm (matches by reminder id) before
                    // writing the new state, so an in-flight fire can't race
                    // with the upcoming schedule call.
                    if (before != null) NotificationScheduler.cancel(context, before)
                    results.forEach { result ->
                        val newId = repo.saveReminder(result).toInt()
                        val saved = result.copy(id = if (result.id == 0) newId else result.id)
                        if (saved.enabled) {
                            NotificationScheduler.schedule(context, saved)
                        } else {
                            // Saved as disabled — ensure no stale alarm survives.
                            NotificationScheduler.cancel(context, saved)
                        }
                    }
                }
            },
            onDelete = if (editing != null && editing?.kind.isNullOrEmpty()) {
                {
                    val target = editing!!
                    showEditor = false
                    delete(listOf(target))
                }
            } else null
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// REMINDER CARD
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun ReminderCard(
    reminder: ReminderEntity,
    /** Set for a reminder the app manages: shown instead of the trash button. */
    badge: String?,
    is24h: Boolean,
    onToggle: (Boolean) -> Unit,
    onEdit:   () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val catColor = categoryColor(reminder.category)

    // A row with a badge (the check-in, a habit): tap edits its time and
    // days, the badge stands where the trash button would be, and the Switch
    // stays so the user can still mute it. See ReminderReceiver for why
    // these rows have to keep their identity.
    val daysLabel = daysSummary(reminder.repeatDays.split(",").mapNotNull { it.trim().toIntOrNull() })

    GlassCard(
        modifier = modifier.fillMaxWidth().then(
            if (!reminder.enabled) Modifier.alpha(0.55f) else Modifier
        ),
        shape   = RoundedCornerShape(20.dp),
        onClick = onEdit
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment     = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            IconOrb(catColor) { Text(reminder.emoji, fontSize = 20.sp) }

            Column(Modifier.weight(1f)) {
                Text(
                    reminder.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        formatTime(reminder.hourOfDay, reminder.minute, is24h),
                        style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = TABULAR),
                        color = catColor
                    )
                    Text(
                        "  ·  $daysLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                }
            }

            if (badge != null) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(GreenDim)
                        .border(1.dp, Green.copy(alpha = 0.35f), RoundedCornerShape(100.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = Green
                    )
                }
            } else {
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Coral.copy(alpha = 0.12f))
                        .border(1.dp, Coral.copy(alpha = 0.3f), CircleShape)
                        .clickable(onClickLabel = "Delete reminder", onClick = onDelete),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Delete, "Delete reminder", tint = Coral,
                        modifier = Modifier.size(18.dp))
                }
            }

            Switch(
                checked = reminder.enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor      = Color.White,
                    checkedTrackColor      = Green,
                    checkedBorderColor     = Color.Transparent,
                    uncheckedThumbColor    = TextMuted,
                    uncheckedTrackColor    = Color.White.copy(alpha = 0.06f),
                    uncheckedBorderColor   = Color.White.copy(alpha = 0.18f)
                )
            )
        }
    }

}

/** Several reminders that are the same thing: one switch, their times, and a tap to open them up. */
@Composable
private fun ReminderSetCard(
    group: ReminderGroup,
    is24h: Boolean,
    expanded: Boolean,
    onExpand: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val first = group.first
    val color = categoryColor(first.category)
    GlassCard(
        Modifier.fillMaxWidth().then(if (!group.anyEnabled) Modifier.alpha(0.55f) else Modifier),
        shape = RoundedCornerShape(20.dp),
        tint = color.takeIf { expanded },
        onClick = onExpand
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            IconOrb(color) { Text(first.emoji, fontSize = 20.sp) }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(first.label, style = MaterialTheme.typography.titleSmall, color = TextPrimary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(6.dp))
                    Text("× ${group.reminders.size}", style = MaterialTheme.typography.labelMedium, color = color)
                }
                Text(
                    group.reminders.joinToString("  ") { wholeTime(it.hourOfDay, it.minute, is24h) },
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = TABULAR),
                    color = color, maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Text(
                    daysSummary(first.repeatDays.split(",").mapNotNull { it.trim().toIntOrNull() }) +
                        if (expanded) " · tap to close" else " · tap to change",
                    style = MaterialTheme.typography.bodySmall, color = TextMuted, maxLines = 1
                )
            }
            if (expanded) Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Coral.copy(alpha = 0.12f))
                    .border(1.dp, Coral.copy(alpha = 0.3f), CircleShape)
                    .clickable(onClickLabel = "Delete all of these", onClick = onDelete),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Default.Delete, "Delete all of these", tint = Coral, modifier = Modifier.size(18.dp)) }
            Switch(checked = group.anyEnabled, onCheckedChange = onToggle, colors = fernSwitchColors())
        }
    }
}

/** All reminders quiet for a while, or the note that they are. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PauseCard(until: Long, is24h: Boolean, onPause: (ReminderPause.Length) -> Unit, onResume: () -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    if (until > 0L) {
        val at = Instant.ofEpochMilli(until).atZone(ZoneId.systemDefault())
        GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), tint = Gold) {
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("⏸️", fontSize = 22.sp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Reminders are paused", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text(
                        "Until ${at.format(DateTimeFormatter.ofPattern("EEEE", Locale.US))}, ${formatTime(at.hour, at.minute, is24h)}",
                        style = MaterialTheme.typography.bodySmall, color = TextMuted
                    )
                }
                TextButton(onClick = { choosing = false; onResume() }) { Text("Resume", color = Gold) }
            }
        }
        return
    }
    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), onClick = { choosing = !choosing }) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("⏸️", fontSize = 20.sp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Pause reminders", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    if (!choosing) Text("On holiday, unwell, or just for today", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
            }
            AnimatedVisibility(visible = choosing) {
                FlowRow(
                    Modifier.padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ReminderPause.Length.entries.forEach { l ->
                        GlassChip(l.label, selected = false, onClick = { choosing = false; onPause(l) }, color = Gold)
                    }
                }
            }
        }
    }
}

/** Phones that close background apps delay or drop alarms: where to allow them, and a way to check. */
@Composable
private fun LateRemindersCard(context: Context) {
    val restricted = remember {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isIgnoringBatteryOptimizations(context.packageName) == false
    }
    Text("LATE OR MISSING?",
        style = MaterialTheme.typography.labelSmall, color = TextMuted,
        modifier = Modifier.padding(start = 4.dp, top = 12.dp))
    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(
                if (restricted) "Some phones hold reminders back to save battery. If yours come late, let Fernday run " +
                    "without battery limits, and send a test to check the sound."
                else "Fernday already runs without battery limits. Send a test to check the sound.",
                style = MaterialTheme.typography.bodySmall, color = TextMuted
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (restricted) GhostButton("Battery settings", {
                    val intents = listOf(
                        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    )
                    intents.firstOrNull { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }
                }, Modifier.weight(1f), height = 44.dp)
                GhostButton("Send a test", { ReminderTest.send(context) }, Modifier.weight(1f), height = 44.dp)
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// EDITOR DIALOG: name, icon picker, time, save/delete
// ─────────────────────────────────────────────────────────────────────────────

private fun categoryColor(id: String): Color = when (id) {
    "water"    -> Sky
    "meds"     -> Coral
    "movement" -> Green
    "wellness" -> Lavender
    "habit"    -> Teal
    else       -> Gold
}

/** A reminder time in the phone's 12- or 24-hour style. */
internal fun formatTime(hour: Int, minute: Int, is24h: Boolean): String =
    LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        .format(DateTimeFormatter.ofPattern(if (is24h) "HH:mm" else "h:mm a", Locale.getDefault()))

/** [formatTime] that never breaks before its AM/PM, for times listed in a row. */
private fun wholeTime(hour: Int, minute: Int, is24h: Boolean): String =
    formatTime(hour, minute, is24h).replace(' ', ' ')

/** "Every day" / "Weekdays" / "Weekends", else the day initials (1 = Mon). */
private fun daysSummary(days: Collection<Int>): String {
    val set = days.filter { it in 1..7 }.toSet()
    return when (set) {
        (1..7).toSet()       -> "Every day"
        setOf(1, 2, 3, 4, 5) -> "Weekdays"
        setOf(6, 7)          -> "Weekends"
        emptySet<Int>()      -> "No days"
        else -> set.sorted().joinToString(" ") { "MTWTFSS"[it - 1].toString() }
    }
}

/**
 * Add or edit a reminder. With [lockedIdentity] (the check-in reminder)
 * only the time and days can change: no name, category, icon or delete.
 */
@Composable
private fun ReminderEditorDialog(
    initial: ReminderEntity?,
    lockedIdentity: Boolean = false,
    is24h: Boolean = true,
    onDismiss: () -> Unit,
    onSave: (List<ReminderEntity>) -> Unit,
    onDelete: (() -> Unit)?
) {
    val isEdit = initial != null
    // A new reminder can be several: from, to, and every so often between.
    var several by remember { mutableStateOf(false) }
    var fromMin by remember { mutableIntStateOf(9 * 60) }
    var toMin   by remember { mutableIntStateOf(17 * 60) }
    var stepMin by remember { mutableIntStateOf(120) }
    val times = ReminderTimes.every(fromMin, toMin, stepMin)
    var label  by remember { mutableStateOf(initial?.label ?: "") }
    var emoji  by remember { mutableStateOf(initial?.emoji ?: "💧") }
    var category by remember { mutableStateOf(initial?.category ?: "water") }
    var hour   by remember { mutableStateOf(initial?.hourOfDay ?: 9) }
    var minute by remember { mutableStateOf(initial?.minute ?: 0) }
    val days = remember {
        val parsed = (initial?.repeatDays ?: "1,2,3,4,5,6,7")
            .split(",").mapNotNull { it.trim().toIntOrNull() }.toSet()
        mutableStateListOf<Int>().also { it.addAll(parsed.ifEmpty { setOf(1,2,3,4,5,6,7) }.sorted()) }
    }
    // The whole sheet takes the category's colour: corner light, field
    // focus, wheel band, day dots and the Save button.
    val accent by animateColorAsState(categoryColor(category), tween(300), label = "catAccent")

    GlassDialog(onDismiss = onDismiss, accent = accent) {
        // Header — a live preview of the reminder being built.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (isEdit) "EDIT REMINDER" else "NEW REMINDER",
                    style = MaterialTheme.typography.labelSmall,
                    color = accent
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    label.ifBlank { "Reminder" },
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    (if (several) "${times.size} a day" else formatTime(hour, minute, is24h)) + "  ·  ${daysSummary(days)}",
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = TABULAR),
                    color = TextMuted
                )
            }
            Spacer(Modifier.width(12.dp))
            Box(Modifier.size(64.dp).radialGlow(accent, alpha = 0.35f, scale = 1.2f), contentAlignment = Alignment.Center) {
                IconOrb(accent, size = 56.dp) {
                    AnimatedContent(
                        targetState = emoji,
                        transitionSpec = {
                            (scaleIn(spring(dampingRatio = 0.45f, stiffness = 420f), initialScale = 0.5f) + fadeIn()) togetherWith
                                (scaleOut(tween(120)) + fadeOut(tween(120)))
                        },
                        label = "reminderEmoji"
                    ) { e -> Text(e, fontSize = 26.sp) }
                }
            }
        }

        if (lockedIdentity) {
            Spacer(Modifier.height(12.dp))
            Text(
                if (initial?.kind == ReminderKind.CHECKIN)
                    "Your daily check-in reminder. It stays quiet on days you've already checked in."
                else "This habit's reminder. It stays quiet once you've ticked it; the habit's own days apply too.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
        } else {
            Spacer(Modifier.height(22.dp))
            FieldLabel("Name")
            OutlinedTextField(
                value = label,
                onValueChange = { if (it.length <= 40) label = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("e.g. Take vitamin D", color = TextDim) },
                shape = RoundedCornerShape(16.dp),
                colors = glassFieldColors(accent)
            )

            Spacer(Modifier.height(18.dp))
            FieldLabel("Category")
            CategoryChips(
                selected = category,
                onSelect = { newCat ->
                    if (newCat != category) {
                        category = newCat
                        // Reset emoji to first icon of the new category
                        emoji = ICON_CATALOG.first { it.category == newCat }.emoji
                    }
                }
            )

            Spacer(Modifier.height(18.dp))
            FieldLabel("Icon")
            IconGrid(category = category, selected = emoji, accent = accent) { choice -> emoji = choice.emoji }
        }

        Spacer(Modifier.height(18.dp))
        if (!isEdit) {
            FieldLabel("How often")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassChip("Once a day", selected = !several, onClick = { several = false }, color = accent)
                GlassChip("Several times", selected = several, onClick = { several = true }, color = accent)
            }
            Spacer(Modifier.height(14.dp))
        }
        if (several) SeveralTimes(
            fromMin, toMin, stepMin, times, accent, is24h,
            onFrom = { fromMin = it }, onTo = { toMin = it }, onStep = { stepMin = it }
        ) else {
            FieldLabel("Time")
            TimeStepper(
                hour = hour,
                minute = minute,
                accent = accent,
                onHourChange = { hour = it },
                onMinuteChange = { minute = it },
                is24h = is24h
            )
        }

        Spacer(Modifier.height(18.dp))
        FieldLabel("Repeats")
        DayChips(selected = days, accent = accent) { d -> if (d in days) days.remove(d) else days.add(d) }
        if (days.isEmpty()) {
            Text(
                "Pick at least one day",
                style = MaterialTheme.typography.bodySmall,
                color = Coral,
                modifier = Modifier.padding(top = 8.dp)
            )
        }

        Spacer(Modifier.height(24.dp))
        // Delete (only when editing) — full-width; can be undone.
        if (isEdit && onDelete != null) {
            GhostButton("Delete reminder", onDelete, color = Coral)
            Spacer(Modifier.height(10.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton("Cancel", onDismiss, Modifier.weight(1f))
            GlowButton(
                text = if (isEdit) "Save" else if (several) "Add ${times.size}" else "Add",
                onClick = {
                    val result = (initial ?: ReminderEntity()).copy(
                        label      = label.trim().ifBlank { "Reminder" },
                        emoji      = emoji,
                        hourOfDay  = hour,
                        minute     = minute,
                        category   = category,
                        enabled    = initial?.enabled ?: true,
                        repeatDays = days.sorted().joinToString(",")
                    )
                    onSave(if (several) ReminderTimes.expand(result, times) else listOf(result))
                },
                modifier = Modifier.weight(1f),
                accent = accent,
                enabled = days.isNotEmpty(),
                height = 52.dp
            )
        }
    }

}

/** From, to, and how often between them, with the times that makes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeveralTimes(
    fromMin: Int, toMin: Int, stepMin: Int, times: List<Int>, accent: Color, is24h: Boolean,
    onFrom: (Int) -> Unit, onTo: (Int) -> Unit, onStep: (Int) -> Unit,
) {
    TimeField("From", fromMin / 60, fromMin % 60, accent) { h, m -> onFrom(h * 60 + m) }
    Spacer(Modifier.height(8.dp))
    TimeField("Until", toMin / 60, toMin % 60, accent) { h, m -> onTo(h * 60 + m) }
    Spacer(Modifier.height(12.dp))
    FieldLabel("Every")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ReminderTimes.STEPS.forEach { s ->
            GlassChip(ReminderTimes.stepLabel(s), selected = stepMin == s, onClick = { onStep(s) }, color = accent)
        }
    }
    Spacer(Modifier.height(10.dp))
    Text(
        times.joinToString("  ") { wholeTime(it / 60, it % 60, is24h) },
        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = TABULAR), color = accent
    )
    if (times.size == ReminderTimes.MAX) Text(
        "Twelve a day at most.", style = MaterialTheme.typography.bodySmall, color = TextMuted
    )
}

// ── Category chips (explicit type picker) ────────────────────────────────────
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryChips(selected: String, onSelect: (String) -> Unit) {
    val haptics = rememberHaptics()
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        CATEGORIES.forEach { cat ->
            GlassChip(
                text = cat.label,
                selected = cat.id == selected,
                onClick = { haptics.tick(); onSelect(cat.id) },
                color = categoryColor(cat.id),
                leading = cat.emoji
            )
        }
    }
}

// ── Day-of-week dots (ISO days 1..7, in the region's order) ──────────────────
@Composable
internal fun DayChips(selected: Collection<Int>, accent: Color, onToggle: (Int) -> Unit) {
    val haptics = rememberHaptics()
    val ink = Color(0xFF06121C)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        Weeks.order().forEach { weekday ->
            val day = weekday.value
            val lbl = weekday.getDisplayName(TextStyle.NARROW, Locale.US)
            val sel = day in selected
            val scale by animateFloatAsState(if (sel) 1f else 0.92f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "day$day")
            Box(
                Modifier
                    .weight(1f)
                    .aspectRatio(1f)
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .clip(CircleShape)
                    .background(
                        if (sel) Brush.linearGradient(listOf(accent, lerp(accent, Color.White, 0.3f)))
                        else Brush.verticalGradient(listOf(GlassFillTop, GlassFillBottom))
                    )
                    .border(1.dp, if (sel) Color.White.copy(alpha = 0.18f) else GlassBorderTop, CircleShape)
                    .clickable(role = androidx.compose.ui.semantics.Role.Checkbox) { haptics.tick(); onToggle(day) }
                    .semantics {
                        contentDescription = weekday.getDisplayName(TextStyle.FULL, Locale.US)
                        this.selected = sel
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    lbl,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (sel) ink else TextMuted
                )
            }
        }
    }
}

// ── Icon grid (filtered by category) ─────────────────────────────────────────
@Composable
private fun IconGrid(category: String, selected: String, accent: Color, onSelect: (IconChoice) -> Unit) {
    val haptics = rememberHaptics()
    val filtered = ICON_CATALOG.filter { it.category == category }
    val rows = filtered.chunked(6)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { choice ->
                    val sel = choice.emoji == selected
                    val scale by animateFloatAsState(if (sel) 1.15f else 1f, spring(dampingRatio = 0.4f, stiffness = 500f), label = "icon${choice.emoji}")
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (sel) Brush.linearGradient(listOf(accent.copy(alpha = 0.30f), accent.copy(alpha = 0.10f)))
                                else Brush.verticalGradient(listOf(GlassFillTop, GlassFillBottom))
                            )
                            .border(1.dp, if (sel) accent else GlassBorderTop, RoundedCornerShape(16.dp))
                            .clickable(onClickLabel = choice.label) { haptics.tick(); onSelect(choice) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(choice.emoji, fontSize = 22.sp, modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale })
                    }
                }
                // pad short rows
                repeat(6 - row.size) {
                    Box(Modifier.weight(1f))
                }
            }
        }
    }
}

// ── Time picker (Android-alarm-style scroll wheels) ──────────────────────────
/** Hour and minute wheels, with AM/PM when the phone uses a 12-hour clock. */
@Composable
internal fun TimeStepper(
    hour: Int,
    minute: Int,
    accent: Color,
    onHourChange: (Int) -> Unit,
    onMinuteChange: (Int) -> Unit,
    is24h: Boolean = DateFormat.is24HourFormat(LocalContext.current)
) {
    val shape = RoundedCornerShape(20.dp)
    val pm = hour >= 12
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.verticalGradient(listOf(GlassFillTop, GlassFillBottom)))
            .border(1.dp, GlassBorderTop, shape)
            .padding(vertical = 12.dp, horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (is24h) WheelPicker(
            label = "HOUR",
            range = 0..23,
            value = hour,
            accent = accent,
            onValueChange = onHourChange,
            modifier = Modifier.weight(1f)
        ) else WheelPicker(
            label = "HOUR",
            range = 1..12,
            value = Hours12.hour(hour),
            accent = accent,
            onValueChange = { onHourChange(Hours12.to24(it, pm)) },
            modifier = Modifier.weight(1f),
            padded = false
        )
        Text(
            ":",
            fontSize = 32.sp,
            color = accent,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 0.dp).padding(top = 18.dp)
        )
        WheelPicker(
            label = "MIN",
            range = 0..59,
            value = minute,
            accent = accent,
            onValueChange = onMinuteChange,
            modifier = Modifier.weight(1f)
        )
        if (!is24h) {
            Spacer(Modifier.width(10.dp))
            Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassChip("AM", selected = !pm, onClick = { if (pm) onHourChange(hour - 12) }, color = accent)
                GlassChip("PM", selected = pm, onClick = { if (!pm) onHourChange(hour + 12) }, color = accent)
            }
        }
    }
}

/** 12-hour clock: 0 and 12 show as 12. */
internal object Hours12 {
    fun hour(hour24: Int): Int = if (hour24 % 12 == 0) 12 else hour24 % 12
    fun to24(hour12: Int, pm: Boolean): Int = hour12 % 12 + if (pm) 12 else 0
}

/**
 * Vertical scrolling number wheel — looks/feels like Android's alarm-clock
 * time picker. Wraps infinitely so swiping past 23 lands on 0 (hours) or 59
 * lands on 0 (minutes). Snaps to whole rows, ticks as each row passes the
 * centre, and the centred row sits on a tinted band.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WheelPicker(
    label: String,
    range: IntRange,
    value: Int,
    accent: Color,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /** Two digits ("07") or plain ("7"). */
    padded: Boolean = true
) {
    val haptics          = rememberHaptics()
    // The effect below outlives recompositions: without these it compared
    // against the value and callback of the first one, so scrolling away and
    // back to the starting value kept the value in between.
    val currentValue by rememberUpdatedState(value)
    val report       by rememberUpdatedState(onValueChange)
    val count            = range.last - range.first + 1
    val visibleCount     = 5
    val visibleHalfCount = visibleCount / 2          // 2 rows above/below center
    val itemHeight       = 40.dp

    // Repeat the value list so the wheel scrolls effectively forever in both
    // directions. baseRepeat * count items; start near the middle so the user
    // can scroll either way without hitting an edge.
    val baseRepeat = 2000
    val totalCount = baseRepeat * count

    val initialFirstVisible = remember(value, range) {
        // Place the requested `value` at the centered row when the picker
        // first lays out. firstVisibleItemIndex points to the row at the TOP
        // of the viewport, so subtract visibleHalfCount.
        val centeredIdx = (baseRepeat / 2) * count + (value - range.first)
        centeredIdx - visibleHalfCount
    }

    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialFirstVisible)
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)

    // Centered row's absolute index in the LazyColumn.
    val centeredAbsIndex by remember {
        derivedStateOf { listState.firstVisibleItemIndex + visibleHalfCount }
    }

    // Whenever the scroll comes to rest on a new row, propagate it.
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling) {
                val itemValue = (centeredAbsIndex % count) + range.first
                if (itemValue != currentValue) report(itemValue)
            }
        }
    }
    // A detent tick each time a new row crosses the centre while scrolling.
    LaunchedEffect(listState) {
        var last = centeredAbsIndex
        snapshotFlow { centeredAbsIndex }.collect { idx ->
            if (idx != last && listState.isScrollInProgress) haptics.tick()
            last = idx
        }
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = accent)
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(itemHeight * visibleCount),
            contentAlignment = Alignment.Center
        ) {
            // Selection band behind the centred row.
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(itemHeight + 4.dp)
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.14f))
                    .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            )
            LazyColumn(
                state = listState,
                flingBehavior = flingBehavior,
                modifier = Modifier.fillMaxSize()
            ) {
                items(totalCount, key = { it }) { i ->
                    val labelValue = (i % count) + range.first
                    val distance   = abs(i - centeredAbsIndex)
                    val alpha = when (distance) {
                        0    -> 1f
                        1    -> 0.5f
                        else -> 0.2f
                    }
                    val isCenter = distance == 0
                    Box(
                        Modifier
                            .height(itemHeight)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (padded) "%02d".format(labelValue) else "$labelValue",
                            style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = TABULAR),
                            fontSize = if (isCenter) 28.sp else 22.sp,
                            fontWeight = if (isCenter) FontWeight.ExtraBold else FontWeight.Medium,
                            color = TextPrimary.copy(alpha = alpha),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}
