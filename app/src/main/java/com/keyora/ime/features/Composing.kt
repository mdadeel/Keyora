package com.keyora.ime.features

/** Vietnamese the Telex way: letters typed twice, w and the tone keys s f r x j z change the word before them. */
object Telex {
    private const val TONES = "sfrxj"
    /** Each vowel without a tone, then with the tones of [TONES]. */
    private val VOWELS = listOf("aáàảãạ", "ăắằẳẵặ", "âấầẩẫậ", "eéèẻẽẹ", "êếềểễệ", "iíìỉĩị", "oóòỏõọ", "ôốồổỗộ", "ơớờởỡợ", "uúùủũụ", "ưứừửữự", "yýỳỷỹỵ")
    private val PLAIN = HashMap<Char, Pair<Char, Int>>().apply { for (v in VOWELS) v.forEachIndexed { tone, c -> put(c, v[0] to tone) } }
    private val TWICE = mapOf('a' to 'â', 'e' to 'ê', 'o' to 'ô')
    private val HOOKED = mapOf('a' to 'ă', 'o' to 'ơ', 'u' to 'ư')
    private const val MARKED = "ăâêôơư"
    /** Only what may still become a syllable changes, so "facebook" stays as typed. */
    private val SYLLABLE = Regex("(?:ngh|ng|nh|ch|gh|gi|kh|ph|qu|th|tr|[bcdđghklmnpqrstvx])?([aăâeêioôơuưy]{0,3})(?:ch|ng|nh|[cmnpt])?")

    /** [word] after [key]. */
    fun type(word: String, key: Char): String {
        val k = key.lowercaseChar()
        val typed = word + key
        if (word.length > 7 || k !in 'a'..'z') return typed
        var tone = 0
        val base = StringBuilder()
        for (c in word.lowercase()) PLAIN[c]?.let { (plain, t) -> base.append(plain); if (t > 0) tone = t } ?: base.append(c)
        if (!SYLLABLE.matches(base)) return typed
        val vowels = vowels(base)
        /** Back to the letters as typed: the same key again means the letter itself. */
        fun undo(at: Int, plain: Char) = dress(base.also { it[at] = plain }, tone, word) + key
        when {
            k == 'z' -> return if (tone > 0) dress(base, 0, word) else typed
            k in TONES -> {
                if (vowels.isEmpty()) return typed
                val wanted = TONES.indexOf(k) + 1
                return if (tone == wanted) dress(base, 0, word) + key else dress(base, wanted, word)
            }
            k == 'd' && base.startsWith("d") -> return dress(base.also { it[0] = 'đ' }, tone, word)
            k == 'd' && base.toString() == "đ" -> return undo(0, 'd')
            k in TWICE -> {
                val twice = TWICE.getValue(k)
                vowels.lastOrNull { base[it] == k }?.let { return dress(base.also { b -> b[it] = twice }, tone, word) }
                vowels.lastOrNull { base[it] == twice }?.let { return undo(it, k) }
            }
            k == 'w' -> {
                if (vowels.isEmpty()) return word + if (key.isUpperCase()) 'Ư' else 'ư'
                if (base.toString() == "ư") return word.dropLast(1) + key
                val pair = vowels.zipWithNext().firstOrNull { (a, b) -> base[a] in "uư" && base[b] == 'o' }
                if (pair != null) return dress(base.also { it[pair.first] = 'ư'; it[pair.second] = 'ơ' }, tone, word)
                // "ua" is mưa, "oa" is hoặc
                val at = vowels.firstOrNull { base[it] == 'u' } ?: vowels.lastOrNull { base[it] in HOOKED }
                if (at != null) return dress(base.also { it[at] = HOOKED.getValue(it[at]) }, tone, word)
                vowels.lastOrNull { base[it] in "ăơư" }?.let { at2 -> return undo(at2, HOOKED.entries.first { e -> e.value == base[at2] }.key) }
            }
        }
        // The tone may belong on another vowel now: "hoà" becomes "hoàn"
        base.append(k)
        return if (tone > 0 && SYLLABLE.matches(base)) dress(base, tone, typed) else typed
    }

    /** Where the vowels are; the u of "qu" and the i of "gi" belong to the consonant. */
    private fun vowels(base: CharSequence): List<Int> {
        val all = base.indices.filter { base[it] in PLAIN }
        val silent = base.startsWith("qu") || base.startsWith("gi")
        return if (silent && all.size > 1) all.drop(1) else all
    }

