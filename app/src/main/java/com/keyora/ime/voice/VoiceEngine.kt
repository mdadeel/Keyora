package com.keyora.ime.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.speech.SpeechRecognizer
import android.util.Log
import org.json.JSONArray
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Speech to text on the phone itself. The model is only in memory from the tap on the microphone until shortly after;
 * audio goes from the microphone to the model and is never kept.
 */
object VoiceEngine {
    // tools/voice/keyora_voice.c
    @JvmStatic private external fun load(model: String, vad: String): Long
    @JvmStatic private external fun free(models: Long)
    @JvmStatic private external fun open(models: Long, language: String, lowCpu: Boolean): Long
    @JvmStatic private external fun push(session: Long, pcm: FloatArray, count: Int): ByteArray?
    @JvmStatic private external fun finish(session: Long): ByteArray?
    @JvmStatic private external fun close(session: Long)
    @JvmStatic private external fun loadDetector(model: String, vad: String): Long
    @JvmStatic private external fun freeDetector(detector: Long)
    @JvmStatic private external fun detect(detector: Long, pcm: FloatArray, count: Int): ByteArray?

    private const val RATE = 16_000
    /** A tenth of a second. */
    private const val STEP = RATE / 10
    /** Holds what is said while the model loads. */
    private const val BUFFER_BYTES = RATE * 2 * 5
    private const val KEEP_LOADED_MS = 30_000L
    /** Silence that ends the session by itself: after something was said, and before anything was. */
    private const val SILENCE_STEPS = 40
    private const val NOTHING_STEPS = 80
    /** The language of a sentence is checked this often, on at least [CHECK_SPEECH] seconds of speech, [CHECKS] times. */
    private const val CHECK_EVERY = RATE / 2
    private const val CHECK_SPEECH = 1.1f
    private const val CHECKS = 5

    private val main = Handler(Looper.getMainLooper())
    /** The only thread that touches the native side. */
    private val worker by lazy { Handler(HandlerThread("voice", Process.THREAD_PRIORITY_URGENT_AUDIO).apply { start() }.looper) }
    private var models = 0L
    private var loaded: String? = null
    private var detector = 0L
    private var used = false
    /** What was spoken last; the next sentence starts in it, so its words show at once. */
    private var spoken: String? = null
    private val unload = Runnable {
        if (models != 0L) free(models)
        models = 0L
        loaded = null
        if (detector != 0L) freeDetector(detector)
        detector = 0L
    }

    /** One tap on the microphone. Events arrive on the main thread, none after [cancel]. */
    class Session internal constructor(private val events: VoiceInput.Events, private val onDone: () -> Unit) {
        @Volatile internal var stopped = false
        @Volatile internal var cancelled = false

        /** Stops the microphone; what was said still arrives. */
        fun stop() { stopped = true }
        fun cancel() {
            stopped = true
            cancelled = true
        }

        internal fun tell(event: VoiceInput.Events.() -> Unit) {
            main.post { if (!cancelled) events.event() }
        }

        internal fun end(error: Int) {
            main.post {
                if (!cancelled) {
                    onDone()
                    events.onVoiceEnd(error)
                }
            }
        }
    }

    /** Listens in whatever language is spoken; those in [typed], the keyboard's, first the one in use, are likelier. */
    fun start(context: Context, typed: List<String>, events: VoiceInput.Events, onDone: () -> Unit): Session {
        val session = Session(events, onDone)
        val app = context.applicationContext
        used = true
        worker.removeCallbacks(unload)
        worker.post {
            val error = try {
                listen(app, typed, session)
            } catch (e: Throwable) {
                // UnsatisfiedLinkError or OutOfMemoryError must not take the keyboard down
                Log.w("Keyora", "On-device voice typing failed", e)
                SpeechRecognizer.ERROR_CLIENT
            }
            session.end(error)
            worker.removeCallbacks(unload)
            worker.postDelayed(unload, KEEP_LOADED_MS)
        }
        return session
    }

    /** Gives the model's memory back now, if nobody is speaking. */
    fun release() {
        if (used) worker.post(unload)
    }

