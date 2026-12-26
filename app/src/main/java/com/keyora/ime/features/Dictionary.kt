package com.keyora.ime.features

import java.io.BufferedReader
import kotlin.math.abs

/** Offline word list, English or বাংলা: completion and spelling correction. Built from lines of "word<TAB>frequency", sorted by lowercase word. */
class Dictionary(reader: BufferedReader, learned: Collection<String> = emptyList()) {
    private val words: Array<String>
    private val lower: Array<String>
    private val freq: IntArray
    // Read by the background suggestion job while the main thread learns
    private val learned: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet<String>().apply { learned.forEach { add(it.lowercase()) } }

    init {
        val lines = reader.useLines { seq -> seq.filter { it.isNotEmpty() }.toList() }
        words = Array(lines.size) { lines[it].substringBefore('\t') }
        // Most words are already lowercase; share the string to halve memory
        lower = Array(lines.size) { i -> words[i].let { w -> if (w.all { c -> c in 'a'..'z' || c == '\'' }) w else w.lowercase() } }
        freq = IntArray(lines.size) { lines[it].substringAfter('\t').toInt() }
    }

    private fun indexOf(word: String): Int = lower.binarySearch(word)

    fun isKnown(word: String): Boolean = word.lowercase().let { it in learned || indexOf(it) >= 0 }

    private val byFirst = java.util.concurrent.ConcurrentHashMap<Char, List<Pair<String, Int>>>()

    /** Words starting with [first] (lowercase), for glide typing; rare words are left out. Cached per letter. */
    fun wordsStartingWith(first: Char): List<Pair<String, Int>> = byFirst.getOrPut(first) {
        rangeOf(first.toString()).filter { freq[it] >= MIN_GLIDE_FREQ }.map { words[it] to freq[it] }
    }

    /** Corpus frequency of [word] (0 when unknown); about 200 for "the", under 100 for rare words. */
    fun frequency(word: String): Int = indexOf(word.lowercase()).let { if (it >= 0) freq[it] else 0 }

    fun learn(word: String) {
        learned += word.lowercase()
    }

    fun replaceLearned(words: Collection<String>) {
        learned.clear()
        words.forEach { learned += it.lowercase() }
    }

    /** Most frequent words starting with [prefix], in the case the user is typing. */
    fun complete(prefix: String, max: Int): List<String> {
        val p = prefix.lowercase()
        val best = ArrayList<Int>()
        for (i in rangeOf(p)) {
            if (freq[i] < MIN_SUGGEST_FREQ || lower[i] == p) continue
            // Insertion into a tiny sorted list beats sorting thousands of matches per keystroke
            var at = best.size
            while (at > 0 && freq[best[at - 1]] < freq[i]) at--
            if (at < max) {
                best.add(at, i)
                if (best.size > max) best.removeAt(max)
            }
        }
        val mine = learned.filter { it.startsWith(p) && it != p }.take(1)
        return (mine + best.map { words[it] }).map { matchCase(prefix, it) }.distinct().take(max)
    }

    /** The word the user most likely meant, or null when [typed] should be left alone. */
    fun correct(typed: String): String? {
        val t = typed.lowercase()
        if (t in learned || typed.any { !it.isLetter() && it != '\'' }) return null
        if (t == "i") return "I".takeIf { typed != "I" }
        contraction(t)?.let { return matchCase(typed, it) }
        // Mixed case (iPhone, NASA) is deliberate
        if (t.length < 2 || typed.drop(1).any { it.isUpperCase() }) return null
        val known = indexOf(t)
        if (known >= 0) return words[known].takeIf { it != t && typed == t && it != "I" }

        val limit = if (t.length >= 6) 1.7f else 1f
        // One slip in a long word leaves less doubt than one in a short word
        val weight = COST_WEIGHT * minOf(1f, 6f / t.length)
        var bestScore = 0f
        var best = -1
        // The first letter is usually right; also allow a neighbouring key, a swap or a dropped first letter
        val firsts = NEIGHBOURS[t[0]].orEmpty() + t[0] + t[1]
        for (first in firsts.toSet()) {
            for (i in rangeOf(first.toString())) {
                val w = lower[i]
                if (freq[i] < MIN_CORRECT_FREQ || abs(w.length - t.length) > 2) continue
                if (freq[i] <= bestScore) continue
                val cost = distance(t, w, limit)
                val score = freq[i] - weight * cost
                if (cost <= limit && score > bestScore) {
                    bestScore = score
                    best = i
                }
            }
        }
        return if (best >= 0) matchCase(typed, words[best]) else null
    }

