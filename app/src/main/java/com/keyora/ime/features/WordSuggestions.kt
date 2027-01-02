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
     * they use is never "corrected" into English. In a Banglish sentence nothing is; a better spelling is only offered.
     * [gentle] is what [correction] means by it.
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
        others: Collection<Dictionary> = emptyList(),
        gentle: Boolean = false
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
                else -> model?.favourites(if (others.isEmpty()) max else max * 4, before.lastOrNull(Char::isLetter) ?: 'a')?.minus(previous).orEmpty()
                    .filterNot { isForeign(it, dictionary, others) }.ifEmpty { starters }
            }
            return SuggestionResult((mine + fallback).distinctBy { Letters.lower(it) }.take(max), 0)
        }
        val expansion = shortcuts[Letters.lower(typed)]
        if (isBangla(typed[0])) {
            val conjuncts = if (typed.length >= 2 && typed.endsWith('\u09CD')) {
                val base = typed.dropLast(2)
                JUKTOBORNO_HINTS[typed[typed.length - 2]]?.map { base + it }.orEmpty()
            } else emptyList()
            val words = model?.complete(typed, 2, previous).orEmpty() + bangla?.complete(typed, max, expected(previous, next, model)).orEmpty()
            return SuggestionResult((listOfNotNull(expansion) + conjuncts + words).distinct().take(max), typed.length)
        }
        val banglish = isBanglishText(before.dropLast(typed.length), dictionary, model)
        val expected = expected(previous, next, model)
        val fix = fix(typed, banglish, dictionary, model, others, expected)
        val correction = fix?.takeIf { it.sure && (!gentle || isClear(typed, it.word, banglish, dictionary, model, others)) }?.word
        val known = model?.complete(typed, max * 2, previous).orEmpty().filterNot { isForeign(it, dictionary, others) }
        val (own, listed) = known.partition { model!!.uses(it) >= UserModel.KNOWN_AFTER }
        val english = dictionary?.complete(typed, max, expected).orEmpty()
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

    /**
     * What autocorrect should turn the word before the cursor into, or null to leave it. [gentle] leaves anything but
     * an almost certain slip until the words before it show the sentence is in English.
     */
    fun correction(
        before: String, dictionary: Dictionary?, model: UserModel?, others: Collection<Dictionary> = emptyList(), gentle: Boolean = false,
        next: Map<String, String> = emptyMap()
    ): String? {
        val typed = TextRules.trailingWord(before)
        if (typed.isEmpty()) return null
        val banglish = isBanglishText(before.dropLast(typed.length), dictionary, model)
        val previous = TextRules.previousWord(before)?.let(Letters::lower)
        return fix(typed, banglish, dictionary, model, others, expected(previous, next, model))
            ?.takeIf { it.sure && (!gentle || isClear(typed, it.word, banglish, dictionary, model, others)) }?.word
    }

    /** What usually follows [previous], for everyone and for this user. */
    private fun expected(previous: String?, next: Map<String, String>, model: UserModel?): Set<String> =
        if (previous == null) emptySet() else (next[previous].orEmpty().split(' ') + model?.next(previous, 6).orEmpty()).mapTo(HashSet()) { Letters.lower(it) }

    /**
     * A tap on the border of two keys: whether [near] was meant rather than [hit], because only it can still become a
     * word. Never outside a sentence that has shown it is in English.
     */
    fun meantNeighbour(before: String, hit: String, near: String, dictionary: Dictionary?, model: UserModel?): Boolean {
        val typed = TextRules.trailingWord(before)
        if (typed.length < 2 || dictionary == null || isBanglishText(before.dropLast(typed.length), dictionary, model) != false) return false
        fun fits(letter: String) = dictionary.continues(typed + letter)
        return !fits(hit) && model?.complete(typed + hit, 1).isNullOrEmpty() && fits(near)
    }

    private fun isClear(typed: String, word: String, banglish: Boolean?, dictionary: Dictionary?, model: UserModel?, others: Collection<Dictionary>): Boolean =
        // Only English shares its keyboard with Banglish, so in another language there is no doubt
        banglish == false || (dictionary?.language ?: "en") != "en" || word.equals(typed, ignoreCase = true) || isTypo(typed, dictionary, model, others)

    /**
     * An almost certain slip on a common word: "teh", "dont", "seperate". Typing it often doesn't make it a word of
     * the user's own; undoing its fix or picking it does. Short words one letter off may be names or Banglish, so they don't count.
     */
    fun isTypo(typed: String, dictionary: Dictionary?, model: UserModel?, others: Collection<Dictionary> = emptyList()): Boolean {
        if (dictionary == null || isProtected(typed, dictionary) || model?.isPackWord(typed) == true || others.any { it.isKnown(typed) }) return false
        val guess = dictionary.guess(typed) ?: return false
        val fixed = guess.word
        if (dictionary.frequency(fixed) < COMMON_ENGLISH || !dictionary.isSure(typed, fixed, guess.lead)) return false
        val t = Letters.lower(typed)
        val f = Letters.lower(fixed)
        return (f != t && f.replace("'", "") == t) || (UserModel.oneEditApart(t, f) && (t.length >= 6 || t.toList().sorted() == f.toList().sorted()))
    }

    /** A better spelling; only a [sure] one is put in without asking. */
    private class Fix(val word: String, val sure: Boolean)

    private fun fix(typed: String, banglish: Boolean?, dictionary: Dictionary?, model: UserModel?, others: Collection<Dictionary>, expected: Set<String>): Fix? {
        // Bangla written directly (Probhat) or already committed by Avro is never an English typo
        if (typed.any { it in '\u0980'..'\u09FF' }) return null
        if (isProtected(typed, dictionary)) return null
        if (model?.isKnown(typed) == true && (banglish == true || !isTypo(typed, dictionary, model, others))) return null
        // An everyday word of another language the user picked isn't a mistake
        if (others.any { it.frequency(typed) >= COMMON_ENGLISH }) return null
        if (banglish == true) {
            // Banglish has no fixed spelling: a word no list knows stays as typed, and an English one is only offered
            if (typed.length < 4 || dictionary?.isKnown(typed) != false) return null
            return dictionary.correct(typed, expected)?.let { Fix(it, sure = false) }
        }
        // A slip on one of the user's own words, e.g. "shuov" for "shuvo"; never turns a real English word into one
        val guess = dictionary?.guess(typed, expected)
        val word = guess?.word ?: if (dictionary?.isKnown(typed) != true) model?.closest(typed) else null
        return word?.let {
            // When Banglish is active, don't force lowercase words into different capitalized proper nouns (e.g. "ashle" -> "Ashley")
            val isProperNounGuess = model?.packOn == true && it[0].isUpperCase() && typed[0].isLowerCase() && !it.equals(typed, ignoreCase = true)
            // The first word of a sentence may be Banglish too, when the user writes it
            val maybeBanglish = banglish == null && model?.packOn == true && !isTypo(typed, dictionary, model, others) && model.nearPackWord(typed) { w -> (dictionary?.frequency(w) ?: 0) >= COMMON_ENGLISH }
            Fix(it, !isProperNounGuess && !maybeBanglish && dictionary?.isSure(typed, it, guess?.lead ?: 0f) != false)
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
        // The bundled word lists keep their keys lowercase; Avro.fold preserves the capitals Avro treats as keys
        val key = Avro.fold(latin)
        model?.choiceFor(latin)?.let { return it }
        if (key != latin) model?.choiceFor(key)?.let { return it }
        model?.banglaFor(key)?.let { return it }
        // "valobashi": the Banglish list spells it with "s"
        key.replace("sh", "s").takeIf { it != key }?.let { model?.banglaFor(it) }?.let { return it }
        // A trailing punctuation key belongs outside the dictionary word ("bhalo," still finds ভালো + ",")
        val end = latin.indexOfLast { it.isLetterOrDigit() || it == '`' || it == '^' } + 1
        if (end in 1 until latin.length && latin.substring(end).all { it in ",:$" }) {
            return avroBest(latin.substring(0, end), bangla, model) + Avro.convert(latin.substring(end))
        }
        val spellings = Avro.alternatives(latin)
        fun real(word: String) = bangla?.isKnown(word) == true || model?.isKnown(word) == true
        return spellings[0].takeIf(::real)
            ?: spellings.firstOrNull(::real) ?: Avro.looseAlternatives(latin).firstOrNull(::real) ?: spellings[0]
    }

    /** What to offer on the strip for Latin letters typed the Avro way, [avroBest] first. */
    fun avro(
        latin: String,
        bangla: Dictionary?,
        model: UserModel?,
        previous: String? = null,
        best: String = avroBest(latin, bangla, model)
    ): List<String> {
        val key = Avro.fold(latin)
        val meant = model?.banglaFor(key)
        val spellings = Avro.alternatives(latin)
        val realAlt = (spellings + Avro.looseAlternatives(latin)).filter { bangla?.isKnown(it) == true || model?.isKnown(it) == true }
        val otherAlt = spellings.filterNot { it in realAlt }
        val longer = model?.complete(best, 2, previous).orEmpty() + model?.banglaStarting(key, 2).orEmpty() + bangla?.complete(best, 2).orEmpty()
        return (listOfNotNull(best, meant) + realAlt + longer + otherAlt).distinct()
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

    private fun isProtected(typed: String, dictionary: Dictionary?): Boolean =
        dictionary?.language == "en" && Letters.lower(typed) in PROTECTED

    private fun isBangla(c: Char) = c in '\u0980'..'\u09FF'

    private val WORD = Regex("[\\p{L}\\p{M}'\\u200C\\u200D]+")
    private const val SENTENCE_ENDS = ".!?।؟۔"
    private const val WORDS_JUDGED = 5
    private const val COMMON_ENGLISH = 100
    private const val COMMON_BANGLISH = 120

    /** Everyday Banglish that English autocorrect leaves alone even when Banglish isn't among the picked languages. */
    private val PROTECTED = ("ei ai to na ki je se ek dui tin ar o te e theke diye kore hobe ache nai chai jai khai boli dekhi " +
        "shuni bujhi jani pari lage mone ekhon tokhon kokhon keno kothay kemne kemon bhalo kharap onek kom beshi shob kichu keu " +
        "ami tumi apni tara amra tomra amar tomar apnar bhai bondhu ajke kalke ekhane okhane jekhane").split(' ').toSet()

    private val JUKTOBORNO_HINTS = mapOf(
        'ক' to listOf("ক্ষ", "ক্র", "ক্ত", "ক্য", "ক্ল", "ক্স"),
        'গ' to listOf("গ্র", "গ্ধ", "গ্ন", "গ্ল", "গ্য"),
        'জ' to listOf("জ্ঞ", "জ্ব", "জ্য", "জ্জ", "জ্র"),
        'ট' to listOf("ট্ট", "ট্র", "ট্য"),
        'ড' to listOf("ড্ড", "ড্র", "ড্য"),
        'ণ' to listOf("ণ্ট", "ণ্ড", "ণ্ণ", "ণ্ঠ", "ণ্ম"),
        'ত' to listOf("ত্র", "ত্ত", "ত্ব", "ত্ম", "ত্ন", "ত্য", "ত্থ"),
        'দ' to listOf("দ্ধ", "দ্ম", "দ্ব", "দ্র", "দ্য", "দ্ভ", "দ্দ"),
        'ন' to listOf("ন্ত", "ন্দ", "ন্ধ", "ন্ন", "ন্ম", "ন্স", "ন্য", "ন্ট"),
        'প' to listOf("প্র", "প্ত", "প্ন", "প্ল", "প্প", "প্য"),
        'ব' to listOf("ব্র", "ব্দ", "ব্ধ", "ব্ব", "ব্ল", "ব্য"),
        'ভ' to listOf("ভ্র", "ভ্য", "ভ্ল"),
        'ম' to listOf("ম্প", "ম্ব", "ম্ভ", "ম্ম", "ম্ন", "ম্র", "ম্য", "ম্ল"),
        'র' to listOf("র্", "র‍্য"),
        'ল' to listOf("ল্প", "ল্ল", "ল্ট", "ল্ড", "ল্ম", "ল্য", "ল্ক"),
        'শ' to listOf("শ্র", "শ্চ", "শ্ম", "শ্ল", "শ্য", "শ্ব"),
        'ষ' to listOf("ষ্ট", "ষ্ঠ", "ষ্ণ", "ষ্ক", "ষ্প", "ষ্ম"),
        'স' to listOf("স্ত", "স্থ", "স্ক", "স্প", "স্ন", "স্ম", "স্ব", "স্র", "স্য"),
        'হ' to listOf("হ্ম", "হ্ন", "হ্ল", "হ্য", "হ্র")
    )
}
