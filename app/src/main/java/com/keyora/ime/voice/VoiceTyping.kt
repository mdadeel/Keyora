package com.keyora.ime.voice

import android.Manifest
import android.content.pm.PackageManager
import android.speech.SpeechRecognizer
import android.util.Log
import com.keyora.ime.ImeHost
import com.keyora.ime.features.Languages
import com.keyora.ime.features.Letters
import com.keyora.ime.features.ScriptWriter
import com.keyora.ime.features.UserModel
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Voice typing in the text box: starting and stopping it, the words as they are heard, and what went wrong. */
internal class VoiceTyping(private val host: ImeHost, private val onLevel: (Float) -> Unit) : VoiceInput.Events {
    private val context get() = host.context
    private val prefs get() = host.prefs
    private val input = VoiceInput(context, this)

    /** What the voice wrote so far; still replaceable. */
    private var heard = ""
    /** A space when speaking right after a word. */
    private var lead = ""
    private var caps = false
    @Volatile private var baseWriter: ScriptWriter? = null
    @Volatile private var writer: ScriptWriter? = null
    private var writerJob: Job? = null
    /** What the strip says while the microphone is in use; null when it isn't. */
    var state: String? = null
        private set
    /** What the voice is heard in; null until that is known. */
    private var language: String? = null
    val languageName: String get() = name(language ?: if (prefs.bangla) "bn" else prefs.language)

    private var startJob: Job? = null
    private var stopJob: Job? = null

    /** The Voice button. */
    fun toggle() {
        when {
            input.listening -> stop()
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED -> context.startActivity(MicPermissionActivity.intent(context))
            else -> start()
        }
    }

    /** The keyboard restarts, sometimes twice, while Android's question closes, so this waits until that has settled. */
    fun startIfJustAllowed() {
        startJob?.cancel()
        startJob = host.scope.launch {
            delay(500)
            if (host.showing && MicPermissionActivity.takeGrant()) start()
        }
    }

    private fun start() {
        host.finishWord()
        val ic = host.connection ?: return
        if (offerModel()) return
        // What a cut-off download left; until enough is here the phone's own service listens
        VoiceModels.fetchMissing(context)
        val before = host.before()
        heard = ""
        language = null
        lead = if (before.isNotEmpty() && !before.last().isWhitespace() && before.last() !in OPENERS) " " else ""
        caps = prefs.autoCapitals && ic.getCursorCapsMode(host.editor?.inputType ?: 0) != 0
        stopJob?.cancel()
        stopJob = null
        val model = UserModel.shared(context)
        val names = model.toListenFor(prefs.learnedWords, VoiceEngine.MAX_NAMES)
        val cached = baseWriter
        if (cached != null) {
            writer = cached.withUser(names, model::uses)
        } else {
            writer = null
            writerJob?.cancel()
            writerJob = host.scope.launch(Dispatchers.IO) {
                val loaded = ScriptWriter(
                    listOf("banglish.txt", "romanized.txt").asSequence().flatMap { name ->
                        context.assets.open(name).bufferedReader().use { it.readLines() }
                    }
                )
                baseWriter = loaded
                writer = loaded.withUser(names, model::uses)
            }
        }
        // Each keyboard is written in its own letters, whatever is spoken; বাংলা listens for Bangla only
        if (!input.start(tag(), prefs.voiceTest, VoiceModels.languages(prefs), if (prefs.probhat) "bn" else null, names)) return unavailable()
        state = "Starting…"
        host.clearNotice()
        host.refresh()
    }

    /** The first tap on Voice in a language offers Keyora's model for it. Another tap listens with the phone's own service. */
    private fun offerModel(): Boolean {
        val language = VoiceModels.languages(prefs).first()
        val pack = VoiceModels.toOffer(context, prefs, language) ?: return false
        prefs.voiceOffered += language
        host.showNotice("Offline voice typing for ${name(language)}: tap here to add it (${VoiceModels.bytes(context, pack) / 1_000_000} MB)", 8000) {
            prefs.voiceTest = true
            VoiceModels.fetch(context, pack)
            host.showNotice("Downloading. Until it's here, Voice uses your phone's speech service", 6000)
        }
        return true
    }

