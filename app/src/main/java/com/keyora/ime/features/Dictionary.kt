package com.keyora.ime.features

import java.io.BufferedReader
import kotlin.math.abs

/**
 * Offline word list: completion and spelling correction. Built from lines of "word<TAB>frequency", sorted by lowercase
 * word; in the languages of languages.txt, by that word without its accents, so "manana" finds "mañana", and with a
 * third column of what usually comes next.
 * [keys] are the letter rows of a layout that isn't in Latin letters, to know which keys are neighbours.
 */
class Dictionary(reader: BufferedReader, learned: Collection<String> = emptyList(), val language: String = "en", keys: List<List<String>>? = null) {
    private val neighbours = keys?.let(::neighboursOn) ?: NEIGHBOURS
    private val words: Array<String>
    private val lower: Array<String>
    /** [lower] without accents, which is what gets searched. English and বাংলা share the array. */
    private val plain: Array<String>
    private val freq: IntArray
    /** Lowercase word to the words that usually follow it, likeliest first, as in next.txt. Empty for lists without them. */
    val next: Map<String, String>
    /** Which letters each word has, one bit each: rules out most words before measuring how far they are. */
    private val letters: IntArray
    /** Not [Letters.turkish]: this list may be read while another language is in use. */
    private fun low(s: String) = Letters.lower(s, language == "tr")
    private val folds = language != "en" && language != "bn"
    // Read by the background suggestion job while the main thread learns
    private val learned: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet<String>().apply { learned.forEach { add(low(it)) } }

    init {
        val lines = reader.useLines { seq -> seq.filter { it.isNotEmpty() }.toList() }
        words = Array(lines.size) { lines[it].substringBefore('\t') }
        // Most words are already lowercase; share the string to halve memory
        lower = Array(lines.size) { i -> words[i].let { w -> if (w.all { c -> c in 'a'..'z' || c == '\'' }) w else low(w) } }
        plain = if (folds) Array(lines.size) { Letters.fold(lower[it]) } else lower
        freq = IntArray(lines.size) { lines[it].substringAfter('\t').substringBefore('\t').toInt() }
        next = HashMap<String, String>().apply { lines.forEachIndexed { i, line -> line.indexOf('\t', words[i].length + 1).let { if (it > 0) put(lower[i], line.substring(it + 1)) } } }
        letters = IntArray(lines.size) { lettersOf(plain[it]) }
    }

    private fun indexOf(word: String): Int {
        val p = fold(word)
        var i = firstAt(p)
        while (i < plain.size && plain[i] == p) if (lower[i] == word) return i else i++
        return -1
    }

    private fun fold(word: String) = if (folds) Letters.fold(word) else word

    /** Where [prefix] is in [plain], or would be. */
    private fun firstAt(prefix: String): Int {
        var from = 0
        var to = plain.size
        while (from < to) {
            val mid = (from + to) ushr 1
            if (plain[mid] < prefix) from = mid + 1 else to = mid
        }
        return from
    }

    /** French, Italian and Catalan join small words on with an apostrophe: in "l'homme" only "homme" is looked up. */
    private fun joined(word: String): Int = if (language in ELIDING) word.lastIndexOf('\'') + 1 else 0

    fun isKnown(word: String): Boolean = low(word).let { it in learned || indexOf(it.drop(joined(it))) >= 0 }

    private val byFirst = java.util.concurrent.ConcurrentHashMap<Char, List<Pair<String, Int>>>()

    /** Words starting with [first] (lowercase), for glide typing; rare words are left out. Cached per letter. */
    fun wordsStartingWith(first: Char): List<Pair<String, Int>> = byFirst.getOrPut(first) {
        // "ñ" may have a key of its own; without one its words start on "n"
        rangeOf(fold(first.toString())).filter { freq[it] >= MIN_GLIDE_FREQ && (fold(first.toString()) == first.toString() || lower[it][0] == first) }.map { words[it] to freq[it] }
    }

    /** Corpus frequency of [word] (0 when unknown); about 200 for "the", under 100 for rare words. */
    fun frequency(word: String): Int = indexOf(low(word)).let { if (it >= 0) freq[it] else 0 }

