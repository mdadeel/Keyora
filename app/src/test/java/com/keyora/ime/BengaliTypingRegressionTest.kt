package com.keyora.ime

import com.keyora.ime.features.Avro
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

/**
 * Regression suite for Keyora's two Bangla pipelines: Avro phonetic typing from Latin letters (Banglish) and
 * direct logical-order Bangla typing on the Probhat keyboard. Every expected string is built from explicit
 * Unicode code points so normalization/composition differences can never make an assertion pass by accident.
 */
class BengaliTypingRegressionTest {
    private fun asset(name: String) = File("src/main/assets/$name").bufferedReader()
    private val english = Dictionary(asset("words.txt"))
    private val bangla = Dictionary(asset("bangla.txt"))
    private fun newModel() = UserModel(null).apply {
        listOf("banglish.txt", "romanized.txt").forEach { name -> asset(name).useLines { loadPack(it) } }
    }
    private val model = newModel()

    private fun cps(vararg points: Int) = String(points, 0, points.size)
    private fun hex(s: String) = s.codePoints().toArray().joinToString(" ") { "%04X".format(it) }
    private fun assertUnicode(expected: String, actual: String, label: String = "") {
        assertEquals("$label: expected ${hex(expected)} but was ${hex(actual)}", expected, actual)
    }

    // ===== Letter and vowel mappings =====

    @Test fun consonantMappingsMatchTheAvroReference() {
        val cases = listOf(
            "s" to cps(0x09B8), "sh" to cps(0x09B6), "S" to cps(0x09B6), "Sh" to cps(0x09B7),
            "c" to cps(0x099A), "ch" to cps(0x099B), "j" to cps(0x099C), "jh" to cps(0x099D),
            "z" to cps(0x09AF), "y" to cps(0x09AF, 0x09BC), "Y" to cps(0x09AF, 0x09BC),
            "k" to cps(0x0995), "kh" to cps(0x0996), "g" to cps(0x0997), "gh" to cps(0x0998),
            "Ng" to cps(0x0999), "NG" to cps(0x099E),
            "T" to cps(0x099F), "Th" to cps(0x09A0), "D" to cps(0x09A1), "Dh" to cps(0x09A2),
            "N" to cps(0x09A3), "t" to cps(0x09A4), "th" to cps(0x09A5), "d" to cps(0x09A6), "dh" to cps(0x09A7),
            "n" to cps(0x09A8), "p" to cps(0x09AA), "ph" to cps(0x09AB), "f" to cps(0x09AB),
            "b" to cps(0x09AC), "bh" to cps(0x09AD), "v" to cps(0x09AD), "m" to cps(0x09AE),
            "r" to cps(0x09B0), "l" to cps(0x09B2), "h" to cps(0x09B9),
            "R" to cps(0x09A1, 0x09BC), "Rh" to cps(0x09A2, 0x09BC)
        )
        for ((latin, expected) in cases) assertUnicode(expected, Avro.convert(latin), latin)
    }

    @Test fun vowelsAreIndependentOnTheirOwnAndKarAfterAConsonant() {
        val independent = listOf(
            "o" to cps(0x0985), "a" to cps(0x0986), "i" to cps(0x0987), "I" to cps(0x0988),
            "ee" to cps(0x0988), "u" to cps(0x0989), "oo" to cps(0x0989), "U" to cps(0x098A),
            "rri" to cps(0x098B), "e" to cps(0x098F), "OI" to cps(0x0990), "O" to cps(0x0993),
            "OU" to cps(0x0994)
        )
        for ((latin, expected) in independent) assertUnicode(expected, Avro.convert(latin), latin)

        val kars = listOf(
            "ka" to cps(0x0995, 0x09BE), "ki" to cps(0x0995, 0x09BF), "kI" to cps(0x0995, 0x09C0),
            "kee" to cps(0x0995, 0x09C0), "ku" to cps(0x0995, 0x09C1), "koo" to cps(0x0995, 0x09C1),
            "kU" to cps(0x0995, 0x09C2), "krri" to cps(0x0995, 0x09C3), "ke" to cps(0x0995, 0x09C7),
            "kOI" to cps(0x0995, 0x09C8), "kO" to cps(0x0995, 0x09CB), "kOU" to cps(0x0995, 0x09CC),
            "ko" to cps(0x0995)
        )
        for ((latin, expected) in kars) assertUnicode(expected, Avro.convert(latin), latin)
    }

