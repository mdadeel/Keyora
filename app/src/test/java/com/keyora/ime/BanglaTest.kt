package com.keyora.ime

import com.keyora.ime.features.Dictionary
import com.keyora.ime.features.UserModel
import com.keyora.ime.features.WordSuggestions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Banglish left alone, বাংলা suggestions and next words, with the word lists that ship in the app and nothing learned yet. */
class BanglaTest {
    private fun asset(name: String) = File("src/main/assets/$name").bufferedReader()
    private val english = Dictionary(asset("words.txt"))
    private val bangla = Dictionary(asset("bangla.txt"))
    private val next = asset("next.txt").useLines(WordSuggestions::readNext)
    private fun newUser() = UserModel(null).apply { listOf("banglish.txt", "romanized.txt").forEach { f -> asset(f).useLines { loadPack(it) } } }
    private val model = newUser()

    private fun fix(before: String) = WordSuggestions.correction(before, english, model)
    private fun offers(before: String) = WordSuggestions.suggest(before, english, model, next = next, bangla = bangla).words

    @Test fun everydayBanglishIsLeftAlone() {
        val words = ("khaichi porte shomoy basha tarpor dorkar rasta pani eid mach murgi dudh chini lobon alu piyaj dokan bazar taka poysha " +
            "sokal dupur bikal raat shondha kaj chakri poriksha boi kolom khata golpo gaan cinema chobi jama juta gari bus " +
            "mama chacha khala fupu nana dada nani dadi chele meye baccha biye jonmodin osukh jor matha betha daktar oshudh " +
            "sundor lomba choto boro notun purono gorom thanda bristi rod akash nodi gach ful pakhi").split(" ")
        assertEquals(emptyMap<String, String>(), words.associateWith { fix(it) }.filterValues { it != null })
    }

    @Test fun aBanglishSentenceProtectsWordsNoListKnows() {
        assertNull(fix("tumi ki office e jachcho naki basay thakbaa"))
        assertNull(fix("ajke meeting ta cancel hoise bujhlaa"))
        // Nothing to go by after a full stop: the sentence before still counts
        assertNull(fix("ami valo achi. tumra"))
    }

    @Test fun englishIsStillFixed() {
        for ((typed, fixed) in mapOf("teh" to "the", "adn" to "and", "becuase" to "because", "dont" to "don't", "recieve" to "receive", "tommorow" to "tomorrow", "freind" to "friend", "waht" to "what"))
            assertEquals(fixed, fix(typed))
        assertEquals("the", fix("I will send teh"))
        // One Bangla name or word doesn't make an English sentence Banglish
        assertEquals("tomorrow", fix("my friend and tumi will come tommorow"))
    }

    @Test fun englishSentencesOfferEnglishFirst() {
        assertTrue(offers("I want to tha").first() in listOf("the", "that", "than", "thank", "that's"))
        assertTrue(offers("ami tha").first() in listOf("thaki", "thako", "thakbo", "thak"))
    }

    @Test fun clearEnglishTyposAreFixedInsideBanglish() {
        for ((typed, fixed) in mapOf("ami kal office e jabo, meeting ta importnat" to "important", "ajke meetign" to "meeting", "tumi ki assignmnt" to "assignment"))
            assertEquals(fixed, fix(typed))
        // Less certain ones, and names, are offered but not put in
        assertNull(fix("ami kal logaan"))
        assertNull(fix("ami kal ofice"))
        assertTrue("office" in offers("ami kal ofice"))
    }

    @Test fun aMixedSentenceKeepsEveryWord() {
        val words = "ami kal office e jabo, meeting ta important".split(" ")
        assertEquals(emptyList<String>(), words.indices.mapNotNull { fix(words.take(it + 1).joinToString(" ").trim(',')) })
    }

    @Test fun theStripShowsBothLanguages() {
        assertTrue(offers("ami man").toString(), offers("ami man").take(5).any { it in listOf("many", "management", "manager") })
        assertTrue(offers("the man").toString(), offers("the man").take(5).let { "many" in it && it.any { w -> w.startsWith("manu") || w.startsWith("mang") || w == "mane" } })
        assertTrue(offers("ami man").first() in listOf("mane", "manush", "mangsho"))
    }

