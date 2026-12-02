package com.healthify.app.ui.dashboard

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.healthify.app.HealthifyApp
import com.healthify.app.ui.theme.*

/**
 * "What's new", once per release that has one, for people who had the app
 * before it. New installs mark it seen when onboarding ends.
 */
object WhatsNew {
    const val KEY = "whats_new_seen"
    /** The versionCode whose news this is. */
    const val VERSION = 25

    val ITEMS = listOf(
        "📅" to "Every day has its own page. Tap the date, a day of the week or any day in Insights.",
        "🗓️" to "Insights shows a month and a year, and what tends to go with your better days.",
        "📝" to "Tags and a note for each day, and a journal to find them again. On this phone only.",
        "✅" to "Habits: your own small daily checklist, with reminders if you like.",
        "🌿" to "A home-screen widget, a Quick Settings tile and new pots for your fern.",
        "🔒" to "An app lock, sounds you can turn off, and many small fixes.",
    )

    private fun prefs(context: Context) = context.getSharedPreferences(HealthifyApp.PREFS_FILE, Context.MODE_PRIVATE)

    fun pending(context: Context): Boolean = prefs(context).getInt(KEY, 0) < VERSION

    fun markSeen(context: Context) = prefs(context).edit().putInt(KEY, VERSION).apply()
}

@Composable
fun WhatsNewDialog(onDismiss: () -> Unit) {
    GlassDialog(onDismiss = onDismiss, accent = Green) {
        Text("FERNDAY 1.6", style = MaterialTheme.typography.labelSmall, color = Green)
        Spacer(Modifier.height(4.dp))
        Text("What's new", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Spacer(Modifier.height(16.dp))
        WhatsNew.ITEMS.forEach { (emoji, text) ->
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.Top) {
                Text(emoji, fontSize = 20.sp)
                Spacer(Modifier.width(12.dp))
                Text(text, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            }
        }
        Spacer(Modifier.height(8.dp))
        GlowButton("Let's go", onDismiss, height = 52.dp)
    }
}