    // ===== Conjuncts, phala, signs and escaping =====

    @Test fun conjunctsPhalaRephAndSignsUseLogicalBanglaUnicode() {
        val cases = listOf(
            // automatic conjuncts
            "kkh" to cps(0x0995, 0x09CD, 0x09B7), "kx" to cps(0x0995, 0x09CD, 0x09B7),
            "gg" to cps(0x099C, 0x09CD, 0x099E),
            "sk" to cps(0x09B8, 0x09CD, 0x0995),
            "nta" to cps(0x09A8, 0x09CD, 0x09A4, 0x09BE),
            // ra-phala, ya-phala, ba-phala, ma-phala
            "kri" to cps(0x0995, 0x09CD, 0x09B0, 0x09BF),
            "shri" to cps(0x09B6, 0x09CD, 0x09B0, 0x09BF),
            "kya" to cps(0x0995, 0x09CD, 0x09AF, 0x09BE),
            "by" to cps(0x09AC, 0x09CD, 0x09AF),
            "sombol" to cps(0x09B8, 0x09AE, 0x09CD, 0x09AC, 0x09B2),
            "podma" to cps(0x09AA, 0x09A6, 0x09CD, 0x09AE, 0x09BE),
            "brahmoN" to cps(0x09AC, 0x09CD, 0x09B0, 0x09BE, 0x09B9, 0x09CD, 0x09AE, 0x09A3),
            // reph and khanda ta
            "korrmo" to cps(0x0995, 0x09B0, 0x09CD, 0x09AE),
            "t``" to cps(0x09CE),
            // anusvara, chandrabindu, bisarga
            "bangla" to cps(0x09AC, 0x09BE, 0x0982, 0x09B2, 0x09BE),
            "ca^d" to cps(0x099A, 0x09BE, 0x0981, 0x09A6),
            "cha^d" to cps(0x099B, 0x09BE, 0x0981, 0x09A6),
            "du:kho" to cps(0x09A6, 0x09C1, 0x0983, 0x0996),
            // explicit hasanta separator
            "k,,a" to cps(0x0995, 0x09CD, 0x200C, 0x0986),
            "k,," to cps(0x0995, 0x09CD, 0x200C)
        )
        for ((latin, expected) in cases) assertUnicode(expected, Avro.convert(latin), latin)

        // The unjoined spelling drops viramas but keeps every letter
        assertUnicode(cps(0x0986, 0x09AE, 0x09B0, 0x09BE), Avro.convert("amra", join = false), "amra unjoined")
    }

    @Test fun escapingPreventsFalseConjunctsAndFalseKars() {
        val cases = listOf(
            "amra" to cps(0x0986, 0x09AE, 0x09CD, 0x09B0, 0x09BE),
            "am`ra" to cps(0x0986, 0x09AE, 0x09B0, 0x09BE),
            "eki" to cps(0x098F, 0x0995, 0x09BF),
            "ek`i" to cps(0x098F, 0x0995, 0x0987),
            "k`i" to cps(0x0995, 0x0987),
            "k`a" to cps(0x0995, 0x0986),
            "ag`lano" to cps(0x0986, 0x0997, 0x09B2, 0x09BE, 0x09A8),
            "du:`kho" to cps(0x09A6, 0x09C1, 0x003A, 0x0996),
            ":`" to cps(0x003A),
            "^`" to cps(0x005E),
            ".`" to cps(0x002E),
            "meye" to cps(0x09AE, 0x09C7, 0x09AF, 0x09BC, 0x09C7)
        )
        for ((latin, expected) in cases) assertUnicode(expected, Avro.convert(latin), latin)

        assertUnicode(cps(0x0986, 0x09AE, 0x09CD, 0x09B0, 0x09BE), Avro.alternatives("amra")[0], "joined alternative")
        assertUnicode(cps(0x0986, 0x09AE, 0x09B0, 0x09BE), Avro.alternatives("amra")[1], "unjoined alternative")
        assertUnicode(cps(0x0986, 0x09AE, 0x09B0, 0x09BE), WordSuggestions.avroBest("am`ra", bangla, model), "avroBest am`ra")
        assertUnicode(cps(0x098F, 0x0995, 0x0987), WordSuggestions.avroBest("ek`i", bangla, model), "avroBest ek`i")
        // Raw Avro gives আগলান; the bundled dictionary exception supplies the real word আগলানো
        assertUnicode(cps(0x0986, 0x0997, 0x09B2, 0x09BE, 0x09A8), Avro.convert("ag`lano"), "raw ag`lano")
        assertUnicode(cps(0x0986, 0x0997, 0x09B2, 0x09BE, 0x09A8, 0x09CB), WordSuggestions.avroBest("ag`lano", bangla, model), "avroBest ag`lano")
        // Without the escape the L joins; the dictionary exception is keyed to the escaped spelling only
        assertUnicode(cps(0x0986, 0x0997, 0x09CD, 0x09B2, 0x09BE, 0x09A8), Avro.convert("aglano"), "raw aglano")
        assertUnicode(cps(0x0986, 0x0997, 0x09CD, 0x09B2, 0x09BE, 0x09A8), WordSuggestions.avroBest("aglano", bangla, model), "aglano default")
    }

