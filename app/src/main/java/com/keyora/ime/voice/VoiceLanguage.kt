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

    /** The language to go on in; one that [has] says isn't here only when it is unmistakable. */
    fun choose(heard: Map<String, Float>, current: String, typed: Set<String>, has: (String) -> Boolean): String {
        heard.maxByOrNull { it.value }?.let { (language, p) ->
            if (p >= NOT_HERE && !has(language) && VoiceModels.pack(language) != null) return language
        }
        val likely = heard.filterKeys(has).mapValues { (language, p) -> if (language in typed) p * TYPED else p }
        val best = likely.maxByOrNull { it.value } ?: return current
        return if (best.value >= SHARE * likely.values.sum() && heard.getValue(best.key) >= AT_LEAST) best.key else current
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
