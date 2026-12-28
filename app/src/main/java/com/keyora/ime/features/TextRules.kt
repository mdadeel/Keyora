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

    /** Where the word before [at] starts. */
    fun wordLeft(text: CharSequence, at: Int): Int {
        var i = at
        while (i > 0 && text[i - 1].isWhitespace()) i--
        while (i > 0 && !text[i - 1].isWhitespace()) i--
        return i
    }

    /** Where the word after [at] ends. */
    fun wordRight(text: CharSequence, at: Int): Int {
        var i = at
        while (i < text.length && text[i].isWhitespace()) i++
        while (i < text.length && !text[i].isWhitespace()) i++
        return i
    }

    /** The word [at] touches, without the punctuation around it; null between words. */
    fun wordAt(text: CharSequence, at: Int): IntRange? {
        var start = at
        var end = at
        while (start > 0 && inWord(text[start - 1])) start--
        while (end < text.length && inWord(text[end])) end++
        return if (start == end) null else start until end
    }

    /** Letters, digits, vowel signs and the invisible joiners Bangla conjuncts use. */
    private fun inWord(c: Char) = c.isLetterOrDigit() || c in "'\u200C\u200D" || c.category.code[0] == 'M'

    /** False inside @names, #tags, links and codes, where a "fix" would do damage. */
    fun isPlainWord(before: CharSequence): Boolean {
        val word = trailingWord(before)
        if (word.isEmpty()) return false
        val lead = before.getOrNull(before.length - word.length - 1) ?: return true
        return lead.isWhitespace() || lead in "([{\"“‘*~—–"
    }
}
