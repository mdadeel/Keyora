package com.keyora.ime.features

import java.text.Normalizer

/**
 * Writes speech in the letters of the keyboard in use: Bangla and Hindi in English letters ("আমি বলতে পারি" is
 * "ami bolte pari"), or English words in বাংলা. [spellings] are the lines of banglish.txt and romanized.txt, [uses]
 * tells how often the user typed a word, and [names] are written the user's way.
 */
class ScriptWriter private constructor(
    private val latin: Map<String, List<Spelling>>,
    private val bangla: Map<String, String>,
    /** The hand-kept Banglish words: the way people write them today. */
    private val everyday: Set<String>,
    names: List<String>,
    private val uses: (String) -> Int
) {
    private class Spelling(val latin: String, val weight: Int)

    private val nameSounds = names.associateBy { sound(Letters.lower(it)) }

    constructor(spellings: Sequence<String>, names: List<String> = emptyList(), uses: (String) -> Int = { 0 }) : this(
        parsed = parse(spellings),
        names = names,
        uses = uses
    )

    private constructor(parsed: Parsed, names: List<String>, uses: (String) -> Int) : this(
        parsed.latin, parsed.bangla, parsed.everyday, names, uses
    )

    /** Reuses the parsed word lists with fresh per-session [names] and [uses] counts (no file I/O or re-parsing). */
    fun withUser(names: List<String> = emptyList(), uses: (String) -> Int = { 0 }): ScriptWriter =
        ScriptWriter(latin, bangla, everyday, names, uses)

    private class Parsed(val latin: Map<String, List<Spelling>>, val bangla: Map<String, String>, val everyday: Set<String>)

    /** [text] in the letters of a keyboard that is in [bangla], in [latin] letters or, in any other script, as it was heard. */
    fun write(text: String, bangla: Boolean, latin: Boolean): String = if (bangla) toBangla(text) else if (latin) toLatin(text) else text

    /** Every Bangla and Hindi word in [text] in English letters; the rest stays. */
    fun toLatin(text: String): String {
        if (text.none { it in INDIC }) return text
        val out = WORD.replace(plain(text)) { latinWord(it.value) }
            .map { if (it == '।') '.' else if (it in '০'..'৯') '0' + (it - '০') else if (it in '०'..'९') '0' + (it - '०') else it }.joinToString("")
        return SENTENCE.replace(out) { it.groupValues[1] + it.groupValues[2].uppercase() }
    }

    /** Every English word in [text] in বাংলা. */
    fun toBangla(text: String): String {
        if (text.none { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }) return text
        return LATIN_WORD.replace(text) { m -> bangla[Letters.lower(m.value)] ?: Avro.convert(asAvro(Letters.lower(m.value))) }
            .replace(FULL_STOP, "।").map { if (it in '0'..'9') '০' + (it - '0') else it }.joinToString("")
    }

    private fun latinWord(word: String): String {
        val written = EVERYDAY_WORDS[word] ?: if (word[0] in BANGLA) known(word) ?: inflected(word) ?: letters(word) else letters(word)
        return nameSounds[sound(written)] ?: written
    }

    /** The user's spelling, else the English or everyday one. The others in the lists are machine-made; [letters] does better. */
    private fun known(word: String): String? =
        latin[word]?.filter { it.weight == ENGLISH || it.latin in everyday || uses(it.latin) > 0 }?.maxByOrNull { uses(it.latin) * OWN + it.weight - it.latin.length }?.latin

    /** "অফিসটা" is "office" and "ta". */
    private fun inflected(word: String): String? = ENDINGS.firstNotNullOfOrNull { ending ->
        if (!word.endsWith(ending) || word.length - ending.length < 2) null
        else known(word.dropLast(ending.length))?.let {
            val end = ENDING_LETTERS.getValue(ending)
            if (it.last() == end[0]) "$it-$end" else it + end
        }
    }

    /** Letter by letter. Bengali and Devanagari are laid out alike in Unicode, so one table reads both. */
    private fun letters(word: String): String {
        val hindi = word[0] !in BANGLA
        val base = if (hindi) 0x900 else 0x980
        val codes = word.map { it.code - base }
        val out = StringBuilder()
        var vowelBefore = false
        var i = 0
        while (i < codes.size) {
            val c = codes[i]
            val sound = CONSONANTS[c]
            if (sound == null) {
                VOWELS[c]?.let { out.append(if (hindi) it.second else it.first) }
                vowelBefore = true
                // ওয়া is "wa"
                if (!hindi && c == 0x13 && codes.getOrNull(i + 1) == YA && codes.getOrNull(i + 2) == NUKTA && codes.getOrNull(i + 3)?.let(::isSign) == true) {
                    out[out.length - 1] = 'w'
                    i += 2
                }
                i++
                continue
            }
            val dotted = codes.getOrNull(i + 1) == NUKTA
            val afterJoin = codes.getOrNull(i - 1) == JOIN
            var next = i + if (dotted) 2 else 1
            when {
                // ্যা is the "a" of "laptop", ্য and ্ব are hardly heard
                !hindi && afterJoin && (c == YA || c == BA) && !dotted -> Unit
                dotted && c == YA -> out.append('y')
                dotted && (c == 0x21 || c == 0x22) -> out.append(if (hindi) "d" else "r")
                hindi && dotted && c == 0x1C -> out.append('z')
                hindi && dotted && c == 0x2B -> out.append('f')
                else -> out.append(if (hindi) sound.second else sound.first)
            }
            val follows = codes.getOrNull(next)
            if (follows == null) {
                // A word ends in the bare consonant, but not in a joined pair
                if (!hindi && afterJoin) out.append('o')
            } else if (follows == JOIN) {
                next++
                vowelBefore = false
            } else if (!isSign(follows)) {
                // The unwritten vowel is dropped between two spoken ones: বলতে is "bolte"
                val after = codes.getOrNull(next + if (codes.getOrNull(next + 1) == NUKTA) 2 else 1)
                if (vowelBefore && !afterJoin && follows in CONSONANTS && after != null && isSign(after)) vowelBefore = false
                else { out.append(if (hindi || follows == 0x13) 'a' else 'o'); vowelBefore = true }
            }
            i = next
        }
        if (hindi) return out.toString()
        // ক্ষ and জ্ঞ sound like neither of their letters
        return out.toString().replace(Regex("^ksh"), "kh").replace("ksh", "kkh").replace("jn", "gg").replace("chch", "cch").replace("shsh", "ssh")
    }

    private companion object {
        const val JOIN = 0x4D
        const val NUKTA = 0x3C
        const val YA = 0x2F
        const val BA = 0x2C
        const val ENGLISH = 1000
        const val OWN = 150

        fun parse(spellings: Sequence<String>): Parsed {
            val latin = HashMap<String, MutableList<Spelling>>()
            val bangla = HashMap<String, String>()
            val everyday = HashSet<String>()
            for (line in ENGLISH_WORDS.split(' ')) line.split('=').let { (english, word) -> bangla[english] = word }
            for (word in BORROWED) latin.getOrPut(plain(bangla.getValue(word))) { ArrayList(1) } += Spelling(word, ENGLISH)
            for (line in spellings) {
                val p = line.split('\t')
                if (p.size == 2) everyday += p[0]
                if (p.size < 3 || line.startsWith("#")) continue
                val word = plain(p[2])
                // -1 marks English words; some of them only look like one ("can" is চান)
                val weight = p[1].toIntOrNull() ?: continue
                if (weight < 0 && !soundsAlike(p[0], word)) continue
                latin.getOrPut(word) { ArrayList(1) } += Spelling(p[0], if (weight < 0) ENGLISH else weight)
                bangla.putIfAbsent(p[0], p[2])
            }
            return Parsed(latin, bangla, everyday)
        }
        val BANGLA = '\u0980'..'\u09FF'
        val INDIC = '\u0900'..'\u09FF'
        val WORD = Regex("[\u0900-\u0963\u0971-\u097F]+|[\u0980-\u09E3\u09F0-\u09FF]+")
        val LATIN_WORD = Regex("[A-Za-z]+(?:'[A-Za-z]+)*")
        val FULL_STOP = Regex("""\.(?=\s|$)""")
        val SENTENCE = Regex("""([.?!]\s+)(\p{Ll})""")

        /** The same name spelled two ways: "Tanvir" and "tanbhir", "Shuvo" and "shubh". */
        fun sound(latin: String): String = Letters.lower(latin).replace("bh", "v").replace("ph", "f").replace("ee", "i").replace("oo", "u").replace("aa", "a")
            .replace('z', 'j').replace(Regex("(.)\\1"), "$1").removeSuffix("o")

        fun isSign(c: Int) = c in 0x3E..0x4C

        /** য় and ড় can each be written as one character or two. */
        fun plain(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFC)

        /** An English word borrowed into Bangla keeps its sounds: t is ট, d is ড, and a last e is silent. */
        fun soundsAlike(english: String, word: String): Boolean =
            ('t' !in english.replace("th", "") || 'ট' in word || "tion" in english || "ture" in english) && ('d' !in english || 'ড' in word) &&
                ('c' !in english.replace("ch", "") || 'চ' !in word) && ('s' !in english || word.none { it == 'চ' || it == 'ছ' }) &&
                !(english.endsWith('e') && word.endsWith('ে'))

        /** English spelling in Avro's: hard T and D, one letter for each sound. */
        fun asAvro(english: String): String = english.replace("'", "")
            .replace("tion", "shon").replace("ight", "aiT").replace("ck", "k").replace("ph", "f").replace("wh", "w").replace("ee", "I").replace("ea", "I").replace("oo", "U")
            .replace(Regex("([a-z])\\1"), "$1").replace(Regex("c(?=[eiy])"), "s").replace(Regex("c(?!h)"), "k").replace("x", "ks").replace("q", "k")
            .replace(Regex("(?<=[a-zA-Z]{2}[^aeiou])e$"), "").replace(Regex("(?<=[^aeiou])y$"), "i")
            .replace(Regex("t(?!h)"), "T").replace(Regex("d(?!h)"), "D")

        val ENDING_LETTERS = mapOf(
            "গুলোর" to "gulor", "গুলো" to "gulo", "গুলা" to "gula", "তেও" to "teo", "টাকে" to "take", "টার" to "tar", "টাতে" to "tate",
            "টা" to "ta", "টি" to "ti", "দের" to "der", "য়ের" to "er", "ের" to "er", "য়ে" to "e", "কে" to "ke", "তে" to "te", "রা" to "ra",
            "র" to "r", "ে" to "e", "য়" to "y", "ও" to "o", "ই" to "i"
        ).mapKeys { plain(it.key) }
        val ENDINGS = ENDING_LETTERS.keys.sortedByDescending { it.length }

        /** English spelling says little about its sound, so the commonest words are listed. */
        const val ENGLISH_WORDS = "i=আই me=মি my=মাই we=উই our=আওয়ার you=ইউ your=ইয়োর he=হি she=শি it=ইট its=ইটস they=দে them=দেম this=দিস that=দ্যাট " +
            "the=দ্য a=এ an=অ্যান and=অ্যান্ড or=অর but=বাট so=সো if=ইফ is=ইজ am=অ্যাম are=আর was=ওয়াজ were=ওয়্যার be=বি been=বিন have=হ্যাভ has=হ্যাজ had=হ্যাড " +
            "do=ডু does=ডাজ did=ডিড will=উইল would=উড can=ক্যান could=কুড should=শুড not=নট no=নো yes=ইয়েস to=টু of=অফ in=ইন on=অন at=অ্যাট by=বাই for=ফর from=ফ্রম with=উইথ " +
            "about=অ্যাবাউট before=বিফোর after=আফটার because=বিকজ what=হোয়াট when=হোয়েন where=হোয়্যার who=হু why=হোয়াই how=হাউ here=হিয়ার there=দেয়ার now=নাউ today=টুডে " +
            "tomorrow=টুমরো tonight=টুনাইট need=নিড want=ওয়ান্ট please=প্লিজ send=সেন্ড check=চেক leave=লিভ tell=টেল say=সে know=নো go=গো going=গোয়িং come=কাম coming=কামিং " +
            "like=লাইক love=লাভ time=টাইম very=ভেরি really=রিয়েলি important=ইম্পর্ট্যান্ট thank=থ্যাংক thanks=থ্যাংকস sorry=সরি friend=ফ্রেন্ড friends=ফ্রেন্ডস file=ফাইল files=ফাইলস " +
            "message=মেসেজ laptop=ল্যাপটপ problem=প্রবলেম exam=এক্সাম whatsapp=হোয়াটসঅ্যাপ messenger=মেসেঞ্জার class=ক্লাস fire=ফায়ার hate=হেট bad=ব্যাড mother=মাদার"
        /** Those of them that are everyday words in Bangla too. */
        val BORROWED = "please send check sorry thanks friend friends file message laptop problem exam whatsapp messenger class".split(' ')

        /** Everyday words nobody spells by their letters. */
        val EVERYDAY_WORDS = mapOf(
            "হ্যাঁ" to "ha", "বের" to "ber",
            "में" to "mein", "मैं" to "main", "हूँ" to "hoon", "हूं" to "hoon", "है" to "hai", "हैं" to "hain", "नहीं" to "nahi", "यह" to "yeh",
            "ये" to "ye", "वह" to "woh", "वो" to "woh", "और" to "aur", "पर" to "par", "क्यों" to "kyun", "क्यूँ" to "kyun", "बहुत" to "bahut", "कहाँ" to "kahan", "यहाँ" to "yahan"
        ).mapKeys { plain(it.key) }

        /** Bangla and Hindi sounds, by place in the Unicode block. */
        val CONSONANTS: Map<Int, Pair<String, String>> = buildMap {
            val sounds = "k kh g gh ng c ch j jh n t th d dh n t th d dh n n p f b bh m".split(' ')
            sounds.forEachIndexed { k, s -> put(0x15 + k, (if (s == "c") "ch" else s) to (if (s == "c") "ch" else if (s == "ch") "chh" else s)) }
            put(0x2B, "f" to "ph"); put(YA, "j" to "y"); put(0x30, "r" to "r"); put(0x32, "l" to "l"); put(0x33, "l" to "l"); put(0x35, "w" to "v")
            put(0x36, "sh" to "sh"); put(0x37, "sh" to "sh"); put(0x38, "s" to "s"); put(0x39, "h" to "h"); put(0x4E, "t" to "t")
        }
        val VOWELS: Map<Int, Pair<String, String>> = mapOf(
            0x01 to ("" to "n"), 0x02 to ("ng" to "n"), 0x03 to ("" to "h"),
            0x05 to ("o" to "a"), 0x06 to ("a" to "aa"), 0x07 to ("i" to "i"), 0x08 to ("i" to "i"), 0x09 to ("u" to "u"), 0x0A to ("u" to "oo"),
            0x0B to ("ri" to "ri"), 0x0F to ("e" to "e"), 0x10 to ("oi" to "ai"), 0x11 to ("o" to "o"), 0x13 to ("o" to "o"), 0x14 to ("ou" to "au"),
            0x3E to ("a" to "a"), 0x3F to ("i" to "i"), 0x40 to ("i" to "i"), 0x41 to ("u" to "u"), 0x42 to ("u" to "oo"), 0x43 to ("ri" to "ri"),
            0x45 to ("e" to "e"), 0x47 to ("e" to "e"), 0x48 to ("oi" to "ai"), 0x49 to ("o" to "o"), 0x4B to ("o" to "o"), 0x4C to ("ou" to "au")
        )
    }
}
