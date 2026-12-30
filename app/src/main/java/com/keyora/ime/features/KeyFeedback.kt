package com.keyora.ime.features

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import com.keyora.ime.theme.KeyoraPrefs
import com.keyora.ime.ui.KeyAction
import kotlin.random.Random

/** The sound and vibration of a key press, shared by the keyboard and the settings page that previews them. */
class KeyFeedback(private val context: Context, private val prefs: KeyoraPrefs) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val vibrator = if (Build.VERSION.SDK_INT >= 31) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    }

    private var pool: SoundPool? = null
    private var loaded: String? = null
    private var sound = 0
    private var ready = false
    private var playWhenReady = false

    /** Loads the chosen sound ahead of the first key press; does nothing when it is already loaded. */
    fun prepare() {
        val wanted = prefs.keySoundName.takeIf { prefs.keySound && it != PHONE }
        if (wanted == loaded) return
        release()
        loaded = wanted ?: return
        pool = SoundPool.Builder()
            .setMaxStreams(4)
            // Follows the phone's silent mode, like its own key clicks
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .build().also { p ->
                p.setOnLoadCompleteListener { _, _, status ->
                    // A sound swapped out while loading must not play in place of the new one
                    if (p !== pool) return@setOnLoadCompleteListener
                    ready = status == 0
                    if (playWhenReady) play(KeyAction.CHAR)
                    playWhenReady = false
                }
                sound = runCatching { context.assets.openFd("sounds/$wanted.wav").use { p.load(it, 1) } }.getOrDefault(0)
            }
    }

    fun play(action: KeyAction) {
        if (!prefs.keySound) return
        prepare()
        val volume = prefs.keySoundVolume / 100f
        if (loaded == null) return audio.playSoundEffect(when (action) {
            KeyAction.BACKSPACE -> AudioManager.FX_KEYPRESS_DELETE
            KeyAction.SPACE -> AudioManager.FX_KEYPRESS_SPACEBAR
            KeyAction.ENTER -> AudioManager.FX_KEYPRESS_RETURN
            else -> AudioManager.FX_KEYPRESS_STANDARD
        }, volume)
        if (!ready) return
        val pitch = when (action) {
            KeyAction.SPACE, KeyAction.ENTER -> 0.76f
            KeyAction.BACKSPACE -> 0.88f
            else -> 1f
        }
        // Slightly different each time, so fast typing doesn't sound like one repeated sample
        pool?.play(sound, volume, volume, 1, 0, pitch * (0.97f + Random.nextFloat() * 0.06f))
    }

    /** Plays the chosen sound once, waiting for it to load if it was only just picked. */
    fun preview() {
        prepare()
        if (loaded == null || ready) play(KeyAction.CHAR) else playWhenReady = true
    }

    fun buzz(view: View?) {
        if (!prefs.hapticEnabled) return
        val (ms, strength) = when (prefs.hapticLevel) {
            1 -> 10L to 70
            2 -> 18L to 150
            3 -> 28L to 255
            else -> { view?.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); return }
        }
        if (vibrator.hasVibrator()) vibrator.vibrate(VibrationEffect.createOneShot(ms, strength))
    }

    fun release() {
        pool?.release()
        pool = null
        loaded = null
        ready = false
        playWhenReady = false
    }

    companion object {
        const val PHONE = "phone"
        val SOUNDS = linkedMapOf(
            "soft" to "Soft",
            "mechanical" to "Mechanical",
            "typewriter" to "Typewriter",
            "drop" to "Drop",
            PHONE to "Phone default"
        )

        /** Older versions stored a length in milliseconds (0 = the phone's own tap) instead of a level. */
        fun levelFromMs(ms: Int): Int = when {
            ms <= 0 -> 0
            ms < 15 -> 1
            ms < 25 -> 2
            else -> 3
        }
    }
}
