package com.keyora.ime.features

import android.content.Context
import java.io.File

/**
 * What this phone's owner actually types, in any language: how often each word is used and which word tends to
 * follow which. Kept on the device in one small file. A bundled word pack (Banglish) seeds it but is never saved.
 * All methods are synchronized: suggestions read it off the main thread while typing writes to it.
 */
class UserModel(private val file: File?) {
    // Sorted, so completing a prefix reads only the words that start with it, not all 20 000
    private val words = java.util.TreeMap<String, Int>()
    private val pairs = HashMap<String, HashMap<String, Int>>()
    private val allPackWords = java.util.TreeMap<String, Int>()
    private val allPackPairs = HashMap<String, HashMap<String, Int>>()
    /** Off while typing a language Banglish isn't mixed into. */
    @Volatile var packOn = true
    private val packWords get() = if (packOn) allPackWords else NO_WORDS
    private val packPairs: Map<String, HashMap<String, Int>> get() = if (packOn) allPackPairs else emptyMap()
    /** Banglish spelling to বাংলা word, for Avro: "korchi" is করছি. Loaded with or without the Banglish pack. */
    private val spelled = HashMap<String, String>()
    /** Avro: the বাংলা spelling the user last picked for a Latin word. */
    private val choices = HashMap<String, String>()
    /** How the user writes a word that isn't all lowercase: "shuvo" is "Shuvo". */
    private val cased = HashMap<String, String>()
    private var dirty = false

    init {
        file?.takeIf { it.exists() }?.forEachLine { parse(it) }
    }

    private fun parse(line: String) {
        val p = line.split('\t')
        when {
            p.size == 3 && p[0] == "u" -> p[2].toIntOrNull()?.let { words[p[1]] = it }
            p.size == 4 && p[0] == "b" -> p[3].toIntOrNull()?.let { pairs.getOrPut(p[1]) { HashMap() }[p[2]] = it }
            p.size == 3 && p[0] == "c" -> choices[p[1]] = p[2]
            p.size == 3 && p[0] == "n" -> cased[p[1]] = p[2]
        }
    }

    /**
     * Loads "word<TAB>weight", "word next<TAB>weight" and "word<TAB>weight<TAB>বাংলা" lines; the first file to list
     * a word decides its weight. Weight 0 is known but never offered, -1 only gives Avro its বাংলা word.
     */
    @Synchronized fun loadPack(lines: Sequence<String>, spellingsOnly: Boolean = false) {
        lines.filter { it.isNotBlank() && !it.startsWith("#") }.forEach { line ->
            val p = line.split('\t')
            val key = Letters.lower(p[0].trim())
            val weight = p.getOrNull(1)?.trim()?.toIntOrNull() ?: 1
            p.getOrNull(2)?.let { spelled[key] = it }
            if (spellingsOnly || weight < 0) return@forEach
            val space = key.indexOf(' ')
            if (space > 0) allPackPairs.getOrPut(key.substring(0, space)) { HashMap() }[key.substring(space + 1)] = weight
            else allPackWords.putIfAbsent(key, weight)
        }
    }

    @Synchronized fun banglaFor(latin: String): String? = spelled[latin]

    /** The বাংলা words whose Banglish spelling starts with [latin], commonest first. */
    @Synchronized fun banglaStarting(latin: String, max: Int): List<String> =
        packWords.subMap(latin, latin + '\uffff').entries.filter { it.value > 0 && it.key != latin }
            .sortedByDescending { it.value }.mapNotNull { spelled[it.key] }.distinct().take(max)

    @Synchronized fun clearPack() {
        spelled.clear()
        allPackWords.clear()
        allPackPairs.clear()
    }

    /** Counts [word] as typed, after [previous] if given. */
    @Synchronized fun record(previous: String?, word: String, times: Int = 1) {
        val w = clean(word) ?: return
        words[w] = (words[w] ?: 0) + times
        clean(previous)?.let { p ->
            val next = pairs.getOrPut(p) { HashMap() }
            next[w] = (next[w] ?: 0) + times
            // Only mid-sentence: the first word of a sentence gets its capital from auto-capitals
            learnCase(w, word)
        }
        dirty = true
        if (words.size > MAX_WORDS) prune()
    }

    /** Adds a word by hand: known at once, written the way it was given. False when it isn't one word. */
    @Synchronized fun add(word: String): Boolean {
        val w = clean(word) ?: return false
        words[w] = maxOf(words[w] ?: 0, KNOWN_AFTER)
        learnCase(w, word)
        dirty = true
        return true
    }

    private fun learnCase(key: String, word: String) {
        val written = word.trim('\'')
        when {
            written == key -> cased.remove(key)
            // All capitals is shouting (or caps lock), not spelling
            written.length > 1 && written.none { it.isLowerCase() } -> Unit
            else -> cased[key] = written
        }
    }

