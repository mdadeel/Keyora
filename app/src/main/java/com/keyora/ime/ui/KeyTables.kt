package com.keyora.ime.ui

import android.content.Context
import com.keyora.ime.features.Language
import com.keyora.ime.features.Letters
import com.keyora.ime.theme.KeyoraPrefs

/** What is on the keys: letters, symbols, what holding a key gives, and the names a screen reader says. */
internal object KeyTables {
    val LETTERS = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").map { row -> row.map(Char::toString) }
    // Gboard-style pages: the most used symbols on the first, maths, money and marks on the second
    val SYMBOLS_1 = listOf("1234567890", "@#\$%&-+()/", "*':;!?").map { row -> row.map(Char::toString) }
    val SYMBOLS_2 = listOf("~`|•√π÷×¶∆", "£€¥৳^°={}\\", "%©®™✓[]").map { row -> row.map(Char::toString) }
    val NUMBERS = LETTERS[0].indices.map { ((it + 1) % 10).toString() }
    val PERSIAN_NUMBERS = LETTERS[0].indices.map { ('۰' + (it + 1) % 10).toString() }
    val BANGLA_NUMBERS = LETTERS[0].indices.map { ('০' + (it + 1) % 10).toString() }

    // The word lists ask for a layout from another thread
    private val layouts = java.util.concurrent.ConcurrentHashMap<String, Pair<List<List<String>>, List<List<String>>>>()

    /** Letter rows from assets/layouts/<name>.txt: plain keys and shifted keys per row. */
    fun layout(context: Context, name: String) = layouts.getOrPut(name) {
        val rows = context.assets.open("layouts/$name.txt").bufferedReader().readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { line -> line.split('|').map { half -> half.trim().split(Regex("\\s+")) } }
        rows.map { it[0] } to rows.map { it.getOrNull(1) ?: it[0] }
    }

    /** How [ch] looks on a key: Arabic vowel marks need something to sit on, and the half space something to see. */
    fun label(ch: String): String = when {
        ch == "\u200C" -> "↔"
        ch.length == 1 && ch[0] in '\u064B'..'\u0670' && !ch[0].isLetter() && !ch[0].isDigit() -> "ـ$ch"
        else -> ch
    }

    class Shortcut(val badge: String, val id: String)

    val SHORTCUTS = mapOf(
        "x" to Shortcut("cut", "cut"), "c" to Shortcut("copy", "copy"), "v" to Shortcut("paste", "paste"),
        "z" to Shortcut("undo", "undo"), "a" to Shortcut("all", "selectall")
    )
    val HOLD_CHARS = mapOf(
        "a" to "à á â ä ã å", "e" to "é è ê ë ē", "i" to "í ì î ï", "o" to "ó ò ô ö õ ø", "u" to "ú ù û ü",
        "y" to "ý ÿ", "n" to "ñ ń", "c" to "ç ć č", "s" to "ß ś š", "z" to "ž ź ż",
        "." to "? ! , ' : ; …", "," to "; : ' \"", "@" to "# _ -", "/" to "\\ ÷ |",
        "$" to "৳ € £ ¥ ₹ ¢", "৳" to "$ € £ ¥ ₹ ¢", "-" to "_ – — ·", "?" to "¿", "!" to "¡", "\"" to "“ ” « »", "'" to "\" ‘ ’ `",
        "%" to "‰", "&" to "§ ¶", "*" to "★ † ‡", "+" to "± ×", "(" to "[ { <", ")" to "] } >",
        "=" to "≠ ≈ ≤ ≥", "#" to "№", "ь" to "'", "،" to "؛ : , \" '", "؟" to "?", "؛" to ";", ".com" to ".com.bd .net .org .edu",
        // Probhat & Unijoy: related letters, independent vowels for kars, and rare Desktop AltGr forms
        "ু" to "উ ূ", "ূ" to "ঊ ু", "ি" to "ই ী", "ী" to "ঈ ি", "ৃ" to "ঋ", "ে" to "এ ৈ", "ৈ" to "ঐ ে", "ো" to "ও ৌ ৗ", "ৌ" to "ঔ ো",
        "ন" to "ঙ ঞ ং", "ত" to "ৎ", "্" to "্র ্য র্ ্ব ্ম ক্ষ জ্ঞ", "র" to "্র র্", "য়" to "্য",
        "স" to "শ ৡ ৣ", "া" to "অ আ ঌ ৠ", "ড" to "ড় ৄ ৢ", "ঢ" to "ঢ়", "হ" to "ঽ", "জ" to "জ্ঞ", "1" to "¹ ½ ⅓ ¼", "2" to "² ⅔", "3" to "³ ¾", "0" to "° ∅"
    )

    /** What holding a key gives in one language only, before [HOLD_CHARS]. */
    private val OWN_HOLD_CHARS = mapOf(
        "es" to mapOf("." to "¿ ¡", "a" to "ª", "o" to "º"), "gl" to mapOf("." to "¿ ¡", "a" to "ª", "o" to "º"),
        "ca" to mapOf("." to "¿ ¡", "a" to "ª", "o" to "º", "l" to "·"),
        "pt-BR" to mapOf("a" to "ª", "o" to "º"), "pt-PT" to mapOf("a" to "ª", "o" to "º")
    )
    val ARABIC_MARKS = mapOf("?" to "؟", "," to "،", ";" to "؛")

    /** The letters and marks under [key], the [language]'s own first; not those with a key in [rows]. [shifted] is what shift gives there, if that is another letter. */
    fun held(key: String, language: Language?, rows: List<List<String>>, shifted: String? = null, arabic: Boolean = language?.arabic == true): List<String> {
        val letters = language?.letters.orEmpty()
        val own = letters.map { it.toString() }.filter { it != key && Letters.fold(it).startsWith(key) }
        // Stray accents stay off English keys, but a language keeps its own letters (é, ñ, ą…)
        val common = HOLD_CHARS[key].orEmpty().split(' ').filter { it.none { c -> Letters.isAccentedLatin(c) && c !in letters } }
            .map { if (arabic && key == ".") ARABIC_MARKS[it] ?: it else it }
        val marks = OWN_HOLD_CHARS[language?.code]?.get(key).orEmpty().split(' ')
        // ü on German or ñ on Spanish has a key of its own
        return (listOfNotNull(shifted) + own + marks + common).distinct().filter { it.isNotEmpty() && it != key && rows.none { row -> it in row } }
    }

    val LAYOUT_NAMES = mapOf(
        KeyoraPrefs.FULL to "Full", KeyoraPrefs.SPLIT to "Split", KeyoraPrefs.LEFT to "Left", KeyoraPrefs.RIGHT to "Right", KeyoraPrefs.FLOAT to "Float"
    )

    val TOOL_NAMES = mapOf(
        "tools" to "All tools", "vault" to "Clipboard", "voice" to "Voice typing", "avro" to "Next language", "switch_kb" to "Switch keyboard", "ctrl" to "Shortcut keys", "edit_pad" to "Text editing",
        "ai" to "Quiet AI", "emoji" to "Emoji", "num_row" to "Number row", "adjust" to "Adjust position and size", "theme" to "Change theme",
        "hints" to "Key hints", "undo" to "Undo", "incog" to "Pause clipboard", "settings" to "Settings",
        "one_hand" to "One-handed keyboard", "float" to "Floating keyboard", "game" to "Game mode for this app"
    )
}