    fun learn(word: String) {
        learned += low(word)
    }

    fun replaceLearned(words: Collection<String>) {
        learned.clear()
        words.forEach { learned += low(it) }
    }

    /** Most frequent words starting with [prefix], in the case the user is typing; the [expected] lowercase words, which often come here, rank higher. */
    fun complete(prefix: String, max: Int, expected: Set<String> = emptySet()): List<String> {
        joined(prefix).let { if (it > 0) return if (it == prefix.length) emptyList() else complete(prefix.drop(it), max, expected).map { w -> prefix.take(it) + w } }
        val p = low(prefix)
        val plainPrefix = fold(p)
        val accented = plainPrefix != p && language != "ko"
        val best = ArrayList<Int>()
        fun rank(i: Int) = if (expected.isNotEmpty() && lower[i] in expected) freq[i] + NEXT_BONUS else freq[i]
        for (i in rangeOf(plainPrefix)) {
            if (freq[i] < MIN_SUGGEST_FREQ || lower[i] == p || (accented && !lower[i].startsWith(p))) continue
            // Insertion into a tiny sorted list beats sorting thousands of matches per keystroke
            val rank = rank(i)
            var at = best.size
            while (at > 0 && rank(best[at - 1]) < rank) at--
            if (at < max) {
                best.add(at, i)
                if (best.size > max) best.removeAt(max)
            }
        }
        val mine = learned.filter { it.startsWith(p) && it != p }.take(1)
        return (mine + best.map { words[it] }).map { matchCase(prefix, it) }.distinct().take(max)
    }

    /** Some everyday word, or one the user taught it, starts with [prefix]. */
    fun continues(prefix: String): Boolean {
        val p = low(prefix)
        return rangeOf(fold(p)).any { freq[it] >= MIN_CORRECT_FREQ } || learned.any { it.startsWith(p) }
    }

    /** The word the user most likely meant, or null when [typed] should be left alone. [expected]: lowercase words that often come here. */
    fun correct(typed: String, expected: Set<String> = emptySet()): String? = guess(typed, expected)?.word

    /** A correction, and how far behind it the next best word is. */
    class Guess(val word: String, val lead: Float)

    fun guess(typed: String, expected: Set<String> = emptySet()): Guess? {
        if (language in SUGGEST_ONLY) return null
        val t = low(typed)
        if (t in learned) return null
        if (folds && '\'' in typed) {
            val at = joined(typed)
            return if (at in 1 until typed.length) guess(typed.drop(at), expected)?.let { Guess(typed.take(at) + it.word, it.lead) } else null
        }
        if (typed.any { !it.isLetter() && it != '\'' }) return null
        if (language == "en") {
            if (t == "i") return Guess("I", NO_RIVAL).takeIf { typed != "I" }
            contraction(t)?.let { return Guess(matchCase(typed, it), NO_RIVAL) }
        }
        // Mixed case (iPhone, NASA) is deliberate
        if (t.length < 2 || typed.drop(1).any { it.isUpperCase() }) return null
        val known = indexOf(t)
        if (known >= 0) return words[known].takeIf { it != t && typed == t && it != "I" }?.let { Guess(it, NO_RIVAL) }

        val p = fold(t)
        // Only the accents are missing
        if (folds) rangeOf(p).takeWhile { plain[it] == p }.filter { freq[it] >= MIN_SUGGEST_FREQ }.maxByOrNull { freq[it] }?.let { return Guess(matchCase(typed, words[it]), NO_RIVAL) }
        val limit = if (t.length >= 6) 1.7f else 1f
        // One slip in a long word leaves less doubt than one in a short word
        val weight = COST_WEIGHT * minOf(1f, 6f / t.length)
        var bestScore = 0f
        var best = -1
        // The next best word, other than one that only differs in accents
        var rival = 0f
        // The first letter is usually right; also allow a neighbouring key, a swap or a dropped first letter
        val mine = lettersOf(p)
        val firsts = neighbours[p[0]].orEmpty() + p[0] + p[1]
        for (first in firsts.toSet()) {
            for (i in rangeOf(first.toString())) {
                val w = plain[i]
                if (freq[i] < MIN_CORRECT_FREQ || abs(w.length - p.length) > 2) continue
                val fit = freq[i] + if (expected.isNotEmpty() && lower[i] in expected) EXPECTED_BONUS else 0
                if (fit <= if (folds) rival else bestScore) continue
                // Each letter only one of the two has costs at least a neighbouring-key slip
                if (maxOf((mine and letters[i].inv()).countOneBits(), (letters[i] and mine.inv()).countOneBits()) * 0.6f > limit) continue
                val cost = distance(p, w, limit)
                val score = fit - weight * cost
                if (cost > limit) continue
                if (score > bestScore) {
                    if (best >= 0 && plain[best] != w) rival = bestScore
                    bestScore = score
                    best = i
                } else if (score > rival && w != plain[best]) rival = score
            }
        }
        return if (best >= 0) Guess(matchCase(typed, words[best]), bestScore - rival) else null
    }

