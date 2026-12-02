package com.healthify.app.ui.profile

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.healthify.app.AppLock
import com.healthify.app.AppLockPolicy
import com.healthify.app.focus.FocusArea
import com.healthify.app.ui.theme.*
import com.healthify.app.units.UnitSystem
import com.healthify.app.units.Units

/**
 * The app lock: on or off, and how long the app may be away before it asks
 * again. Both turning it on and turning it off ask for the phone's lock.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppLockDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var secure by remember { mutableStateOf(AppLock.deviceSecure(context)) }
    var wanted by remember { mutableStateOf<Boolean?>(null) }
    val confirm = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val on = wanted
        wanted = null
        if (result.resultCode == Activity.RESULT_OK && on != null) AppLock.turn(on)
    }
    fun change(on: Boolean) {
        val intent = AppLock.confirmIntent(context, if (on) "Turn on the app lock" else "Turn off the app lock", null)
        if (intent == null) { secure = false; return }
        wanted = on
        AppLock.leavingOnPurpose()
        confirm.launch(intent)
    }

    GlassDialog(onDismiss = onDismiss, accent = Green) {
        Text("APP LOCK", style = MaterialTheme.typography.labelSmall, color = Green)
        Spacer(Modifier.height(4.dp))
        Text("Lock Fernday", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Spacer(Modifier.height(8.dp))
        Text(
            "Asks for your phone's screen lock (fingerprint, face or PIN) when Fernday opens. " +
                "Fernday never sees it. The recent-apps list shows a blank card instead of your data.",
            style = MaterialTheme.typography.bodySmall, color = TextMuted
        )
        Spacer(Modifier.height(16.dp))
        if (!secure && !AppLock.enabled) {
            Text(
                "Your phone has no screen lock yet. Set one up in your phone's settings, then come back here.",
                style = MaterialTheme.typography.bodyMedium, color = Gold
            )
            Spacer(Modifier.height(12.dp))
            GhostButton("Open security settings", {
                runCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
            }, Modifier.fillMaxWidth())
            LifecycleResumeCheck { secure = AppLock.deviceSecure(context) }
        } else {
            SwitchRow("🔒 Lock the app", null, AppLock.enabled, onChange = ::change)
            if (AppLock.enabled) {
                Spacer(Modifier.height(16.dp))
                FieldLabel("Ask again")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppLockPolicy.AFTER_MINUTES.forEach { m ->
                        GlassChip(if (m == 1) "After 1 min" else "After $m min", selected = AppLock.afterMinutes == m,
                            onClick = { AppLock.setAfter(m) })
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("It always asks when the app starts.", style = MaterialTheme.typography.bodySmall, color = TextDim)
            }
        }
        Spacer(Modifier.height(20.dp))
        GlowButton("Done", onDismiss, height = 52.dp)
    }
}

/** Runs [check] whenever the screen comes back, e.g. from the phone's settings. */
@Composable
private fun LifecycleResumeCheck(check: () -> Unit) = androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { check() }


/** How big one glass is; water is counted in glasses. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GlassSizeDialog(ml: Int, unit: UnitSystem, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    GlassDialog(onDismiss = onDismiss, accent = Sky) {
        Text("WATER", style = MaterialTheme.typography.labelSmall, color = Sky)
        Spacer(Modifier.height(4.dp))
        Text("Your glass", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Spacer(Modifier.height(6.dp))
        Text("Water is counted in glasses. This only changes the volume shown next to them.",
            style = MaterialTheme.typography.bodySmall, color = TextMuted)
        Spacer(Modifier.height(16.dp))
        val sizes = remember(unit, ml) { (Units.glassSizes(unit) + ml).distinct().sorted() }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            sizes.forEach { s ->
                GlassChip(Units.formatVolume(s, unit), selected = s == ml, onClick = { onPick(s) }, color = Sky)
            }
        }
        Spacer(Modifier.height(20.dp))
        GhostButton("Cancel", onDismiss, Modifier.fillMaxWidth())
    }
}

/** What Fernday's tips and reminder suggestions lean towards. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FocusDialog(current: Set<FocusArea>, onSave: (Set<FocusArea>) -> Unit, onDismiss: () -> Unit) {
    var picked by remember { mutableStateOf(current) }
    GlassDialog(onDismiss = onDismiss, accent = Green) {
        Text("YOUR FOCUS", style = MaterialTheme.typography.labelSmall, color = Green)
        Spacer(Modifier.height(4.dp))
        Text("What matters most?", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Spacer(Modifier.height(6.dp))
        Text("Tips on Home lean towards these. Pick any.", style = MaterialTheme.typography.bodySmall, color = TextMuted)
        Spacer(Modifier.height(16.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FocusArea.entries.forEach { f ->
                GlassChip(f.label, selected = f in picked, leading = f.emoji,
                    onClick = { picked = if (f in picked) picked - f else picked + f })
            }
        }
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton("Cancel", onDismiss, Modifier.weight(1f))
            GlowButton("Save", { onSave(picked) }, Modifier.weight(1f), height = 52.dp)
        }
    }
}