    private fun written(word: String): String = cased[word] ?: word

    /** Takes back one use, e.g. an autocorrect the user undid. */
    @Synchronized fun unrecord(previous: String?, word: String) {
        val w = clean(word) ?: return
        words[w]?.let { if (it <= 1) words.remove(w) else words[w] = it - 1 }
        clean(previous)?.let { p -> pairs[p]?.let { next -> next[w]?.let { if (it <= 1) next.remove(w) else next[w] = it - 1 } } }
        dirty = true
    }

    @Synchronized fun forget(word: String) {
        val w = Letters.lower(word)
        words.remove(w)
        cased.remove(w)
        pairs.remove(w)
        pairs.values.forEach { it.remove(w) }
        choices.values.removeAll { it.equals(word, ignoreCase = true) }
        dirty = true
    }

    @Synchronized fun choose(latin: String, bangla: String) {
        choices[latin] = bangla
        dirty = true
    }

    @Synchronized fun choiceFor(latin: String): String? = choices[latin]

    @Synchronized fun forgetAll() {
        words.clear()
        pairs.clear()
        choices.clear()
        cased.clear()
        dirty = true
    }

    @Synchronized fun uses(word: String): Int = words[Letters.lower(word)] ?: 0

    /** True for the user's own words and pack words: autocorrect must leave these alone. */
    @Synchronized fun isKnown(word: String): Boolean {
        val w = Letters.lower(word)
        return (words[w] ?: 0) >= KNOWN_AFTER || w in packWords
    }

    @Synchronized fun isPackWord(word: String): Boolean = Letters.lower(word) in packWords

    /**
     * The user's most used words starting with [prefix], own words ranked well above pack words and words that
     * usually follow [previous] above both. A word typed only once may be a typo, so it isn't offered yet.
     */
    @Synchronized fun complete(prefix: String, max: Int, previous: String? = null): List<String> {
        val p = Letters.lower(prefix)
        if (p.isEmpty()) return emptyList()
        val end = p + '\uffff'
        val after = previous?.let(Letters::lower)
        val mine = pairs[after].orEmpty()
        val pack = packPairs[after].orEmpty()
        fun bonus(word: String) = (mine[word] ?: 0) * CONTEXT_WEIGHT + (pack[word] ?: 0)
        val best = Best(max)
        for ((word, count) in words.subMap(p, end)) {
            val listed = packWords[word] ?: 0
            if (word != p && (count >= KNOWN_AFTER || listed > 0)) best.offer(word, count * OWN_WEIGHT + listed + bonus(word))
        }
        for ((word, listed) in packWords.subMap(p, end)) {
            val score = listed + bonus(word)
            // Looking a word up costs more than the rest, so only for those that would make the list
            if (listed > 0 && word != p && best.takes(score) && word !in words) best.offer(word, score)
        }
        return best.words.map { Dictionary.matchCase(prefix, written(it)) }
    }

    /** Words the user tends to type after [previous]. */
    @Synchronized fun next(previous: String, max: Int): List<String> {
        val p = Letters.lower(previous)
        val mine = pairs[p].orEmpty()
        val pack = packPairs[p].orEmpty()
        val knownPackWords = packWords
        fun known(word: String) = (words[word] ?: 0) >= KNOWN_AFTER || word in knownPackWords
        return (mine.keys.filter(::known) + pack.keys).distinct()
            .sortedByDescending { (mine[it] ?: 0) * OWN_WEIGHT + (pack[it] ?: 0) }.take(max).map(::written)
    }

    /** The user's most used words in the same letters as [like], for when nothing is known about what comes next. */
    @Synchronized fun favourites(max: Int, like: Char = 'a'): List<String> =
        words.entries.filter { it.value >= FAVOURITE_AFTER && it.key.isNotEmpty() && Character.UnicodeScript.of(it.key[0].code) == Character.UnicodeScript.of(like.code) }
            .sortedByDescending { it.value }.take(max).map { written(it.key) }

    /** Names the user writes and words they [taught], most used first, for voice typing to listen for. */
    @Synchronized fun toListenFor(taught: Set<String>, max: Int): List<String> =
        (cased.keys.filter { (words[it] ?: 0) >= KNOWN_AFTER } + taught.filter { it !in allPackWords }).distinct()
            .sortedByDescending { words[it] ?: 0 }.take(max).map(::written)

