package com.keyora.ime

import com.keyora.ime.data.WordLists
import com.keyora.ime.features.Dictionary
import com.keyora.ime.features.GlideDecoder
import com.keyora.ime.features.Hangul
import com.keyora.ime.features.Language
import com.keyora.ime.features.Languages
import com.keyora.ime.theme.KeyoraPrefs
import com.keyora.ime.features.Letters
import com.keyora.ime.features.Telex
import com.keyora.ime.features.TextRules
import com.keyora.ime.features.UserModel
import com.keyora.ime.features.WordSuggestions
import com.keyora.ime.ui.KeyTables
import com.keyora.ime.ui.MAX_HELD
import com.keyora.ime.ui.railIndex
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LanguagesTest {
    private val assets = File("src/main/assets")
    private val lists = File("../languages")
    private val all = Languages.read(File(assets, "languages.txt").readLines().asSequence())
    private fun rows(l: Language): List<List<List<String>>> =
        if (l.layout == "qwerty") listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").map { r -> listOf(r.map(Char::toString)) }
        else File(assets, "layouts/${l.layout}.txt").readLines().filterNot { it.startsWith("#") || it.isBlank() }.map { line -> line.split('|').map { it.trim().split(' ') } }
    private fun list(code: String) = Dictionary(
        if (code == "en") File(assets, "words.txt").bufferedReader() else WordLists.read(File(lists, "$code.txt.gz")), language = code,
        keys = all.firstOrNull { it.code == code && !it.latin }?.let { l -> rows(l).map { it[0] } }
    )
    private fun fix(before: String, d: Dictionary, others: List<Dictionary> = emptyList(), model: UserModel? = null) = WordSuggestions.correction(before, d, model, others)

    private fun sha(bytes: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @After fun reset() { Letters.turkish = false }

    @Test fun `every language has its files, in the order they are searched`() {
        assertEquals(43, all.size)
        for (l in all) {
            assertTrue(l.code, l.starters.size > 3)
            val file = File(lists, "${l.code}.txt.gz").readBytes()
            assertEquals(l.code, l.bytes, file.size)
            assertEquals(l.code, l.sha256, sha(file))
            assertTrue(l.code, l.layout == "qwerty" || File(assets, "layouts/${l.layout}.txt").exists())
            val lines = WordLists.read(File(lists, "${l.code}.txt.gz")).readLines()
            assertTrue("${l.code} ${lines.size}", lines.size > (SMALL[l.code] ?: 30_000))
            val words = lines.map { Letters.lower(it.substringBefore('\t'), l.code == "tr") }
            val plain = words.map(Letters::fold)
            val at = plain.zipWithNext().indexOfFirst { (a, b) -> a > b }
            assertTrue("${l.code}: ${words.getOrNull(at)} before ${words.getOrNull(at + 1)}", at < 0)
            val allowed = if (l.code == "ko") ('가'..'힣').toSet() else l.letters.toSet() + if (l.latin) ('a'..'z').toSet() else setOf('\'')
            assertNull(l.code, words.firstOrNull { w -> w.any { it !in allowed } })
        }
    }

    @Test fun `every letter of a language can be typed`() {
        for (l in all) {
            val rows = rows(l)
            for (row in rows) assertTrue(l.code, row.size == 1 || row[0].size == row[1].size)
            val keys = rows.flatten().flatten().joinToString("").toSet()
            if (l.latin) for (c in 'a'..'z') assertTrue("${l.code} $c", c in keys)
            // Without a key of its own, a letter waits under the plain one
            for (c in l.letters) assertTrue("${l.code} $c", c in keys || Letters.fold(c.toString())[0] in keys)
            // Of the choices over a held key, one may be a digit and one a shortcut
            fun held(key: String) = KeyTables.held(key, l, rows.map { it[0] }).take(MAX_HELD - 2)
            val reached = keys + rows.flatMap { it[0] }.flatMap(::held).joinToString("").toSet()
            // Telex puts the tones on the vowels
            for (c in if (l.code == "vi") "ăâđêôơư" else l.letters) assertTrue("${l.code} $c", c in reached)
        }
    }

    @Test fun `the word before helps to suggest the next one`() {
        val d = Dictionary("buena\t150\nbuenas\t140\tnoches tardes\nnoche\t160\nnoches\t120\nnos\t200".reader().buffered(), language = "es")
        assertEquals(mapOf("buenas" to "noches tardes"), d.next)
        assertEquals(listOf("nos", "noche", "noches"), d.complete("no", 3))
        assertEquals("noches", d.complete("no", 3, setOf("noches"))[0])
        fun offered(before: String) = WordSuggestions.suggest(before, d, next = d.next).words
        assertEquals(listOf("noches", "tardes"), offered("buenas ").take(2))
        assertEquals("noches", offered("buenas no")[0])
        for (l in all) assertTrue(l.code, list(l.code).next.size > 300)
    }

    @Test fun `each language's own marks are under the keys`() {
        fun held(code: String, key: String) = all.first { it.code == code }.let { l -> KeyTables.held(key, l, rows(l).map { it[0] }).take(MAX_HELD - 2) }
        assertEquals(listOf("¿", "¡", "?"), held("es", ".").take(3))
        for (code in listOf("es", "gl", "ca", "pt-BR", "pt-PT")) assertTrue(code, "ª" in held(code, "a") && "º" in held(code, "o"))
        assertEquals("؟", held("ar", ".").first())
        assertEquals(listOf("?", "!"), held("fr", ".").take(2))
        // Signs on every keyboard, English too
        assertEquals(listOf("¿"), KeyTables.held("?", null, emptyList()))
        assertTrue("£" in KeyTables.held("$", null, emptyList()))
    }

    @Test fun `missing accents are put back`() {
        val es = list("es")
        assertEquals("mañana", fix("hasta manana", es))
        assertEquals("está", es.correct("está") ?: "está")
        assertNull(fix("no se si esta", es))
        assertTrue("mañana" in es.complete("mana", 6))
        assertTrue(es.complete("maña", 6).all { it.startsWith("maña") })
        assertEquals("être", fix("il va etre", list("fr")))
        assertEquals("für", fix("das ist fur", list("de")))
        assertEquals("że", list("pl").correct("że") ?: "że")
        assertNull("ze is a Polish word", fix("jestem ze", list("pl")))
    }

    @Test fun `German nouns get their capital`() {
        val de = list("de")
        assertEquals("Haus", fix("das haus", de))
        assertNull(fix("wir gehen", de))
        assertTrue("Arbeit" in de.complete("arb", 6))
    }

    @Test fun `French small words are joined on`() {
        val fr = list("fr")
        assertNull(fix("c'est l'homme", fr))
        assertEquals("l'école", fix("dans l'ecole", fr))
        assertTrue(fr.complete("l'hom", 6).contains("l'homme"))
    }

    @Test fun `Turkish has two kinds of i`() {
        Letters.turkish = true
        assertEquals("İYİ", Letters.upper("iyi"))
        assertEquals("ışık", Letters.lower("IŞIK"))
        val tr = list("tr")
        assertTrue(tr.isKnown("IŞIK"))
        assertEquals("İçin", Letters.capital("için"))
        // English stays right while Turkish is in use
        assertTrue(list("en").isKnown("INDIA"))
    }

    @Test fun `another form of a word is offered, not forced`() {
        val es = list("es")
        assertFalse(es.isSure("refrescará", "refrescar"))
        assertTrue(es.isSure("grcias", "gracias"))
        assertTrue(es.isSure("qeu", "que"))
        assertFalse(list("lv").isSure("publikā", "publika"))
        assertEquals("gracias", fix("muchas grcias", es))
        assertTrue(list("en").isSure("walkd", "walked"))
    }

    @Test fun `languages the user picked leave each other alone`() {
        val es = list("es")
        val en = list("en")
        assertNull(fix("vamos al meeting", es, listOf(en)))
        assertNull(fix("I said gracias", en, listOf(es)))
        val model = UserModel(null)
        repeat(9) { model.record(null, "have"); model.record(null, "hablamos") }
        assertFalse("have" in WordSuggestions.suggest("no ha", es, model, others = listOf(en)).words)
        assertTrue("hablamos" in WordSuggestions.suggest("no ha", es, model, others = listOf(en)).words)
        assertFalse("hablamos" in WordSuggestions.suggest("I ha", en, model, others = listOf(es)).words)
    }

    @Test fun `sentence starters lose their capital inside a sentence`() {
        val de = list("de")
        assertEquals(listOf("Ich"), WordSuggestions.suggest("", de, starters = listOf("Ich")).words)
        assertEquals(listOf("ich"), WordSuggestions.suggest("heute ", de, starters = listOf("Ich")).words)
    }

    @Test fun `Banglish stays out of other languages`() {
        val model = UserModel(null)
        model.loadPack(sequenceOf("amigo\t200", "ami\t200"))
        assertTrue(model.isKnown("ami"))
        model.packOn = false
        assertFalse(model.isKnown("ami"))
        model.packOn = true
        assertTrue(model.isKnown("ami"))
    }

    @Test fun `swiping finds words with and without a key for the accent`() {
        val rows = listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm")
        val keys = rows.flatMapIndexed { y, row -> row.mapIndexed { x, c -> c to GlideDecoder.Pt(x + 0.5f + if (y == 2) 1.5f else 0f, y * 1.3f) } }.toMap()
        val es = list("es")
        fun swipe(stops: String) = GlideDecoder.decode(stops.map(keys::getValue).zipWithNext().flatMap { (a, b) -> (0..12).map { GlideDecoder.Pt(a.x + (b.x - a.x) * it / 12, a.y + (b.y - a.y) * it / 12) } }, keys, 1f, es::wordsStartingWith)
        assertTrue("mañana" in swipe("mañana"))
        assertTrue("también" in swipe("tambien"))
    }

    @Test fun `a word list is only kept when it is the right one`() {
        val es = all.first { it.code == "es" }
        val good = File(lists, "es.txt.gz").readBytes()
        var answer = 200 to good
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { x -> x.sendResponseHeaders(answer.first, answer.second.size.toLong()); x.responseBody.use { runCatching { it.write(answer.second) } } }
        server.start()
        val base = "http://127.0.0.1:${server.address.port}/"
        val dir = java.nio.file.Files.createTempDirectory("lists").toFile()
        try {
            for (bad in listOf(200 to good.copyOf().also { it[99]++ }, 200 to good.copyOf(1000), 200 to good + 1, 404 to good)) {
                answer = bad
                val failure = WordLists.fetch(dir, es, base).exceptionOrNull()
                assertTrue("$failure", failure is IllegalStateException)
                assertEquals(0, dir.listFiles()!!.size)
            }
            answer = 200 to good
            assertTrue(WordLists.fetch(dir, es, base).isSuccess)
            assertEquals(listOf("es.txt.gz"), dir.list()!!.toList())
            assertFalse(WordLists.isOld(dir, es))
            // A list from before this version of Keyora
            WordLists.file(dir, es).writeBytes(good.copyOf(1000))
            assertTrue(WordLists.isOld(dir, es))
            assertTrue(WordLists.fetch(dir, es, base).isSuccess)
            assertFalse(WordLists.isOld(dir, es))
            assertTrue(Dictionary(WordLists.read(WordLists.file(dir, es)), language = "es").isKnown("mañana"))
        } finally {
            server.stop(0)
        }
        // Offline has its own message, and an old list stays
        assertTrue(WordLists.fetch(dir, es, base).exceptionOrNull() is java.io.IOException)
        assertEquals(1, dir.listFiles()!!.size)
        dir.deleteRecursively()
    }

    @Test fun `Avro moves to Banglish and Probhat stays with Bangla`() {
        fun split(picked: String, language: String, probhat: Boolean) =
            KeyoraPrefs.splitBangla(picked.split(' '), language, probhat).let { (l, now) -> l.joinToString(" ") to now }
        assertEquals("en banglish bn" to "banglish", split("en banglish bn", "bn", false))
        assertEquals("en banglish bn" to "en", split("en banglish bn", "en", false))
        assertEquals("en banglish es" to "banglish", split("en bn es", "bn", false))
        assertEquals("en bn" to "bn", split("en bn", "bn", true))
    }

    @Test fun `every Bangla letter has a key`() {
        val rows = File(assets, "layouts/probhat.txt").readLines().filterNot { it.startsWith("#") }
            .map { line -> line.split('|').map { it.trim().split(' ') } }
        for ((plain, shift) in rows) assertEquals(plain.size, shift.size)
        val keys = rows.flatten().flatten()
        assertEquals(keys.size, keys.toSet().size)
        // The modern Bangla alphabet in Unicode's CLDR; ড় ঢ় য় are written as two characters, as the word list does
        val letters = "অ আ ই ঈ উ ঊ ঋ এ ঐ ও ঔ ং ঃ ঁ ক ক্ষ খ গ ঘ ঙ চ ছ জ ঝ ঞ ট ঠ ড ড\u09bc ঢ ঢ\u09bc ণ ত ৎ থ দ ধ ন প ফ ব ভ ম য য\u09bc র ল শ ষ স হ া ি ী ু ূ ৃ ে ৈ ো ৌ ্"
        assertEquals(emptySet<String>(), letters.split(' ').toSet() - keys.toSet())
    }

    @Test fun `the space bar switches only after a real slide`() {
        assertEquals(1, railIndex(1, 0f, 30f, 4))
        assertEquals(1, railIndex(1, 14f, 30f, 4))
        assertEquals(2, railIndex(1, 20f, 30f, 4))
        assertEquals(0, railIndex(1, -20f, 30f, 4))
        // Never past either end
        assertEquals(3, railIndex(1, 900f, 30f, 4))
        assertEquals(0, railIndex(1, -900f, 30f, 4))
    }

    @Test fun `typing stays fast in every language`() {
        val model = UserModel(null)
        for (code in listOf("de", "tr", "fi", "es", "ru", "ar", "ko", "hi")) {
            val d = list(code)
            val words = WordLists.read(File(lists, "$code.txt.gz")).readLines().filterIndexed { i, _ -> i % 400 == 0 }.map { it.substringBefore('\t') }.filter { it.length > 3 }
            fun round(): Long { val t = System.nanoTime(); for (w in words) WordSuggestions.suggest("no " + w.dropLast(2) + w.takeLast(1), d, model); return (System.nanoTime() - t) / 1000 / words.size }
            repeat(3) { round() }
            val us = (1..3).minOf { round() }
            println("$code per key: $us us")
            assertTrue("$code $us", us < 1500)
        }
        assertNotNull(all)
    }

    @Test fun `Telex writes Vietnamese`() {
        fun telex(keys: String) = keys.fold("") { word, key -> Telex.type(word, key) }
        for ((keys, word) in mapOf(
            "tieengs" to "tiếng", "vieetj" to "việt", "vietej" to "việt", "Vieetj" to "Việt", "VIEETJ" to "VIỆT", "nguwowif" to "người", "nguoiwf" to "người",
            "dduwowngf" to "đường", "ddi" to "đi", "hoaf" to "hòa", "hoafn" to "hoàn", "hoanf" to "hoàn", "toans" to "toán", "quas" to "quá", "quyeetr" to "quyết".replace('ế', 'ể'),
            "gif" to "gì", "giaf" to "già", "giuwax" to "giữa", "muaw" to "mưa", "khuya" to "khuya", "thuyr" to "thủy", "nawm" to "năm", "hoawcj" to "hoặc", "ruwowuj" to "rượu",
            "cuar" to "của", "xoong" to "xông", "xooong" to "xoong", "ass" to "as", "asz" to "a", "ww" to "w", "tuw" to "tư", "dddd" to "ddd", "khoong" to "không",
            "facebook" to "facebook", "gooogle" to "google", "nghieeng" to "nghiêng", "uoongs" to "uống", "oong" to "ông", "yeeu" to "yêu", "chuyeenj" to "chuyện", "quowr" to "quở"
        )) assertEquals(keys, word, telex(keys))
        assertTrue(WordSuggestions.suggest("nuoc viet", list("vi")).words.any { it.equals("việt", ignoreCase = true) })
        assertNull("only offered", fix("nuoc viet", list("vi")))
    }

    @Test fun `Korean keys build syllables and backspace takes them apart`() {
        fun type(keys: String) = keys.fold("") { text, key -> text.dropLast(1) + Hangul.type(text.lastOrNull(), key) }
        for ((keys, text) in mapOf("ㅎㅏㄴㄱㅡㄹ" to "한글", "ㄱㅏㄴㅏ" to "가나", "ㄱㅏㅂㅅ" to "값", "ㄱㅏㅂㅅㅣ" to "갑시", "ㅇㅗㅏ" to "와", "ㅇㅡㅣㅈㅏ" to "의자", "ㄲㅗㅊ" to "꽃", "ㅋㅋㅋ" to "ㅋㅋㅋ",
            "ㅇㅏㄴㄴㅕㅇㅎㅏㅅㅔㅇㅛ" to "안녕하세요", "ㅇㅣㅆㅇㅓ" to "있어", "ㅇㅣㅆㅓ" to "이써", "ㅂㅓㄸㅏ" to "버따", "ㅜㅜ" to "ㅜㅜ", "ㄷㅏㄹㄱ" to "닭")) {
            assertEquals(keys, text, type(keys))
        }
        assertEquals("갑", Hangul.back('값'))
        assertEquals("오", Hangul.back('와'))
        assertEquals("ㄱ", Hangul.back('가'))
        assertEquals("", Hangul.back('ㄱ'))
        // Every syllable comes back from its keys
        for (c in '가'..'힣') assertEquals(c.toString(), type(Hangul.keys(c)!!))
        // Half a syllable already finds the word
        val ko = list("ko")
        for (half in listOf("안ㄴ", "안녀", "안녕ㅎ", "안녕핫")) assertTrue(half, ko.complete(half, 6).any { it.startsWith("안녕") })
        assertNull(fix("안녕하새요", ko))
    }

    @Test fun `Russian and Ukrainian correct like Latin languages`() {
        val ru = list("ru")
        assertEquals("привет", fix("ну прмвет", ru))
        assertEquals("объект", fix("этот обьект", ru))
        assertNull("ё is optional", fix("ну еще", ru))
        assertEquals("Москва", fix("город москва", ru))
        assertTrue("спасибо" in ru.complete("спа", 6))
        assertEquals("СПАСИБО", ru.complete("СПАС", 6).first())
        val uk = list("uk")
        assertTrue(uk.isKnown("п'ять") && uk.isKnown("їжа") && uk.isKnown("мій"))
        assertFalse("Russian isn't offered", "что" in uk.complete("чт", 6))
        assertTrue("дякую" in uk.complete("дяк", 6))
    }

    @Test fun `folded languages correct common slips`() {
        val es = list("es")
        for ((typed, fixed) in mapOf(
            "holaa" to "hola", "amigoo" to "amigo", "graciaas" to "gracias",
            "vamso" to "vamos", "porqeu" to "porque", "quierp" to "quiero",
            "hablr" to "hablar", "manana" to "mañana", "dias" to "días", "corazon" to "corazón"
        )) {
            assertEquals("Spanish $typed", fixed, fix("hola $typed", es))
            assertEquals("Spanish first word $typed", fixed, WordSuggestions.correction(typed, es, null, gentle = true))
        }
        // The typed word stays on the strip next to its correction
        val strip = WordSuggestions.suggest("muchas grcias", es, UserModel(null), gentle = true)
        assertEquals("gracias", strip.correction)
        assertTrue("grcias" in strip.words && "gracias" in strip.words)

        val ru = list("ru")
        for ((typed, fixed) in mapOf(
            "привт" to "привет", "привте" to "привет", "приветт" to "привет",
            "пожалуйсто" to "пожалуйста", "спосиба" to "спасибо",
            "тебяя" to "тебя", "хорошоо" to "хорошо", "завтро" to "завтра",
            "гаварит" to "говорит", "извинити" to "извините"
        )) {
            assertEquals("Russian $typed", fixed, fix("привет $typed", ru))
            assertEquals("Russian first word $typed", fixed, WordSuggestions.correction(typed, ru, null, gentle = true))
        }
        val de = list("de")
        for ((typed, fixed) in mapOf(
            "muter" to "Mutter", "dankr" to "danke", "dankee" to "danke",
            "bittee" to "bitte", "deutschh" to "Deutsch"
        )) {
            assertEquals("German $typed", fixed, fix("ich $typed", de))
            assertEquals("German first word $typed", fixed, WordSuggestions.correction(typed, de, null, gentle = true))
        }
        val fr = list("fr")
        for ((typed, fixed) in mapOf(
            "bonjor" to "bonjour", "bonjoor" to "bonjour",
            "toujour" to "toujours", "beacoup" to "beaucoup", "pourqoi" to "pourquoi"
        )) {
            assertEquals("French $typed", fixed, fix("je $typed", fr))
            assertEquals("French first word $typed", fixed, WordSuggestions.correction(typed, fr, null, gentle = true))
        }
        val uk = list("uk")
        for ((typed, fixed) in mapOf("привт" to "привіт", "дякю" to "дякую")) {
            assertEquals("Ukrainian $typed", fixed, fix("добре $typed", uk))
            assertEquals("Ukrainian first word $typed", fixed, WordSuggestions.correction(typed, uk, null, gentle = true))
        }
    }

    @Test fun `risky edits are still offered, not forced`() {
        val es = list("es")
        val ru = list("ru")
        // A different ending is often another form of the word
        assertFalse(es.isSure("deposite", "depósito"))
        assertFalse(es.isSure("refrescará", "refrescar"))
        // тебе or тебя, Kind or Kinder, mari or merci: only the writer knows
        for ((d, typed) in listOf(ru to "теба", ru to "делат", list("de") to "kindr", list("fr") to "meri")) {
            assertNull(typed, fix(typed, d))
            assertTrue(typed, d.correct(typed)!! in WordSuggestions.suggest(typed, d).words)
        }
        assertNull("begins like delegado", fix("la delegada", es))
        // A first-letter swap can be another word
        assertFalse(ru.isSure("псину", "спину"))
        // "ё" is optional: typing "е" isn't a slip to fix silently
        assertFalse(ru.isSure("погружен", "погружён"))
        assertNull(fix("привет погружен", ru))
    }

    @Test fun `Arabic letters only put back what was left out`() {
        val ar = list("ar")
        assertEquals("أنا", fix("نعم انا", ar))
        assertEquals("also as the first word", "أنا", WordSuggestions.correction("انا", ar, null, gentle = true))
        assertNull(fix("هذا كتاي", ar))
        assertTrue("شكرا" in ar.complete("شكر", 6))
        val fa = list("fa")
        assertTrue(fa.complete("میخوا", 6).any { '\u200C' in it })
        assertTrue(fa.isKnown("این"))
        assertTrue(list("ur").complete("پاکس", 6).isNotEmpty())
    }

    @Test fun `Indian languages suggest and never correct`() {
        for ((code, start, word) in listOf(Triple("hi", "नमस्", "नमस्ते"), Triple("mr", "महारा", "महाराष्ट्र"), Triple("ta", "நன்", "நன்றி"), Triple("te", "ధన్య", "ధన్యవాదాలు"))) {
            val d = list(code)
            assertTrue("$code ${d.complete(start, 6)}", d.complete(start, 6).any { it.startsWith(word.dropLast(1)) })
            assertNull(fix("$start", d))
            val s = WordSuggestions.suggest("$word ", d, UserModel(null), starters = all.first { it.code == code }.starters)
            assertTrue(s.words.all { it[0] > 'z' })
        }
    }

    @Test fun `vowel signs and half spaces are deleted one by one`() {
        assertEquals(1, TextRules.backspaceLength("कि"))
        assertEquals(1, TextRules.backspaceLength("நீ"))
        assertEquals(1, TextRules.backspaceLength("می\u200C"))
        assertEquals(1, TextRules.backspaceLength("قلمً"))
        // Bangla still goes whole
        assertEquals(2, TextRules.backspaceLength("কি"))
        assertEquals("می\u200Cخواهم", TextRules.trailingWord("من می\u200Cخواهم"))
    }

    @Test fun `the phone's language is offered when there is one`() {
        fun of(vararg tags: String) = Languages.ofPhone(tags.toList(), all).map { it.code }
        assertEquals(listOf("es"), of("es-MX", "en-US"))
        assertEquals(listOf("pt-BR", "pt-PT"), of("pt-BR", "pt-AO"))
        assertEquals(listOf("no", "tl", "id", "ru"), of("nb-NO", "fil-PH", "id-ID", "ru-RU"))
        assertEquals(emptyList<String>(), of("sr-RS", "zh-Hans-CN", "bn-BD"))
        assertEquals(listOf("sr"), of("sr-Latn-RS"))
        // What Languages.countryTags gives for Brazil, Portugal and the Philippines
        assertEquals(listOf("pt-BR", "pt-PT", "tl"), of("pt-Latn-BR", "pt-Latn-PT", "fil-Latn-PH"))
    }

    @Test fun `swiping works on Cyrillic and Arabic keys`() {
        for ((code, words) in mapOf("ru" to listOf("привет", "спасибо", "ещё"), "uk" to listOf("дякую"), "ar" to listOf("شكرا", "أنا"), "fa" to listOf("سلام"))) {
            val rows = rows(all.first { it.code == code }).map { it[0] }
            val keys = rows.flatMapIndexed { y, row -> row.mapIndexed { x, c -> c[0] to GlideDecoder.Pt((if (y == 2) 1.2f else 0f) + (x + 0.5f) / row.size * (if (y == 2) 8.6f else 11f), y * 1.3f) } }.toMap()
            val d = list(code)
            for (word in words) {
                val stops = word.map { keys[it] ?: keys.getValue(Letters.fold(it.toString())[0]) }
                val path = stops.zipWithNext().flatMap { (a, b) -> (0..12).map { GlideDecoder.Pt(a.x + (b.x - a.x) * it / 12, a.y + (b.y - a.y) * it / 12) } }
                val found = GlideDecoder.decode(path, keys, 1f, d::wordsStartingWith)
                assertTrue("$word $found", word in found)
            }
        }
    }

    private companion object {
        /** Lists made from few sentences. */
        val SMALL = mapOf("hi" to 10_000, "mr" to 10_000, "ur" to 5_000, "vi" to 8_000, "ta" to 7_000, "te" to 5_000, "tl" to 10_000)
    }
}
