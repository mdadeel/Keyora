package com.keyora.ime

import com.keyora.ime.features.Avro
import com.keyora.ime.features.UserModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AvroTest {
    @Test fun commonWords() {
        val cases = mapOf(
            "ami" to "আমি", "tumi" to "তুমি", "kemon" to "কেমন", "bangla" to "বাংলা", "ki" to "কি",
            "bhalO" to "ভালো", "sundor" to "সুন্দর", "Dhaka" to "ঢাকা", "khub" to "খুব", "ghum" to "ঘুম",
            "cha^d" to "ছাঁদ", "ca^d" to "চাঁদ", "bidyut" to "বিদ্যুত", "shOkal" to "শোকাল", "aj" to "আজ", "123" to "১২৩"
        )
        assertEquals(cases, cases.mapValues { Avro.convert(it.key) })
    }

    @Test fun capitalsOnlyMatterWhereAvroSaysSo() {
        assertEquals("কেমন", Avro.convert("Kemon"))
        assertEquals("টাকা", Avro.convert("Taka"))
    }

    @Test fun offersTheUnjoinedSpelling() {
        assertEquals(listOf("আম্রা", "আমরা"), Avro.alternatives("amra"))
        assertTrue(Avro.alternatives("kolkata").contains("কলকাতা"))
    }

    @Test fun remembersBanglaWordsAndPicks() {
        val m = UserModel(null)
        m.record(null, "আমরা")
        m.record(null, "আমরা")
        assertTrue(m.isKnown("আমরা"))
        m.choose("amra", "আমরা")
        assertEquals("আমরা", m.choiceFor("amra"))
        m.record("আমি", "যাব")
        assertEquals("one use may be a typo", emptyList<String>(), m.next("আমি", 3))
        m.record("আমি", "যাব")
        assertEquals(listOf("যাব"), m.next("আমি", 3))
    }

    @Test fun joinsLettersTheWayBanglaDoes() {
        val cases = mapOf(
            "porikkha" to "পরিক্ষা", "ponjika" to "পঞ্জিকা", "oncol" to "অঞ্চল", "onchol" to "অঞ্ছল",
            "bancha" to "বাঞ্ছা", "banchha" to "বাঞ্ছহা",
            "dia" to "দিয়া", "bhaia" to "ভাইয়া", "jua" to "জুয়া", "maa" to "মাআ"
        )
        assertEquals(cases, cases.mapValues { Avro.convert(it.key) })
        // The raw engine spells it joined or unjoined; the word list supplies the real spelling আইনজিবি
        assertEquals(listOf("আইঞ্জিবি", "আইঞজিবি"), Avro.alternatives("ainjibi"))
    }

    @Test fun romanizedAndBanglaAssetsMapKeyboard() {
        val romanized = java.io.File("src/main/assets/romanized.txt").readLines()
        val bangla = java.io.File("src/main/assets/bangla.txt").readLines()
        val m = UserModel(null)
        m.loadPack(romanized.asSequence(), spellingsOnly = true)
        assertEquals("কীবোর্ড", m.banglaFor("keyboard"))
        assertEquals("কীবোর্ড", m.banglaFor("keybord"))
        assertEquals("কীবোর্ড", m.banglaFor("kibord"))
        assertTrue(bangla.any { it.startsWith("কীবোর্ড\t") })
        assertTrue(bangla.any { it.startsWith("কিবোর্ড\t") })
    }
}