    /** [base] with its [tone], in the capitals of [like]. */
    private fun dress(base: StringBuilder, tone: Int, like: String): String {
        val vowels = vowels(base)
        if (tone > 0 && vowels.isNotEmpty()) {
            val closed = vowels.last() < base.length - 1
            val at = vowels.lastOrNull { base[it] in MARKED } ?: when (vowels.size) {
                1 -> vowels[0]
                2 -> if (closed) vowels[1] else vowels[0]
                else -> vowels[1]
            }
            base[at] = VOWELS.first { it[0] == base[at] }[tone]
        }
        return buildString { base.forEachIndexed { i, c -> append(if (like.getOrNull(i)?.isUpperCase() == true) c.uppercaseChar() else c) } }
    }
}

/** Korean: the keys build syllables. */
object Hangul {
    private const val LEADS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
    private const val VOWELS = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
    /** A syllable without a last consonant comes first. */
    private const val TAILS = " ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"
    private val PAIRS = mapOf(
        "ㅗㅏ" to 'ㅘ', "ㅗㅐ" to 'ㅙ', "ㅗㅣ" to 'ㅚ', "ㅜㅓ" to 'ㅝ', "ㅜㅔ" to 'ㅞ', "ㅜㅣ" to 'ㅟ', "ㅡㅣ" to 'ㅢ',
        "ㄱㅅ" to 'ㄳ', "ㄴㅈ" to 'ㄵ', "ㄴㅎ" to 'ㄶ', "ㄹㄱ" to 'ㄺ', "ㄹㅁ" to 'ㄻ', "ㄹㅂ" to 'ㄼ', "ㄹㅅ" to 'ㄽ', "ㄹㅌ" to 'ㄾ', "ㄹㅍ" to 'ㄿ', "ㄹㅎ" to 'ㅀ', "ㅂㅅ" to 'ㅄ'
    )
    private val SPLIT = PAIRS.entries.associate { (two, one) -> one to two }

    fun isKey(c: Char) = c in 'ㄱ'..'ㅣ'
    fun isSyllable(c: Char) = c in '가'..'힣'

    private fun syllable(lead: Char, vowel: Char, tail: Char = ' ') = '가' + (LEADS.indexOf(lead) * 21 + VOWELS.indexOf(vowel)) * 28 + TAILS.indexOf(tail)
    private fun lead(c: Char) = LEADS[(c - '가') / 588]
    private fun vowel(c: Char) = VOWELS[(c - '가') % 588 / 28]
    private fun tail(c: Char) = TAILS[(c - '가') % 28]

    /** The keys [c] is typed with, or null when it isn't Korean. */
    fun keys(c: Char): String? = when {
        isSyllable(c) -> listOf(lead(c), vowel(c), tail(c)).filter { it != ' ' }.joinToString("") { SPLIT[it] ?: it.toString() }
        else -> SPLIT[c]
    }

    /** What [last], the syllable being typed or nothing, becomes with [key]: one or two characters. */
    fun type(last: Char?, key: Char): String {
        val apart = "${last ?: ""}$key"
        if (last == null) return apart
        val isVowel = key in VOWELS
        if (!isSyllable(last)) return when {
            isVowel && last in LEADS -> syllable(last, key).toString()
            else -> PAIRS[apart]?.takeIf { isVowel }?.toString() ?: apart
        }
        val (l, v, t) = Triple(lead(last), vowel(last), tail(last))
        return when {
            t == ' ' && isVowel -> PAIRS["$v$key"]?.let { syllable(l, it).toString() } ?: apart
            t == ' ' -> if (key in TAILS) syllable(l, v, key).toString() else apart
            // A vowel takes the last consonant along: 간 + ㅏ is 가나
            isVowel -> (SPLIT[t] ?: " $t").let { two -> "${syllable(l, v, two[0])}${syllable(two[1], key)}" }
            else -> PAIRS["$t$key"]?.let { syllable(l, v, it).toString() } ?: apart
        }
    }

    /** [last] without the key typed last; empty when nothing is left. */
    fun back(last: Char): String {
        val keys = keys(last) ?: return ""
        var left: Char? = null
        for (k in keys.dropLast(1)) left = type(left, k).last()
        return left?.toString().orEmpty()
    }
}