    @Test fun requiredPromptExamplesResolveToRealWords() {
        val cases = linkedMapOf(
            "okkhor" to cps(0x0985, 0x0995, 0x09CD, 0x09B7, 0x09B0),
            "onto" to cps(0x0985, 0x09A8, 0x09CD, 0x09A4),
            "biggo" to cps(0x09AC, 0x09BF, 0x099C, 0x09CD, 0x099E),
            "brahmoN" to cps(0x09AC, 0x09CD, 0x09B0, 0x09BE, 0x09B9, 0x09CD, 0x09AE, 0x09A3),
            "lokkhmi" to cps(0x09B2, 0x0995, 0x09CD, 0x09B7, 0x09CD, 0x09AE, 0x09C0),
            "sombol" to cps(0x09B8, 0x09AE, 0x09CD, 0x09AC, 0x09B2),
            "byakti" to cps(0x09AC, 0x09CD, 0x09AF, 0x0995, 0x09CD, 0x09A4, 0x09BF),
            "bybohar" to cps(0x09AC, 0x09CD, 0x09AF, 0x09AC, 0x09B9, 0x09BE, 0x09B0),
            "podma" to cps(0x09AA, 0x09A6, 0x09CD, 0x09AE, 0x09BE),
            "prosonno" to cps(0x09AA, 0x09CD, 0x09B0, 0x09B8, 0x09A8, 0x09CD, 0x09A8),
            "orrko" to cps(0x0985, 0x09B0, 0x09CD, 0x0995),
            "ag`lano" to cps(0x0986, 0x0997, 0x09B2, 0x09BE, 0x09A8, 0x09CB)
        )
        for ((latin, expected) in cases) {
            assertUnicode(expected, WordSuggestions.avroBest(latin, bangla, model), "$latin best")
            assertUnicode(expected, WordSuggestions.avro(latin, bangla, model).first(), "$latin first suggestion")
        }
    }

    @Test fun capitalsOnlyMatterForKeysAvroTreatsAsCaseSensitive() {
        assertEquals("kemon", Avro.fold("Kemon"))
        assertEquals("Taka", Avro.fold("Taka"))
        assertEquals("Sh", Avro.fold("SH"))
        assertEquals("Dhaka", Avro.fold("Dhaka"))
        assertUnicode(cps(0x0995, 0x09C7, 0x09AE, 0x09A8), Avro.convert("Kemon"), "Kemon")
        assertUnicode(cps(0x099F, 0x09BE, 0x0995, 0x09BE), Avro.convert("Taka"), "Taka")
        assertUnicode(cps(0x09B7), Avro.convert("Sh"), "Sh")
        assertUnicode(cps(0x09B6), Avro.convert("sh"), "sh")
        assertUnicode(cps(0x09A2, 0x09BE, 0x0995, 0x09BE), Avro.convert("Dhaka"), "Dhaka")
        assertUnicode(cps(0x09A7, 0x09BE, 0x0995, 0x09BE), Avro.convert("dhaka"), "dhaka raw")
        assertUnicode(cps(0x09A2, 0x09BE, 0x0995, 0x09BE), WordSuggestions.avroBest("dhaka", bangla, model), "dhaka dictionary")
    }

    // ===== Dictionary layer =====

