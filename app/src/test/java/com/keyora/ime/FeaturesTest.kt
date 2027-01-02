package com.keyora.ime

import com.keyora.ime.ai.ByokAiClient
import com.keyora.ime.data.ClipboardVaultDb
import com.keyora.ime.data.ClipImages
import com.keyora.ime.data.ClipOffer
import com.keyora.ime.data.CopyPaste
import com.keyora.ime.data.ScreenshotWatcher
import com.keyora.ime.features.Dictionary
import com.keyora.ime.features.InlineCalc
import com.keyora.ime.features.KeyFeedback
import com.keyora.ime.features.Letters
import com.keyora.ime.features.TextEdits
import com.keyora.ime.features.TextRules
import com.keyora.ime.features.UserModel
import com.keyora.ime.features.WordSuggestions
import com.keyora.ime.theme.KeyoraPrefs
import com.keyora.ime.theme.KeyoraThemes
import com.keyora.ime.ui.DrawerType
import com.keyora.ime.ui.KeyDecor
import com.keyora.ime.ui.KeyoraIcons
import com.keyora.ime.ui.dragCount
import com.keyora.ime.ui.barCentres
import com.keyora.ime.ui.barSlot
import com.keyora.ime.ui.panelBlock
import com.keyora.ime.ui.spokenHoldOption
import com.keyora.ime.ui.toolSlot
import com.keyora.ime.updates.AutoUpdate
import com.keyora.ime.updates.UpdateChecker
import com.keyora.ime.updates.UpdateInstaller
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.CancellationException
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

    @Test fun allThemesMeetContrastMinimums() {
        fun channels(c: Int) = listOf(c shr 16 and 255, c shr 8 and 255, c and 255).map { it / 255.0 }
        fun over(c: Int, under: List<Double>) = (c ushr 24).div(255.0).let { a -> channels(c).zip(under) { x, y -> x * a + y * (1 - a) } }
        fun lum(c: List<Double>) = c.map { if (it <= 0.04045) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }.let { (r, g, b) -> 0.2126 * r + 0.7152 * g + 0.0722 * b }
        fun contrast(a: List<Double>, b: List<Double>) = listOf(lum(a), lum(b)).sorted().let { (lo, hi) -> (hi + 0.05) / (lo + 0.05) }

        for (t in KeyoraThemes.ALL) {
            val bg = channels(t.bg)
            val keyFace = over(t.keyBg, bg)
            val fnFace = over(t.keyFnBg, bg)
            val text = over(t.keyText, keyFace)
            val sub = over(t.keySub, keyFace)
            assertTrue("${t.id} keyText/keyBg", contrast(text, keyFace) >= 4.5)
            assertTrue("${t.id} keyText/keyFnBg", contrast(over(t.keyText, fnFace), fnFace) >= 4.5)
            assertTrue("${t.id} keySub/keyBg", contrast(sub, keyFace) >= 3.0)
            assertTrue("${t.id} accentFg/accent", contrast(channels(t.accentFg), channels(t.accent)) >= 4.5)
        }
    }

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
        // Keycaps: letters readable on every cap, and modifiers and accent never mistaken for letters
        for (t in KeyoraThemes.ALL.filter { it.keycap }) {
            val caps = listOf(t.keyBg) + (t.rows?.toList() ?: emptyList()) + listOf(t.capFn).filter { it != 0 }
            for (cap in caps.map(::channels)) assertTrue("${t.id} letters", maxOf(contrast(channels(t.keyText), cap), contrast(listOf(1.0, 1.0, 1.0), cap)) >= 4.5)
            assertTrue("${t.id} accent", contrast(channels(t.accentFg), channels(t.accent)) >= 4.5)
            val steps = if (t.capFn != 0) listOf(t.keyBg, t.capFn, t.accent) else listOf(t.keyBg, t.rows!!.last(), t.accent)
            for ((x, y) in listOf(0 to 1, 1 to 2, 0 to 2)) assertTrue("${t.id} levels $x $y", contrast(channels(steps[x]), channels(steps[y])) >= 1.35)
        }
    }

    @Test fun tappedSuggestionReplacesTheWholeWordOrPhrase() {
        assertEquals(3, TextRules.replacedBy("see zor", 3))
        // The strip still shows what fitted one key earlier or later
        assertEquals(3, TextRules.replacedBy("see zor", 2))
        assertEquals(2, TextRules.replacedBy("see zo", 3))
        assertEquals(0, TextRules.replacedBy("see zor ", 3))
        assertEquals(0, TextRules.replacedBy("line\n", 4))
        assertEquals(0, TextRules.replacedBy("see ", 0))
        // Grammar fixes replace the finished phrase with its space
        assertEquals(9, TextRules.replacedBy("I could of ", 9))
        assertEquals(9, TextRules.replacedBy("could of ", 9))
    }

    @Test fun backspaceDragIsSteadyAndSpeedsUp() {
        assertEquals(0, dragCount(-20f, 10f, 0))
        assertEquals(3, dragCount(31f, 10f, 0))
        // Resting on the edge between two letters doesn't flicker; a real move back does count
        assertEquals(3, dragCount(28f, 10f, 3))
        assertEquals(2, dragCount(25f, 10f, 3))
        // A short swipe reaches far, and never jumps backwards on the way
        assertTrue(dragCount(300f, 10f, 0) > 50)
        val path = (0..300).map { dragCount(it.toFloat(), 10f, 0) }
        assertEquals(path.sorted(), path)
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

    @Test fun suggestsWordsInTextAndNameBoxesOnly() {
        assertTrue(FieldKind.takesWords(0x1))
        assertTrue("Google Contacts name", FieldKind.takesWords(0x202060))
        assertFalse("password", FieldKind.takesWords(0x81))
        assertFalse("password without the text class", FieldKind.takesWords(0x80))
        assertFalse("email", FieldKind.takesWords(0x21))
        assertFalse("number", FieldKind.takesWords(0x2))
        assertFalse("number that shares the name bits", FieldKind.takesWords(0x62))
        assertFalse("terminal", FieldKind.takesWords(0))
    }

    @Test fun editPadFindsWords() {
        val s = "so, আমি বাংলায়  ok"
        assertEquals("আমি", s.substring(TextRules.wordAt(s, 5)!!))
        assertEquals("so", s.substring(TextRules.wordAt(s, 2)!!))
        assertNull(TextRules.wordAt("a  b", 2))
        assertNull(TextRules.wordAt("", 0))
        assertEquals(s.length - 2, TextRules.wordLeft(s, s.length))
        assertEquals(4, TextRules.wordLeft(s, 7))
        assertEquals(3, TextRules.wordRight(s, 0))
        assertEquals(7, TextRules.wordRight(s, 3))
        assertEquals(s.length, TextRules.wordRight(s, s.length))
        assertEquals(0, TextRules.wordLeft(s, 0))
    }

    @Test fun neverTouchesNamesTagsAndLinks() {
        for (s in listOf("teh", "see teh", "(teh")) assertTrue(s, TextRules.isPlainWord(s))
        for (s in listOf("@teh", "#teh", "site.teh", "a/teh", "4teh", "x_teh", "", "teh ")) assertFalse(s, TextRules.isPlainWord(s))
    }

    @Test fun calculatorStillWorks() {
        assertEquals("360", InlineCalc.evaluateIfTriggered("24*15="))
        assertEquals("0.3", InlineCalc.evaluateIfTriggered("0.1+0.2="))
        assertEquals("100.5", InlineCalc.evaluateIfTriggered("1.005*100="))
        assertNull(InlineCalc.evaluateIfTriggered("1/0="))
        assertNull(InlineCalc.evaluateIfTriggered("(2+3="))
        assertEquals("10", InlineCalc.evaluateIfTriggered("(2+3)*2="))
    }

    @Test fun copiedClipIsOfferedOnlyOnce() {
        val offer = ClipOffer<String>()
        assertNull(offer.take(100, visible = true, before = "a"))
        offer.offer("secret", now = 100, lifetimeMs = 50)
        // A refresh while the keyboard is hidden must not use up the only display
        assertNull(offer.take(110, visible = false, before = "a"))
        assertEquals("secret", offer.take(110, visible = true, before = "a"))
        // Stays through refreshes until the user types, then gone for good
        assertEquals("secret", offer.pending)
        assertEquals("secret", offer.take(115, visible = true, before = "a"))
        assertNull(offer.take(120, visible = true, before = "ab"))
        assertNull(offer.pending)
        assertNull(offer.take(130, visible = true, before = "a"))
    }

    @Test fun copiedClipStaysHiddenAfterOneDisplay() {
        val offer = ClipOffer<String>()
        offer.offer("secret", now = 0, lifetimeMs = 300_000)
        assertEquals("secret", offer.take(10, visible = true, before = "a"))
        // Hiding and reopening the keyboard must not show it again
        assertNull(offer.take(20, visible = false, before = "a"))
        assertNull(offer.take(30, visible = true, before = "a"))
        // Expired offers drop themselves even while hidden
        offer.offer("old", now = 100, lifetimeMs = 50)
        assertNull(offer.take(150, visible = false, before = "a"))
        assertNull(offer.pending)
        // Dismiss or paste clears immediately
        offer.offer("x", now = 200, lifetimeMs = 50)
        offer.clear()
        assertNull(offer.take(210, visible = true, before = "a"))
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
        // High-confidence sensitive tokens
        assertTrue(ClipboardVaultDb.isSensitive("-----BEGIN RSA PRIVATE KEY-----\nabc"))
        assertTrue(ClipboardVaultDb.isSensitive("Authorization: Bearer abcdefghijklmnopqrstuvwxyz123456"))
        assertTrue(ClipboardVaultDb.isSensitive("sk-1234567890abcdefghijklmnop"))
        assertTrue(ClipboardVaultDb.isSensitive("ghp_1234567890abcdefghij123456"))
        assertTrue(ClipboardVaultDb.isSensitive("AKIAIOSFODNN7EXAMPLE"))
        assertFalse(ClipboardVaultDb.isSensitive("Meet me at the subway station for a token"))
        assertFalse(ClipboardVaultDb.isSensitive("Follow the footpath to the shop"))
        assertTrue(ClipboardVaultDb.isSensitive("your OTP is on its way"))
    }

    @Test fun keysAndCodesStayOutOfTheClipboard() {
        // Put together here, so nothing takes this file for one with real keys in it
        val body = "a1B2c3D4e5F6g7H8i9J0k1L2m3N4o5P6"
        for (start in listOf("gsk_", "sk_live_", "rk_test_", "sk-proj-", "sk-or-v1-", "github_pat_", "AIza", "xoxb-12345-", "eyJhbGciOiJIUzI1NiJ9.$body.")) {
            assertTrue(start, ClipboardVaultDb.isSensitive("key: $start$body"))
        }
        for (code in listOf("Your code is 482913", "G-482913 is your Google verification code", "482 913", "482-913")) assertTrue(code, ClipboardVaultDb.isOtpCode(code))
        for (plain in listOf("The code is in the repo", "2027 is your best year", "House 12-345, Dhaka 1207", "risk_assessment_document_final", "task_list_for_monday", "Call 01712 345678")) {
            assertFalse(plain, ClipboardVaultDb.isSensitive(plain))
        }
    }

    @Test fun privatePanelsStayClosed() {
        for (type in DrawerType.entries) {
            assertEquals("$type", type == DrawerType.VAULT || type == DrawerType.AI, panelBlock(type, locked = true, password = false) != null)
            assertEquals("$type", type == DrawerType.AI, panelBlock(type, locked = false, password = true) != null)
            assertNull(panelBlock(type, locked = false, password = false))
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

    // OpenRouter lists its models to anyone, so that address would call a wrong key fine
    @Test fun aiKeyIsCheckedWhereAWrongOneFails() {
        assertEquals("https://openrouter.ai/api/v1/key", ByokAiClient.checkUrl("https://openrouter.ai/api/v1"))
        assertEquals("https://api.openai.com/v1/models", ByokAiClient.checkUrl("https://api.openai.com/v1"))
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

    @Test fun automaticUpdatesWaitADay() {
        fun info(updated: String) = UpdateChecker.parse(
            """<feed xmlns="http://www.w3.org/2005/Atom"><entry><link rel="alternate" href="https://github.com/mdadeel/Keyora/releases/tag/v9.0"/>$updated</entry></feed>"""
        )!!
        val out = java.time.Instant.parse("2027-01-02T10:03:49Z").toEpochMilli()
        val dated = info("<updated>2027-01-02T10:03:49Z</updated>")
        assertEquals(out, dated.publishedAt)
        assertFalse(AutoUpdate.isSettled(dated, out + 23 * 3_600_000))
        assertTrue(AutoUpdate.isSettled(dated, out + 24 * 3_600_000))
        for (bad in listOf("", "<updated>soon</updated>")) assertFalse(bad, AutoUpdate.isSettled(info(bad), out + 99 * 3_600_000))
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

    @Test fun accentedLatinHintsAreFilteredButShortcutsAndSymbolsStay() {
        for (accented in listOf("ç", "Ç", "é", "ñ", "ł", "ş", "ğ", "ı", "ž")) {
            assertTrue(accented, Letters.isAccentedLatin(accented[0]))
        }
        for (plain in listOf("c", "x", "v", "a", "1", "!", "€", "?", "\\", "|", "ক", "অ")) {
            assertFalse(plain, Letters.isAccentedLatin(plain[0]))
        }
        // Only unreferenced copied images are cleaned up; current vault files are kept
        assertEquals(
            listOf("old.jpg", "extra.png"),
            ClipImages.orphaned(listOf("old.jpg", "kept.jpg", "extra.png"), setOf("kept.jpg"))
        )
    }

    @Test fun downloadedUpdatesMustBeNewerAndSignedByTheSameKey() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            UpdateInstaller.sha256Hex("abc".toByteArray())
        )
        val same = setOf(UpdateInstaller.sha256Hex("keyora".toByteArray()))
        val other = setOf(UpdateInstaller.sha256Hex("other".toByteArray()))
        assertNull(UpdateInstaller.updateProblem(14, same, 15, same))
        assertTrue(UpdateInstaller.updateProblem(14, same, 14, same) != null)
        assertTrue(UpdateInstaller.updateProblem(14, same, 13, same) != null)
        assertTrue(UpdateInstaller.updateProblem(14, same, 15, other) != null)
        assertTrue(UpdateInstaller.updateProblem(14, emptySet(), 15, emptySet()) != null)
        assertTrue(UpdateInstaller.updateProblem(14, same, 15, emptySet()) != null)
    }

    @Test fun updateNotesKeepTheirListsAndLeaveOutInstalling() {
        val html = "&lt;p&gt;Intro.&lt;/p&gt;\n&lt;p&gt;&lt;strong&gt;Fixes&lt;/strong&gt;&lt;/p&gt;\n&lt;ul&gt;\n&lt;li&gt;One&lt;/li&gt;\n&lt;li&gt;Two&lt;/li&gt;\n&lt;/ul&gt;\n&lt;h2&gt;Install&lt;/h2&gt;\n&lt;p&gt;By hand&lt;/p&gt;"
        val feed = """<feed xmlns="http://www.w3.org/2005/Atom"><entry><link rel="alternate" href="https://github.com/mdadeel/Keyora/releases/tag/v9.0"/><content type="html">$html</content></entry></feed>"""
        assertEquals("Intro.\n\nFixes\n• One\n• Two", UpdateChecker.parse(feed)!!.notes)
    }

    @Test fun toolbarMovesAddsAndKeepsTools() {
        val bar = listOf("tools", "vault", "voice")
        assertEquals(listOf("tools", "voice", "vault"), KeyoraPrefs.placeSmartbar(bar, "vault", 2))
        assertEquals(listOf("vault", "voice", "tools"), KeyoraPrefs.placeSmartbar(bar, "tools", 9))
        assertEquals(listOf("tools", "emoji", "vault", "voice"), KeyoraPrefs.placeSmartbar(bar, "emoji", 1))
        val full = KeyoraPrefs.DEFAULT_SMARTBAR_PINNED
        assertNull(KeyoraPrefs.placeSmartbar(full, "emoji", 0))
        assertEquals("ai", KeyoraPrefs.placeSmartbar(full, "ai", 0)!!.first())

        // Saved before Tools could move, emptied, damaged, or too long
        assertEquals(listOf("tools", "ai", "vault"), KeyoraPrefs.cleanSmartbar(listOf("ai", "vault")))
        assertEquals(listOf("tools"), KeyoraPrefs.cleanSmartbar(listOf("")))
        assertEquals(listOf("ai", "tools"), KeyoraPrefs.cleanSmartbar(listOf("ai", "nope", "tools", "ai")))
        assertEquals(6, KeyoraPrefs.cleanSmartbar(full + "emoji" + "theme").size)
        assertEquals(full.drop(1) + "tools", KeyoraPrefs.cleanSmartbar(full.drop(1) + "emoji" + "tools"))
        assertEquals(listOf("tools", "switch_kb"), KeyoraPrefs.cleanSmartbar(listOf("tools", "switch_kb")))
    }

    @Test fun toolsKeepTheUsersOrder() {
        val all = KeyoraPrefs.TOOLS
        assertEquals(KeyoraIcons.PINNABLE_TOOLS.map { it.id }.toSet(), all.toSet())
        assertEquals(all, KeyoraPrefs.orderTools(listOf("")))
        // Unknown and repeated ones go; those never saved come last
        assertEquals(listOf("undo", "theme") + (all - "undo" - "theme"), KeyoraPrefs.orderTools(listOf("undo", "nope", "theme", "undo")))

        val order = listOf("a", "b", "c", "d")
        assertEquals(listOf("d", "a", "b", "c"), KeyoraPrefs.placeTool(order, "d", "a"))
        assertEquals(listOf("b", "a", "c", "d"), KeyoraPrefs.placeTool(order, "a", "c"))
        assertEquals(listOf("b", "c", "d", "a"), KeyoraPrefs.placeTool(order, "a", null))
    }

    @Test fun aToolLandsUnderTheFinger() {
        // Four across, two rows a page, each page under a heading 24 high
        fun at(x: Float, y: Float, count: Int = 13) = toolSlot(x, y, 4, 100f, 60f, 24f, count)
        assertEquals(listOf(0, 3, 4, 7), listOf(at(10f, 30f), at(390f, 80f), at(10f, 90f), at(390f, 140f)))
        // The second page, past the last tool, and beyond every edge
        assertEquals(listOf(8, 12, 12, 0, 3), listOf(at(10f, 180f), at(350f, 250f), at(10f, 999f), at(-50f, -50f), at(900f, 0f)))
        // One row of eight, sideways
        assertEquals(listOf(7, 8), listOf(toolSlot(790f, 40f, 8, 100f, 60f, 24f, 13), toolSlot(10f, 120f, 8, 100f, 60f, 24f, 13)))
        assertEquals(0, at(200f, 200f, count = 1))
    }

    @Test fun toolbarKeepsCornersAndGroupsTheRest() {
        assertEquals(listOf(26f), barCentres(1, 400f, 26f, 60f))
        assertEquals(listOf(26f, 374f), barCentres(2, 400f, 26f, 60f))
        assertEquals(listOf(26f, 200f, 374f), barCentres(3, 400f, 26f, 60f))
        assertEquals(listOf(26f, 170f, 230f, 374f), barCentres(4, 400f, 26f, 60f))
        assertEquals(listOf(26f, 110f, 170f, 230f, 290f, 374f), barCentres(6, 400f, 26f, 60f))
        // Too narrow for the gap
        assertEquals(listOf(26f, 66f, 106f, 146f, 186f, 226f), barCentres(6, 252f, 26f, 60f))
        assertEquals(listOf(0, 0, 1, 2, 2), listOf(-50f, 119f, 160f, 279f, 900f).map { barSlot(it, 100f, 60f, 3) })
    }

    @Test fun whatsNewOnlyShowsOnUpgrade() {
        assertFalse(KeyoraPrefs.shouldShowWhatsNew(0, 9))
        assertFalse(KeyoraPrefs.shouldShowWhatsNew(9, 9))
        assertFalse(KeyoraPrefs.shouldShowWhatsNew(10, 9))
        assertTrue(KeyoraPrefs.shouldShowWhatsNew(6, 9))
    }

    @Test fun cancelledDownloadIsNotTreatedAsFailure() {
        var propagated = false
        try {
            UpdateInstaller.resultOrCancel<Unit> { throw CancellationException("cancelled") }
        } catch (e: CancellationException) {
            propagated = true
        }
        assertTrue("cancellation must propagate", propagated)
        assertTrue(UpdateInstaller.resultOrCancel<Unit> { error("offline") }.isFailure)
        assertEquals(42, UpdateInstaller.resultOrCancel { 42 }.getOrThrow())
    }

    @Test fun selectionUpdatesKeepUndoOnlyWhileCursorSitsAfterOurEdit() {
        assertTrue(KeyoraImeService.keepsOwnCommit("hello teh the ", "the "))
        assertTrue(KeyoraImeService.keepsOwnCommit("hello word ", "word "))
        assertFalse(KeyoraImeService.keepsOwnCommit("hello the world", "the "))
        assertFalse(KeyoraImeService.keepsOwnCommit("hello the", "the "))
    }

    @Test fun clipboardVaultRejectsOversizedAndSensitiveText() {
        assertTrue(ClipboardVaultDb.canSave("hello", skipOtp = true))
        assertFalse(ClipboardVaultDb.canSave("", skipOtp = false))
        assertFalse(ClipboardVaultDb.canSave("123456", skipOtp = true))
        assertTrue(ClipboardVaultDb.canSave("123456", skipOtp = false))
        assertTrue(ClipboardVaultDb.canSave("a".repeat(ClipboardVaultDb.MAX_CLIP_CHARS), skipOtp = true))
        assertFalse(ClipboardVaultDb.canSave("a".repeat(ClipboardVaultDb.MAX_CLIP_CHARS + 1), skipOtp = false))
    }

    @Test fun hapticDefaultLevelMapping() {
        assertEquals(0, KeyFeedback.levelFromMs(0))
        assertEquals(1, KeyFeedback.levelFromMs(10))
        assertEquals(2, KeyFeedback.levelFromMs(18))
        assertEquals(3, KeyFeedback.levelFromMs(28))
    }

    @Test fun avroSuggestionsAcceptPrecomputedBest() {
        val bangla = Dictionary(File("src/main/assets/bangla.txt").bufferedReader())
        val model = UserModel(null)
        val best = WordSuggestions.avroBest("korchi", bangla, model)
        val computed = WordSuggestions.avro("korchi", bangla, model)
        assertEquals(computed, WordSuggestions.avro("korchi", bangla, model, best = best))
        assertEquals(best, WordSuggestions.avro("korchi", bangla, model, best = best).first())
    }

    @Test fun copyPasteBlocksPasswordScreenshots() {
        assertTrue(CopyPaste.shouldSaveScreenshot(enabled = true, incognito = false, showing = false, isPassword = false))
        assertTrue(CopyPaste.shouldSaveScreenshot(enabled = true, incognito = false, showing = true, isPassword = false))
        assertTrue(CopyPaste.shouldSaveScreenshot(enabled = true, incognito = false, showing = false, isPassword = true))
        assertFalse(CopyPaste.shouldSaveScreenshot(enabled = true, incognito = false, showing = true, isPassword = true))
        assertFalse(CopyPaste.shouldSaveScreenshot(enabled = true, incognito = true, showing = false, isPassword = false))
        assertFalse(CopyPaste.shouldSaveScreenshot(enabled = false, incognito = false, showing = false, isPassword = false))
    }

    @Test fun copyPasteReturnsFallbackWhenReaderThrows() {
        assertEquals("safe", CopyPaste.readClipText { "safe" })
        assertNull(CopyPaste.readClipText { throw SecurityException("denied") })
    }

    @Test fun screenshotWatcherSkipsSeedAndDuplicateIds() {
        assertFalse(ScreenshotWatcher.shouldEmit(id = 42L, lastId = -1L, seeded = false))
        assertFalse(ScreenshotWatcher.shouldEmit(id = 42L, lastId = 42L, seeded = true))
        assertFalse(ScreenshotWatcher.shouldEmit(id = 41L, lastId = 42L, seeded = true))
        assertFalse(ScreenshotWatcher.shouldEmit(id = 0L, lastId = -1L, seeded = true))
        assertTrue(ScreenshotWatcher.shouldEmit(id = 43L, lastId = 42L, seeded = true))
        assertTrue(ScreenshotWatcher.shouldEmit(id = 10L, lastId = -1L, seeded = true))
    }

    @Test fun deleteLinePreservesFullRemovedTextForUndo() {
        // Cursor at end of line
        assertEquals(Triple(3, 0, "two"), TextEdits.deletedLineText("one\ntwo", "", ""))
        // Cursor in middle of line
        assertEquals(Triple(3, 2, "hello"), TextEdits.deletedLineText("one\nhel", "", "lo\nthree"))
        // Selection inside line
        assertEquals(Triple(2, 1, "hello"), TextEdits.deletedLineText("one\nhe", "ll", "o\nthree"))
        // Truly empty line deletes preceding newline
        assertEquals(Triple(1, 0, "\n"), TextEdits.deletedLineText("one\n", "", "\ntwo"))
        // Selection deleted on otherwise empty line does not also eat preceding newline
        assertEquals(Triple(0, 0, "x"), TextEdits.deletedLineText("one\n", "x", "\ntwo"))
        // Empty field
        assertEquals(Triple(0, 0, ""), TextEdits.deletedLineText("", "", ""))
    }

    @Test fun holdPopupOptionsHaveSpokenLabelsForTalkBack() {
        assertEquals("Cut", spokenHoldOption("cut", "cut"))
        assertEquals("Copy", spokenHoldOption("copy", "copy"))
        assertEquals("Paste", spokenHoldOption("paste", "paste"))
        assertEquals("Undo", spokenHoldOption("undo", "undo"))
        assertEquals("Select all", spokenHoldOption("all", "selectall"))
        assertEquals("1", spokenHoldOption("1", null))
        assertEquals("à", spokenHoldOption("à", null))
    }
}
