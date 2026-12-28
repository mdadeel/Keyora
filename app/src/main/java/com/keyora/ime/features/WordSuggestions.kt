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
    val banglaStarters = listOf("আমি", "তুমি", "কি", "আচ্ছা", "হ্যাঁ", "না")

    /** Reads next.txt: "word<TAB>next next next", most likely first. */
    fun readNext(lines: Sequence<String>): Map<String, String> =
        lines.filter { '\t' in it }.associate { it.substringBefore('\t') to it.substringAfter('\t') }

    /**
     * [model] holds what this user types (any language, incl. Banglish). Their own words rank first, and a word
     * they use is never "corrected" into English. In a Banglish sentence only clear English typos are.
     * [dictionary] is the language in use, [others] the other languages the user picked, [starters] how its sentences begin.
     */
    fun suggest(
        before: String,
        dictionary: Dictionary?,
        model: UserModel? = null,
        shortcuts: Map<String, String> = emptyMap(),
        max: Int = 6,
        next: Map<String, String> = emptyMap(),
        bangla: Dictionary? = null,
        starters: List<String>? = null,
        others: Collection<Dictionary> = emptyList()
    ): SuggestionResult {
        val typed = TextRules.trailingWord(before)
        val previous = TextRules.previousWord(before)?.let(Letters::lower)
        if (typed.isEmpty()) {
            val mine = previous?.let { model?.next(it, max) }.orEmpty()
            val inBangla = before.lastOrNull(Char::isLetter)?.let(::isBangla) == true
            val banglish = isBanglishText(before, dictionary, model) == true
            // Another language's starters are common words anywhere, but only a new sentence gives them a capital
            val ofLanguage = if (previous == null) starters else starters?.map { Letters.lower(it) }
            val starters = if (inBangla) banglaStarters else ofLanguage ?: if (banglish) banglishStarters else starterWords
            val fallback = when {
                previous == null -> starters
                previous in next -> next.getValue(previous).split(' ')
                inBangla || banglish -> emptyList()
                // Mid-sentence, the user's own favourites beat sentence starters like "Hi"
                else -> model?.favourites(if (others.isEmpty()) max else max * 4)?.minus(previous).orEmpty()
                    .filterNot { isForeign(it, dictionary, others) }.ifEmpty { starters }
            }
            return SuggestionResult((mine + fallback).distinctBy { Letters.lower(it) }.take(max), 0)
        }
        val expansion = shortcuts[Letters.lower(typed)]
        if (isBangla(typed[0])) {
            val words = model?.complete(typed, 2, previous).orEmpty() + bangla?.complete(typed, max).orEmpty()
            return SuggestionResult((listOfNotNull(expansion) + words).distinct().take(max), typed.length)
        }
        val banglish = isBanglishText(before.dropLast(typed.length), dictionary, model)
        val fix = fix(typed, banglish, dictionary, model, others)
        val correction = fix?.takeIf { it.sure }?.word
        val known = model?.complete(typed, max * 2, previous).orEmpty().filterNot { isForeign(it, dictionary, others) }
        val (own, listed) = known.partition { model!!.uses(it) >= UserModel.KNOWN_AFTER }
        val english = dictionary?.complete(typed, max).orEmpty()
        val words = when (banglish) {
            true -> known.filterNot { isRare(it, dictionary, model) }.let { mix(it, english.filter { w -> (dictionary?.frequency(w) ?: 0) >= COMMON_ENGLISH }) } + english + known
            false -> mix(own.take(2) + english, listed.filter { typed.length > 1 && isBanglish(it, dictionary, model) && model!!.packFrequency(it) >= COMMON_BANGLISH }.take(1)) + listed
            // Nothing to go by yet: the commoner word first, whichever language it is
            null -> own.take(2) + (listed + english).sortedByDescending { maxOf(model?.packFrequency(it) ?: 0, dictionary?.frequency(it) ?: 0) }
        }
        // Offer the exact typed word next to a correction so one tap keeps it. A guess waits behind the best word
        val sure = if (correction != null) listOf(correction, typed) else emptyList()
        val merged = (listOfNotNull(expansion) + sure + (words.take(1) + listOfNotNull(fix?.word) + words.drop(1)).distinctBy { Letters.lower(it) }).distinct()
        val final = if (merged.take(max).any { it == typed }) {
            merged.take(max)
        } else if (max > 0) {
            // Keep the literal word reachable so the user can always accept what they typed
            val keepAt = if (fix != null && correction == null && merged.size >= 2) 2 else max - 1
            val without = merged.filterNot { it == typed }
            val slot = keepAt.coerceAtMost(without.size)
            (without.take(slot) + typed + without.drop(slot)).take(max)
        } else {
            emptyList()
        }
        return SuggestionResult(final, typed.length, correction)
    }

    /** What autocorrect should turn the word before the cursor into, or null to leave it. */
    fun correction(before: String, dictionary: Dictionary?, model: UserModel?, others: Collection<Dictionary> = emptyList()): String? {
        val typed = TextRules.trailingWord(before)
        if (typed.isEmpty()) return null
        return fix(typed, isBanglishText(before.dropLast(typed.length), dictionary, model), dictionary, model, others)?.takeIf { it.sure }?.word
    }

    /** A better spelling; only a [sure] one is put in without asking. */
    private class Fix(val word: String, val sure: Boolean)

    private fun fix(typed: String, banglish: Boolean?, dictionary: Dictionary?, model: UserModel?, others: Collection<Dictionary>): Fix? {
        if (model?.isKnown(typed) == true) return null
        // An everyday word of another language the user picked isn't a mistake
        if (others.any { it.frequency(typed) >= COMMON_ENGLISH }) return null
        if (banglish == true) {
            // Banglish has no fixed spelling, so a word no list knows is only fixed when it can hardly be Banglish
            if (typed.length < 4 || dictionary?.isKnown(typed) != false) return null
            val word = dictionary.correct(typed) ?: return null
            // Names like "Logan" are too often a guess
            val isName = word[0].isUpperCase() && typed[0].isLowerCase()
            val sure = typed.length >= 6 && !isName && UserModel.oneEditApart(Letters.lower(typed), Letters.lower(word)) &&
                model?.nearPackWord(typed) { dictionary.frequency(it) >= COMMON_ENGLISH } != true
            return Fix(word, sure)
        }
        // A slip on one of the user's own words, e.g. "shuov" for "shuvo"; never turns a real English word into one
        val word = dictionary?.correct(typed) ?: if (dictionary?.isKnown(typed) != true) model?.closest(typed) else null
        return word?.let {
            // When Banglish is active, don't force lowercase words into different capitalized proper nouns (e.g. "ashle" -> "Ashley")
            val isProperNounGuess = model?.packOn == true && it[0].isUpperCase() && typed[0].isLowerCase() && !it.equals(typed, ignoreCase = true)
            Fix(it, !isProperNounGuess && dictionary?.isSure(typed, it) != false)
        }
    }

    /** One of the user's own words that belongs to another language they picked. */
    private fun isForeign(word: String, dictionary: Dictionary?, others: Collection<Dictionary>): Boolean =
        others.isNotEmpty() && dictionary != null && dictionary.frequency(word).let { here -> others.any { it.frequency(word) > here + 40 } }

    /** [main] with a word of the other language in third and fifth place, where the strip still shows it. */
    private fun mix(main: List<String>, other: List<String>): List<String> {
        val rest = main.drop(2)
        return main.take(2) + other.take(1) + rest.take(1) + other.drop(1).take(1) + rest.drop(1)
    }

    /** From the long tail of the pack and never typed by the user. */
    private fun isRare(word: String, dictionary: Dictionary?, model: UserModel?): Boolean =
        model != null && model.uses(word) < UserModel.KNOWN_AFTER && model.packFrequency(word) < COMMON_ENGLISH && (dictionary?.frequency(word) ?: 0) < COMMON_ENGLISH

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
        val meant = model?.banglaFor(Letters.lower(latin))
        val spellings = Avro.alternatives(latin)
        val longer = model?.complete(best, 2, previous).orEmpty() + model?.banglaStarting(Letters.lower(latin), 2).orEmpty() + bangla?.complete(best, 2).orEmpty()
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
    private const val COMMON_BANGLISH = 120
}
