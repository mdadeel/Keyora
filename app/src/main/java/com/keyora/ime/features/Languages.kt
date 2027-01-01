package com.keyora.ime.features

import android.content.Context
import android.content.res.Resources
import android.icu.util.TimeZone
import android.icu.util.ULocale
import java.text.Normalizer
import java.util.Locale

/**
 * A language besides English and Bangla, one line of assets/languages.txt. [letters] are its own, in the order
 * holding a key offers them, or in another script the whole alphabet. [starters] begin sentences, and [bytes] and [sha256] describe its downloaded word list.
 */
class Language(
    val code: String, val name: String, val english: String, val tag: String, val layout: String, val letters: String,
    val starters: List<String>, val bytes: Int, val sha256: String
) {
    private val script = Character.UnicodeScript.of(letters[0].code)
    val latin = script == Character.UnicodeScript.LATIN
    /** Written from right to left, with commas and question marks of its own. */
    val arabic = script == Character.UnicodeScript.ARABIC
    /** Has capitals. Elsewhere shift gives other letters. */
    val cased = letters[0].isLowerCase()
    /** Words can be swiped: every letter is on the keys, and no vowel signs or syllables are put together. */
    val glides = cased || code == "ar" || code == "fa"
    val fullStop = when (code) { "hi" -> "।"; "ur" -> "۔"; else -> "." }
    /** The script's own digits from 0, offered when holding a digit. */
    val zero: Char? = when (code) { "ar" -> '٠'; "fa", "ur" -> '۰'; "hi", "mr" -> '०'; else -> null }
    /** On the key that leads back to the letters. */
    val abc = when {
        latin -> "ABC"
        arabic -> "ابج"
        code == "ko" -> "가나다"
        else -> letters.take(3).uppercase()
    }
}

object Languages {
    @Volatile private var loaded: List<Language>? = null

    fun all(context: Context): List<Language> = loaded ?: context.assets.open("languages.txt").bufferedReader().useLines(::read).also { loaded = it }

    fun read(lines: Sequence<String>): List<Language> =
        lines.filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }.map { Language(it[0], it[1], it[2], it[3], it[4], it[5], it[6].split(' '), it[7].toInt(), it[8]) }.toList()

    /** Null for English, Banglish and বাংলা, which are built in. */
    fun of(context: Context, code: String): Language? = all(context).firstOrNull { it.code == code }

    /** The languages in [all] that a phone set to [tags], such as "es-MX", is used in. */
    fun ofPhone(tags: List<String>, all: List<Language>): List<Language> = tags.mapNotNull { tag ->
        val code = when (val c = tag.substringBefore('-')) { "nb", "nn" -> "no"; "fil" -> "tl"; else -> c }
        when (code) {
            "pt" -> all.firstOrNull { it.code == if (tag.endsWith("-BR") || tag == "pt") "pt-BR" else "pt-PT" }
            // Keyora has Serbian in Latin letters only
            "sr" -> all.firstOrNull { it.code == "sr" && "Latn" in tag }
            else -> all.firstOrNull { it.code == code }
        }
    }.distinct()

    /** The phone's own languages, such as "es-MX". */
    fun phoneTags(): List<String> = Resources.getSystem().configuration.locales.let { l -> List(l.size()) { l[it].toLanguageTag() } }

    /** What most people speak where the phone's clock is set to, such as "pt-Latn-BR"; empty when the time zone is no country's. */
    fun countryTags(zone: String = java.util.TimeZone.getDefault().id): List<String> {
        val country = runCatching { TimeZone.getRegion(zone) }.getOrNull()?.takeIf { it != "001" } ?: return emptyList()
        return listOf(ULocale.addLikelySubtags(ULocale("und_$country")).toLanguageTag())
    }

    fun name(context: Context, code: String): String = when (code) {
        "en" -> "English"
        "banglish" -> "Banglish"
        "bn" -> "বাংলা"
        else -> of(context, code)?.name ?: code
    }
}

/** Upper and lower case and accents, for the language in use. */
object Letters {
    private val TURKISH = Locale.forLanguageTag("tr")
    private val WHOLE = mapOf('ł' to "l", 'đ' to "d", 'ø' to "o", 'æ' to "ae", 'œ' to "oe", 'ß' to "ss", 'ı' to "i", 'ð' to "d", 'þ' to "th",
        // й and ї have keys of their own; ґ and ъ wait under г and ь. The half space of Persian is often left out
        'й' to "й", 'ї' to "ї", 'ґ' to "г", 'ъ' to "ь", '\u200C' to "", '\u200D' to "")
    private val folded = java.util.concurrent.ConcurrentHashMap<Char, String>()

    /** In Turkish the capital of i is İ, and I is the capital of ı. */
    @Volatile var turkish = false

    fun lower(s: String, turkish: Boolean = this.turkish): String = if (turkish) s.lowercase(TURKISH) else s.lowercase()
    fun upper(s: String): String = if (turkish) s.uppercase(TURKISH) else s.uppercase()
    fun capital(s: String): String = if (s.isEmpty()) s else upper(s.take(1)) + s.drop(1)

    /** A lowercase word without its accents: "mañana" is "manana", "straße" is "strasse". A Korean one is the keys it is typed with. */
    fun fold(s: String): String {
        if (s.all { it.code < 0x80 }) return s
        return buildString { for (c in s) if (c.code < 0x80) append(c) else append(folded.getOrPut(c) { foldLetter(c) }) }
    }

    // A vowel sign that is made of two isn't an accent
    private fun foldLetter(c: Char): String =
        WHOLE[c] ?: Hangul.keys(c) ?: if (c.isLetter()) Normalizer.normalize(c.toString(), Normalizer.Form.NFD).take(1) else c.toString()

    /** Accented Latin letters (ç, é, ñ, ł, ...) that held-key hints and menus leave out. */
    fun isAccentedLatin(c: Char): Boolean {
        // £, ¿ and « are in the same blocks but aren't letters
        if (c.code <= 0x7F || !c.isLetter()) return false
        return when (Character.UnicodeBlock.of(c.code)) {
            Character.UnicodeBlock.LATIN_1_SUPPLEMENT,
            Character.UnicodeBlock.LATIN_EXTENDED_A,
            Character.UnicodeBlock.LATIN_EXTENDED_B,
            Character.UnicodeBlock.LATIN_EXTENDED_ADDITIONAL -> true
            else -> false
        }
    }
}