    /** One of the user's own words one slip away from [typed]. Pack words are skipped: Banglish spelling varies too much. */
    @Synchronized fun closest(typed: String): String? {
        val t = Letters.lower(typed)
        if (t.length < 4) return null
        val best = Best(1)
        for ((word, count) in words)
            if (count >= KNOWN_AFTER && abs(word.length - t.length) <= 1 && oneEditApart(t, word)) best.offer(word, count * OWN_WEIGHT + (packWords[word] ?: 0))
        return best.words.firstOrNull()?.let { Dictionary.matchCase(typed, written(it)) }
    }

    /** Whether [typed] is one slip away from a pack word, so it may be a spelling no list has. [skip] leaves some words out. */
    @Synchronized fun nearPackWord(typed: String, skip: (String) -> Boolean): Boolean {
        val t = Letters.lower(typed)
        return packWords.subMap(t.take(1), (t[0] + 1).toString()).keys.any { abs(it.length - t.length) <= 1 && oneEditApart(t, it) && !skip(it) }
    }

    /**
     * Own and pack words starting with [first], with a frequency on the dictionary's scale; own words rank high. The
     * long tail of the pack ranks below common words, or "helo" would win over "hello".
     */
    @Synchronized fun glideWords(first: Char): List<Pair<String, Int>> {
        val from = first.toString()
        val until = (first + 1).toString()
        val mine = words.subMap(from, until).filter { it.value >= KNOWN_AFTER && it.key.all { c -> c.isLetter() || c == '\'' } }
            .map { (w, c) -> w to (170 + 20 * (31 - Integer.numberOfLeadingZeros(c))).coerceAtMost(255) }
        val pack = packWords.subMap(from, until).filterValues { it > 0 }.map { (w, c) -> w to if (c < EVERYDAY) minOf(rank(c), 60 + c) else rank(c) }
        return mine + pack
    }

    /** How common a pack word is, on the dictionary's scale; 0 when it isn't one. */
    @Synchronized fun packFrequency(word: String): Int = packWords[Letters.lower(word)]?.let(::rank) ?: 0

    /** Everyday Banglish ranks with common English words, the long tail of the pack with rare ones. */
    private fun rank(weight: Int) = minOf(110 + weight, 60 + 5 * weight)

    /** Words the user has typed, most used first. */
    @Synchronized fun learned(): List<Pair<String, Int>> = words.entries.sortedByDescending { it.value }.map { written(it.key) to it.value }

    @Synchronized fun learnedCount(): Int = words.size

    /** How many "this word, then that word" habits are remembered. */
    @Synchronized fun pairCount(): Int = pairs.values.sumOf { it.size }

    /** Everything learned, in the same text form as the saved file. */
    @Synchronized fun export(): String = buildString { write(this) }

    /** Replaces what was learned with a backup made by [export]. */
    @Synchronized fun import(text: String) {
        words.clear()
        pairs.clear()
        choices.clear()
        cased.clear()
        text.lineSequence().forEach { parse(it) }
        dirty = true
        save()
    }

