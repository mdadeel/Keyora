package com.keyora.ime.features

object TextRules {
    // Any script, with vowel signs and হসন্ত, so Bangla words are words too
    private val TRAILING_WORD = Regex("[\\p{L}\\p{M}'\\u200C\\u200D]+\\z")
    // Same line only: a new line starts a new thought, and its first capital isn't how the word is written
    private val PREVIOUS_WORD = Regex("([\\p{L}\\p{M}'\\u200C\\u200D]+)[^\\S\\n]+$")
    private val DOUBLE_SPACE = Regex("[\\p{L}\\p{N})\"'%] $")

    fun trailingWord(before: CharSequence): String = TRAILING_WORD.find(before)?.value.orEmpty()

    /**
     * How many characters before the cursor a tapped suggestion replaces. The strip can be a key press behind, so a
     * word is always replaced whole; [wanted] counts only for a finished phrase ("could of "), and only on a word boundary.
     */
    fun replacedBy(before: String, wanted: Int): Int {
        if (wanted <= 0) return 0
        val word = trailingWord(before)
        if (word.isNotEmpty()) return word.length
        val phrase = before.takeLast(wanted)
        val whole = phrase.length == wanted && phrase.first().isLetter() && phrase.endsWith(' ') && '\n' !in phrase &&
            before.getOrNull(before.length - wanted - 1)?.isLetter() != true
        return if (whole) wanted else 0
    }

    /** The finished word before the one being typed, or null at the start of a sentence or line. */
    fun previousWord(before: String): String? =
        PREVIOUS_WORD.find(before.dropLast(trailingWord(before).length))?.groupValues?.get(1)

    /**
     * UTF-16 length of the last visible character cluster, so backspace never splits an emoji, a Bangla vowel
     * sign or a conjunct: "ক্ষ" (ক + ্ + ষ), "কি" (ক + ি), "য়" (য + ়) and "👨‍👩‍👧" are each removed whole.
     */
    fun lastGraphemeLength(text: CharSequence): Int =
        if (text.isEmpty()) 0 else text.length - floorGraphemeBoundary(text, text.length - 1)

    /** What backspace removes. Hindi, Tamil, Telugu and Arabic vowel signs go one by one, as they were typed. */
    fun backspaceLength(text: CharSequence): Int {
        val last = text.lastOrNull() ?: return 0
        val sign = UserModel.isMark(last) && last.code.let { it in 0x0600..0x06FF || it in 0x0900..0x097F || it in 0x0B80..0x0BFF || it in 0x0C00..0x0C7F }
        val halfSpace = last.code == ZWNJ && text.getOrNull(text.length - 2)?.code in 0x0600..0x06FF
        return if (sign || halfSpace) 1 else lastGraphemeLength(text)
    }

    /** The largest cluster boundary at or before [at] (clamped to the text). */
    fun floorGraphemeBoundary(text: CharSequence, at: Int): Int {
        val limit = at.coerceIn(0, text.length)
        var boundary = 0
        var i = 0
        while (i < text.length) {
            val end = clusterEnd(text, i)
            if (end > limit) break
            boundary = end
            i = end
        }
        return boundary
    }

    /** The smallest cluster boundary at or after [at] (clamped to the text). */
    fun ceilGraphemeBoundary(text: CharSequence, at: Int): Int {
        val target = at.coerceIn(0, text.length)
        var i = 0
        while (i < target) {
            val end = clusterEnd(text, i)
            if (end >= target) return end
            i = end
        }
        return i
    }

    /** Moves a cursor by [delta] visible characters, never landing inside a conjunct, vowel sign or emoji. */
    fun moveCursor(text: CharSequence, at: Int, delta: Int): Int {
        var pos = at.coerceIn(0, text.length)
        if (delta < 0) repeat(-delta) { if (pos > 0) pos = floorGraphemeBoundary(text, pos - 1) }
        else repeat(delta) { if (pos < text.length) pos = ceilGraphemeBoundary(text, pos + 1) }
        return pos
    }

    /** End of the cluster that starts at [start]. */
    private fun clusterEnd(text: CharSequence, start: Int): Int {
        if (start >= text.length) return start
        var i = start
        val first = Character.codePointAt(text, i)
        i += Character.charCount(first)
        // A flag is two regional-indicator symbols
        if (isRegionalIndicator(first) && i < text.length) {
            val second = Character.codePointAt(text, i)
            if (isRegionalIndicator(second)) i += Character.charCount(second)
        }
        var prev = first
        while (i < text.length) {
            val cp = Character.codePointAt(text, i)
            // Marks/extenders follow their base; ZWJ joins the next emoji, and a Bangla hasanta joins the next consonant
            val joinsBase = isExtend(cp) || prev == ZWJ || prev == BANGLA_HASANTA
            if (!joinsBase) break
            i += Character.charCount(cp)
            prev = cp
        }
        return i
    }

    private fun isExtend(cp: Int): Boolean =
        cp == ZWNJ || cp == ZWJ || cp == 0x20E3 ||
            cp in 0xFE00..0xFE0F || cp in 0xE0100..0xE01EF ||
            cp in 0x1F3FB..0x1F3FF || cp in 0xE0020..0xE007F ||
            when (Character.getType(cp)) {
                Character.NON_SPACING_MARK.toInt(),
                Character.COMBINING_SPACING_MARK.toInt(),
                Character.ENCLOSING_MARK.toInt() -> true
                else -> false
            }

    private fun isRegionalIndicator(cp: Int): Boolean = cp in 0x1F1E6..0x1F1FF

    private const val ZWNJ = 0x200C
    private const val ZWJ = 0x200D
    private const val BANGLA_HASANTA = 0x09CD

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
