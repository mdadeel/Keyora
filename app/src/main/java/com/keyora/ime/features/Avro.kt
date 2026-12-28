package com.keyora.ime.features

/**
 * Avro-style phonetic Bangla: Latin letters in, বাংলা out ("ami" → আমি, "kemon" → কেমন).
 * Follows the familiar Avro keys: capitals pick the other letter (c and ch চ / chh ছ, t ত / T ট, d দ / D ড, n ন / N ণ,
 * sh শ / Sh ষ, r র / R ড়, o inherent / O ো), "ng" is ং, "^" is ঁ, "y" after a consonant is য-ফলা, "w" is ব-ফলা.
 * Two consonants in a row join with হসন্ত, as in Avro, and "kkh" is ক্ষ; [alternatives] also offers the unjoined spelling.
 * "a" after another vowel is য়া: "dia" → দিয়া.
 */
object Avro {
    private class Vowel(val alone: String, val sign: String)

    private val VOWELS = linkedMapOf(
        "rri" to Vowel("ঋ", "ৃ"), "OI" to Vowel("ঐ", "ৈ"), "OU" to Vowel("ঔ", "ৌ"),
        "ee" to Vowel("ঈ", "ী"), "oo" to Vowel("উ", "ু"),
        "a" to Vowel("আ", "া"), "i" to Vowel("ই", "ি"), "I" to Vowel("ঈ", "ী"), "u" to Vowel("উ", "ু"),
        "U" to Vowel("ঊ", "ূ"), "e" to Vowel("এ", "ে"), "O" to Vowel("ও", "ো"), "o" to Vowel("অ", "")
    )

    private val CONSONANTS = linkedMapOf(
        "t``" to "ৎ", "kkh" to "ক্ষ", "kh" to "খ", "gh" to "ঘ", "Ng" to "ঙ", "NG" to "ঞ", "chh" to "ছ", "ch" to "চ", "jh" to "ঝ",
        "Th" to "ঠ", "Dh" to "ঢ", "Rh" to "ঢ়", "th" to "থ", "dh" to "ধ", "ph" to "ফ", "bh" to "ভ",
        "Sh" to "ষ", "sh" to "শ",
        "k" to "ক", "g" to "গ", "G" to "গ", "c" to "চ", "j" to "জ", "J" to "জ", "T" to "ট", "D" to "ড", "R" to "ড়",
        "N" to "ণ", "t" to "ত", "d" to "দ", "n" to "ন", "p" to "প", "f" to "ফ", "b" to "ব", "v" to "ভ",
        "m" to "ম", "z" to "য", "r" to "র", "l" to "ল", "S" to "শ", "s" to "স", "h" to "হ", "q" to "ক",
        "x" to "ক্স", "Y" to "য়"
    )

    /** ন sounds like ঞ before চ and জ, and is written so when they join. */
    private val JOINED_N = linkedMapOf("nchh" to "ঞ্ছ", "nch" to "ঞ্চ", "nj" to "ঞ্জ")

    /** Letters whose capital means something else; every other capital is read as lowercase. */
    private const val CASED = "oOiIuUtTdDnNrRsSjJgGyY"

    private const val HASANTA = "্"

    private enum class Prev { START, VOWEL, CONSONANT }

    /** Converts one word; anything that isn't a key (punctuation, emoji) passes through. */
    fun convert(latin: String, join: Boolean = true): String {
        val src = latin.map { if (it.isLetter() && it !in CASED) it.lowercaseChar() else it }.joinToString("")
        val out = StringBuilder()
        var prev = Prev.START
        var i = 0
        while (i < src.length) {
            fun at(key: String) = src.startsWith(key, i)
            when {
                join && JOINED_N.keys.any(::at) -> {
                    val key = JOINED_N.keys.first(::at)
                    if (prev == Prev.CONSONANT) out.append(HASANTA)
                    out.append(JOINED_N.getValue(key))
                    prev = Prev.CONSONANT
                    i += key.length
                }
                at("ng") -> { out.append("ং"); prev = Prev.VOWEL; i += 2 }
                at("^") -> { out.append("ঁ"); i++ }
                src[i] in '0'..'9' -> { out.append('০' + (src[i] - '0')); prev = Prev.START; i++ }
                src[i] == 'y' -> {
                    out.append(if (prev == Prev.CONSONANT) HASANTA + "য" else "য়")
                    prev = Prev.CONSONANT
                    i++
                }
                src[i] == 'w' -> {
                    if (prev == Prev.CONSONANT) out.append(HASANTA + "ব") else { out.append("ও"); prev = Prev.VOWEL }
                    i++
                }
                else -> {
                    val v = VOWELS.keys.firstOrNull(::at)
                    val c = if (v == null) CONSONANTS.keys.firstOrNull(::at) else null
                    when {
                        v != null -> {
                            val vowel = VOWELS.getValue(v)
                            out.append(
                                when {
                                    prev == Prev.CONSONANT -> vowel.sign
                                    // "o" after a vowel is ও, as in "bao"
                                    v == "o" && prev == Prev.VOWEL -> "ও"
                                    v == "a" && i > 0 && src[i - 1] in "iIuUeoO" -> "য়া"
                                    else -> vowel.alone
                                }
                            )
                            prev = Prev.VOWEL
                            i += v.length
                        }
                        c != null -> {
                            if (prev == Prev.CONSONANT && join) out.append(HASANTA)
                            out.append(CONSONANTS.getValue(c))
                            prev = Prev.CONSONANT
                            i += c.length
                        }
                        else -> { out.append(src[i]); prev = Prev.START; i++ }
                    }
                }
            }
        }
        return out.toString()
    }

    /** Spellings to offer on the strip, most likely first. */
    fun alternatives(latin: String): List<String> = listOf(convert(latin), convert(latin, join = false)).distinct()

    /** Keys that build an Avro word; anything else ends it. */
    fun isWordKey(text: String): Boolean = text.length == 1 && (text[0].isLetterOrDigit() || text[0] in "^`")
}