    /**
     * Merges a Keyora word file (TSV from [export]) or a plain one-word-per-line list without wiping existing words.
     * Returns how many word entries were imported.
     */
    @Synchronized fun mergeImport(text: String): Int {
        var importedWords = 0
        var changed = false
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trimEnd('\r')
            if (line.isBlank() || line.startsWith("#")) continue
            val p = line.split('\t')
            when {
                p.size == 3 && p[0] == "u" -> {
                    val key = clean(p[1]) ?: continue
                    val count = p[2].toIntOrNull()?.takeIf { it > 0 } ?: continue
                    val next = maxOf(words[key] ?: 0, count)
                    if (words[key] != next) {
                        words[key] = next
                        changed = true
                    }
                    importedWords++
                }
                p.size == 4 && p[0] == "b" -> {
                    val prev = clean(p[1]) ?: continue
                    val word = clean(p[2]) ?: continue
                    val count = p[3].toIntOrNull()?.takeIf { it > 0 } ?: continue
                    val bucket = pairs.getOrPut(prev) { HashMap() }
                    val next = maxOf(bucket[word] ?: 0, count)
                    if (bucket[word] != next) {
                        bucket[word] = next
                        changed = true
                    }
                }
                p.size == 3 && p[0] == "c" && p[1].isNotBlank() && p[2].isNotBlank() -> {
                    if (choices[p[1]] != p[2]) {
                        choices[p[1]] = p[2]
                        changed = true
                    }
                }
                p.size == 3 && p[0] == "n" && p[1].isNotBlank() && p[2].isNotBlank() -> {
                    val key = clean(p[1]) ?: continue
                    if (cased[key] != p[2]) {
                        cased[key] = p[2]
                        changed = true
                    }
                }
                p.size == 1 -> if (add(line.trim())) {
                    importedWords++
                    changed = true
                }
            }
        }
        if (changed) {
            if (words.size > MAX_WORDS) prune()
            dirty = true
            save()
        }
        return importedWords
    }

    private fun write(out: Appendable) {
        words.forEach { (w, c) -> out.append("u\t$w\t$c\n") }
        pairs.forEach { (p, next) -> next.forEach { (w, c) -> out.append("b\t$p\t$w\t$c\n") } }
        choices.forEach { (l, b) -> out.append("c\t$l\t$b\n") }
        cased.forEach { (w, s) -> out.append("n\t$w\t$s\n") }
    }

    @Synchronized fun save() {
        val f = file ?: return
        if (!dirty) return
        // Pairs seen once are most of the file and the least useful part of it
        if (pairCount() > MAX_PAIRS) pairs.values.apply { forEach { next -> next.values.removeAll { it == 1 } }; removeAll { it.isEmpty() } }
        val tmp = File(f.path + ".tmp")
        tmp.bufferedWriter().use(::write)
        // Rename is atomic, so a crash mid-write never loses what was learned
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        dirty = false
    }

    /** Keeps the [max] highest scores, first come first on a tie: sorting thousands of matches on every key is slow. */
    private class Best(private val max: Int) {
        val words = ArrayList<String>()
        private val scores = ArrayList<Int>()

        fun takes(score: Int) = words.size < max || score > scores.last()

        fun offer(word: String, score: Int) {
            if (!takes(score)) return
            var at = words.size
            while (at > 0 && scores[at - 1] < score) at--
            words.add(at, word)
            scores.add(at, score)
            if (words.size > max) { words.removeAt(max); scores.removeAt(max) }
        }
    }

    /** Drops the least used half of words that were only seen once or twice. */
    private fun prune() {
        val rare = words.entries.filter { it.value <= 2 }.map { it.key }.take(words.size - MAX_WORDS * 3 / 4)
        val removed = rare.toHashSet()
        rare.forEach { words.remove(it); pairs.remove(it); cased.remove(it) }
        pairs.values.forEach { next -> next.keys.removeAll(removed) }
    }

    private fun clean(word: String?): String? =
        word?.let(Letters::lower)?.trim('\'')?.takeIf { it.length in 1..MAX_LEN && it[0].isLetter() && it.all { c -> c.isLetter() || c in "'\u200C\u200D" || isMark(c) } }

    companion object {
        @Volatile private var instance: UserModel? = null

        /** One model per process, so the keyboard and settings never overwrite each other's changes. */
        fun shared(context: Context): UserModel = instance ?: synchronized(this) {
            instance ?: UserModel(File(context.applicationContext.filesDir, "user_words.tsv")).also { instance = it }
        }

        /** Loads or drops the bundled Banglish words on the shared model; their বাংলা spellings always load, for Avro. */
        fun applyPacks(context: Context, banglish: Boolean): UserModel = shared(context).apply {
            synchronized(this) {
                clearPack()
                // The hand-kept list first: its weights win
                for (file in listOf("banglish.txt", "romanized.txt"))
                    context.assets.open(file).bufferedReader().useLines { loadPack(it, spellingsOnly = !banglish) }
            }
        }

        /** Typed this often, a word is the user's own and never "corrected". */
        const val KNOWN_AFTER = 2
        private val NO_WORDS = java.util.TreeMap<String, Int>()
        private const val OWN_WEIGHT = 40
        /** Pack words weighing this much are everyday Banglish, picked by hand. */
        private const val EVERYDAY = 30
        /** What usually comes after the word before counts for more than how common a word is overall. */
        private const val CONTEXT_WEIGHT = 400
        private const val FAVOURITE_AFTER = 5
        private const val MAX_PAIRS = 60_000
        private const val MAX_WORDS = 20_000
        private const val MAX_LEN = 32

        private fun abs(v: Int) = if (v < 0) -v else v

        /** Vowel signs and হসন্ত are marks, not letters, but they are part of a Bangla word. */
        fun isMark(c: Char): Boolean = Character.getType(c).let {
            it == Character.NON_SPACING_MARK.toInt() || it == Character.COMBINING_SPACING_MARK.toInt()
        }

        fun oneEditApart(a: String, b: String): Boolean {
            if (a == b) return false
            if (a.length == b.length) {
                val diff = a.indices.filter { a[it] != b[it] }
                return diff.size == 1 || (diff.size == 2 && diff[1] == diff[0] + 1 && a[diff[0]] == b[diff[1]] && a[diff[1]] == b[diff[0]])
            }
            val (s, l) = if (a.length < b.length) a to b else b to a
            var i = 0
            while (i < s.length && s[i] == l[i]) i++
            return s.substring(i) == l.substring(i + 1)
        }
    }
}