    @Test fun englishWithABanglaEndingIsKnownButNotOffered() {
        assertNull(fix("officerder"))
        assertTrue(offers("ami officer").none { it in listOf("officerder", "officerer", "officerke") })
        assertTrue("porche" in offers("se porch"))
    }

    @Test fun nextWordsFitTheSentence() {
        assertTrue("be" in offers("I would "))
        assertFalse("Hi" in offers("I would "))
        assertTrue(offers("আমি ").isNotEmpty() && offers("আমি ").all { it.first() > 'z' })
        assertFalse("Hi" in offers("আমি যাই। "))
        assertFalse("Hi" in offers("ami jai. "))
    }

    @Test fun banglaWordsCompleteWithoutLearning() {
        assertTrue(offers("কেম").contains("কেমন"))
        assertTrue(offers("আমি বাংলাদে").contains("বাংলাদেশ"))
    }

    @Test fun avroPicksTheRealWord() {
        val picks = mapOf("ami" to "আমি", "korchi" to "করছি", "amra" to "আমরা", "bondhu" to "বন্ধু", "kemon" to "কেমন", "meye" to "মেয়ে", "hocche" to "হচ্ছে", "jacchi" to "যাচ্ছি")
        assertEquals(picks, picks.mapValues { WordSuggestions.avro(it.key, bangla, model).first() })
        // What Avro spells letter by letter stays on offer
        assertEquals("করছি", WordSuggestions.avro("korchi", null, null).first())
        assertEquals("আম্রা", WordSuggestions.avro("amra", null, null).first())
        assertTrue("আমরা" in WordSuggestions.avro("amra", null, null))
        assertEquals("২০২৬", WordSuggestions.avro("2026", bangla, model).first())
        // Half a word already shows where it is going
        assertTrue("করতে" in WordSuggestions.avro("kort", bangla, model))
    }

    @Test fun ownWordsBeatTheLists() {
        val m = newUser()
        repeat(3) { m.record("ami", "panthor") }
        assertEquals("panthor", WordSuggestions.suggest("ami pan", english, m, next = next).words.first())
        m.choose("korchi", "কর্চি")
        assertEquals("কর্চি", WordSuggestions.avro("korchi", bangla, m).first())
    }

    @Test fun rudeWordsAndFilmNamesAreKnownButNeverOffered() {
        assertTrue(bangla.isKnown("হারামজাদা"))
        assertFalse("হারামজাদা" in offers("হারামজা"))
        assertFalse("শার্লক" in offers("শার্ল"))
    }

    @Test fun juktobornoSuggestionsAfterViramaAndCleanAvroShortSyllables() {
        val kVirama = offers("ক্")
        assertTrue(kVirama.containsAll(listOf("ক্ষ", "ক্র", "ক্ত")))
        val jVirama = offers("জ্")
        assertTrue(jVirama.containsAll(listOf("জ্ঞ", "জ্ব", "জ্য")))
        assertEquals("সা", WordSuggestions.avroBest("sa", bangla, model))
        assertEquals("আআ", WordSuggestions.avroBest("aa", bangla, model))
        assertEquals("মি", WordSuggestions.avroBest("mi", bangla, model))
        assertEquals("ভালোবাসি", WordSuggestions.avroBest("valobashi", bangla, model))
        assertEquals("শুভ", WordSuggestions.avroBest("shuvo", bangla, model))
        assertTrue(WordSuggestions.avro("bondhu", bangla, model).indexOf("বনধু") > 2)
    }

    @Test fun unijoyLayoutAndMergedSymbols() {
        val rows = File("src/main/assets/layouts/unijoy.txt").readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { line -> line.split('|').map { it.trim().split(Regex("\\s+")) } }
        assertEquals(listOf(10, 10, 9), rows.map { it[0].size })
        assertEquals(listOf(10, 10, 9), rows.map { it[1].size })
        val text = rows.flatten().flatten().joinToString("")
        for (precomposed in listOf('\u09DC', '\u09DD', '\u09DF', '\u200C', '\u200D')) {
            assertFalse("unexpected char in unijoy.txt: $precomposed", precomposed in text)
        }
    }
}