    @Test fun offlineDictionaryPicksRealWordsAndKeepsAlternatives() {
        val picks = linkedMapOf(
            "ami" to cps(0x0986, 0x09AE, 0x09BF),
            "korchi" to cps(0x0995, 0x09B0, 0x099B, 0x09BF),
            "amra" to cps(0x0986, 0x09AE, 0x09B0, 0x09BE),
            "bhalo" to cps(0x09AD, 0x09BE, 0x09B2, 0x09CB),
            "bhalo," to cps(0x09AD, 0x09BE, 0x09B2, 0x09CB, 0x002C),
            "meye" to cps(0x09AE, 0x09C7, 0x09AF, 0x09BC, 0x09C7),
            "bondhu" to cps(0x09AC, 0x09A8, 0x09CD, 0x09A7, 0x09C1),
            "kemon" to cps(0x0995, 0x09C7, 0x09AE, 0x09A8),
            "hocche" to cps(0x09B9, 0x099A, 0x09CD, 0x099B, 0x09C7),
            "jacchi" to cps(0x09AF, 0x09BE, 0x099A, 0x09CD, 0x099B, 0x09BF),
            "porikkha" to cps(0x09AA, 0x09B0, 0x09C0, 0x0995, 0x09CD, 0x09B7, 0x09BE),
            "onchol" to cps(0x0985, 0x099E, 0x09CD, 0x099A, 0x09B2),
            "ainjibi" to cps(0x0986, 0x0987, 0x09A8, 0x099C, 0x09C0, 0x09AC, 0x09C0),
            "dhaka" to cps(0x09A2, 0x09BE, 0x0995, 0x09BE),
            "bangla" to cps(0x09AC, 0x09BE, 0x0982, 0x09B2, 0x09BE)
        )
        for ((latin, expected) in picks) assertUnicode(expected, WordSuggestions.avroBest(latin, bangla, model), latin)

        val ambiguous = WordSuggestions.avro("amra", bangla, model)
        assertEquals("আমরা", WordSuggestions.avro("amra", bangla, model).first())
        assertTrue("ambiguous amra must keep joined alternative: $ambiguous", cps(0x0986, 0x09AE, 0x09CD, 0x09B0, 0x09BE) in ambiguous)
        val porikkha = WordSuggestions.avro("porikkha", bangla, model)
        assertTrue("porikkha should offer raw spelling: $porikkha", cps(0x09AA, 0x09B0, 0x09BF, 0x0995, 0x09CD, 0x09B7, 0x09BE) in porikkha)
        val injibi = WordSuggestions.avro("ainjibi", bangla, model)
        assertTrue("ainjibi should offer raw spellings: $injibi", cps(0x0986, 0x0987, 0x099E, 0x09CD, 0x099C, 0x09BF, 0x09AC, 0x09BF) in injibi)
        assertTrue("ainjibi should offer unjoined raw spelling: $injibi", cps(0x0986, 0x0987, 0x099E, 0x099C, 0x09BF, 0x09AC, 0x09BF) in injibi)
    }

    @Test fun userChoicesAndCustomEntriesOverrideTheBundledList() {
        val mine = newModel()
        mine.choose(Avro.fold("Korchi"), cps(0x0995, 0x09B0, 0x09CD, 0x099A, 0x09BF))
        assertUnicode(cps(0x0995, 0x09B0, 0x09CD, 0x099A, 0x09BF), WordSuggestions.avroBest("Korchi", bangla, mine), "folded choice")
        assertUnicode(cps(0x0995, 0x09B0, 0x09CD, 0x099A, 0x09BF), WordSuggestions.avro("Korchi", bangla, mine).first(), "folded choice first")
        assertEquals("কর্চি", mine.choiceFor(Avro.fold("Korchi")))
        // Case matters for Avro keys, so a choice for "Sh" is not used for lowercase "sh"
        mine.choose("Sh", "ৎ")
        assertEquals("ৎ", WordSuggestions.avroBest("Sh", bangla, mine))
        assertUnicode(cps(0x09B6), WordSuggestions.avroBest("sh", bangla, mine), "lowercase sh not overridden by Sh")

        // Custom dictionary entry: a Latin key mapped to any Bangla spelling, loaded without changing the app lists
        val custom = newModel()
        custom.loadPack(sequenceOf("keyoraspecial\t-1\t${cps(0x0995, 0x09BF, 0x0987, 0x09B0, 0x09BE)}"))
        assertUnicode(cps(0x0995, 0x09BF, 0x0987, 0x09B0, 0x09BE), WordSuggestions.avroBest("keyoraspecial", bangla, custom), "custom spelling")
    }

