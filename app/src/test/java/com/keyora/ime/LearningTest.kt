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

    @Test fun textShortcutComesFirst() {
        val s = WordSuggestions.suggest("addr", words, null, mapOf("addr" to "12 Lake Road, Dhaka"))
        assertEquals("12 Lake Road, Dhaka", s.words.first())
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
}
