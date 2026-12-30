package com.keyora.ime.features

import android.content.Context
import java.text.Normalizer
import java.util.Locale

/**
 * A language in Latin letters besides English, one line of assets/languages.txt. [letters] are its own, in the order
 * holding a key offers them, [starters] begin sentences, and [bytes] and [sha256] describe its downloaded word list.
 */
class Language(
    val code: String, val name: String, val english: String, val tag: String, val layout: String, val letters: String,
    val starters: List<String>, val bytes: Int, val sha256: String
)

object Languages {
    @Volatile private var loaded: List<Language>? = null

    fun all(context: Context): List<Language> = loaded ?: context.assets.open("languages.txt").bufferedReader().useLines(::read).also { loaded = it }

    fun read(lines: Sequence<String>): List<Language> =
        lines.filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }.map { Language(it[0], it[1], it[2], it[3], it[4], it[5], it[6].split(' '), it[7].toInt(), it[8]) }.toList()

    /** Null for English, Banglish and বাংলা, which are built in. */
    fun of(context: Context, code: String): Language? = all(context).firstOrNull { it.code == code }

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
    private val WHOLE = mapOf('ł' to "l", 'đ' to "d", 'ø' to "o", 'æ' to "ae", 'œ' to "oe", 'ß' to "ss", 'ı' to "i", 'ð' to "d", 'þ' to "th")
    private val folded = java.util.concurrent.ConcurrentHashMap<Char, String>()

    /** In Turkish the capital of i is İ, and I is the capital of ı. */
    @Volatile var turkish = false

    fun lower(s: String, turkish: Boolean = this.turkish): String = if (turkish) s.lowercase(TURKISH) else s.lowercase()
    fun upper(s: String): String = if (turkish) s.uppercase(TURKISH) else s.uppercase()
    fun capital(s: String): String = if (s.isEmpty()) s else upper(s.take(1)) + s.drop(1)

    /** A lowercase word without its accents: "mañana" is "manana", "straße" is "strasse". */
    fun fold(s: String): String {
        if (s.all { it.code < 0x80 }) return s
        return buildString { for (c in s) if (c.code < 0x80) append(c) else append(folded.getOrPut(c) { WHOLE[c] ?: Normalizer.normalize(c.toString(), Normalizer.Form.NFD).take(1) }) }
    }

    /** Accented Latin letters (ç, é, ñ, ł, ...) that held-key hints and menus leave out. */
    fun isAccentedLatin(c: Char): Boolean {
        if (c.code <= 0x7F) return false
        return when (Character.UnicodeBlock.of(c.code)) {
            Character.UnicodeBlock.LATIN_1_SUPPLEMENT,
            Character.UnicodeBlock.LATIN_EXTENDED_A,
            Character.UnicodeBlock.LATIN_EXTENDED_B,
            Character.UnicodeBlock.LATIN_EXTENDED_ADDITIONAL -> true
            else -> false
        }
    }
}
