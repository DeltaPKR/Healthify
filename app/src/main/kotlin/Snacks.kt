package com.healthify.app.ui.snack

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.healthify.app.HealthifyApp
import com.healthify.app.sound.Sfx
import com.healthify.app.sound.Sounds
import com.healthify.app.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class Snack(
    val id: Long,
    val text: String,
    val emoji: String?,
    val action: String?,
    val onAction: (suspend () -> Unit)?,
)

/**
 * One short message at a time over the whole app, usually with Undo. Its
 * action runs on the process scope, so undoing works after the screen that
 * showed the message is gone.
 */
object Snacks {
    private val _current = MutableStateFlow<Snack?>(null)
    val current: StateFlow<Snack?> = _current.asStateFlow()
    private var nextId = 0L

    fun show(text: String, emoji: String? = null, action: String? = null, onAction: (suspend () -> Unit)? = null) {
        _current.value = Snack(++nextId, text, emoji, action, onAction)
    }

    private const val UNDO = "Undo"

    fun undo(text: String, emoji: String? = null, onUndo: suspend () -> Unit) = show(text, emoji, UNDO, onUndo)

    fun dismiss(snack: Snack) = _current.update { if (it?.id == snack.id) null else it }

    fun act(snack: Snack) {
        dismiss(snack)
        if (snack.action == UNDO) Sounds.play(Sfx.REMOVE)
        snack.onAction?.let { HealthifyApp.instance.appScope.launch { it() } }
    }
}

/** Shows [Snacks] at the bottom of the box it's aligned in. */
@Composable
fun SnackHost(modifier: Modifier = Modifier) {
    val snack by Snacks.current.collectAsState()
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(snack?.id) {
        val s = snack ?: return@LaunchedEffect
        val base = if (s.action != null) 6_000L else 3_000L
        delay(accessibility?.calculateRecommendedTimeoutMillis(base, containsIcons = false,
            containsText = true, containsControls = s.action != null) ?: base)
        Snacks.dismiss(s)
    }
    AnimatedContent(
        targetState = snack,
        transitionSpec = {
            (slideInVertically(spring(dampingRatio = 0.75f, stiffness = 420f)) { it / 2 } + fadeIn(tween(160))) togetherWith
                (slideOutVertically(tween(160)) { it / 3 } + fadeOut(tween(140)))
        },
        contentKey = { it?.id },
        label = "snack",
        modifier = modifier
    ) { s -> if (s != null) SnackPill(s) else Spacer(Modifier.fillMaxWidth().height(0.dp)) }
}

@Composable
private fun SnackPill(s: Snack) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier
            .padding(horizontal = 16.dp)
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .glow(Color.Black, 20.dp, shape, alpha = 0.6f)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF1B2942), Color(0xFF121C30))))
            .border(1.dp, Brush.verticalGradient(listOf(GlassBorderTop, GlassBorderBottom)), shape)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (s.emoji != null) {
            Text(s.emoji, fontSize = 18.sp)
            Spacer(Modifier.width(12.dp))
        }
        Text(
            s.text,
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(vertical = 14.dp)
        )
        if (s.action != null) {
            Text(
                s.action,
                style = MaterialTheme.typography.titleSmall,
                color = Green,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(role = Role.Button) { Snacks.act(s) }
                    .padding(horizontal = 14.dp, vertical = 14.dp)
            )
        } else Spacer(Modifier.width(10.dp))
    }
}