    /**
     * Whether [correct]'s answer may go in without asking. Outside English a word no list has is often just another
     * form of a listed one ("casas", "casita") or a name, so a slip only counts when the word meant is common, no other
     * word is about as likely ([lead] is how far behind the next one is), and what was typed doesn't begin like a word itself.
     */
    fun isSure(typed: String, word: String, lead: Float = guess(typed)?.takeIf { it.word == word }?.lead ?: 0f): Boolean {
        if (!folds) return true
        val l = low(typed)
        val t = fold(l)
        val w = fold(low(word))
        // Without accents a Vietnamese word can be six others
        if (language == "vi") return false
        // "ان" can be أن or إن, and only the writer knows which
        if (language in ACCENTS_ONLY && rangeOf(w).takeWhile { plain[it] == w }.any { lower[it] != low(word) && freq[it] > frequency(word) - MUCH_RARER }) return false
        // An accent typed on purpose stays, and Russian is mostly written without ё
        if (t == w) return l.indices.all { fold(l[it].toString()) == l[it].toString() || l[it] == low(word).getOrNull(it) } && !(language == "ru" && 'ё' in low(word))
        // Arabic roots are so short that one letter off is usually another word
        if (language in ACCENTS_ONLY || t.length < 3 || !UserModel.oneEditApart(t, w) && !vowelsOff(t, w)) return false
        val at = t.commonPrefixWith(w).length
        val swapped = t.length == w.length && t.toList().sorted() == w.toList().sorted()
        val obvious = swapped && at > 0 || t.length > w.length && at > 0 && t[at - 1] == t[at]
        // Endings carry the grammar; in "hablr" the ending is there
        val ending = at >= minOf(t.length, w.length) - 2 && (t.length >= w.length || t.last() != w.last())
        val common = frequency(word)
        // One of the user's own words
        if (common == 0) return swapped || !ending && t.length >= 5
        if (common < if (obvious && t.length > 3) MIN_CORRECT_FREQ else if (ending || at == 0 || t.length < 5) SURE_SHORT_FREQ else SURE_FREQ) return false
        if (lead < if (obvious) OBVIOUS_LEAD else if (ending) ENDING_LEAD else SURE_LEAD) return false
        // "delegada" begins like "delegado", so it isn't a slip for "delgada"
        return obvious || ending || t.length < 6 || rangeOf(t.dropLast(2)).none { !plain[it].startsWith(w) && freq[it] >= maxOf(MIN_CORRECT_FREQ, common - MUCH_COMMONER) }
    }

