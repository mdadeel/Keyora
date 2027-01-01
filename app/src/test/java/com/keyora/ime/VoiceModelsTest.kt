package com.keyora.ime

import com.keyora.ime.features.Languages
import com.keyora.ime.voice.BanglaMarks
import com.keyora.ime.voice.HeardWord
import com.keyora.ime.voice.VoiceEngine
import com.keyora.ime.voice.VoiceLanguage
import com.keyora.ime.voice.VoiceModels
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

class VoiceModelsTest {
    private val content = ByteArray(300_000) { (it * 7 % 251).toByte() }
    private val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(content) } }.toByteArray()
    private val sha = MessageDigest.getInstance("SHA-256").digest(packed).joinToString("") { "%02x".format(it) }

    private fun unpack(bytes: ByteArray, size: Long = packed.size.toLong(), sha256: String = sha): Pair<Boolean, File> {
        val target = File.createTempFile("voice", null).apply { delete() }
        val ok = runCatching { VoiceModels.unpack(bytes.inputStream(), target, size, sha256) }.isSuccess
        assertFalse(File(target.path + ".part").exists())
        return ok to target
    }

    @Test fun onlyTheExpectedFileIsKept() {
        val (ok, file) = unpack(packed)
        assertTrue(ok)
        assertArrayEquals(content, file.readBytes())
        file.delete()
        for ((bad, target) in listOf(unpack(packed, sha256 = "0".repeat(64)), unpack(packed.copyOf(packed.size / 2)), unpack(packed, size = 100))) {
            assertFalse(bad)
            assertFalse(target.exists())
        }
    }

    @Test fun languagesFindTheirModel() {
        assertEquals("bn.tzf", VoiceModels.pack("bn")?.name)
        assertEquals("en-es-it-pt.tzf", VoiceModels.pack("pt")?.name)
        assertEquals("hi-mr-ur.tzf", VoiceModels.pack("hi")?.name)
        assertNull(VoiceModels.pack("ca"))
        val languages = VoiceModels.PACKS.flatMap { it.languages }
        assertEquals(languages.size, languages.toSet().size)
    }

    @Test fun oneModelIsEnoughToStart() {
        assertEquals("bn.tzf", VoiceModels.first(listOf("en", "bn")).name)
        assertEquals("fr-de.tzf", VoiceModels.first(listOf("fr", "en")).name)
        assertEquals("en-es-it-pt.tzf", VoiceModels.first(listOf("es", "bn")).name)
        assertEquals("en-es-it-pt.tzf", VoiceModels.first(listOf("ca")).name)
    }

    @Test fun theBanglaModelAloneAlsoTakesEnglish() {
        fun choose(heard: String) = VoiceLanguage.choose(VoiceLanguage.read(heard).second, "bn", setOf("bn", "en")) { it == "bn" }
        assertEquals("bn", choose("1.6 en 0.86 af 0.02"))
        assertEquals("bn", choose("1.6 bn 0.63 ne 0.11 hi 0.05"))
        // Offered to the user
        assertEquals("hi", choose("2.4 hi 0.57 pa 0.13 gu 0.07"))
        assertEquals("bn", choose("2.4 as 0.6 bn 0.3"))
    }

    private val here = setOf("bn", "en", "es", "it", "pt", "hi", "mr", "ur")
    private fun choose(heard: String, current: String, vararg typed: String = arrayOf("en", "bn")) =
        VoiceLanguage.choose(VoiceLanguage.read(heard).second, current, typed.toSet()) { it in here }

    /** What the detector really said about speech in each language. */
    @Test fun theSpokenLanguageIsFound() {
        assertEquals("bn", choose("1.2 bn 0.93 hi 0.02 gu 0.01 en 0.01", "en"))
        assertEquals("bn", choose("1.6 bn 0.63 ne 0.11 hi 0.05 si 0.04", "en"))
        assertEquals("en", choose("1.2 en 0.43 sq 0.07 hi 0.06 gu 0.04", "bn"))
        assertEquals("pt", choose("1.6 pt 0.94 pa 0.01 uk 0.01", "bn"))
        assertEquals("hi", choose("2.4 hi 0.57 pa 0.13 gu 0.07 hy 0.05", "bn"))
        // The first second of the same sentence: Hindi's neighbours count for it
        assertEquals("hi", choose("1.2 kn 0.25 hi 0.22 gu 0.19 pa 0.18", "bn"))
        // Not here yet, but unmistakable
        assertEquals("ar", choose("1.6 ar 0.87 am 0.01 or 0.01 en 0.01", "bn"))
    }

    @Test fun spokenUrduIsWrittenAsHindi() = assertEquals("hi", choose("2.0 ur 0.5 hi 0.3 pa 0.1", "bn"))

    @Test fun urduKeyboardsGetUrdu() {
        assertEquals("ur", choose("2.0 ur 0.5 hi 0.3 pa 0.1", "ur", "ur", "en"))
        assertEquals("ur", choose("2.0 hi 0.7 ur 0.2", "ur", "ur", "en"))
        assertEquals("hi", choose("2.0 ur 0.5 hi 0.3", "hi", "ur", "hi"))
    }

    @Test fun aLanguageThatOnlyCameAlongMustBeUnmistakable() {
        assertEquals("es", choose("1.6 it 0.6 es 0.1", "es", "es"))
        assertEquals("it", choose("2.4 it 0.9 es 0.05", "es", "es"))
        assertEquals("en", choose("2.4 en 0.7 es 0.1", "es", "es"))
    }

    @Test fun keyboardsFindTheirModels() {
        assertEquals("bn", VoiceModels.code("banglish"))
        for (code in listOf("pt-BR", "pt-PT")) assertEquals("en-es-it-pt.tzf", VoiceModels.pack(VoiceModels.code(code))?.name)
        val none = Languages.read(File("src/main/assets/languages.txt").readLines().asSequence()).map { it.code }.filter { VoiceModels.pack(VoiceModels.code(it)) == null }
        assertEquals(listOf("ca", "gl", "eu", "tl"), none)
    }

    @Test fun aSentenceIsCutWhereItIsQuiet() {
        val sound = FloatArray(16000 * 4) { if (it in 30000..34000) 0f else 0.2f }
        assertTrue(VoiceLanguage.quiet(sound, 16000, 48000).first() in 30000..34000)
    }

    @Test fun aGuessChangesNothing() {
        assertEquals("bn", choose("1.5 hy 0.12 da 0.11 bn 0.11 cs 0.09", "bn"))
        assertEquals("hi", choose("4.0 or 0.63 hi 0.13 si 0.07 gu 0.05", "hi"))
        assertEquals("bn", choose("1.2 other 0.9 en 0.05", "bn"))
    }

    /** "word:start-end" as the model times them. */
    private fun marked(text: String) = BanglaMarks.mark(text.split(' ').map { w ->
        val (word, start, end) = w.split(':')
        HeardWord(word, start.toFloat(), end.toFloat())
    }).joinToString(" ") { it.text }
    private fun plain(text: String) = BanglaMarks.mark(text.split(' ').mapIndexed { i, w -> HeardWord(w, i * 0.3f, i * 0.3f + 0.25f) }).joinToString(" ") { it.text }

    @Test fun banglaGetsItsMarks() {
        assertEquals(
            "আমি কিছু একটা বলতেছি। তুমি কি শুনতে পাচ্ছ? আজকে আবহাওয়া খুব সুন্দর।",
            marked("আমি:0:0.04 কিছু:0.28:0.32 একটা:0.6:0.64 বলতেছি:0.92:1.12 তুমি:1.4:1.44 কি:1.72:1.88 শুনতে:1.88:2.2 পাচ্ছ:2.2:2.56 আজকে:2.84:3 আবহাওয়া:3:3.48 খুব:3.48:3.52 সুন্দর।:3.8:4.12")
        )
        assertEquals("তুমি কোথায় যাচ্ছ?", plain("তুমি কোথায় যাচ্ছ।"))
        assertEquals("তুমি কেন আসো নাই?", plain("তুমি কেন আসো নাই"))
    }

    @Test fun banglaMarksStayAwayWhenUnsure() {
        assertEquals("আমি জানি না সে কেন আসে নাই।", plain("আমি জানি না সে কেন আসে নাই।"))
        assertEquals("ভাই আমার ল্যাপটপের ব্যাটারিটা প্রবলেম করতেছে কাল অফিসে মিটিং আছে।", plain("ভাই আমার ল্যাপটপের ব্যাটারিটা প্রবলেম করতেছে কাল অফিসে মিটিং আছে।"))
        assertEquals("আমি কালকে", plain("আমি কালকে"))
        assertEquals("I will call you tomorrow.", plain("I will call you tomorrow."))
    }

    private fun words(vararg w: String) = w.map { HeardWord(it, 0f, 0f) }

    @Test fun finalWordsStayAndOpenOnesAreReplaced() {
        val t = VoiceEngine.Transcript()
        t.partial(words("can", "you"))
        assertEquals("can you", t.text)
        t.partial(words("Can", "you", "sent..."))
        assertEquals("Can you sent", t.text)
        t.commit(words("Can", "you", "send?"))
        t.partial(words("We"))
        assertEquals("Can you send? We", t.text)
        // The sentence starts over in another language
        t.partial(emptyList())
        assertEquals("Can you send?", t.text)
    }

    @Test fun chineseHasNoSpaces() {
        val t = VoiceEngine.Transcript()
        t.commit(listOf(HeardWord("你", 0f, 0f), HeardWord("好。", 0f, 0f, join = true)))
        t.partial(words("我"))
        assertEquals("你好。我", t.text)
    }
}
