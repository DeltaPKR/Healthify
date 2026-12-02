package com.healthify.app

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.healthify.app.ui.theme.*

/** When the app locks again. Pure. */
object AppLockPolicy {
    /** How long the app may be away before it asks again; the user picks one. */
    val AFTER_MINUTES = listOf(1, 5, 15)
    const val DEFAULT_MINUTES = 1
    /** Away on purpose (the barcode scanner, a permission sheet): longer grace. */
    const val ON_PURPOSE_MS = 10 * 60_000L

    /**
     * Whether coming back after being away since [hiddenAt] needs the lock.
     * Times are elapsedRealtime, which a clock change can't move.
     */
    fun lockOnReturn(enabled: Boolean, hiddenAt: Long?, now: Long, afterMinutes: Int, onPurpose: Boolean): Boolean {
        if (!enabled || hiddenAt == null) return false
        val grace = maxOf(afterMinutes * 60_000L, if (onPurpose) ON_PURPOSE_MS else 0L)
        return now - hiddenAt >= grace
    }

    fun label(minutes: Int): String = if (minutes == 1) "After 1 minute away" else "After $minutes minutes away"
}

/**
 * The app lock: the phone's own screen lock (fingerprint, face or PIN) in
 * front of Fernday, when the app starts and after it was away a while.
 * Fernday never sees the credential, and needs no permission for it.
 */
object AppLock : AppForeground.Listener {
    private const val KEY_ON = "app_lock"
    private const val KEY_AFTER = "app_lock_after_min"

    var enabled by mutableStateOf(false)
        private set
    var afterMinutes by mutableIntStateOf(AppLockPolicy.DEFAULT_MINUTES)
        private set
    /** Content stays hidden while true. */
    var locked by mutableStateOf(false)
        private set

    private var hiddenAt: Long? = null
    private var onPurpose = false
    private lateinit var app: Context

    private fun prefs() = app.getSharedPreferences(HealthifyApp.PREFS_FILE, Context.MODE_PRIVATE)

    fun init(context: Context) {
        app = context.applicationContext
        enabled = prefs().getBoolean(KEY_ON, false)
        afterMinutes = prefs().getInt(KEY_AFTER, AppLockPolicy.DEFAULT_MINUTES)
            .takeIf { it in AppLockPolicy.AFTER_MINUTES } ?: AppLockPolicy.DEFAULT_MINUTES
        // A fresh start always asks.
        locked = enabled
        AppForeground.addListener(this)
    }

    /** The phone has a PIN, pattern, password or biometric set up. */
    fun deviceSecure(context: Context): Boolean =
        (context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isDeviceSecure

    /** The system's "confirm it's you" screen; null when the phone has no screen lock. */
    @Suppress("DEPRECATION")
    fun confirmIntent(context: Context, title: String, detail: String?): Intent? =
        (context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager)
            .takeIf { it.isDeviceSecure }
            ?.createConfirmDeviceCredentialIntent(title, detail)

    fun turn(on: Boolean) {
        enabled = on
        locked = false
        hiddenAt = null
        prefs().edit().putBoolean(KEY_ON, on).apply()
    }

    fun setAfter(minutes: Int) {
        afterMinutes = minutes
        prefs().edit().putInt(KEY_AFTER, minutes).apply()
    }

    fun unlock() {
        locked = false
        hiddenAt = null
    }

    /** About to open something outside the app that comes back here (scanner, permission sheet). */
    fun leavingOnPurpose() { onPurpose = true }

    override fun onAppHidden() {
        hiddenAt = SystemClock.elapsedRealtime()
    }

    override fun onActivityShown(activity: Activity, first: Boolean) {
        if (first) {
            if (AppLockPolicy.lockOnReturn(enabled, hiddenAt, SystemClock.elapsedRealtime(), afterMinutes, onPurpose)) locked = true
            hiddenAt = null
            onPurpose = false
        }
        // Only the app's own screens are covered: the quick +1 has none.
        if (locked && activity is MainActivity && !LockActivity.showing) {
            activity.startActivity(Intent(activity, LockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION))
        }
    }

    /** Keeps the app's screens out of the recent-apps preview while the lock is on. */
    fun applyPrivacy(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) activity.setRecentsScreenshotEnabled(!enabled)
        else if (enabled) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}

/**
 * Covers the app until the phone's lock is confirmed. A screen of its own,
 * so it sits over dialogs too and the app underneath keeps its place.
 */
class LockActivity : ComponentActivity() {
    companion object {
        var showing = false
            private set
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showing = true
        val first = savedInstanceState == null
        setContent {
            HealthifyTheme {
                LockScreen(askNow = first, onUnlocked = { AppLock.unlock(); finish(); overridePendingTransition(0, 0) })
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) showing = false
    }
}

@Composable
private fun LockScreen(askNow: Boolean, onUnlocked: () -> Unit) {
    val activity = androidx.compose.ui.platform.LocalContext.current as ComponentActivity
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) onUnlocked()
    }
    fun ask() {
        val intent = AppLock.confirmIntent(activity, "Unlock Fernday", null)
        if (intent == null) {
            // The phone's screen lock was removed: nothing left to lock with.
            AppLock.turn(false)
            Toast.makeText(activity, "Your phone has no screen lock now, so the app lock is off", Toast.LENGTH_LONG).show()
            onUnlocked()
        } else launcher.launch(intent)
    }
    LaunchedEffect(Unit) { if (askNow) ask() }
    // Back leaves the app rather than getting past the lock.
    BackHandler { activity.moveTaskToBack(true) }
    Box(
        Modifier.fillMaxSize().background(BgDark).systemBarsPadding().padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            IconOrb(Green, size = 72.dp) { Icon(Icons.Rounded.Lock, null, tint = Green) }
            Spacer(Modifier.height(18.dp))
            Text("Fernday is locked", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
            Spacer(Modifier.height(6.dp))
            Text(
                "Use your phone's screen lock to open it.",
                style = MaterialTheme.typography.bodyMedium, color = TextMuted, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(28.dp))
            GlowButton("Unlock", { ask() }, Modifier.widthIn(min = 200.dp), height = 54.dp)
        }
    }
}

/** What's under the lock while it is coming up: nothing to see, nothing to tap. */
@Composable
fun LockCover() {
    Box(
        Modifier
            .fillMaxSize()
            .background(BgDark)
            .clickable(remember { MutableInteractionSource() }, null) { }
            .clearAndSetSemantics { contentDescription = "Fernday is locked" }
    )
}
