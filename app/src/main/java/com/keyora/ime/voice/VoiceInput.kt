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

/** Voice typing through the phone's own speech service. Listens only between [start] and the end of what was said. */
class VoiceInput(private val context: Context, private val events: Events) {

    interface Events {
        /** What was heard so far; it may still change until [onVoiceEnd]. */
        fun onVoiceText(text: String)
        /** Listening is over. [error] is a SpeechRecognizer error, or 0. */
        fun onVoiceEnd(error: Int)
    }

    private var recognizer: SpeechRecognizer? = null
    val listening get() = recognizer != null

    /** Starts listening for [language], e.g. "bn-BD". False when the phone has no speech service. */
    fun start(language: String): Boolean {
        cancel()
        val service = service()
        if (service == null && !SpeechRecognizer.isRecognitionAvailable(context)) return false
        val r = SpeechRecognizer.createSpeechRecognizer(context, service)
        recognizer = r
        r.setRecognitionListener(Listener(r))
        r.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        )
        return true
    }

    /** Stops the microphone; what was said still arrives. */
    fun stop() {
        recognizer?.stopListening()
    }

    /** Stops at once and reports nothing more. */
    fun cancel() {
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
            if (owner === recognizer && !text.isNullOrEmpty()) events.onVoiceText(text)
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
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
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
    }
}