    /** "dont" -> "don't", unless the bare form is a common word itself ("were", "well", "its"). */
    private fun contraction(t: String): String? {
        val i = indexOf(t)
        if (i >= 0 && freq[i] >= COMMON_FREQ) return null
        for (end in CONTRACTIONS) {
            val bare = end.replace("'", "")
            if (t.length <= bare.length || !t.endsWith(bare)) continue
            val at = indexOf(t.dropLast(bare.length) + end)
            if (at >= 0 && freq[at] >= MIN_CORRECT_FREQ) return words[at]
        }
        return null
    }

    private fun rangeOf(prefix: String): IntRange {
        val from = indexOf(prefix).let { if (it >= 0) it else -it - 1 }
        val to = indexOf(prefix + '\uffff').let { if (it >= 0) it else -it - 1 }
        return from until to
    }

    /** Weighted edit distance: likely slips (neighbouring key, swapped or doubled letters) cost less. */
    private fun distance(a: String, b: String, limit: Float): Float {
        var prev2 = FloatArray(b.length + 1)
        var prev = FloatArray(b.length + 1)
        for (j in 1..b.length) prev[j] = prev[j - 1] + if (b[j - 1] == '\'') 0.2f else 0.8f
        for (i in 1..a.length) {
            val row = FloatArray(b.length + 1)
            row[0] = prev[0] + 0.8f
            var min = row[0]
            for (j in 1..b.length) {
                val x = a[i - 1]
                val y = b[j - 1]
                val sub = prev[j - 1] + when {
                    x == y -> 0f
                    y in NEIGHBOURS[x].orEmpty() -> 0.6f
                    x in VOWELS && y in VOWELS -> 0.7f
                    else -> 1f
                }
                val del = prev[j] + if (i > 1 && a[i - 2] == x) 0.25f else 0.8f
                val ins = row[j - 1] + if (y == '\'') 0.2f else if (j > 1 && b[j - 2] == y) 0.25f else 0.8f
                var v = minOf(sub, del, ins)
                if (i > 1 && j > 1 && x == b[j - 2] && a[i - 2] == y) v = minOf(v, prev2[j - 2] + if (x in "ie" && y in "ie") 0.3f else 0.5f)
                row[j] = v
                min = minOf(min, v)
            }
            if (min > limit) return Float.MAX_VALUE
            prev2 = prev
            prev = row
        }
        return prev[b.length]
    }

    companion object {
        private const val MIN_SUGGEST_FREQ = 50
        private const val MIN_GLIDE_FREQ = 45
        private const val MIN_CORRECT_FREQ = 60
        private const val COMMON_FREQ = 75
        private const val COST_WEIGHT = 110f
        private const val VOWELS = "aeiou"
        private val CONTRACTIONS = listOf("n't", "'ve", "'re", "'m")

        private val NEIGHBOURS: Map<Char, String> = mapOf(
            'q' to "wa", 'w' to "qeas", 'e' to "wrsd", 'r' to "etdf", 't' to "ryfg", 'y' to "tugh",
            'u' to "yihj", 'i' to "uojk", 'o' to "ipkl", 'p' to "ol", 'a' to "qwsz", 's' to "awedzx",
            'd' to "serfxc", 'f' to "drtgcv", 'g' to "ftyhvb", 'h' to "gyujbn", 'j' to "huiknm",
            'k' to "jiolm", 'l' to "kop", 'z' to "asx", 'x' to "zsdc", 'c' to "xdfv", 'v' to "cfgb",
            'b' to "vghn", 'n' to "bhjm", 'm' to "njk"
        )

        fun matchCase(typed: String, word: String): String = when {
            typed.length > 1 && typed.none { it.isLowerCase() } -> word.uppercase()
            typed.firstOrNull()?.isUpperCase() == true -> word.replaceFirstChar { it.uppercaseChar() }
            else -> word
        }
    }
}
