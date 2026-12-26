package com.keyora.ime.features

import java.text.BreakIterator

object TextRules {
    // Any script, with vowel signs and হসন্ত, so Bangla words are words too
    private val TRAILING_WORD = Regex("[\\p{L}\\p{M}']+$")
    // Same line only: a new line starts a new thought, and its first capital isn't how the word is written
    private val PREVIOUS_WORD = Regex("([\\p{L}\\p{M}']+)[^\\S\\n]+$")
    private val DOUBLE_SPACE = Regex("[\\p{L}\\p{N})\"'%] $")

    fun trailingWord(before: CharSequence): String = TRAILING_WORD.find(before)?.value.orEmpty()

    /** The finished word before the one being typed, or null at the start of a sentence or line. */
    fun previousWord(before: String): String? =
        PREVIOUS_WORD.find(before.dropLast(trailingWord(before).length))?.groupValues?.get(1)

    /** UTF-16 length of the last visible character, so backspace never splits an emoji. */
    fun lastGraphemeLength(text: String): Int {
        if (text.isEmpty()) return 0
        val it = BreakIterator.getCharacterInstance()
        it.setText(text)
        val end = it.last()
        return end - it.previous()
    }

    /** True when a second space should become ". ". */
    fun isDoubleSpace(before: CharSequence): Boolean = DOUBLE_SPACE.containsMatchIn(before)

    /** False inside @names, #tags, links and codes, where a "fix" would do damage. */
    fun isPlainWord(before: CharSequence): Boolean {
        val word = trailingWord(before)
        if (word.isEmpty()) return false
        val lead = before.getOrNull(before.length - word.length - 1) ?: return true
        return lead.isWhitespace() || lead in "([{\"“‘*~—–"
    }
}
