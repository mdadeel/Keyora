package com.keyora.ime

import com.keyora.ime.ai.ByokAiClient
import com.keyora.ime.data.ClipboardVaultDb
import com.keyora.ime.features.Dictionary
import com.keyora.ime.features.InlineCalc
import com.keyora.ime.features.KeyFeedback
import com.keyora.ime.features.TextRules
import com.keyora.ime.features.WordSuggestions
import com.keyora.ime.theme.KeyoraThemes
import com.keyora.ime.ui.KeyDecor
import com.keyora.ime.updates.UpdateChecker
import com.keyora.ime.updates.UpdateInstaller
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

    @Test fun everyThemeIsInOneGroup() =
        assertEquals(KeyoraThemes.ALL.map { it.id }.sorted(), KeyoraThemes.GROUPS.flatMap { it.second }.sorted())

    @Test fun suggestedSoundsExist() =
        assertTrue(KeyoraThemes.ALL.mapNotNull { it.sound }.let { it.isNotEmpty() && KeyFeedback.SOUNDS.keys.containsAll(it) })

    @Test fun charmsStayFew() = assertTrue(KeyDecor.CHARMS.values.all { it.size <= 3 })

    @Test fun newThemesAreReadable() {
        fun channels(c: Int) = listOf(c shr 16 and 255, c shr 8 and 255, c and 255).map { it / 255.0 }
        /** [c] as seen on top of [under]. */
        fun over(c: Int, under: List<Double>) = (c ushr 24).div(255.0).let { a -> channels(c).zip(under) { x, y -> x * a + y * (1 - a) } }
        fun light(c: List<Double>) = c.map { if (it <= 0.04045) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }.let { (r, g, b) -> 0.2126 * r + 0.7152 * g + 0.0722 * b }
        fun contrast(a: List<Double>, b: List<Double>) = listOf(light(a), light(b)).sorted().let { (lo, hi) -> (hi + 0.05) / (lo + 0.05) }
        for (id in listOf("crimson-web", "arc-armor", "steel-sovereign")) {
            val t = KeyoraThemes.byId(id)
            assertEquals(id, t.id)
            for (bg in listOf(t.bg, t.bg2).map(::channels)) {
                // Letters on every kind of key, and toolbar icons straight on the background
                for (face in listOf(over(t.keyBg, bg), over(t.keyFnBg, bg), bg)) assertTrue("$id letters", contrast(over(t.keyText, face), face) >= 4.5)
                assertTrue("$id accent", contrast(channels(t.accentFg), channels(t.accent)) >= 4.5)
            }
        }
    }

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

    @Test fun copiedClipIsOfferedOnlyOnce() {
        val offer = ClipOffer<String>()
        assertNull(offer.take(100, visible = true))
        offer.offer("secret", now = 100, lifetimeMs = 50)
        // A refresh while the keyboard is hidden must not use up the only display
        assertNull(offer.take(110, visible = false))
        assertEquals("secret", offer.take(110, visible = true))
        // Still pasteable until the next refresh, then gone for good
        assertEquals("secret", offer.pending)
        assertNull(offer.take(120, visible = true))
        assertNull(offer.pending)
        assertNull(offer.take(130, visible = true))
    }

    @Test fun copiedClipStaysHiddenAfterOneDisplay() {
        val offer = ClipOffer<String>()
        offer.offer("secret", now = 0, lifetimeMs = 300_000)
        assertEquals("secret", offer.take(10, visible = true))
        // Hiding and reopening the keyboard must not show it again
        assertNull(offer.take(20, visible = false))
        assertNull(offer.take(30, visible = true))
        // Expired offers drop themselves even while hidden
        offer.offer("old", now = 100, lifetimeMs = 50)
        assertNull(offer.take(150, visible = false))
        assertNull(offer.pending)
        // Dismiss or paste clears immediately
        offer.offer("x", now = 200, lifetimeMs = 50)
        offer.clear()
        assertNull(offer.take(210, visible = true))
        assertNull(offer.pending)
    }

    @Test fun otpDetectionMatchesFourToEightDigits() {
        assertTrue(ClipboardVaultDb.isOtpCode("1234"))
        assertTrue(ClipboardVaultDb.isOtpCode(" 482910 "))
        assertTrue(ClipboardVaultDb.isOtpCode("12345678"))
        // Prefixed OTP formats
        assertTrue(ClipboardVaultDb.isOtpCode("Code: 1234"))
        assertTrue(ClipboardVaultDb.isOtpCode("OTP-5678"))
        assertTrue(ClipboardVaultDb.isOtpCode("pin 1234"))
        assertTrue(ClipboardVaultDb.isOtpCode("verification: 9999"))
        // Non-otp strings
        for (nonOtp in listOf("123", "123456789", "abcd", "")) {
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

    @Test fun newerReleaseVersionsAreDetected() {
        assertTrue(UpdateChecker.isNewer("v1.1.1", "1.1.0"))
        assertFalse(UpdateChecker.isNewer("v1.2.0", "1.10.0"))
        assertTrue(UpdateChecker.isNewer("v1.10.0", "1.2.0"))
        assertTrue(UpdateChecker.isNewer("v2.0", "1.9.9"))
        for ((latest, current) in listOf(
            "v1.1.0" to "1.1.0",
            "v1.0.0" to "1.1.0",
            "v1.1.0-beta" to "1.1.0",
            "not-a-version" to "1.1.0",
            "v1.2.0" to ""
        )) assertFalse("$latest vs $current", UpdateChecker.isNewer(latest, current))
    }

    @Test fun releaseFeedIsParsedSafely() {
        val info = UpdateChecker.parse(
            """
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <link rel="alternate" type="text/html" href="https://github.com/mdadeel/Keyora/releases/tag/v1.2.0"/>
                <content type="html">&lt;p&gt;What's new &amp;amp; fixed&lt;/p&gt;</content>
              </entry>
            </feed>
            """.trimIndent()
        )!!
        assertEquals("1.2.0", info.version)
        assertEquals("What's new & fixed", info.notes)
        assertEquals("https://github.com/mdadeel/Keyora/releases/tag/v1.2.0", info.releaseUrl)
        assertEquals(
            "https://github.com/mdadeel/Keyora/releases/download/v1.2.0/keyora-1.2.0.apk",
            info.apkUrl
        )
        assertNull(UpdateChecker.parse("<feed></feed>"))
        assertNull(UpdateChecker.parse("not xml"))
        assertNull(UpdateChecker.parse(
            """<feed xmlns="http://www.w3.org/2005/Atom"><entry><link href="https://example.com/evil"/></entry></feed>"""
        ))
    }

    @Test fun testReleasesAndOldPatchesAreNotOffered() {
        fun feed(vararg tags: String) = """<feed xmlns="http://www.w3.org/2005/Atom">""" + tags.joinToString("") {
            """<entry><link rel="alternate" href="https://github.com/mdadeel/Keyora/releases/tag/$it"/></entry>"""
        } + "</feed>"
        assertEquals("1.3.0", UpdateChecker.parse(feed("v1.2.1", "v1.4.0-beta1", "v1.3.0", "v1.2.0"))!!.version)
        assertNull(UpdateChecker.parse(feed("v2.0.0-rc1", "nightly")))
    }

    @Test fun onlyKeyoraReleaseApksAreTrusted() {
        assertTrue(UpdateInstaller.isTrustedUrl("https://github.com/mdadeel/Keyora/releases/download/v1.2.0/keyora-1.2.0.apk"))
        for (bad in listOf(
            "",
            "http://github.com/mdadeel/Keyora/releases/download/v1.2.0/keyora-1.2.0.apk",
            "https://github.com/mdadeel/Keyora/releases/download/v1.2.0/keyora-1.2.0.apk.evil",
            "https://github.com/mdadeel/Keyora/releases/download/v1.2.0/notes.txt",
            "https://github.com/evil/Keyora/releases/download/v1.2.0/keyora-1.2.0.apk",
            "https://example.com/mdadeel/Keyora/releases/download/v1.2.0/keyora-1.2.0.apk",
            "file:///sdcard/keyora.apk"
        )) assertFalse(bad, UpdateInstaller.isTrustedUrl(bad))
    }

    @Test fun updateNotesKeepTheirListsAndLeaveOutInstalling() {
        val html = "&lt;p&gt;Intro.&lt;/p&gt;\n&lt;p&gt;&lt;strong&gt;Fixes&lt;/strong&gt;&lt;/p&gt;\n&lt;ul&gt;\n&lt;li&gt;One&lt;/li&gt;\n&lt;li&gt;Two&lt;/li&gt;\n&lt;/ul&gt;\n&lt;h2&gt;Install&lt;/h2&gt;\n&lt;p&gt;By hand&lt;/p&gt;"
        val feed = """<feed xmlns="http://www.w3.org/2005/Atom"><entry><link rel="alternate" href="https://github.com/mdadeel/Keyora/releases/tag/v9.0"/><content type="html">$html</content></entry></feed>"""
        assertEquals("Intro.\n\nFixes\n• One\n• Two", UpdateChecker.parse(feed)!!.notes)
    }
}