    @SuppressLint("MissingPermission") // The keyboard checks it before it starts listening
    private fun listen(context: Context, typed: List<String>, session: Session): Int {
        if (session.cancelled) return 0
        val size = maxOf(BUFFER_BYTES, AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT))
        val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
        // Music would be heard as speech
        val audio = context.getSystemService(AudioManager::class.java)
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE).build()
        var hearing: Hearing? = null
        try {
            if (mic.state != AudioRecord.STATE_INITIALIZED) return SpeechRecognizer.ERROR_AUDIO
            audio.requestAudioFocus(focus)
            mic.startRecording()
            if (mic.recordingState != AudioRecord.RECORDSTATE_RECORDING) return SpeechRecognizer.ERROR_AUDIO
            session.tell { onVoiceReady() }
            hearing = Hearing(context, typed, session)
            val pcm = ShortArray(STEP)
            val samples = FloatArray(STEP)
            var quiet = 0
            while (!session.stopped) {
                val n = mic.read(pcm, 0, STEP)
                if (n < 0) return SpeechRecognizer.ERROR_AUDIO
                if (n == 0) continue
                var sum = 0f
                for (i in 0 until n) {
                    samples[i] = pcm[i] / 32768f
                    sum += samples[i] * samples[i]
                }
                // -55 dB is a quiet room, -15 dB speaking close by
                val level = ((20 * log10(sqrt(sum / n) + 1e-6f) + 55f) / 40f).coerceIn(0f, 1f)
                session.tell { onVoiceLevel(level) }
                quiet = if (hearing.push(samples, n)) 0 else quiet + 1
                if (hearing.missing != null) break
                if (quiet >= if (hearing.text.isEmpty()) NOTHING_STEPS else SILENCE_STEPS) break
            }
            if (session.cancelled) return 0
            mic.stop()
            hearing.finish()
            hearing.missing?.let { session.tell { onVoiceMissing(it) } }
            return if (hearing.text.isEmpty() && hearing.missing == null) SpeechRecognizer.ERROR_NO_MATCH else 0
        } finally {
            hearing?.close()
            mic.release()
            audio.abandonAudioFocusRequest(focus)
        }
    }

    private fun prepare(context: Context, language: String) {
        val model = VoiceModels.file(context, checkNotNull(VoiceModels.pack(language))).path
        if (loaded == model) return
        if (loaded == null) System.loadLibrary("keyora_voice")
        if (models != 0L) free(models)
        models = 0L
        loaded = null
        models = load(model, VoiceModels.vad(context).path)
        loaded = model
    }

    /**
     * One session's sentences, each in its own language. The sound since the last finished sentence is kept until its
     * language is certain: when it turns out to be another one, the right model hears it from the start.
     */
    private class Hearing(private val context: Context, typed: List<String>, private val session: Session) {
        private val typed = typed.toSet()
        private val transcript = Transcript()
        val text get() = transcript.text
        /** Unmistakably spoken, but its model isn't here. */
        var missing: String? = null
            private set
        private var language = (listOfNotNull(spoken) + typed + VoiceModels.PACKS.flatMap { it.languages }).first { VoiceModels.has(context, it) }
        private var native = 0L
        /** The sound since the last finished sentence, and where it starts in the native session, in samples. */
        private var sound = FloatArray(RATE * 10)
        private var length = 0
        private var from = 0L
        private var checks = 0
        private var checkedAt = 0

        init {
            open(language)
            if (detector == 0L) detector = loadDetector(VoiceModels.detector(context).path, VoiceModels.vad(context).path)
        }

        private fun open(language: String) {
            close()
            prepare(context, language)
            native = open(models, language, true)
            this.language = language
            from = 0
            session.tell { onVoiceLanguage(language) }
        }

        /** True when it changed what was heard. */
        fun push(samples: FloatArray, n: Int): Boolean {
            if (length + n > sound.size) sound = sound.copyOf(sound.size * 2)
            samples.copyInto(sound, length, 0, n)
            length += n
            val before = text
            val events = push(native, samples, n)
            if (!(checks < CHECKS && length - checkedAt >= CHECK_EVERY && switched())) take(events)
            return tell(before)
        }

        fun finish() {
            if (missing != null) return
            val before = text
            // A last sentence too short for a check on the way
            if (checks == 0) switched()
            if (missing == null) take(finish(native))
            tell(before)
        }

        private fun tell(before: String): Boolean {
            val now = text
            if (now == before) return false
            val written = language
            session.tell { onVoiceText(now, written) }
            return true
        }

        /** Checks the language of the sentence so far; when it is another one, starts the sentence over in that. */
        private fun switched(): Boolean {
            checkedAt = length
            val (seconds, heard) = VoiceLanguage.read(String(detect(detector, sound, length) ?: return false))
            if (seconds < CHECK_SPEECH) return false
            checks++
            val next = VoiceLanguage.choose(heard, language, typed) { VoiceModels.has(context, it) }
            if (next == language) return false
            transcript.partial(emptyList())
            if (!VoiceModels.has(context, next)) {
                missing = next
                return true
            }
            open(next)
            take(push(native, sound.copyOf(length), length))
            return true
        }

        private fun take(json: ByteArray?) {
            if (json == null || json.size <= 2) return
            val events = JSONArray(String(json, Charsets.UTF_8))
            for (i in 0 until events.length()) {
                val e = events.getJSONObject(i)
                when (e.getString("type")) {
                    "commit" -> {
                        val words = words(e.getJSONArray("words"))
                        if (words.isEmpty()) continue
                        transcript.commit(if (language == "bn") BanglaMarks.mark(words) else words)
                        spoken = language
                        next(words.last().end)
                    }
                    "partial" -> transcript.partial(words(e.getJSONArray("open")) + words(e.getJSONArray("tail")))
                }
            }
        }

        /** The sentence that ended at [end], in seconds of the native session, is done; what follows may be in another language. */
        private fun next(end: Float) {
            val done = ((end * RATE).toLong() - from).coerceIn(0, length.toLong()).toInt()
            sound.copyInto(sound, 0, done, length)
            length -= done
            from += done
            checks = 0
            checkedAt = 0
        }

        fun close() {
            if (native != 0L) close(native)
            native = 0L
        }
    }

    private fun words(list: JSONArray) = List(list.length()) {
        val w = list.getJSONObject(it)
        HeardWord(w.getString("text"), w.getDouble("start").toFloat(), w.getDouble("end").toFloat(), w.optBoolean("join"))
    }

    /** Final words, followed by those that may still change. */
    internal class Transcript {
        private var done = ""
        private var open = ""

        fun commit(words: List<HeardWord>) {
            if (words.isEmpty()) return
            done = add(done, words)
            open = ""
        }

        fun partial(words: List<HeardWord>) {
            open = add("", words)
        }

        private fun add(before: String, words: List<HeardWord>): String {
            val out = StringBuilder(before)
            for (w in words) {
                if (out.isNotEmpty() && !w.join && out.last() !in UNSPACED) out.append(' ')
                out.append(w.text)
            }
            // The engine marks a sentence broken off with "..."; nobody said that
            return out.removeSuffix("...").toString()
        }

        val text get() = if (open.isEmpty()) done else if (done.isEmpty()) open else if (done.last() in UNSPACED) done + open else "$done $open"

        private companion object {
            /** Chinese and Japanese put no space after a sentence. */
            const val UNSPACED = "。？！"
        }
    }
}
