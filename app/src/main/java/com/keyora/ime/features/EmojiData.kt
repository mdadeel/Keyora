package com.keyora.ime.features

import android.content.Context
import android.graphics.Paint

class Emoji(val char: String, val name: String, val tones: List<String>) {
    fun withTone(tone: Int): String = tones.getOrNull(tone - 1) ?: char
}

/** The full Unicode set, minus anything this phone cannot draw. Load off the main thread. */
class EmojiData(context: Context) {
    val groups = LinkedHashMap<String, MutableList<Emoji>>()

    init {
        val paint = Paint().apply { textSize = 48f }
        var group = ""
        var items = mutableListOf<Emoji>()
        context.assets.open("emoji.txt").bufferedReader().forEachLine { line ->
            if (line.startsWith("#") && '\t' !in line) {
                group = line.drop(1)
                items = groups.getOrPut(group) { mutableListOf() }
            } else {
                val (char, name, tones) = line.split('\t')
                if (canDraw(paint, char, group)) {
                    items += Emoji(char, name, tones.split(' ').filter { it.isNotEmpty() })
                }
            }
        }
    }

    private fun canDraw(paint: Paint, char: String, group: String): Boolean {
        if (paint.hasGlyph(char)) return true
        val plain = char.replace("\uFE0F", "")
        if (plain != char && paint.hasGlyph(plain)) return true
        // Flags live in NotoColorEmojiFlags.ttf and keycaps/ZWJ sequences can shape as multiple glyphs,
        // so Paint.hasGlyph() can return false even when TextView renders them properly.
        if (group == "Flags" || '\u20E3' in char) return true
        if ('\u200D' in char) {
            return plain.split('\u200D').all { part ->
                part.isNotEmpty() && (paint.hasGlyph(part) || hasEachBase(paint, part))
            }
        }
        return false
    }

    private fun hasEachBase(paint: Paint, text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (cp in 0x1F3FB..0x1F3FF || cp == 0xFE0F) continue
            if (!paint.hasGlyph(String(Character.toChars(cp)))) return false
        }
        return true
    }

    fun search(query: String, max: Int = 60): List<Emoji> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        // Synonyms first: "love" should lead with a red heart, not a love hotel
        val terms = SYNONYMS[q].orEmpty() + q
        val all = groups.values.flatten()
        // Whole-word starts first ("cat" before "education")
        val starts = terms.flatMap { t -> all.filter { e -> e.name.lowercase().let { it.startsWith(t) || " $t" in it } } }
        return (starts + all.filter { q in it.name.lowercase() }).distinct().take(max)
    }

    /**
     * One emoji for a word just typed, for the suggestion strip: a feeling we know ("love", "hasi") or
     * a thing whose emoji is called exactly that ("pizza", "dog"). Null for anything looser, so the strip stays calm.
     */
    fun forWord(word: String): String? {
        val w = word.lowercase()
        if (w.length < 2) return null
        fun named(n: String) = groups.values.firstNotNullOfOrNull { list -> list.firstOrNull { it.name.equals(n, true) } }?.char
        SYNONYMS[w]?.let { terms -> return terms.firstNotNullOfOrNull(::named) ?: search(w, 1).firstOrNull()?.char }
        return named(w) ?: named("$w face")
    }

    private companion object {
        val SYNONYMS = mapOf(
            "happy" to listOf("smil", "grin", "joy"), "smile" to listOf("smil", "grin"), "lol" to listOf("tears of joy", "laughing"),
            "haha" to listOf("tears of joy", "laughing"), "laugh" to listOf("tears of joy", "rolling"),
            "love" to listOf("red heart", "heart", "kiss"), "heart" to listOf("red heart", "heart"), "sad" to listOf("cry", "frown", "pensive", "disappointed"),
            "angry" to listOf("enraged", "pouting", "symbols on mouth"), "yes" to listOf("thumbs up", "check"),
            "no" to listOf("thumbs down", "cross mark"), "ok" to listOf("ok hand", "thumbs up"),
            "party" to listOf("confetti", "balloon", "partying"), "pray" to listOf("folded hands"),
            "thanks" to listOf("folded hands"), "please" to listOf("folded hands", "pleading"),
            "cool" to listOf("sunglasses"), "sleep" to listOf("zzz", "sleeping"), "money" to listOf("dollar", "coin"),
            "work" to listOf("laptop", "briefcase"), "food" to listOf("pizza", "hamburger", "pot of food"),
            "coffee" to listOf("hot beverage"), "tea" to listOf("teacup", "hot beverage"),
            "lips" to listOf("biting lip", "mouth", "kiss mark"), "lip" to listOf("biting lip", "mouth"), "bite" to listOf("biting lip"), "flirt" to listOf("biting lip", "winking", "smirking"),
            "car" to listOf("automobile"), "bike" to listOf("bicycle", "motorcycle"), "birthday" to listOf("cake", "wrapped gift"),
            // Banglish
            "valobashi" to listOf("red heart"), "bhalobashi" to listOf("red heart"), "hasi" to listOf("tears of joy"), "hashi" to listOf("tears of joy"),
            "dukkho" to listOf("crying face"), "kanna" to listOf("loudly crying"), "khushi" to listOf("smiling face with smiling eyes"),
            "rag" to listOf("enraged"), "ghum" to listOf("sleeping face"), "cha" to listOf("hot beverage"),
            "bhat" to listOf("cooked rice"), "khabar" to listOf("curry rice"), "taka" to listOf("money bag"),
            "bristi" to listOf("cloud with rain"), "dhonnobad" to listOf("folded hands"), "shuvo" to listOf("sparkles"),
            "accha" to listOf("thumbs up"), "thik" to listOf("thumbs up"), "osthir" to listOf("fire"), "joss" to listOf("fire"), "lit" to listOf("fire"),
            "agun" to listOf("fire"), "ful" to listOf("rose", "blossom", "bouquet"), "phul" to listOf("rose", "blossom", "bouquet"), "bari" to listOf("house"),
            "chad" to listOf("crescent moon", "full moon"), "surjo" to listOf("sun"), "jonmodin" to listOf("birthday cake"), "khela" to listOf("video game", "soccer ball"),
            // বাংলা
            "হাসি" to listOf("tears of joy"), "ভালোবাসা" to listOf("red heart"), "ভালোবাসি" to listOf("red heart"), "দুঃখ" to listOf("crying face"),
            "কান্না" to listOf("loudly crying"), "খুশি" to listOf("smiling face with smiling eyes"), "রাগ" to listOf("enraged"), "ঘুম" to listOf("sleeping face"),
            "চা" to listOf("hot beverage"), "ভাত" to listOf("cooked rice"), "খাবার" to listOf("curry rice"), "টাকা" to listOf("money bag"),
            "বৃষ্টি" to listOf("cloud with rain"), "ধন্যবাদ" to listOf("folded hands"), "শুভ" to listOf("sparkles"), "ঠিক" to listOf("thumbs up"),
            "আচ্ছা" to listOf("thumbs up"), "আগুন" to listOf("fire"), "ফুল" to listOf("rose", "blossom", "bouquet"), "বাড়ি" to listOf("house"),
            "চাঁদ" to listOf("crescent moon", "full moon"), "সূর্য" to listOf("sun"), "জন্মদিন" to listOf("birthday cake"), "খেলা" to listOf("video game", "soccer ball")
        )
    }
}
