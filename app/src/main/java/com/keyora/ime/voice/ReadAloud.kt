package com.keyora.ime.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * On-device Text-to-Speech helper using Android's built-in engine (0 bytes APK cost).
 * Lets users listen to text with natural pauses for , . ? ! । and newlines.
 */
class ReadAloud(
    context: Context,
    private val onState: (speaking: Boolean, error: String?) -> Unit
) {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var failed = false
    private var pendingText: String? = null
    private var pendingTag: String = "en-US"
    var speaking: Boolean = false
        private set

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (!ready) {
                failed = true
                onState(false, UNAVAILABLE)
                return@TextToSpeech
            }
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    speaking = true
                    onState(true, null)
                }

                override fun onDone(utteranceId: String?) {
                    speaking = false
                    onState(false, null)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    speaking = false
                    onState(false, "Couldn't read that text aloud.")
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    speaking = false
                    onState(false, "Couldn't read that text aloud.")
                }
            })
            pendingText?.let { text ->
                pendingText = null
                speakNow(text, pendingTag)
            }
        }
    }

    fun speak(rawText: String, languageTag: String = "en-US") {
        val text = formatForSpeech(rawText)
        if (text.isBlank()) return
        if (failed) return onState(false, UNAVAILABLE)
        if (!ready) {
            pendingText = text
            pendingTag = languageTag
            return
        }
        speakNow(text, languageTag)
    }

    private fun speakNow(text: String, languageTag: String) {
        val engine = tts ?: return
        val locale = Locale.forLanguageTag(languageTag)
        // Another language's voice would read it wrong or stay silent
        if (engine.isLanguageAvailable(locale) < TextToSpeech.LANG_AVAILABLE) {
            return onState(false, "Your phone has no ${locale.displayLanguage} voice. Add one in Android's text-to-speech settings.")
        }
        engine.language = locale
        if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_ID) != TextToSpeech.SUCCESS) {
            onState(false, "Couldn't read that text aloud.")
        }
    }

    fun stop() {
        pendingText = null
        speaking = false
        tts?.stop()
        onState(false, null)
    }

    fun release() {
        pendingText = null
        speaking = false
        tts?.stop()
        tts?.shutdown()
        tts = null
        ready = false
    }

    companion object {
        private const val UNAVAILABLE = "Text-to-speech isn't available on this phone."
        private const val UTTERANCE_ID = "keyora_read_aloud"

        /**
         * Ensures clear spacing after punctuation marks (,.?!;:) so Android TTS pauses
         * naturally at each boundary instead of running words together.
         */
        private val AFTER_PUNCT = Regex("""([,.?!;:।])([^\s\d,.?!;:।])""")
        private val SPACE_BEFORE_PUNCT = Regex("""\s+([,.?!;:।])""")
        private val RUNS_OF_SPACE = Regex("""[ \t]+""")

        internal fun formatForSpeech(raw: String): String {
            if (raw.isBlank()) return ""
            return raw
                .replace(AFTER_PUNCT, "$1 $2")
                .replace(SPACE_BEFORE_PUNCT, "$1")
                .replace(RUNS_OF_SPACE, " ")
                .trim()
        }
    }
}
