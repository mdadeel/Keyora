package com.keyora.ime

import com.keyora.ime.data.WordLists
import com.keyora.ime.features.Dictionary
import com.keyora.ime.features.Languages
import com.keyora.ime.features.Letters
import com.keyora.ime.features.WordSuggestions
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * How good the suggestions are, for someone Keyora knows nothing about yet, on sentences that tools/build_langs.py
 * kept out of the lists (build/sources/held). Without those files it is skipped.
 */
class SuggestionQualityTest {
    private val assets = File("src/main/assets")
    private val held = File("../build/sources/held")
    private val all = Languages.read(File(assets, "languages.txt").readLines().asSequence())

    private class Score(val next: Double, val saved: Double, val harmed: Double)

    private fun score(code: String): Score {
        val bn = code == "bn"
        val dictionary = when (code) {
            "en", "bn" -> Dictionary(File(assets, if (bn) "bangla.txt" else "words.txt").bufferedReader(), language = code)
            else -> Dictionary(WordLists.read(File("../languages/$code.txt.gz")), language = code)
        }
        val next = if (code == "en" || bn) File(assets, "next.txt").bufferedReader().useLines(WordSuggestions::readNext) else dictionary.next
        val starters = all.firstOrNull { it.code == code }?.starters ?: if (bn) WordSuggestions.banglaStarters else null
        fun offered(before: String) = WordSuggestions.suggest(
            before, dictionary.takeIf { !bn }, next = next, bangla = dictionary.takeIf { bn }, starters = starters
        ).words.take(3).map { Letters.lower(it) }
        var words = 0; var hits = 0; var letters = 0; var taps = 0; var harmed = 0
        for (sentence in File(held, "$code.txt").readLines().take(SENTENCES)) {
            var before = ""
            for (word in WORD.findAll(sentence).map { it.value }) {
                val wanted = Letters.lower(word)
                words++
                letters += word.length + 1
                val at = if (before.isNotEmpty() && wanted in offered(before)) 0 else (1..word.length).firstOrNull { wanted in offered(before + word.take(it)) && it < word.length }
                if (at == 0) hits++
                taps += if (at == null) word.length + 1 else at + 1
                if (!bn) WordSuggestions.correction(before + word, dictionary, null, next = next)?.let { if (Letters.lower(it) != wanted) harmed++ }
                before += "$word "
            }
        }
        return Score(100.0 * hits / words, 100.0 * (letters - taps) / letters, 1000.0 * harmed / words)
    }

    @Test fun suggestionsAreGoodEnough() {
        assumeTrue(held.exists())
        val scores = LANGUAGES.parallelStream().map { it to score(it) }.toList()
        for ((code, s) in scores) println("QUALITY %s: next word in top 3 %.1f%%, letters saved %.1f%%, wrongly corrected %.1f per 1000".format(code, s.next, s.saved, s.harmed))
        for ((code, s) in scores) {
            val (next, saved, harmed) = FLOOR.getValue(code)
            assertTrue("$code: next word ${s.next}", s.next >= next)
            assertTrue("$code: letters saved ${s.saved}", s.saved >= saved)
            assertTrue("$code: wrongly corrected ${s.harmed}", s.harmed <= harmed)
        }
    }

    private companion object {
        const val SENTENCES = 300
        val WORD = Regex("[\\p{L}\\p{M}'\\u200C\\u200D]+")
        val LANGUAGES = listOf("bn", "ar", "es", "pt-BR", "ru", "en")
        /** Next word, letters saved, wrongly corrected: what a change must not fall behind. AutocorrectQualityTest counts the last on more text. */
        val FLOOR = mapOf(
            "bn" to Triple(19.0, 41.5, 0.1), "ar" to Triple(13.5, 28.0, 6.2), "es" to Triple(20.0, 40.0, 0.8),
            "pt-BR" to Triple(19.0, 40.0, 1.5), "ru" to Triple(15.0, 36.0, 2.3), "en" to Triple(20.5, 39.0, 2.6)
        )
    }
}
