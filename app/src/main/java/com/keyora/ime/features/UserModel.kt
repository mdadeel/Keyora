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
    private val packWords = java.util.TreeMap<String, Int>()
    private val packPairs = HashMap<String, HashMap<String, Int>>()
    /** Avro: the বাংলা spelling the user last picked for a Latin word. */
    private val choices = HashMap<String, String>()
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
        }
    }

    /** Loads "word<TAB>weight" and "word next<TAB>weight" lines. */
    @Synchronized fun loadPack(lines: Sequence<String>) {
        lines.filter { it.isNotBlank() && !it.startsWith("#") }.forEach { line ->
            val key = line.substringBefore('\t').trim().lowercase()
            val weight = line.substringAfter('\t', "1").trim().toIntOrNull() ?: 1
            val parts = key.split(' ')
            if (parts.size == 2) packPairs.getOrPut(parts[0]) { HashMap() }[parts[1]] = weight
            else packWords[key] = weight
        }
    }

    @Synchronized fun clearPack() {
        packWords.clear()
        packPairs.clear()
    }

    /** Counts [word] as typed, after [previous] if given. */
    @Synchronized fun record(previous: String?, word: String, times: Int = 1) {
        val w = clean(word) ?: return
        words[w] = (words[w] ?: 0) + times
        clean(previous)?.let { p ->
            val next = pairs.getOrPut(p) { HashMap() }
            next[w] = (next[w] ?: 0) + times
        }
        dirty = true
        if (words.size > MAX_WORDS) prune()
    }

    /** Takes back one use, e.g. an autocorrect the user undid. */
    @Synchronized fun unrecord(previous: String?, word: String) {
        val w = clean(word) ?: return
        words[w]?.let { if (it <= 1) words.remove(w) else words[w] = it - 1 }
        clean(previous)?.let { p -> pairs[p]?.let { next -> next[w]?.let { if (it <= 1) next.remove(w) else next[w] = it - 1 } } }
        dirty = true
    }

    @Synchronized fun forget(word: String) {
        val w = word.lowercase()
        words.remove(w)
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
        dirty = true
    }

    @Synchronized fun uses(word: String): Int = words[word.lowercase()] ?: 0

    /** True for the user's own words and pack words: autocorrect must leave these alone. */
    @Synchronized fun isKnown(word: String): Boolean {
        val w = word.lowercase()
        return (words[w] ?: 0) >= KNOWN_AFTER || w in packWords
    }

    @Synchronized fun isPackWord(word: String): Boolean = word.lowercase() in packWords

    /** The user's most used words starting with [prefix], own words ranked well above pack words. */
    @Synchronized fun complete(prefix: String, max: Int): List<String> {
        val p = prefix.lowercase()
        if (p.isEmpty()) return emptyList()
        val end = p + '\uffff'
        return score(words.subMap(p, end).keys + packWords.subMap(p, end).keys) { it != p }
            .take(max).map { Dictionary.matchCase(prefix, it) }
    }

    /** Words the user tends to type after [previous]. */
    @Synchronized fun next(previous: String, max: Int): List<String> {
        val p = previous.lowercase()
        val mine = pairs[p].orEmpty()
        val pack = packPairs[p].orEmpty()
        return (mine.keys + pack.keys).sortedByDescending { (mine[it] ?: 0) * OWN_WEIGHT + (pack[it] ?: 0) }.take(max)
    }

    /** One of the user's own words one slip away from [typed]. Pack words are skipped: Banglish spelling varies too much. */
    @Synchronized fun closest(typed: String): String? {
        val t = typed.lowercase()
        if (t.length < 4) return null
        return score(words.keys.filter { (words[it] ?: 0) >= KNOWN_AFTER }) { abs(it.length - t.length) <= 1 && oneEditApart(t, it) }
            .firstOrNull()?.let { Dictionary.matchCase(typed, it) }
    }

    /** Own and pack words starting with [first], with a frequency on the dictionary's scale; own words rank high. */
    @Synchronized fun glideWords(first: Char): List<Pair<String, Int>> {
        val from = first.toString()
        val until = (first + 1).toString()
        val mine = words.subMap(from, until).filter { it.value >= KNOWN_AFTER && it.key.all { c -> c in 'a'..'z' || c == '\'' } }
            .map { (w, c) -> w to (170 + 20 * (31 - Integer.numberOfLeadingZeros(c))).coerceAtMost(255) }
        val pack = packWords.subMap(from, until).filter { ' ' !in it.key }.map { (w, c) -> w to 110 + c }
        return mine + pack
    }

    /** Words the user has typed, most used first. */
    @Synchronized fun learned(): List<Pair<String, Int>> = words.entries.sortedByDescending { it.value }.map { it.key to it.value }

    /** Everything learned, in the same text form as the saved file. */
    @Synchronized fun export(): String = buildString { write(this) }

    /** Replaces what was learned with a backup made by [export]. */
    @Synchronized fun import(text: String) {
        words.clear()
        pairs.clear()
        choices.clear()
        text.lineSequence().forEach { parse(it) }
        dirty = true
        save()
    }

    private fun write(out: Appendable) {
        words.forEach { (w, c) -> out.append("u\t$w\t$c\n") }
        pairs.forEach { (p, next) -> next.forEach { (w, c) -> out.append("b\t$p\t$w\t$c\n") } }
        choices.forEach { (l, b) -> out.append("c\t$l\t$b\n") }
    }

    @Synchronized fun save() {
        val f = file ?: return
        if (!dirty) return
        val tmp = File(f.path + ".tmp")
        tmp.bufferedWriter().use(::write)
        // Rename is atomic, so a crash mid-write never loses what was learned
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        dirty = false
    }

    private fun score(keys: Collection<String>, keep: (String) -> Boolean): List<String> =
        keys.toSet().filter(keep).sortedByDescending { (words[it] ?: 0) * OWN_WEIGHT + (packWords[it] ?: 0) }

    /** Drops the least used half of words that were only seen once or twice. */
    private fun prune() {
        val rare = words.entries.filter { it.value <= 2 }.map { it.key }.take(words.size - MAX_WORDS * 3 / 4)
        val removed = rare.toHashSet()
        rare.forEach { words.remove(it); pairs.remove(it) }
        pairs.values.forEach { next -> next.keys.removeAll(removed) }
    }

    private fun clean(word: String?): String? =
        word?.lowercase()?.trim('\'')?.takeIf { it.length in 1..MAX_LEN && it.all { c -> c.isLetter() || c == '\'' || isMark(c) } }

    companion object {
        @Volatile private var instance: UserModel? = null

        /** One model per process, so the keyboard and settings never overwrite each other's changes. */
        fun shared(context: Context): UserModel = instance ?: synchronized(this) {
            instance ?: UserModel(File(context.applicationContext.filesDir, "user_words.tsv")).also { instance = it }
        }

        /** Loads or drops the bundled Banglish pack on the shared model. */
        fun applyPacks(context: Context, banglish: Boolean): UserModel = shared(context).apply {
            clearPack()
            if (banglish) context.assets.open("banglish.txt").bufferedReader().useLines(::loadPack)
        }

        /** Typed this often, a word is the user's own and never "corrected". */
        const val KNOWN_AFTER = 2
        private const val OWN_WEIGHT = 40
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
