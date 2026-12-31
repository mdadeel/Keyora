package com.keyora.ime

import com.keyora.ime.features.Dictionary
import com.keyora.ime.features.UserModel
import com.keyora.ime.features.WordSuggestions
import com.keyora.ime.theme.KeyoraPrefs
import com.keyora.ime.ui.dockedLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SmoothTypingTest {
    private fun asset(name: String) = File("src/main/assets/$name").bufferedReader()
    private val english = Dictionary(asset("words.txt"))
    private val model = UserModel(null).apply {
        listOf("banglish.txt", "romanized.txt").forEach { f -> asset(f).useLines { loadPack(it) } }
    }

    @Test fun banglishSentencesAreNeverChanged() {
        for (before in listOf("ami tomake importnat", "tumi kemon acho tommorow", "ami ajke seperate", "bhai amr definately", "ki korcho freind")) {
            assertNull(before, WordSuggestions.correction(before, english, model))
        }
        // The better spelling is still on the strip
        assertTrue("important" in WordSuggestions.suggest("ami tomake importnat", english, model).words)
    }

    @Test fun theWordBeforeChoosesBetweenCloseSpellings() {
        assertEquals("form", english.correct("forn", setOf("form")))
        assertEquals("a distant word is still not reached for", english.correct("teh"), english.correct("teh", setOf("elephant")))
    }

    @Test fun borderTapsFollowTheWordOnlyInEnglish() {
        // "keybo" + r/t: only "r" makes "keyboard"
        assertTrue(WordSuggestions.meantNeighbour("this is the keyboa", "t", "r", english, model))
        assertFalse(WordSuggestions.meantNeighbour("this is the keyboa", "r", "t", english, model))
        assertFalse("Banglish", WordSuggestions.meantNeighbour("ami tomar keyboa", "t", "r", english, model))
        assertFalse("nothing to go by", WordSuggestions.meantNeighbour("keyboa", "t", "r", english, model))
    }

    @Test fun pullingASideDocksToTheNearerHand() {
        assertEquals(KeyoraPrefs.FULL, dockedLayout(0f, 0.95f, 0.6f).first)
        assertEquals(KeyoraPrefs.LEFT to 0.7f, dockedLayout(0f, 0.7f, 0.6f))
        assertEquals(KeyoraPrefs.RIGHT, dockedLayout(0.25f, 1f, 0.6f).first)
        assertEquals("never narrower than fits", 0.6f, dockedLayout(0f, 0.1f, 0.6f).second, 0f)
    }
}