    @Test fun banglaScriptIsNeverAutocorrectedOrPassedThroughEnglishFix() {
        for (text in listOf("আমি", "ভালো", "ক্ষ", "মেয়ে", cps(0x09AC, 0x09BE, 0x0982, 0x09B2, 0x09BE))) {
            assertNull("Bangla must not be autocorrected: $text", WordSuggestions.correction(text, english, model))
            assertNull("Bangla must not be autocorrected with bangla list: $text", WordSuggestions.correction(text, bangla, model))
        }
        // The English pipeline still fixes English typos
        assertEquals("tomorrow", WordSuggestions.correction("tommorow", english, model))
        // Direct Bangla characters pass through the Avro converter unchanged if ever handed to it
        assertUnicode(cps(0x0986, 0x09AE, 0x09BF), Avro.convert(cps(0x0986, 0x09AE, 0x09BF)), "direct Bangla unchanged")
    }

    // ===== Direct Bangla (Probhat) =====

    private val probhatText = File("src/main/assets/layouts/probhat.txt").readText()
    private val probhatRows = probhatText.lines().filter { it.isNotBlank() && !it.startsWith("#") }
        .map { line -> line.split('|').map { half -> half.trim().split(Regex("\\s+")) } }
    private val probhatPlain = probhatRows.map { it[0] }
    private val probhatShift = probhatRows.map { it[1] }
    private val probhatKeys = (probhatPlain + probhatShift).flatten().toSet()

    private fun assertProbhatCanType(target: String) {
        var i = 0
        while (i < target.length) {
            val key = probhatKeys.filter { target.startsWith(it, i) }.maxByOrNull { it.length }
                ?: throw AssertionError("Probhat lacks a key for ${hex(target.substring(i))} in ${hex(target)}")
            i += key.length
        }
    }

    @Test fun probhatDirectTypingKeepsLogicalUnicodeOrder() {
        assertEquals(listOf(11, 11, 9), probhatPlain.map { it.size })
        assertEquals(listOf(11, 11, 9), probhatShift.map { it.size })
        assertFalse(probhatText.contains('\u200C'))
        assertFalse(probhatText.contains('\u200D'))
        for (precomposed in listOf('\u09DC', '\u09DD', '\u09DF')) assertFalse("precomposed nukta in layout", probhatText.contains(precomposed))
        assertTrue(cps(0x09A1, 0x09BC) in probhatKeys)
        assertTrue(cps(0x09A2, 0x09BC) in probhatKeys)
        assertTrue(cps(0x09AF, 0x09BC) in probhatKeys)
        assertTrue(cps(0x0995, 0x09CD, 0x09B7) in probhatKeys)

        // Typing keys in order gives logical Unicode: consonant + hasanta + consonant, consonant + vowel sign
        val logical = linkedMapOf(
            listOf("ক", "্", "ষ") to cps(0x0995, 0x09CD, 0x09B7),
            listOf("স", "্", "ক") to cps(0x09B8, 0x09CD, 0x0995),
            listOf("ন", "্", "ত") to cps(0x09A8, 0x09CD, 0x09A4),
            listOf("ক", "ি") to cps(0x0995, 0x09BF),
            listOf("ক", "ে") to cps(0x0995, 0x09C7),
            listOf("ক", "ো") to cps(0x0995, 0x09CB),
            listOf("ক", "্", "ষ", "্", "ম", "ী") to cps(0x0995, 0x09CD, 0x09B7, 0x09CD, 0x09AE, 0x09C0)
        )
        for ((keys, expected) in logical) {
            for (key in keys) assertTrue("Probhat key $key missing", key in probhatKeys)
            assertUnicode(expected, keys.joinToString(""), "direct ${keys.joinToString("")}")
        }

        for (word in listOf(
            cps(0x0985, 0x0995, 0x09CD, 0x09B7, 0x09B0),
            cps(0x09B2, 0x0995, 0x09CD, 0x09B7, 0x09CD, 0x09AE, 0x09C0),
            cps(0x09AE, 0x09C7, 0x09AF, 0x09BC, 0x09C7),
            cps(0x0986, 0x0997, 0x09B2, 0x09BE, 0x09A8, 0x09CB),
            cps(0x09AC, 0x09BE, 0x0982, 0x09B2, 0x09BE),
            cps(0x09AC, 0x09CD, 0x09B0, 0x09BE, 0x09B9, 0x09CD, 0x09AE, 0x09A3),
            cps(0x09A6, 0x09C1, 0x0983, 0x0996),
            cps(0x099A, 0x09BE, 0x0981, 0x09A6),
            cps(0x0995, 0x09B0, 0x09CD, 0x09AE),
            cps(0x09CE)
        )) assertProbhatCanType(word)
    }

