package com.keyora.ime.features

/**
 * Avro phonetic Bangla: Latin letters in, বাংলা out ("ami" → আমি, "kemon" → কেমন).
 *
 * The matching table and the rule order follow the public OmicronLab Avro phonetic specification (originally by
 * Rifat Nabi, MPL-1.1); see docs/KEYORA_TYPING_ENGINE.md for the reference and licence note. This is an
 * independent Kotlin implementation written for Keyora, not a copy of the reference code.
 *
 * Longest patterns first, context rules for vowels/র-ফলা/য-ফলা/ব-ফলা, and explicit backtick escapes:
 * "am`ra" → আমরা, "ek`i" → একই, "t``" → ৎ, "cha^d" → চাঁদ.
 */
object Avro {
    /** Letters whose capital is a different Avro key; every other capital is read as lowercase. */
    private const val CASE_SENSITIVE = "oiudgjnrstyz"
    private const val VOWELS = "aeiou"
    private const val CONSONANTS = "bcdfghjklmnpqrstvwxyz"
    private const val VIRAMA = '\u09CD'

    /**
     * The Avro interpretation of the typed letters: capitals that mean something are kept, the rest lowered.
     * Dictionary keys are lowercase, so lookups use this rather than lowering [latin] blindly ("Sh" is ষ, not শ).
     */
    fun fold(latin: String): String = buildString(latin.length) {
        for (c in latin) {
            val lower = c.lowercaseChar()
            append(if (CASE_SENSITIVE.indexOf(lower) >= 0) c else lower)
        }
    }

    /** Converts one word; anything that isn't an Avro key (punctuation, emoji) passes through. */
    fun convert(latin: String, join: Boolean = true): String {
        val raw = parse(latin)
        return if (join) raw else raw.replace(VIRAMA.toString(), "")
    }

    private fun parse(input: String): String {
        val fixed = fold(input)
        val out = StringBuilder(fixed.length + 4)
        var cur = 0
        while (cur < fixed.length) {
            var matched = false
            for (pattern in AvroPatterns.ALL) {
                val end = cur + pattern.find.length
                if (end <= fixed.length && fixed.regionMatches(cur, pattern.find, 0, pattern.find.length)) {
                    var chosen: String? = null
                    if (pattern.rules.isNotEmpty()) {
                        for (rule in pattern.rules) {
                            if (rule.matches.all { holds(it, fixed, cur, end) }) {
                                chosen = rule.replace
                                break
                            }
                        }
                    }
                    out.append(chosen ?: pattern.replace)
                    cur = end
                    matched = true
                    break
                }
            }
            if (!matched) {
                out.append(fixed[cur])
                cur++
            }
        }
        return out.toString()
    }

    /**
     * Tests one context condition. A negative condition passes when the positive test fails; a rule passes only
     * when every one of its conditions passes. Out-of-bounds checks mirror the reference (prefix at the start
     * counts as punctuation; exact requires the whole compared span to be strictly inside the input).
     */
    private fun holds(match: AvroPatterns.Match, text: String, start: Int, end: Int): Boolean {
        val chk = if (match.suffix) end else start - 1
        val inRange = chk in text.indices
        val test = when (match.scope) {
            "punctuation" -> (chk < 0 && !match.suffix) || (chk >= text.length && match.suffix) ||
                (inRange && !isVowel(text[chk]) && !isConsonant(text[chk]))
            "vowel" -> inRange && isVowel(text[chk])
            "consonant" -> inRange && isConsonant(text[chk])
            "exact" -> {
                val s = if (match.suffix) end else start - match.value.length
                val e = if (match.suffix) end + match.value.length else start
                s >= 0 && e < text.length && text.substring(s, e) == match.value
            }
            else -> false
        }
        return test != match.negative
    }

    private fun isVowel(c: Char): Boolean = VOWELS.indexOf(c.lowercaseChar()) >= 0
    private fun isConsonant(c: Char): Boolean = CONSONANTS.indexOf(c.lowercaseChar()) >= 0

    /** Spellings to offer on the strip, most likely first: the real Avro spelling, then its letters unjoined. */
    fun alternatives(latin: String): List<String> = listOf(convert(latin), convert(latin, join = false)).distinct()

    /** Banglish often writes "sh" for স ("valobashi", "shobai"); only worth taking when it spells a real word. */
    fun looseAlternatives(latin: String): List<String> =
        latin.replace("sh", "s").takeIf { it != latin }?.let(::alternatives).orEmpty()

    private val URL_SCHEMES = setOf("http", "https", "ftp", "file", "mailto")
    private const val EMAIL_LOCAL = "._%+-"

    /**
     * True when [next] after the Latin letters in [latin] starts a URL or email token (name@…, http://…,
     * www.…). Those stay in Latin letters instead of being transliterated.
     */
    fun startsRawToken(latin: String, next: Char): Boolean = when (next) {
        '@' -> latin.length in 1..64 && latin.any { it.isLetterOrDigit() } &&
            latin.all { it.isLetterOrDigit() || it in EMAIL_LOCAL }
        ':' -> latin.lowercase() in URL_SCHEMES
        '.' -> latin.equals("www", ignoreCase = true)
        else -> false
    }

    /**
     * Keys that build an Avro word; anything else ends it. Backtick stays inside the word so it can escape the
     * vowel/consonant before it, and : , $ stay because Avro maps them inside a word (ঃ, ,, ৳).
     */
    fun isWordKey(text: String): Boolean = text.length == 1 &&
        (text[0].isLetterOrDigit() || text[0] == '^' || text[0] == '`' ||
            text[0] == ':' || text[0] == ',' || text[0] == '$')
}
