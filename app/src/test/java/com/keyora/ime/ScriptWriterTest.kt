package com.keyora.ime

import com.keyora.ime.features.ScriptWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ScriptWriterTest {
    private fun writer(names: List<String> = emptyList(), uses: (String) -> Int = { 0 }) =
        ScriptWriter(listOf("banglish.txt", "romanized.txt").asSequence().flatMap { File("src/main/assets/$it").readLines() }, names, uses)
    private val w = writer()

    @Test fun banglaInEnglishLetters() {
        assertEquals("ami banglate bolte pari.", w.toLatin("আমি বাংলাতে বলতে পারি।"))
        assertEquals("tumi kemon acho? Ami office-e meeting-e.", w.toLatin("তুমি কেমন আছো? আমি office-এ meeting-এ।"))
        assertEquals("Can you call me? Ajke 25 tarikh", w.toLatin("Can you call me? আজকে ২৫ তারিখ"))
        assertEquals("laptoper", w.toLatin("ল্যাপটপের"))
        // Not in any list: read letter by letter
        assertEquals("korteche", w.toLatin("করতেছে"))
        assertEquals("problem", w.toLatin("প্রবলেম"))
        assertEquals("batteryta", w.toLatin("ব্যাটারিটা"))
        // Looks like an English word, isn't one
        assertTrue(w.toLatin("চান") == "chan" && w.toLatin("তো") == "to")
    }

    @Test fun theUsersOwnSpellingWins() {
        assertEquals("valo", writer(uses = { if (it == "valo") 3 else 0 }).toLatin("ভালো"))
        assertEquals("Tanvir", writer(names = listOf("Tanvir")).toLatin("তানভীর"))
    }

    @Test fun hindiInEnglishLetters() {
        assertEquals("main hindi mein bhi bat kar sakta hoon.", w.toLatin("मैं हिंदी में भी बात कर सकता हूँ।"))
        assertEquals("mausam bahut achchha hai", w.toLatin("मौसम बहुत अच्छा है"))
        // A Hindi keyboard keeps Hindi
        assertEquals("मौसम बहुत अच्छा है", w.write("मौसम बहुत अच्छा है", bangla = false, latin = false))
    }

    @Test fun englishWordsInBangla() {
        assertEquals("আমার ফোন অফিসে।", w.toBangla("আমার phone অফিসে।"))
        assertEquals("কল মি", w.toBangla("Call me"))
        assertTrue(w.toBangla("Please finish the deployment by 5.").none { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '.' })
        assertEquals("আমি ভালো আছি।", w.toBangla("আমি ভালো আছি।"))
    }

    @Test fun withUserReusesParsedTablesWithNewNamesAndUses() {
        val custom = w.withUser(names = listOf("Tanvir"), uses = { if (it == "bhalo") 5 else 0 })
        assertEquals("bhalo", custom.toLatin("ভালো"))
        assertEquals("Tanvir", custom.toLatin("তানভীর"))
        // Original cached base writer remains unaffected
        assertEquals("valo", w.toLatin("ভালো"))
        assertTrue(w.toLatin("তানভীর") != "Tanvir")
    }
}
