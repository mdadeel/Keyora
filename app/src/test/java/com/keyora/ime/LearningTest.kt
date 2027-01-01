package com.keyora.ime

import com.keyora.ime.features.Dictionary
import com.keyora.ime.features.TextRules
import com.keyora.ime.features.UserModel
import com.keyora.ime.features.WordSuggestions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LearningTest {
    private val words = Dictionary(File("src/main/assets/words.txt").bufferedReader())
    private fun banglish() = UserModel(null).apply { loadPack(File("src/main/assets/banglish.txt").readLines().asSequence()) }

    @Test fun banglishIsNeverCorrectedIntoEnglish() {
        val m = banglish()
        for (w in listOf("kemon", "acho", "valo", "tumi", "korcho", "ekhon", "kintu", "ami")) {
            assertNull(w, WordSuggestions.correction(w, words, m))
        }
        // In a Banglish sentence even unlisted words are left alone
        assertNull(WordSuggestions.correction("ami ajk", words, m))
        // English still gets fixed in English
        assertEquals("the", WordSuggestions.correction("see teh", words, m))
    }

    @Test fun suggestsBanglishCompletionsAndNextWords() {
        val m = banglish()
        assertTrue(WordSuggestions.suggest("kem", words, m).words.contains("kemon"))
        assertEquals("acho", WordSuggestions.suggest("kemon ", words, m).words.first())
        // No English starters after a Banglish word
        assertFalse(WordSuggestions.suggest("tumi ", words, m).words.contains("Hi"))
    }

    @Test fun learnsWhatTheUserTypesAndWhatComesNext() {
        val m = banglish()
        repeat(3) { m.record("bhai", "shuvo") }
        assertTrue(m.isKnown("shuvo"))
        assertEquals("shuvo", m.next("bhai", 3).first())
        assertEquals("shuvo", WordSuggestions.suggest("bhai shu", words, m).words.first())
        // A slip on a learned word is fixed to it
        assertEquals("shuvo", WordSuggestions.correction("shuov", words, m))
        m.forget("shuvo")
        assertFalse(m.isKnown("shuvo"))
        m.choose("ami", "আমি")
        assertEquals("আমি", m.choiceFor("ami"))
        m.forget("আমি")
        assertNull(m.choiceFor("ami"))
    }

    @Test fun ownWordsNeverOverrideRealEnglishWords() {
        val m = banglish()
        // "late" is one letter from pack word "lage" but is English: keep it
        assertNull(WordSuggestions.correction("ami late", words, m))
    }

    @Test fun repeatedTyposAreStillFixed() {
        val m = banglish()
        for ((typo, fixed) in mapOf("teh" to "the", "adn" to "and", "waht" to "what", "dont" to "don't", "seperate" to "separate")) {
            assertTrue(typo, WordSuggestions.isTypo(typo, words, m))
            // Even one learned by an older version
            repeat(5) { m.record(null, typo) }
            assertEquals(fixed, WordSuggestions.correction("see $typo", words, m))
        }
        // Names, Banglish and real words can still be learned
        for (word in listOf("shuvo", "kemon", "kre", "jon", "rafi", "from", "form")) assertFalse(word, WordSuggestions.isTypo(word, words, m))
        // Undoing the fix still teaches the word for good
        words.learn("teh")
        try {
            assertFalse(WordSuggestions.isTypo("teh", words, m))
            assertNull(WordSuggestions.correction("see teh", words, m))
        } finally {
            words.replaceLearned(emptyList())
        }
    }

    @Test fun textShortcutComesFirst() {
        val s = WordSuggestions.suggest("addr", words, null, mapOf("addr" to "12 Lake Road, Dhaka"))
        assertEquals("12 Lake Road, Dhaka", s.words.first())
    }

    @Test fun aWordTypedOnceIsNotSuggestedYet() {
        val m = UserModel(null).apply { record("my", "frend") }
        assertFalse(m.complete("fre", 5).contains("frend"))
        assertTrue(m.next("my", 5).isEmpty())
        m.record("my", "frend")
        assertEquals(listOf("frend"), m.complete("fre", 5))
        assertEquals(listOf("frend"), m.next("my", 5))
    }

    @Test fun thePreviousWordDecidesBetweenCompletions() {
        val m = UserModel(null)
        repeat(9) { m.record("the", "meeting") }
        repeat(2) { m.record("eat", "meat") }
        assertEquals("meeting", m.complete("me", 2, "the").first())
        assertEquals("meat", m.complete("me", 2, "eat").first())
    }

    @Test fun namesKeepTheirCapitals() {
        val f = File.createTempFile("keyora", ".tsv").apply { deleteOnExit() }
        UserModel(f).apply { repeat(2) { record("ask", "Shuvo") }; save() }
        val m = UserModel(f)
        assertEquals(listOf("Shuvo"), m.complete("shu", 3))
        assertEquals(listOf("Shuvo"), m.next("ask", 3))
        // The first word of a sentence says nothing about how it is written; shouting doesn't either
        repeat(2) { m.record(null, "Rice") }
        m.record("ask", "SHUVO")
        assertEquals(listOf("rice"), m.complete("ri", 3))
        assertEquals(listOf("Shuvo"), m.complete("shu", 3))
        m.record("ask", "shuvo")
        assertEquals(listOf("shuvo"), m.complete("shu", 3))
        m.forget("Shuvo")
        assertTrue(m.learned().none { it.first.equals("shuvo", ignoreCase = true) })
    }

    @Test fun wordsAddedByHandWorkAtOnce() {
        val m = UserModel(null)
        assertTrue(m.add("Rajshahi"))
        assertEquals(listOf("Rajshahi"), m.complete("raj", 3))
        assertFalse(m.add("two words"))
        assertFalse(m.add(""))
    }

    @Test fun midSentenceOffersFavouritesNotGreetings() {
        val m = UserModel(null)
        repeat(6) { m.record(null, "invoice") }
        assertEquals("invoice", WordSuggestions.suggest("quarterly ", words, m).words.first())
        assertTrue("Hi" in WordSuggestions.suggest("", words, m).words)
    }

    @Test fun previousWordStopsAtLinesAndSentences() {
        assertEquals("ask", TextRules.previousWord("ask Shu"))
        assertNull(TextRules.previousWord("ask\nShu"))
        assertNull(TextRules.previousWord("Done. Shu"))
        assertEquals("আমি", TextRules.previousWord("আমি ভাত"))
    }

    @Test fun savesAndReloads() {
        val f = File.createTempFile("keyora", ".tsv").apply { deleteOnExit() }
        UserModel(f).apply { record("ami", "jabo"); record("ami", "jabo"); save() }
        val back = UserModel(f)
        assertEquals(2, back.uses("jabo"))
        assertEquals(listOf("jabo"), back.next("ami", 3))
    }

    @Test fun oneEdit() {
        assertTrue(UserModel.oneEditApart("kmon", "kemon"))
        assertTrue(UserModel.oneEditApart("vlao", "valo"))
        assertFalse(UserModel.oneEditApart("kemon", "kemon"))
        assertFalse(UserModel.oneEditApart("abc", "xyz"))
    }

    @Test fun backupRestoresLearnedWords() {
        val from = UserModel(null).apply { record("ami", "jabo"); record("ami", "jabo"); record(null, "আমি"); choose("ami", "আমি") }
        val to = UserModel(null).apply { record(null, "old") }
        to.import(from.export())
        assertEquals(listOf("jabo"), to.next("ami", 1))
        assertEquals("আমি", to.choiceFor("ami"))
        assertFalse(to.isKnown("old"))
    }

    @Test fun neverOffersAWordTwiceInDifferentCase() {
        val m = UserModel(null)
        repeat(6) { m.record(null, "hi") }
        val offered = WordSuggestions.suggest("zorba ", null, m).words
        assertEquals(offered.distinctBy { it.lowercase() }, offered)
        assertEquals("hi", offered.first())
    }

    @Test fun voiceListensForNamesAndTaughtWords() {
        val m = UserModel(null)
        m.loadPack(sequenceOf("kemon\t30"))
        repeat(3) { m.record("with", "Farhana") }
        repeat(2) { m.record("the", "Vercel") }
        m.record("with", "Tanvri") // typed once: may be a typo
        repeat(9) { m.record("the", "market") } // an ordinary word nobody taught
        val taught = setOf("keyora", "kemon", "vercel")
        assertEquals(listOf("Farhana", "Vercel", "keyora"), m.toListenFor(taught, 32))
        assertEquals(listOf("Farhana"), m.toListenFor(taught, 1))
    }
}
