package com.keyora.ime.features

/**
 * Lightweight, offline English grammar and common-mistake checker.
 * Designed to stay fast (< 0.1 ms), non-intrusive (strip suggestion only), and Banglish-safe.
 */
object GrammarCheck {

    data class Fix(
        val original: String,
        val replacement: String,
        val replaceLength: Int
    )

    private val TRAILING_SPACED_WORD = Regex("""([A-Za-z']+) $""")
    private val LAST_TWO_WORDS = Regex("""([A-Za-z']+) +([A-Za-z']+) $""")

    private val ALLOWED_REPEATS = setOf("had", "that", "can", "will", "do", "very", "no", "ha", "bye", "so")
    /** Beginnings with a silent h: "an hourly", "an honorable". */
    private val SILENT_H = listOf("hour", "honest", "honor", "honour", "heir", "herb")
    private val CONSONANT_U_SOUND = listOf("uni", "use", "usu", "eur", "one", "once", "ufo", "uk", "utensil")

    /** "un-" words, unlike "uni-" ones such as "university", and "onerous", unlike "one". */
    private val UN_WORDS = listOf("unin", "unim", "unide", "oner")

    private val PHRASE_FIXES = mapOf(
        "should of" to "should have",
        "could of" to "could have",
        "would of" to "would have",
        "must of" to "must have",
        "might of" to "might have",
        "their is" to "there is",
        "their are" to "there are",
        "your welcome" to "you're welcome",
        "alot of" to "a lot of"
    )

    private val WORD_FIXES = mapOf(
        "alot" to "a lot",
        "i" to "I",
        "im" to "I'm",
        "dont" to "don't",
        "cant" to "can't",
        "wont" to "won't",
        "didnt" to "didn't",
        "isnt" to "isn't",
        "arent" to "aren't",
        "doesnt" to "doesn't",
        "hasnt" to "hasn't",
        "havent" to "haven't",
        "wasnt" to "wasn't",
        "werent" to "weren't",
        "wouldnt" to "wouldn't",
        "couldnt" to "couldn't",
        "shouldnt" to "shouldn't"
    )

    /**
     * Checks the finished phrase right before the cursor (triggered right after a trailing space).
     * Returns null when nothing needs attention or when the text does not end with a space.
     */
    fun check(before: String): Fix? {
        if (!before.endsWith(' ')) return null

        // 1. Two-word rules: repeated word, common phrase slips, and a/an agreement
        val pair = LAST_TWO_WORDS.find(before)
        if (pair != null) {
            val w1 = pair.groupValues[1]
            val w2 = pair.groupValues[2]
            val l1 = w1.lowercase()
            val l2 = w2.lowercase()
            val raw = "$w1 $w2"
            val replaceLen = pair.value.length

            if (l1 == l2 && l1.length >= 1 && l1 !in ALLOWED_REPEATS) {
                return Fix(raw, w1, replaceLen)
            }
            PHRASE_FIXES["$l1 $l2"]?.let { fixed ->
                val cased = matchLeadCase(w1, fixed)
                return Fix(raw, cased, replaceLen)
            }
            // Acronyms go by the letter's name: "an FBI agent", "a UN report"
            val acronym = w2.none(Char::isLowerCase)
            if (l1 == "a" && !acronym && l2.length >= 2 && startsWithVowelSound(l2)) {
                val fixed = matchLeadCase(w1, "an") + " $w2"
                return Fix(raw, fixed, replaceLen)
            }
            if (l1 == "an" && !acronym && l2.length >= 2 && !startsWithVowelSound(l2)) {
                val fixed = matchLeadCase(w1, "a") + " $w2"
                return Fix(raw, fixed, replaceLen)
            }
        }

        // 2. Single-word rules right after space
        val single = TRAILING_SPACED_WORD.find(before) ?: return null
        val word = single.groupValues[1]
        val fixed = WORD_FIXES[word.lowercase()] ?: return null
        if (fixed == word) return null
        return Fix(word, fixed, single.value.length)
    }

    private fun startsWithVowelSound(lowerWord: String): Boolean {
        if ((SILENT_H + UN_WORDS).any { lowerWord.startsWith(it) }) return true
        if (CONSONANT_U_SOUND.any { lowerWord.startsWith(it) }) return false
        return lowerWord.first() in "aeiou"
    }

    private fun matchLeadCase(source: String, target: String): String = when {
        source.isNotEmpty() && source[0].isUpperCase() -> target.replaceFirstChar { it.uppercaseChar() }
        else -> target
    }
}
