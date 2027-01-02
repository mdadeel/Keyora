package com.keyora.ime

import com.keyora.ime.data.WordLists
import com.keyora.ime.features.Dictionary
import com.keyora.ime.features.Language
import com.keyora.ime.features.Languages
import com.keyora.ime.features.Letters
import com.keyora.ime.features.WordSuggestions
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/**
 * What autocorrect does to slips of the finger and to text that was right, in every language that has it, on sentences
 * that tools/build_langs.py kept out of the lists (build/sources/held). Without those files it is skipped.
 */
class AutocorrectQualityTest {
    private val assets = File("src/main/assets")
    private val held = File("../build/sources/held")
    private val all = Languages.read(File(assets, "languages.txt").readLines().asSequence())

    private class Score(val fixed: Double, val wrong: Double, val harmed: Double)

    private fun rows(l: Language?): List<List<String>> =
        if (l == null || l.layout == "qwerty") listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").map { it.map(Char::toString) }
        else File(assets, "layouts/${l.layout}.txt").readLines().filterNot { it.startsWith("#") || it.isBlank() }.map { it.split('|')[0].trim().split(' ') }

    private fun slip(word: String, keys: List<List<String>>, random: Random): String {
        val i = random.nextInt(word.length)
        fun beside(c: Char): String {
            val row = keys.firstOrNull { c.toString() in it } ?: return c.toString()
            val x = row.indexOf(c.toString())
            return listOfNotNull(row.getOrNull(x - 1), row.getOrNull(x + 1)).filter { it.length == 1 && it[0].isLetter() }.randomOrNull(random) ?: c.toString()
        }
        return when (random.nextInt(10)) {
            in 0..3 -> word.replaceRange(i, i + 1, beside(word[i]))
            in 4..5 -> word.removeRange(i, i + 1)
            6 -> word.replaceRange(i, i + 1, "${word[i]}${word[i]}")
            7 -> word.replaceRange(i, i + 1, word[i] + beside(word[i]))
            else -> if (i + 1 < word.length) word.replaceRange(i, i + 2, "${word[i + 1]}${word[i]}") else word.dropLast(2) + word.takeLast(2).reversed()
        }
    }

    private fun score(code: String): Score {
        val language = all.firstOrNull { it.code == code }
        val keys = rows(language)
        val d = if (language == null) Dictionary(File(assets, "words.txt").bufferedReader())
        else Dictionary(WordLists.read(File("../languages/$code.txt.gz")), language = code, keys = keys.takeIf { !language.latin })
        val next = if (language == null) File(assets, "next.txt").bufferedReader().useLines(WordSuggestions::readNext) else d.next
        fun low(s: String) = Letters.lower(s, code == "tr")
        val random = Random(7)
        var words = 0; var harmed = 0; var slips = 0; var fixed = 0; var wrong = 0
        for (sentence in File(held, "$code.txt").readLines().take(SENTENCES)) {
            var before = ""
            for (word in WORD.findAll(sentence).map { it.value }) {
                words++
                val now = WordSuggestions.correction(before + word, d, null, gentle = true, next = next)
                if (now != null && low(now) != low(word)) harmed++
                if (words % 4 == 0 && word.length > 2 && d.isKnown(word)) {
                    val typed = slip(low(word), keys, random)
                    if (!d.isKnown(typed)) {
                        slips++
                        when (WordSuggestions.correction(before + typed, d, null, gentle = true, next = next)?.let(::low)) { null -> Unit; low(word) -> fixed++; else -> wrong++ }
                    }
                }
                before += "$word "
            }
        }
        return Score(100.0 * fixed / slips, 100.0 * wrong / slips, 1000.0 * harmed / words)
    }

    @Test fun slipsAreFixedAndRightWordsStay() {
        assumeTrue(held.exists())
        val scores = FLOOR.keys.filter { File(held, "$it.txt").exists() }.parallelStream().map { it to score(it) }.toList()
        for ((code, s) in scores) println("AUTOCORRECT %s: %.1f%% of slips fixed, %.1f%% turned into another word, right words changed %.2f per 1000".format(code, s.fixed, s.wrong, s.harmed))
        for ((code, s) in scores) {
            val (fixed, wrong, harmed) = FLOOR.getValue(code)
            assertTrue("$code: fixed ${s.fixed}", s.fixed >= fixed)
            assertTrue("$code: turned into another word ${s.wrong}", s.wrong <= wrong)
            assertTrue("$code: right words changed ${s.harmed}", s.harmed <= harmed)
        }
    }

    private companion object {
        const val SENTENCES = 1000
        /** Slips fixed, slips turned into another word, right words changed: what a change must not fall behind. */
        val FLOOR = mapOf(
            "en" to Triple(79.0, 12.0, 1.4), "es" to Triple(66.0, 5.0, 1.0), "pt-BR" to Triple(70.5, 4.5, 0.7), "ru" to Triple(64.5, 4.0, 1.0),
            "fr" to Triple(60.0, 6.5, 1.8), "de" to Triple(64.0, 6.0, 1.5), "it" to Triple(65.0, 5.5, 1.7), "tr" to Triple(63.0, 5.5, 2.0),
            "pl" to Triple(60.0, 5.0, 2.5), "id" to Triple(75.0, 4.0, 1.2), "uk" to Triple(60.0, 4.0, 4.0)
        )
        val WORD = Regex("[\\p{L}\\p{M}'\\u200C\\u200D]+")
    }
}