    private fun tag() = if (prefs.bangla) "bn-BD" else Languages.of(context, prefs.language)?.tag ?: "en-US"

    private fun name(code: String): String =
        Languages.name(context, code).takeIf { it != code } ?: Locale.forLanguageTag(code.substringBefore('-')).getDisplayLanguage(Locale.ENGLISH)

    /** The strip was tapped: finish and keep the text. */
    fun stopPressed() {
        if (!input.listening || state == FINISHING) end() else stop()
    }

    /** Stops listening and takes back what was heard. */
    fun cancelPressed() {
        if (heard.isNotEmpty()) host.connection?.setComposingText("", 1)
        end()
    }

    private fun stop() {
        input.stop()
        state = FINISHING
        host.refresh()
        // Some speech services never answer stopListening(); keep what was heard instead of hanging on "Finishing…"
        stopJob?.cancel()
        stopJob = host.scope.launch {
            delay(if (input.onDevice) 6000 else 2500)
            if (state == FINISHING) end()
        }
    }

    /** Keeps what was heard and stops listening, e.g. when the user starts typing. */
    fun end() {
        val active = input.listening || state != null
        stopJob?.cancel()
        stopJob = null
        if (!active) return
        input.cancel()
        host.connection?.finishComposingText()
        state = null
        host.refresh()
    }

    fun release() {
        writerJob?.cancel()
        writerJob = null
        writer = null
        baseWriter = null
        input.cancel()
        VoiceEngine.release()
    }

    override fun onVoiceLanguage(language: String) {
        this.language = language
        host.refresh()
    }

    override fun onVoiceMissing(language: String) {
        val pack = VoiceModels.pack(language) ?: return
        // After onVoiceEnd, which has its own say on the strip
        host.scope.launch {
            delay(50)
            host.showNotice("That sounds like ${name(language)}. Tap to add it (${pack.bytes / 1_000_000} MB)", 8000) {
                VoiceModels.fetch(context, pack)
                host.showNotice("${name(language)} will work in a minute")
            }
        }
    }

    override fun onVoiceReady() {
        state = "Listening"
        host.refresh()
    }

    override fun onVoiceLevel(level: Float) = onLevel(level)

    override fun onVoiceText(text: String, language: String?) {
        val bangla = if (language == null) prefs.bangla else language == "bn"
        // Keyora's own models write the marks themselves
        val said = if (language == null) VoiceInput.formatTranscript(text, bangla, english = prefs.language == "en") else text
        val inBangla = prefs.probhat
        val formatted = writer?.write(said, inBangla, latin = Languages.of(context, prefs.language)?.latin != false) ?: said
        val gap = if (formatted.isNotEmpty() && formatted[0] in ",.?!;:।\n") "" else lead
        // The words can go again, when the sentence starts over in another language
        heard = if (formatted.isEmpty()) "" else gap + if (caps && !inBangla) Letters.capital(formatted) else formatted
        host.connection?.setComposingText(heard, 1)
    }

    override fun onVoiceEnd(error: Int) {
        stopJob?.cancel()
        stopJob = null
        state = null
        if (heard.isNotEmpty()) {
            host.connection?.commitText(if (heard.endsWith('\n')) heard else "$heard ", 1)
            host.addedSpace()
            return host.refresh()
        }
        when (error) {
            0, SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> host.showNotice("Didn't hear anything. Tap Voice to try again")
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> host.showNotice("Voice typing needs the internet right now")
            SpeechRecognizer.ERROR_AUDIO -> host.showNotice("Another app is using the microphone")
            else -> unavailable(error)
        }
    }

    private fun unavailable(error: Int = 0) {
        Log.w("Keyora", "Voice typing failed, error $error")
        when {
            VoiceInput.googleSpeechOff(context) -> host.showNotice("Google's speech service is off. Tap to turn it on") { context.startActivity(MicPermissionActivity.appSettings(VoiceInput.GOOGLE_SPEECH)) }
            error == 0 -> host.showNotice("This phone has no speech service")
            error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                host.showNotice("This phone can't listen in ${Languages.name(context, prefs.language)} yet")
            else -> host.showNotice("Voice typing didn't work (error $error). Try again")
        }
    }

    private companion object {
        const val FINISHING = "Finishing…"
        const val OPENERS = "([{\"'“‘"
    }
}
