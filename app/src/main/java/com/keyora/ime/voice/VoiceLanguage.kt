package com.keyora.ime.voice

import java.text.Normalizer

/** Decides which language is being spoken, from what the detector hears and what this user is likely to speak. */
internal object VoiceLanguage {
    /** The keyboard's languages are likelier, never the only ones. */
    private const val TYPED = 3f
    /** How sure it must be to leave the language in use. */
    private const val SHARE = 0.6f
    private const val AT_LEAST = 0.25f
    /** Close languages are easily mixed up, so one whose model isn't here yet must be unmistakable. */
    private const val NOT_HERE = 0.75f
    /** Bangla, English and Hindi are spoken so often here that less will do. */
    private const val EVERYDAY_NOT_HERE = 0.5f
    private val NEAR_HINDI = listOf("ur", "hi", "pa", "gu", "or")
    private const val MOMENTS = 6

    /** The language to go on in; one that [has] says isn't here only when it is unmistakable. */
    fun choose(all: Map<String, Float>, current: String, typed: Set<String>, has: (String) -> Boolean): String {
        // The Bangla model writes English too, if not as well as the English one
        val english = if (has("bn") && !has("en")) all.counting("en", "bn") else all
        // Spoken Hindi and Urdu are nearly one language, written the way this user types it; in a second or two it also passes for its neighbours
        val hindi = if ("ur" in typed && "hi" !in typed) "ur" else "hi"
        val heard = (NEAR_HINDI - hindi).fold(english) { all, near ->
            if (near == "ur" || near == "hi" || !has(near) && near !in typed && (all[near] ?: 0f) < NOT_HERE) all.counting(near, hindi) else all
        }
        heard.maxByOrNull { it.value }?.let { (language, p) ->
            val pack = VoiceModels.pack(language)
            if (pack != null && !has(language) && p >= if (pack in VoiceModels.EVERYDAY) EVERYDAY_NOT_HERE else NOT_HERE) return language
        }
        // Ukrainian only came along in the file of Russian: nobody asked for it
        fun cameAlong(language: String) = language != "en" && language !in typed && VoiceModels.pack(language)?.languages.orEmpty().any { it in typed }
        val likely = heard.filter { (language, p) -> has(language) && (p >= NOT_HERE || !cameAlong(language)) }.mapValues { (language, p) -> if (language in typed) p * TYPED else p }
        val best = likely.maxByOrNull { it.value } ?: return current
        return if (best.value >= SHARE * likely.values.sum() && heard.getValue(best.key) >= AT_LEAST) best.key else current
    }

    private fun Map<String, Float>.counting(one: String, other: String) =
        if (one in this) this - one + (other to getValue(one) + (this[other] ?: 0f)) else this

    /** The quietest moments in [sound] between [from] and [to], a few of them, not next to each other. */
    fun quiet(sound: FloatArray, from: Int, to: Int): List<Int> {
        val step = 800
        val level = (from..to step step).associateWith { at ->
            var sum = 0f
            for (i in maxOf(0, at - step) until minOf(sound.size, at + step)) sum += sound[i] * sound[i]
            sum
        }
        val found = ArrayList<Int>()
        for ((at, _) in level.entries.sortedBy { it.value })
            if (found.size < MOMENTS && found.none { kotlin.math.abs(it - at) < 3 * step }) found += at
        return found
    }

    /** Reads "1.52 bn 0.931 hi 0.020": seconds of speech and how likely each language is. */
    fun read(text: String): Pair<Float, Map<String, Float>> {
        val parts = text.split(' ')
        return parts[0].toFloat() to parts.drop(1).chunked(2).associate { (language, p) -> language to p.toFloat() }
    }
}

/** A word as heard, with its times in seconds. [join]: written without a space before it, as in Chinese. */
internal class HeardWord(val text: String, val start: Float, val end: Float, val join: Boolean = false)

/**
 * Question marks and sentence ends for Bangla: its speech model writes every word but no marks, except । at a long
 * pause. Only clear cases; a missing mark is better than a wrong one.
 */
internal object BanglaMarks {
    private const val PAUSE = 0.2f
    private val ASKS = setOf(
        "কি", "কী", "কেন", "কেনো", "কোথায়", "কই", "কখন", "কবে", "কে", "কারা", "কার", "কাকে", "কোন", "কোনটা", "কীভাবে", "কিভাবে",
        "কেমন", "কত", "কতটা", "কতক্ষণ", "কতদিন", "কয়টা", "কয়টায়", "নাকি"
    ).mapTo(HashSet(), ::plain)
    /** "I don't know why", "whoever", "somewhere" ask nothing. */
    private val TELLS = setOf("জানি", "জানিনা", "যে", "যেন", "বলো", "বলুন", "যখন", "যেখানে", "যদি", "কেউ")
    private val VERB = Regex(".+(?:ছি|ছে|ছেন|ছো|চ্ছ|ছিল|ছিলাম|ছিলেন|লাম|বেন|বে)|হবে|আছ|নেই|না|নাই|করো|করুন|যাও|যাই|খাই")
    private val NOT_VERB = Regex("কাছে|গাছে|মাছে|পাছে|তবে|কবে|যবে|.*ভাবে")
    private val STARTS = setOf(
        "আমি", "তুমি", "আপনি", "সে", "তারা", "আমরা", "তোমরা", "আপনারা", "তুই", "আজ", "আজকে", "কাল", "কালকে", "এখন", "তারপর",
        "চলো", "চলুন", "আমার", "তোমার", "আপনার", "আমাদের", "আচ্ছা", "কেন", "কোথায়", "কখন"
    ).mapTo(HashSet(), ::plain)

    /** য় and ড় can each be written as one character or two. */
    private fun plain(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFC)

    /** The words of one or more finished sentences, with marks. */
    fun mark(words: List<HeardWord>): List<HeardWord> {
        val out = ArrayList<HeardWord>(words.size)
        var from = 0
        words.forEachIndexed { i, w ->
            val next = words.getOrNull(i + 1)
            val ends = w.text.last() in "।.?!" ||
                (next != null && plain(next.text) in STARTS && next.start - w.end >= PAUSE && VERB.matches(w.text) && !NOT_VERB.matches(w.text))
            // The last words may be cut off; they get a mark only if they ask something
            if (!ends && next != null) return@forEachIndexed
            val sentence = words.subList(from, i + 1).map { plain(it.text.trimEnd('।', '.')) }
            val asks = sentence.any { it in ASKS } && sentence.none { it in TELLS }
            val mark = when {
                w.text.last() in "?!" -> ""
                asks -> "?"
                ends -> "।"
                else -> ""
            }
            // Bangla inside an English sentence keeps its full stop
            val latin = w.text.any { it in 'a'..'z' || it in 'A'..'Z' }
            for (k in from until i) out += words[k]
            out += if (latin) w else HeardWord(w.text.trimEnd('।', '.') + mark, w.start, w.end, w.join)
            from = i + 1
        }
        return out
    }
}
