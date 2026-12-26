package com.keyora.ime.features

/** Fills the live strip: completions and corrections while typing, likely next words after a space. */
object WordSuggestions {

    data class SuggestionResult(
        val words: List<String>,
        val replaceLength: Int,
        val correction: String? = null
    )

    private val starterWords = listOf("I", "Hi", "Hey", "Yes", "No", "Okay", "Thanks", "The")

    private val banglishStarters = listOf("Ami", "Tumi", "Ki", "Accha", "Ha", "Na")
    private val banglaStarters = listOf("আমি", "তুমি", "কি", "আচ্ছা", "হ্যাঁ", "না")

    /** Reads next.txt: "word<TAB>next next next", most likely first. */
    fun readNext(lines: Sequence<String>): Map<String, String> =
        lines.filter { '\t' in it }.associate { it.substringBefore('\t') to it.substringAfter('\t') }

    /**
     * [model] holds what this user types (any language, incl. Banglish). Their own words rank first, and a word
     * they use, or any word in a Banglish sentence, is never "corrected" into English.
     */
    fun suggest(
        before: String,
        dictionary: Dictionary?,
        model: UserModel? = null,
        shortcuts: Map<String, String> = emptyMap(),
        max: Int = 6,
        next: Map<String, String> = emptyMap(),
        bangla: Dictionary? = null
    ): SuggestionResult {
        val typed = TextRules.trailingWord(before)
        val previous = TextRules.previousWord(before)?.lowercase()
        if (typed.isEmpty()) {
            val mine = previous?.let { model?.next(it, max) }.orEmpty()
            val inBangla = before.lastOrNull(Char::isLetter)?.let(::isBangla) == true
            val banglish = isBanglishText(before, dictionary, model) == true
            val starters = if (inBangla) banglaStarters else if (banglish) banglishStarters else starterWords
            val fallback = when {
                previous == null -> starters
                previous in next -> next.getValue(previous).split(' ')
                inBangla || banglish -> emptyList()
                // Mid-sentence, the user's own favourites beat sentence starters like "Hi"
                else -> model?.favourites(max)?.minus(previous).orEmpty().ifEmpty { starters }
            }
            return SuggestionResult((mine + fallback).distinctBy { it.lowercase() }.take(max), 0)
        }
        val expansion = shortcuts[typed.lowercase()]
        if (isBangla(typed[0])) {
            val words = model?.complete(typed, 2, previous).orEmpty() + bangla?.complete(typed, max).orEmpty()
            return SuggestionResult((listOfNotNull(expansion) + words).distinct().take(max), typed.length)
        }
        val correction = correction(before, dictionary, model)
        val banglish = isBanglishText(before.dropLast(typed.length), dictionary, model)
        val known = model?.complete(typed, max * 2, previous).orEmpty()
        val (own, listed) = known.partition { model!!.uses(it) >= UserModel.KNOWN_AFTER }
        val english = dictionary?.complete(typed, max).orEmpty()
        val words = when (banglish) {
            true -> known + english
            false -> own.take(2) + english + listed
            // Nothing to go by yet: the commoner word first, whichever language it is
            null -> own.take(2) + (listed + english).sortedByDescending { maxOf(model?.packFrequency(it) ?: 0, dictionary?.frequency(it) ?: 0) }
        }
        // Offer the exact typed word next to a correction so one tap keeps it
        val list = listOfNotNull(expansion) + (if (correction != null) listOf(correction, typed) else emptyList()) + words.distinctBy { it.lowercase() }
        return SuggestionResult(list.distinct().take(max), typed.length, correction)
    }

    /** What autocorrect should turn the word before the cursor into, or null to leave it. */
    fun correction(before: String, dictionary: Dictionary?, model: UserModel?): String? {
        val typed = TextRules.trailingWord(before)
        if (typed.isEmpty()) return null
        if (model?.isKnown(typed) == true) return null
        // Inside a Banglish sentence, English spelling rules don't apply
        if (isBanglishText(before.dropLast(typed.length), dictionary, model) == true) return null
        dictionary?.correct(typed)?.let { return it }
        // A slip on one of the user's own words, e.g. "shuov" for "shuvo"; never turns a real English word into one
        return if (dictionary?.isKnown(typed) != true) model?.closest(typed) else null
    }

    /** The বাংলা word to write for Latin letters typed the Avro way: the user's own pick, or a real word before a mere spelling. */
    fun avroBest(latin: String, bangla: Dictionary?, model: UserModel?): String {
        model?.choiceFor(latin)?.let { return it }
        val spellings = Avro.alternatives(latin)
        fun real(word: String) = bangla?.isKnown(word) == true || model?.isKnown(word) == true
        return spellings[0].takeIf(::real)
            // Capitals pick exact letters in Avro, so what they spell is meant
            ?: model?.banglaFor(latin)
            ?: spellings.firstOrNull(::real) ?: spellings[0]
    }

    /** What to offer on the strip for Latin letters typed the Avro way, [avroBest] first. */
    fun avro(latin: String, bangla: Dictionary?, model: UserModel?, previous: String? = null): List<String> {
        val best = avroBest(latin, bangla, model)
        val meant = model?.banglaFor(latin.lowercase())
        val spellings = Avro.alternatives(latin)
        val longer = model?.complete(best, 2, previous).orEmpty() + model?.banglaStarting(latin.lowercase(), 2).orEmpty() + bangla?.complete(best, 2).orEmpty()
        return (listOfNotNull(best, meant) + spellings + longer).distinct()
    }

    /**
     * Whether the last few words read as Banglish (or বাংলা), as English (false), or give no sign (null).
     * People mix English words into Banglish all the time, so one Banglish word outweighs two English ones.
     */
    fun isBanglishText(before: String, dictionary: Dictionary?, model: UserModel?): Boolean? {
        val line = before.substringAfterLast('\n')
        // This sentence if it says anything, otherwise the ones before it
        return judge(line.takeLastWhile { it !in SENTENCE_ENDS }, dictionary, model) ?: judge(line, dictionary, model)
    }

    private fun judge(text: String, dictionary: Dictionary?, model: UserModel?): Boolean? {
        var banglish = 0
        var english = 0
        for (word in WORD.findAll(text).map { it.value }.toList().takeLast(WORDS_JUDGED)) when {
            isBangla(word[0]) || isBanglish(word, dictionary, model) -> banglish++
            // "to", "are" and "bus" are both
            model?.isPackWord(word) == true -> Unit
            (dictionary?.frequency(word) ?: 0) >= COMMON_ENGLISH -> english++
        }
        return if (banglish + english == 0) null else banglish * 2 >= english && banglish > 0
    }

    /** A Banglish pack word that isn't a common English word ("ami", "kemon" yes; "to", "a" no). */
    fun isBanglish(word: String, dictionary: Dictionary?, model: UserModel?): Boolean =
        model?.isPackWord(word) == true && (dictionary?.frequency(word) ?: 0) < COMMON_ENGLISH

    private fun isBangla(c: Char) = c in '\u0980'..'\u09FF'

    private val WORD = Regex("[\\p{L}\\p{M}']+")
    private const val SENTENCE_ENDS = ".!?।"
    private const val WORDS_JUDGED = 5
    private const val COMMON_ENGLISH = 100
}