    /** One or two vowels written as they sound: "гаварит" for "говорит". */
    private fun vowelsOff(t: String, w: String): Boolean =
        t.length == w.length && t.length >= 6 && t.indices.filter { t[it] != w[it] }.let { off -> off.size <= 2 && off.all { t[it] in VOWELS && w[it] in VOWELS } }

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
        return firstAt(prefix) until firstAt(prefix + '\uffff')
    }

    /** Weighted edit distance: likely slips (neighbouring key, swapped or doubled letters) cost less. */
    private fun distance(a: String, b: String, limit: Float): Float {
        val n = b.length + 1
        var prev2 = FloatArray(n)
        var prev = FloatArray(n)
        var row = FloatArray(n)
        for (j in 1..b.length) prev[j] = prev[j - 1] + if (b[j - 1] == '\'') 0.2f else 0.8f
        for (i in 1..a.length) {
            row[0] = prev[0] + 0.8f
            var min = row[0]
            for (j in 1..b.length) {
                val x = a[i - 1]
                val y = b[j - 1]
                val sub = prev[j - 1] + when {
                    x == y -> 0f
                    y in neighbours[x].orEmpty() -> 0.6f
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
            val reuse = prev2
            prev2 = prev
            prev = row
            row = reuse
        }
        return prev[b.length]
    }

    companion object {
        private const val MIN_SUGGEST_FREQ = 50
        private const val MIN_GLIDE_FREQ = 45
        private const val MIN_CORRECT_FREQ = 60
        private const val COMMON_FREQ = 75
        private const val MUCH_RARER = 60
        private const val MUCH_COMMONER = 100
        private const val NO_RIVAL = 1000f
        // How common a word has to be, and how far ahead of the next best, to go in without asking; measured by AutocorrectQualityTest
        private const val SURE_FREQ = 80
        private const val SURE_SHORT_FREQ = 120
        private const val OBVIOUS_LEAD = 10f
        private const val SURE_LEAD = 20f
        private const val ENDING_LEAD = 45f
        private const val COST_WEIGHT = 110f
        /** Enough to choose between two close spellings, not to reach for a distant one. */
        private const val EXPECTED_BONUS = 25
        /** Brings a word that usually comes next before all but the commonest others. */
        private const val NEXT_BONUS = 100
        private val ELIDING = setOf("fr", "it", "ca")
        private const val VOWELS = "aeiouаеиоуыэюяіїє"
        /** Vowel signs, syllables and endings make too many words for a list to call one wrong. */
        private val SUGGEST_ONLY = setOf("hi", "mr", "ta", "te", "ko")
        private val ACCENTS_ONLY = setOf("ar", "fa", "ur")
        private val CONTRACTIONS = listOf("n't", "'ve", "'re", "'m")

        private val NEIGHBOURS: Map<Char, String> = mapOf(
            'q' to "wa", 'w' to "qeas", 'e' to "wrsd", 'r' to "etdf", 't' to "ryfg", 'y' to "tugh",
            'u' to "yihj", 'i' to "uojk", 'o' to "ipkl", 'p' to "ol", 'a' to "qwsz", 's' to "awedzx",
            'd' to "serfxc", 'f' to "drtgcv", 'g' to "ftyhvb", 'h' to "gyujbn", 'j' to "huiknm",
            'k' to "jiolm", 'l' to "kop", 'z' to "asx", 'x' to "zsdc", 'c' to "xdfv", 'v' to "cfgb",
            'b' to "vghn", 'n' to "bhjm", 'm' to "njk"
        )

        /** Keys next to each other in letter rows of equal width; shift and delete stand beside the last one. */
        private fun neighboursOn(rows: List<List<String>>): Map<Char, String> {
            val at = rows.flatMapIndexed { y, row ->
                val inset = if (y == 2) 0.13f else 0f
                row.mapIndexedNotNull { x, key -> key.singleOrNull()?.let { Triple(it, inset + (x + 0.5f) / row.size * (1 - 2 * inset), y) } }
            }
            return at.associate { (c, x, y) ->
                c to at.filter { (o, ox, oy) -> o != c && abs(oy - y) <= 1 && abs(ox - x) < if (oy == y) 0.11f else 0.07f }.joinToString("") { it.first.toString() }
            }
        }

        private fun lettersOf(word: String): Int {
            var bits = 0
            // Letters that share a bit only make this rule out less
            for (c in word) if (c.isLetter()) bits = bits or (1 shl (c.code and 31))
            return bits
        }

        fun matchCase(typed: String, word: String): String = when {
            typed.length > 1 && typed.none { it.isLowerCase() } -> Letters.upper(word)
            typed.firstOrNull()?.isUpperCase() == true -> Letters.capital(word)
            else -> word
        }
    }
}
