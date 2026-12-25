package com.keyora.ime

import com.keyora.ime.ai.ByokAiClient
import com.keyora.ime.data.ClipboardVaultDb
import com.keyora.ime.features.Dictionary
import com.keyora.ime.features.InlineCalc
import com.keyora.ime.features.KeyFeedback
import com.keyora.ime.features.TextRules
import com.keyora.ime.features.WordSuggestions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FeaturesTest {
    private fun dictionary() = Dictionary(File("src/main/assets/words.txt").bufferedReader())
    private val words = dictionary()

    @Test fun oldVibrationLengthsBecomeLevels() =
        assertEquals(listOf(0, 1, 1, 2, 2, 3, 3), listOf(0, 8, 14, 15, 24, 25, 35).map(KeyFeedback::levelFromMs))

    @Test fun everyKeyoraSoundIsBundled() =
        assertEquals(KeyFeedback.SOUNDS.keys - KeyFeedback.PHONE, File("src/main/assets/sounds").list()!!.map { it.removeSuffix(".wav") }.toSet())

    @Test fun fixesCommonSlips() {
        val cases = mapOf(
            "teh" to "the", "hte" to "the", "recieve" to "receive", "definately" to "definitely",
            "thnaks" to "thanks", "helo" to "hello", "tommorow" to "tomorrow", "becuase" to "because",
            "wprk" to "work", "adn" to "and", "wierd" to "weird", "seperate" to "separate",
            "Teh" to "The", "monday" to "Monday"
        )
        assertEquals(cases, cases.mapValues { words.correct(it.key) })
    }

    @Test fun fixesContractionsButNotRealWords() {
        assertEquals("don't", words.correct("dont"))
        assertEquals("can't", words.correct("cant"))
        assertEquals("I'm", words.correct("im"))
        assertEquals("I've", words.correct("ive"))
        assertEquals("I", words.correct("i"))
        for (w in listOf("were", "well", "its", "hello", "I", "a", "gonna")) assertNull(w, words.correct(w))
    }

    @Test fun leavesDeliberateAndLearnedWordsAlone() {
        for (w in listOf("iPhone", "NASA", "xkqzv", "abc1")) assertNull(w, words.correct(w))
        val d = dictionary()
        assertEquals("the", d.correct("teh"))
        d.learn("Teh")
        assertNull(d.correct("teh"))
        assertTrue(d.isKnown("TEH"))
    }

    @Test fun completesByFrequencyAndCase() {
        assertTrue("thank" in words.complete("than", 4))
        assertTrue("Thank" in words.complete("Than", 4))
        assertFalse(words.complete("shi", 20).any { it.startsWith("shit") })
    }

    @Test fun correctionSitsBesideTypedWord() {
        val s = WordSuggestions.suggest("see teh", words)
        assertEquals("the", s.correction)
        assertEquals(listOf("the", "teh"), s.words.take(2))
        assertEquals(3, s.replaceLength)
    }

    @Test fun staysFastEnoughToRunPerKey() {
        repeat(20) { words.correct("definately") }
        val start = System.nanoTime()
        repeat(20) { words.correct("definately") }
        val ms = (System.nanoTime() - start) / 20 / 1_000_000.0
        println("correct(): $ms ms")
        assertTrue("$ms ms", ms < 25)
    }

    @Test fun backspaceRemovesWholeEmoji() {
        assertEquals(1, TextRules.lastGraphemeLength("ab"))
        for (e in listOf("😀", "👍🏽", "👨‍👩‍👧", "🇧🇩", "❤️")) assertEquals(e, e.length, TextRules.lastGraphemeLength("a$e"))
        assertEquals(0, TextRules.lastGraphemeLength(""))
    }

    @Test fun doubleSpaceOnlyAfterWords() {
        assertTrue(TextRules.isDoubleSpace("hello "))
        for (s in listOf("hello", "hello  ", "hello. ", "", " ")) assertFalse("'$s'", TextRules.isDoubleSpace(s))
    }

    @Test fun neverTouchesNamesTagsAndLinks() {
        for (s in listOf("teh", "see teh", "(teh")) assertTrue(s, TextRules.isPlainWord(s))
        for (s in listOf("@teh", "#teh", "site.teh", "a/teh", "4teh", "x_teh", "", "teh ")) assertFalse(s, TextRules.isPlainWord(s))
    }

    @Test fun calculatorStillWorks() {
        assertEquals("360", InlineCalc.evaluateIfTriggered("24*15="))
        assertNull(InlineCalc.evaluateIfTriggered("1/0="))
        assertNull(InlineCalc.evaluateIfTriggered("(2+3="))
        assertEquals("10", InlineCalc.evaluateIfTriggered("(2+3)*2="))
    }

    @Test fun otpDetectionMatchesFourToEightDigits() {
        assertTrue(ClipboardVaultDb.isOtpCode("1234"))
        assertTrue(ClipboardVaultDb.isOtpCode(" 482910 "))
        assertTrue(ClipboardVaultDb.isOtpCode("12345678"))
        for (nonOtp in listOf("123", "123456789", "code 1234", "abcd", "")) {
            assertFalse(nonOtp, ClipboardVaultDb.isOtpCode(nonOtp))
        }
    }

    @Test fun replaceLearnedClearsStaleDictionaryEntries() {
        val d = dictionary()
        d.learn("Teh")
        assertNull(d.correct("teh"))
        d.replaceLearned(emptyList())
        assertEquals("the", d.correct("teh"))
    }

    @Test fun aiBaseUrlRequiresHttps() {
        assertTrue(ByokAiClient.isHttpsUrl("https://openrouter.ai/api/v1"))
        assertTrue(ByokAiClient.isHttpsUrl("https://api.openai.com/v1"))
        for (bad in listOf("", "http://openrouter.ai/api/v1", "https://", "file:///etc/passwd", "openrouter.ai/api/v1")) {
            assertFalse(bad, ByokAiClient.isHttpsUrl(bad))
        }
    }
}
