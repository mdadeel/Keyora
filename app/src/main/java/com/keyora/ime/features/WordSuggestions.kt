package com.keyora.ime.features

/** Fills the live strip: completions and corrections while typing, likely next words after a space. */
object WordSuggestions {

    data class SuggestionResult(
        val words: List<String>,
        val replaceLength: Int,
        val correction: String? = null
    )

    private val nextWordMap: Map<String, List<String>> = mapOf(
        "i" to listOf("am", "will", "have", "can", "think", "need", "want", "was"),
        "you" to listOf("are", "can", "have", "will", "want", "know", "need", "do"),
        "we" to listOf("are", "can", "have", "will", "need", "should", "got"),
        "they" to listOf("are", "were", "have", "will", "can", "said"),
        "he" to listOf("is", "was", "has", "will", "said", "can"),
        "she" to listOf("is", "was", "has", "will", "said", "can"),
        "it" to listOf("is", "was", "will", "works", "looks", "seems"),
        "this" to listOf("is", "was", "will", "one", "looks", "week"),
        "that" to listOf("is", "was", "would", "looks", "sounds", "one"),
        "how" to listOf("are", "is", "do", "about", "to", "much", "many"),
        "what" to listOf("is", "are", "do", "time", "about", "if"),
        "where" to listOf("are", "is", "did", "do", "can"),
        "when" to listOf("is", "are", "will", "can", "you"),
        "thank" to listOf("you", "god", "so", "everyone"),
        "thanks" to listOf("for", "a", "so", "buddy", "again"),
        "good" to listOf("morning", "night", "idea", "job", "luck", "one"),
        "see" to listOf("you", "if", "what", "it", "the"),
        "let" to listOf("me", "us", "it", "them"),
        "can" to listOf("you", "I", "we", "be", "help", "do"),
        "will" to listOf("be", "do", "send", "check", "let", "call"),
        "have" to listOf("a", "to", "been", "it", "you", "no"),
        "do" to listOf("you", "not", "it", "that", "we"),
        "are" to listOf("you", "we", "they", "there", "doing"),
        "is" to listOf("it", "that", "this", "not", "there", "a"),
        "was" to listOf("a", "it", "just", "not", "good"),
        "on" to listOf("the", "my", "it", "your", "time"),
        "in" to listOf("the", "a", "my", "this", "time"),
        "for" to listOf("the", "you", "me", "a", "now"),
        "to" to listOf("be", "the", "do", "get", "see", "go", "make"),
        "not" to listOf("sure", "now", "yet", "working", "really"),
        "so" to listOf("good", "much", "far", "I", "nice"),
        "i'm" to listOf("on", "at", "good", "not", "going", "ready", "sorry"),
        "it's" to listOf("a", "not", "fine", "okay", "good", "done"),
        "don't" to listOf("know", "worry", "think", "have", "want"),
        "please" to listOf("check", "send", "let", "wait", "help")
    )

    private val starterWords = listOf("I", "Hi", "Hey", "Yes", "No", "Okay", "Thanks", "The")

    /**
     * [model] holds what this user types (any language, incl. Banglish). Their own words rank first, and a word
     * they use, or any word in a Banglish sentence, is never "corrected" into English.
     */
    fun suggest(
        before: String,
        dictionary: Dictionary?,
        model: UserModel? = null,
        shortcuts: Map<String, String> = emptyMap(),
        max: Int = 6
    ): SuggestionResult {
        val typed = TextRules.trailingWord(before)
        val previous = TextRules.previousWord(before)?.lowercase()
        if (typed.isEmpty()) {
            val mine = previous?.let { model?.next(it, max) }.orEmpty()
            val notEnglish = previous != null && (isBanglish(previous, dictionary, model) || previous.any { it.code > 0x7F })
            val fallback = when {
                notEnglish -> emptyList()
                previous == null -> starterWords
                // Mid-sentence, the user's own favourites beat sentence starters like "Hi"
                else -> nextWordMap[previous] ?: model?.favourites(max)?.minus(previous).orEmpty().ifEmpty { starterWords }
            }
            return SuggestionResult((mine + fallback).distinctBy { it.lowercase() }.take(max), 0)
        }
        val correction = correction(before, dictionary, model)
        val expansion = shortcuts[typed.lowercase()]
        val banglish = previous != null && isBanglish(previous, dictionary, model)
        val mine = model?.complete(typed, if (banglish) max else 2, previous).orEmpty()
        val english = dictionary?.complete(typed, max).orEmpty()
        // Offer the exact typed word next to a correction so one tap keeps it
        val list = listOfNotNull(expansion) + (if (correction != null) listOf(correction, typed) else emptyList()) + (mine + english).distinctBy { it.lowercase() }
        return SuggestionResult(list.distinct().take(max), typed.length, correction)
    }

    /** What autocorrect should turn the word before the cursor into, or null to leave it. */
    fun correction(before: String, dictionary: Dictionary?, model: UserModel?): String? {
        val typed = TextRules.trailingWord(before)
        if (typed.isEmpty()) return null
        if (model?.isKnown(typed) == true) return null
        // Inside a Banglish sentence, English spelling rules don't apply
        val previous = TextRules.previousWord(before)?.lowercase()
        val banglish = previous != null && isBanglish(previous, dictionary, model)
        if (banglish) return null
        dictionary?.correct(typed)?.let { return it }
        // A slip on one of the user's own words, e.g. "shuov" for "shuvo"; never turns a real English word into one
        return if (dictionary?.isKnown(typed) != true) model?.closest(typed) else null
    }

    /** A Banglish pack word that isn't a common English word ("ami", "kemon" yes; "to", "a" no). */
    fun isBanglish(word: String, dictionary: Dictionary?, model: UserModel?): Boolean =
        model?.isPackWord(word) == true && (dictionary?.frequency(word) ?: 0) < COMMON_ENGLISH

    private const val COMMON_ENGLISH = 100
}