    // ===== Editing, backspace, cursor and selection =====

    @Test fun backspaceRemovesWholeBanglaClustersAndEmoji() {
        val clusters = listOf(
            cps(0x0995, 0x09CD, 0x09B7) to 3,       // ক্ষ
            cps(0x0995, 0x09BF) to 2,               // কি
            cps(0x09AF, 0x09BC) to 2,               // য়
            cps(0x09AC, 0x09BE, 0x0982, 0x09B2, 0x09BE) to 2, // বাংলা → লা
            "👨‍👩‍👧" to "👨‍👩‍👧".length,
            "👍🏽" to 4,
            "🇧🇩" to 4,
            "❤️" to 2,
            "1️⃣" to 3
        )
        for ((cluster, expected) in clusters) {
            assertEquals("cluster $cluster", expected, TextRules.lastGraphemeLength("আ" + cluster))
        }
        assertEquals(0, TextRules.lastGraphemeLength(""))

        var s = cps(0x0995, 0x09BF, 0x09AE, 0x09BF) // কিমি
        assertEquals(cps(0x0995, 0x09BF), s.dropLast(TextRules.lastGraphemeLength(s))) // remove মি
        s = s.dropLast(TextRules.lastGraphemeLength(s))
        assertEquals("", s.dropLast(TextRules.lastGraphemeLength(s))) // remove কি

        // A conjunct is kept together while the letter after it is its own cluster
        s = cps(0x0995, 0x09CD, 0x09B7, 0x09AE) // ক্ষম
        assertEquals(cps(0x0995, 0x09CD, 0x09B7), s.dropLast(TextRules.lastGraphemeLength(s))) // remove ম
        s = s.dropLast(TextRules.lastGraphemeLength(s))
        assertEquals("", s.dropLast(TextRules.lastGraphemeLength(s))) // remove ক্ষ whole
    }

    @Test fun cursorMovementAndSelectionStopOnGraphemeBoundaries() {
        val kimi = cps(0x0995, 0x09BF, 0x09AE, 0x09BF)
        assertEquals(0, TextRules.floorGraphemeBoundary(kimi, 1))
        assertEquals(2, TextRules.floorGraphemeBoundary(kimi, 2))
        assertEquals(2, TextRules.floorGraphemeBoundary(kimi, 3))
        assertEquals(2, TextRules.ceilGraphemeBoundary(kimi, 1))
        assertEquals(4, TextRules.ceilGraphemeBoundary(kimi, 3))
        assertEquals(2, TextRules.moveCursor(kimi, 4, -1))
        assertEquals(0, TextRules.moveCursor(kimi, 2, -1))
        assertEquals(2, TextRules.moveCursor(kimi, 0, 1))
        assertEquals(4, TextRules.moveCursor(kimi, 2, 1))

        val withEmoji = "a👨‍👩‍👧b"
        val emojiEnd = 1 + "👨‍👩‍👧".length
        assertEquals(1, TextRules.moveCursor(withEmoji, 0, 1))
        assertEquals(emojiEnd, TextRules.moveCursor(withEmoji, 1, 1))
        assertEquals(1, TextRules.moveCursor(withEmoji, emojiEnd, -1))
        assertEquals(withEmoji.length, TextRules.moveCursor(withEmoji, emojiEnd, 1))
        assertEquals(withEmoji.length, TextRules.moveCursor(withEmoji, withEmoji.length, 5))
        assertEquals(0, TextRules.moveCursor(withEmoji, withEmoji.length, -5))
        assertEquals(withEmoji.length, TextRules.moveCursor(withEmoji, 0, 5))
        for (at in 1 until emojiEnd) assertEquals(1, TextRules.floorGraphemeBoundary(withEmoji, at))

        // Word selection helpers keep Bangla conjuncts and signs attached to their word
        val words = "আমি ক্ষ " // indices: আমি 0..3, space 3, ক্ষ 4..7, space 7
        assertEquals(4, TextRules.wordLeft(words, 5))
        assertEquals(4, TextRules.wordLeft(words, words.length))
        assertEquals(3, TextRules.wordRight(words, 0))
        assertEquals(7, TextRules.wordRight(words, 4))
        assertEquals(4 until 7, TextRules.wordAt(words, 5))
        assertTrue(TextRules.wordAt(words, 5)!!.let { words.substring(it) } == "ক্ষ")
        assertNull(TextRules.wordAt("a  b", 2))
    }

