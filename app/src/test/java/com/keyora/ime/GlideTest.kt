package com.keyora.ime

import com.keyora.ime.features.Dictionary
import com.keyora.ime.features.GlideDecoder
import com.keyora.ime.features.GlideDecoder.Pt
import com.keyora.ime.features.UserModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

class GlideTest {
    private val words = Dictionary(File("src/main/assets/words.txt").bufferedReader())
    private val kw = 100f

    /** QWERTY key centres, rows offset like a phone keyboard. */
    private val keys: Map<Char, Pt> = buildMap {
        listOf("qwertyuiop" to 0f, "asdfghjkl" to 0.5f, "zxcvbnm" to 1.5f).forEachIndexed { row, (letters, offset) ->
            letters.forEachIndexed { i, c -> put(c, Pt((i + offset + 0.5f) * kw, (row + 0.5f) * kw * 1.3f)) }
        }
    }

    /** A sloppy finger: passes each key off-centre, with points in between. */
    private fun swipe(word: String, wobble: Float = 0.3f, seed: Int = 1): List<Pt> {
        val r = Random(seed)
        val stops = word.map { keys.getValue(it) }.map { Pt(it.x + (r.nextFloat() - 0.5f) * kw * wobble * 2, it.y + (r.nextFloat() - 0.5f) * kw * wobble * 2) }
        return stops.zipWithNext().flatMap { (a, b) -> (0 until 8).map { t -> Pt(a.x + (b.x - a.x) * t / 8f, a.y + (b.y - a.y) * t / 8f) } } + stops.last()
    }

    private fun decode(path: List<Pt>, model: UserModel? = null) =
        GlideDecoder.decode(path, keys, kw, { c -> words.wordsStartingWith(c) + model?.glideWords(c).orEmpty() })

    @Test fun findsCommonWords() {
        for (w in listOf("hello", "the", "keyboard", "thanks", "you", "good", "morning", "people", "where")) {
            assertEquals(w, decode(swipe(w)).firstOrNull()?.lowercase())
        }
    }

    @Test fun offersAlternatives() {
        assertTrue(decode(swipe("tied")).size > 1)
    }

    @Test fun rareBanglishSpellingsDontBeatEnglish() {
        val m = UserModel(null).apply {
            loadPack(File("src/main/assets/banglish.txt").readLines().asSequence())
            loadPack(File("src/main/assets/romanized.txt").readLines().asSequence())
        }
        for (w in listOf("hello", "good", "keyboard", "thanks")) assertEquals(w, decode(swipe(w), m).first().lowercase())
        for (w in listOf("kemon", "ami")) assertEquals(w, decode(swipe(w), m).first().lowercase())
    }

    @Test fun glidesBanglishAndOwnWords() {
        val m = UserModel(null).apply { loadPack(File("src/main/assets/banglish.txt").readLines().asSequence()) }
        assertEquals("kemon", decode(swipe("kemon"), m).first())
        repeat(4) { m.record(null, "shuvo") }
        assertEquals("shuvo", decode(swipe("shuvo"), m).first())
    }
}
