package com.keyora.ime.voice

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/** Voice typing through the phone's speech service or, as a test, with Keyora's own models in any language. Listens only between [start] and the end of what was said. */
class VoiceInput(private val context: Context, private val events: Events) {

    interface Events {
        /** The microphone is on. */
        fun onVoiceReady()
        /** How loud the voice is, 0 to 1. */
        fun onVoiceLevel(level: Float)
        /** What was heard so far; it may still change until [onVoiceEnd]. [language] is null when it is the one asked for. */
        fun onVoiceText(text: String, language: String?)
        /** The language being heard, when Keyora's own models work it out. */
        fun onVoiceLanguage(language: String)
        /** Someone speaks [language], and its model isn't on this phone yet. */
        fun onVoiceMissing(language: String)
        /** Listening is over. [error] is a SpeechRecognizer error, or 0. */
        fun onVoiceEnd(error: Int)
    }

    private var recognizer: SpeechRecognizer? = null
    private var session: VoiceEngine.Session? = null
    val listening get() = recognizer != null || session != null
    /** Listening without the phone's speech service. */
    val onDevice get() = session != null

    /**
     * Starts listening. With Keyora's [own] models, if they are here and there is memory for them, in any language, those
     * in [typed] first, or in [only] one, listening for [names]; otherwise for [tag], e.g. "bn-BD". False when the phone has no speech service.
     */
    fun start(tag: String, own: Boolean, typed: List<String>, only: String?, names: List<String>): Boolean {
        cancel()
        if (own && VoiceModels.supported(context) && VoiceModels.ready(context) && (only == null || VoiceModels.has(context, only)) && VoiceModels.fits(context)) {
            session = VoiceEngine.start(context, typed, only, names, events) { session = null }
            return true
        }
        val service = service()
        if (service == null && !SpeechRecognizer.isRecognitionAvailable(context)) return false
        val r = SpeechRecognizer.createSpeechRecognizer(context, service)
        recognizer = r
        r.setRecognitionListener(Listener(r))
        r.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        )
        return true
    }

    /** Stops the microphone; what was said still arrives. */
    fun stop() {
        session?.stop()
        recognizer?.stopListening()
    }

    /** Stops at once and reports nothing more. */
    fun cancel() {
        session?.cancel()
        session = null
        recognizer?.let {
            recognizer = null
            it.cancel()
            it.destroy()
        }
    }

    /** Google's services first; an assistant app may also offer one that isn't meant for typing. Null is the phone's default. */
    private fun service(): ComponentName? {
        val found = context.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0).map { it.serviceInfo }
        return PREFERRED.firstNotNullOfOrNull { name -> found.firstOrNull { it.packageName == name } }?.let { ComponentName(it.packageName, it.name) }
    }

    private inner class Listener(private val owner: SpeechRecognizer) : RecognitionListener {
        private fun heard(results: Bundle?) {
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
            if (owner === recognizer && !text.isNullOrEmpty()) events.onVoiceText(text, null)
        }

        private fun end(error: Int) {
            // Late news from a session that was already cancelled
            if (owner !== recognizer) return
            cancel()
            events.onVoiceEnd(error)
        }

        override fun onPartialResults(partialResults: Bundle?) = heard(partialResults)
        override fun onResults(results: Bundle?) {
            heard(results)
            end(0)
        }
        override fun onError(error: Int) = end(error)
        override fun onReadyForSpeech(params: Bundle?) {
            if (owner === recognizer) events.onVoiceReady()
        }
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) {
            // Speech services report about -2 (silence) to 10 dB
            if (owner === recognizer) events.onVoiceLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
        }
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    companion object {
        const val GOOGLE_SPEECH = "com.google.android.tts"
        private val PREFERRED = listOf(GOOGLE_SPEECH, "com.google.android.googlequicksearchbox", "com.google.android.as")

        /** Google's speech service is on the phone but switched off, a common reason voice typing fails. */
        fun googleSpeechOff(context: Context): Boolean = try {
            !context.packageManager.getApplicationInfo(GOOGLE_SPEECH, 0).enabled
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }

        /** Not when it is spoken about: "a long period of time", "came to a full stop", "colon cancer". */
        private fun mark(words: String) = Regex(
            """(?i)(?<!\b(?:a|an|the|this|that|my|your|his|her|each|every|any|same|long|short|time|trial|grace|full|first|last|second|third) )""" +
                """\b(?:$words)\b(?! (?:of|between|from|when|cancer)\b)"""
        )

        private val EN_PUNCT = listOf(
            mark("""question\s+mark""") to "?",
            mark("""exclamation\s+(?:mark|point)""") to "!",
            mark("""full\s+stop""") to ".",
            mark("period") to ".",
            mark("comma") to ",",
            mark("semicolon") to ";",
            mark("colon") to ":",
            Regex("""(?i)\bnew\s+line\b""") to "\n",
            Regex("""(?i)\bnewline\b""") to "\n"
        )

        /** A whole word only: দাঁড়িয়ে holds দাঁড়ি and কমানো holds কমা. \b doesn't see Bangla vowel signs. */
        private fun spoken(words: String) = Regex("""(?<![\p{L}\p{M}])(?:$words)(?![\p{L}\p{M}])""", RegexOption.IGNORE_CASE)

        private val BN_PUNCT = listOf(
            spoken("""প্রশ্নবোধক(?:\s+চিহ্ন)?""") to "?",
            spoken("""বিস্ময়সূচক(?:\s+চিহ্ন)?""") to "!",
            spoken("""দাঁ(?:ড়|ড়)ি|dari""") to "।",
            spoken("""কমা""") to ",",
            spoken("""নতুন\s+লাইন""") to "\n"
        )

        private val SPACE_BEFORE_PUNCT = Regex("""[ \t]+([,.?!;:।])""")
        private val SPACE_AROUND_NEWLINE = Regex("""[ \t]*\n[ \t]*""")
        private val REPEATED_SPACES = Regex("""[ \t]{2,}""")

        /**
         * Turns spoken punctuation phrases into real , . ? ! । and newlines in real time,
         * removes stray spaces before punctuation, and capitalizes after sentence ends (English).
         */
        fun formatTranscript(raw: String, bangla: Boolean = false, english: Boolean = !bangla): String {
            var out = raw.trim()
            if (out.isEmpty()) return ""
            // "colon" and "period" are ordinary words in other languages
            val rules = if (bangla) BN_PUNCT else if (english) EN_PUNCT else emptyList()
            for ((pattern, mark) in rules) {
                out = out.replace(pattern, mark)
            }
            out = out
                .replace(SPACE_BEFORE_PUNCT, "$1")
                .replace(SPACE_AROUND_NEWLINE, "\n")
                .replace(REPEATED_SPACES, " ")
                .trim(' ')
            if (!bangla) {
                out = buildString(out.length) {
                    var capNext = false
                    for (c in out) {
                        // Not inside "google.com"
                        if (capNext && c.isLetter() && last().isWhitespace()) {
                            append(c.uppercaseChar())
                            capNext = false
                        } else {
                            append(c)
                            if (c in ".?!\n") capNext = true
                            else if (!c.isWhitespace()) capNext = false
                        }
                    }
                }
            }
            return out
        }
    }
}