    // ===== Complete typing simulation =====

    /** Mirrors KeyoraImeService's Banglish word boundary, composing and Dari/digit rules without Android. */
    private fun simulateAvro(input: String): String {
        val out = StringBuilder()
        val buf = StringBuilder()
        fun finish() {
            if (buf.isNotEmpty()) {
                out.append(WordSuggestions.avroBest(buf.toString(), bangla, model))
                buf.clear()
            }
        }
        for (ch in input) {
            val key = ch.toString()
            if (Avro.isWordKey(key)) {
                buf.append(ch)
            } else {
                finish()
                if (ch == '.' && out.lastOrNull()?.isDigit() != true) out.append('\u0964') else out.append(ch)
            }
        }
        finish()
        return out.toString()
    }

    @Test fun avroWordKeysBoundariesPunctuationAndNumberSequences() {
        for (key in listOf("a", "Z", "0", "ক", "^", "`", ",", ":", "\$")) assertTrue(key, Avro.isWordKey(key))
        for (key in listOf(" ", ".", "?", "!", ";", "\n", "😀", "ab", "")) assertFalse(key, Avro.isWordKey(key))

        assertUnicode(cps(0x09E6, 0x09E7, 0x09E8, 0x09E9, 0x09EA, 0x09EB, 0x09EC, 0x09ED, 0x09EE, 0x09EF), Avro.convert("0123456789"), "digits")
        assertUnicode(cps(0x09E8, 0x09E6, 0x09E8, 0x09EC), Avro.convert("2026"), "2026")
        assertUnicode(cps(0x0986, 0x09AE, 0x09BF, 0x0964), Avro.convert("ami."), "ami dari")
        assertUnicode(cps(0x0964, 0x0964), Avro.convert(".."), "double dari")
        assertUnicode(cps(0x002E, 0x002E, 0x002E), Avro.convert("..."), "ellipsis")
        assertUnicode(cps(0x09F3), Avro.convert("\$"), "taka sign")

        // Full word-boundary simulation: composition commits on space/punctuation, digits stay Bangla numerals
        val sentence = "amra aj school jabo, tumi kemon acho?"
        val expectedSentence = listOf(
            cps(0x0986, 0x09AE, 0x09B0, 0x09BE), cps(0x0020),
            cps(0x0986, 0x099C), cps(0x0020),
            cps(0x09B8, 0x09CD, 0x0995, 0x09C1, 0x09B2), cps(0x0020),
            cps(0x09AF, 0x09BE, 0x09AC, 0x09CB), cps(0x002C), cps(0x0020),
            cps(0x09A4, 0x09C1, 0x09AE, 0x09BF), cps(0x0020),
            cps(0x0995, 0x09C7, 0x09AE, 0x09A8), cps(0x0020),
            cps(0x0986, 0x099B, 0x09CB), cps(0x003F)
        ).joinToString("")
        assertUnicode(expectedSentence, simulateAvro(sentence), sentence)

        val sentence2 = "ag`lano ek`i am`ra du:kho bhalo, 1.5"
        val expected2 = listOf(
            cps(0x0986, 0x0997, 0x09B2, 0x09BE, 0x09A8, 0x09CB), cps(0x0020),
            cps(0x098F, 0x0995, 0x0987), cps(0x0020),
            cps(0x0986, 0x09AE, 0x09B0, 0x09BE), cps(0x0020),
            cps(0x09A6, 0x09C1, 0x0983, 0x0996), cps(0x0020),
            cps(0x09AD, 0x09BE, 0x09B2, 0x09CB), cps(0x002C), cps(0x0020),
            cps(0x09E7, 0x002E, 0x09EB)
        ).joinToString("")
        assertUnicode(expected2, simulateAvro(sentence2), sentence2)

        // A dot after a letter becomes Dari; after a digit it stays a dot so decimals like 1.5 are never broken
        assertUnicode(cps(0x0986, 0x09AE, 0x09BF, 0x0964, 0x0020, 0x09A4, 0x09C1, 0x09AE, 0x09BF), simulateAvro("ami. tumi"), "dari and space")
        assertUnicode(cps(0x09E7, 0x002E, 0x09EB), simulateAvro("1.5"), "decimal")
        assertUnicode(cps(0x0986, 0x09AE, 0x09BF, 0x0020, 0x09E8, 0x09E6, 0x09E8, 0x09EC, 0x002E), simulateAvro("ami 2026."), "dot after number")
        assertUnicode(cps(0x0986, 0x09AE, 0x09BF, 0x0964, 0x0020, 0x09E8, 0x09E6, 0x09E8, 0x09EC), simulateAvro("ami. 2026"), "dari before number")
        assertUnicode(cps(0x0995, 0x09CD, 0x200C, 0x0986), simulateAvro("k,,a"), "hasanta composition")
        assertUnicode(cps(0x09A6, 0x09C1, 0x0983, 0x0996, 0x0020, 0x0986, 0x09B0, 0x0020, 0x09A6, 0x09C1, 0x003A, 0x0996), simulateAvro("du:kho ar du:`kho"), "bisarga and escaped colon")
    }

