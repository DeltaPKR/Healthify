package com.healthify.app.sound

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.util.Log
import android.view.accessibility.AccessibilityManager
import androidx.annotation.RawRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.healthify.app.HealthifyApp
import com.healthify.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** What a sound is for, which decides its switch and its volume slider. */
enum class SfxKind { EFFECT, CUE }

/**
 * Every sound in the app. All are synthesised by tools/make-sounds.mjs.
 * [soft] ones are decoration and stay quiet while TalkBack is speaking.
 */
enum class Sfx(@RawRes val res: Int, val volume: Float, val kind: SfxKind = SfxKind.EFFECT, val soft: Boolean = false) {
    TAP(R.raw.sfx_tap, 0.55f, soft = true),
    STEP(R.raw.sfx_step, 0.6f, soft = true),
    DROP(R.raw.sfx_drop, 0.8f),
    UNDROP(R.raw.sfx_undrop, 0.7f),
    POP(R.raw.sfx_pop, 0.7f),
    TICK(R.raw.sfx_tick, 0.7f),
    REMOVE(R.raw.sfx_remove, 0.65f),
    GOAL(R.raw.sfx_goal, 0.8f),
    COMPLETE(R.raw.sfx_complete, 0.85f),
    MILESTONE(R.raw.sfx_milestone, 0.9f),
    GROW(R.raw.sfx_grow, 0.85f),
    RUSTLE(R.raw.sfx_rustle, 0.8f, soft = true),
    RECORD(R.raw.sfx_record, 0.85f),
    COUNT(R.raw.sfx_count, 1f, SfxKind.CUE),
    GO(R.raw.sfx_go, 1f, SfxKind.CUE),
    DONE(R.raw.sfx_done, 1f, SfxKind.CUE),
    REST_OVER(R.raw.sfx_rest, 1f, SfxKind.CUE),
}

/** Playback rates that climb a major pentatonic scale, so rising sounds stay in tune. */
object Pitch {
    private val STEPS = floatArrayOf(1f, 9f / 8f, 5f / 4f, 3f / 2f, 5f / 3f)

    /** The rate [index] steps up the scale; two octaves at most (SoundPool's limit is 2×). */
    fun step(index: Int): Float {
        val i = index.coerceAtLeast(0)
        return (STEPS[i % STEPS.size] * (1 shl (i / STEPS.size).coerceAtMost(1))).coerceAtMost(2f)
    }

    /** A drop's pitch: higher the fuller the day's glass is. */
    fun water(total: Int, goal: Int): Float =
        0.86f + 0.42f * (total.toFloat() / goal.coerceAtLeast(1)).coerceIn(0f, 1f)
}

/**
 * Plays [Sfx]. Effects go out as interface sounds, workout cues as
 * notification sounds: both are silent when the phone is. Each kind has its
 * own switch in Profile, so the timers can stay audible with effects off.
 */
object Sounds {
    private const val TAG = "Sounds"
    private const val KEY_EFFECTS = "sound_effects"
    private const val KEY_CUES = "workout_sounds"

    private lateinit var app: Context
    private lateinit var scope: CoroutineScope
    private val banks = ConcurrentHashMap<SfxKind, Bank>()

    var effectsOn by mutableStateOf(true)
        private set
    var cuesOn by mutableStateOf(true)
        private set

    fun init(context: Context, scope: CoroutineScope) {
        app = context.applicationContext
        this.scope = scope
        val prefs = prefs()
        effectsOn = prefs.getBoolean(KEY_EFFECTS, true)
        cuesOn = prefs.getBoolean(KEY_CUES, true)
    }

    private fun prefs() = app.getSharedPreferences(HealthifyApp.PREFS_FILE, Context.MODE_PRIVATE)

    fun turnEffects(on: Boolean) {
        effectsOn = on
        prefs().edit().putBoolean(KEY_EFFECTS, on).apply()
        if (on) load(SfxKind.EFFECT) { play(Sfx.POP) }
    }

    fun turnCues(on: Boolean) {
        cuesOn = on
        prefs().edit().putBoolean(KEY_CUES, on).apply()
        if (on) load(SfxKind.CUE) { play(Sfx.GO) }
    }

    /** Loads a kind's sounds in the background; a sound played before that is skipped. */
    fun warmUp(kind: SfxKind) = load(kind, null)

    private fun load(kind: SfxKind, then: (() -> Unit)?) {
        if (banks.containsKey(kind)) { then?.invoke(); return }
        scope.launch {
            runCatching { banks.getOrPut(kind) { Bank(app, kind, then) } }
                .onFailure { Log.w(TAG, "no sounds: ${it.message}") }
        }
    }

    fun play(sfx: Sfx, rate: Float = 1f) {
        val on = if (sfx.kind == SfxKind.CUE) cuesOn else effectsOn
        if (!on || (sfx.soft && talkBackOn())) return
        banks[sfx.kind]?.play(sfx, rate)
    }

    /** The sound for a day's water going from [before] to [after] glasses. */
    fun water(before: Int, after: Int, goal: Int) = when {
        after < before -> play(Sfx.UNDROP)
        before < goal && after >= goal -> play(Sfx.GOAL)
        after > before -> play(Sfx.DROP, Pitch.water(after, goal))
        else -> Unit
    }

    private fun talkBackOn(): Boolean =
        (app.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager)?.isTouchExplorationEnabled == true

    private class Bank(context: Context, kind: SfxKind, private var onReady: (() -> Unit)?) {
        private val sounds = Sfx.entries.filter { it.kind == kind }
        private val pool = SoundPool.Builder()
            .setMaxStreams(5)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(
                        if (kind == SfxKind.CUE) AudioAttributes.USAGE_NOTIFICATION_EVENT
                        else AudioAttributes.USAGE_ASSISTANCE_SONIFICATION
                    )
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
        private val loaded = ConcurrentHashMap.newKeySet<Int>()
        private val ids: Map<Sfx, Int>

        init {
            pool.setOnLoadCompleteListener { _, id, status ->
                if (status == 0) loaded += id
                if (loaded.size == sounds.size) { onReady?.invoke(); onReady = null }
            }
            ids = sounds.associateWith { pool.load(context, it.res, 1) }
        }

        fun play(sfx: Sfx, rate: Float) {
            val id = ids[sfx]?.takeIf { it in loaded } ?: return
            pool.play(id, sfx.volume, sfx.volume, 1, 0, rate.coerceIn(0.5f, 2f))
        }
    }
}