    @Test fun urlsEmailsAndNonWordFieldsStayLatin() {
        // Triggers that switch a Banglish word to raw Latin: name@, http:, https:, mailto:, www.
        for ((latin, next) in listOf(
            "name" to '@', "ami.dev+tag" to '@', "http" to ':', "https" to ':', "HTTP" to ':',
            "mailto" to ':', "www" to '.', "WWW" to '.'
        )) assertTrue("$latin$next", Avro.startsRawToken(latin, next))

        for ((latin, next) in listOf(
            "" to '@', "bad space" to '@', "a^b" to '@', "du" to ':', "http" to '.', "www" to ':',
            "name" to ':', "wwwx" to '.', "@" to ':', "http" to '/', "www" to ':'
        )) assertFalse("$latin$next", Avro.startsRawToken(latin, next))

        // Email and web address input types are never smart/Avro fields; they type Latin from the keyboard.
        assertFalse(KeyoraImeService.takesWords(android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
        assertFalse(KeyoraImeService.takesWords(android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS))
        assertFalse(KeyoraImeService.takesWords(android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI))
        assertTrue(KeyoraImeService.takesWords(android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_NORMAL))

        // The service keeps a raw Latin token through URL/email symbols and only ends it on whitespace.
        val service = File("src/main/java/com/keyora/ime/KeyoraImeService.kt").readText()
        assertTrue(service.contains("Avro.startsRawToken(avroBuf, text[0])"))
        assertTrue(service.contains("abandonAvroToLatin(raw)"))
        assertTrue(service.contains("raw -> ic.commitText(text, 1)"))
        assertTrue(service.contains("if (rawToken != null) return view.setStrip(Strip.Tools)"))
    }

    @Test fun mobileBacktickEscapeIsReachableAndDocumentedOffline() {
        // The backtick lives on the second symbol page and in the hold-'-popup, and the Writing help card opens
        // the offline guide from the existing settings help section.
        val keyboard = File("src/main/java/com/keyora/ime/ui/KeyoraKeyboardView.kt").readText()
        val symbols = Regex("val SYMBOLS_2 = listOf\\(([^\\n]+)").find(keyboard)?.groupValues?.get(1).orEmpty()
        assertTrue("SYMBOLS_2 must include backtick", symbols.contains("`"))
        val hold = Regex("\"'\" to \"([^\\n]+)").find(keyboard)?.groupValues?.get(1).orEmpty()
        assertTrue("hold-' popup must include backtick", hold.contains("`"))
        val settings = File("src/main/java/com/keyora/ime/settings/KeyoraSettingsActivity.kt").readText()
        assertTrue(settings.contains("addView(actionRow(\"Avro typing guide\""))
        assertTrue(settings.contains("private fun showAvroGuide()"))
        assertTrue(settings.contains("ek`i"))
        assertTrue(settings.contains("More symbols"))
    }
}
