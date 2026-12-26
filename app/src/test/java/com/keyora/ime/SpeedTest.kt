package com.keyora.ime

import com.keyora.ime.features.Dictionary
import com.keyora.ime.features.GlideDecoder
import com.keyora.ime.features.GlideDecoder.Pt
import com.keyora.ime.features.UserModel
import com.keyora.ime.features.WordSuggestions
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/**
 * Per-keystroke cost of the word engines for a heavy user (20 000 learned words). A phone is several times slower
 * than this JVM, so the budgets are tight: a keystroke should leave room in a 16 ms frame.
 */
class SpeedTest {
    private val dictionary = Dictionary(File("src/main/assets/words.txt").bufferedReader())

    private fun heavyUser(): UserModel {
        val model = UserModel(null)
        for (list in listOf("banglish", "romanized")) model.loadPack(File("src/main/assets/$list.txt").readLines().asSequence())
        val r = Random(7)
        val letters = "abcdefghijklmnopqrstuvwxyz"
        var prev: String? = null
        repeat(20_000) {
            val w = (1..r.nextInt(3, 9)).map { letters[r.nextInt(26)] }.joinToString("")
            model.record(prev, w, r.nextInt(1, 6))
            prev = w
        }
        return model
    }

    private inline fun microsPer(times: Int, block: () -> Unit): Double {
        repeat(times / 4) { block() } // warm up the JIT
        val start = System.nanoTime()
        repeat(times) { block() }
        return (System.nanoTime() - start) / 1000.0 / times
    }

    @Test fun typingASentence() {
        val model = heavyUser()
        val sentence = "ami kal office jabo but the meeting is tomorrow morning"
        val prefixes = sentence.indices.map { sentence.substring(0, it + 1) }
        val suggest = microsPer(20) { prefixes.forEach { WordSuggestions.suggest(it, dictionary, model) } } / prefixes.size
        val correct = microsPer(20) { prefixes.forEach { WordSuggestions.correction(it, dictionary, model) } } / prefixes.size
        println("per key: suggest %.0f µs, correction %.0f µs".format(suggest, correct))
        assertTrue("suggestions take $suggest µs a key", suggest < 1500)
        assertTrue("correction takes $correct µs a key", correct < 1500)
    }

    @Test fun typingBanglaTheAvroWay() {
        val model = heavyUser()
        val bangla = Dictionary(File("src/main/assets/bangla.txt").bufferedReader())
        val prefixes = listOf("bangladesher", "korchilam", "bhalobasha").flatMap { w -> w.indices.map { w.substring(0, it + 1) } }
        val micros = microsPer(40) { prefixes.forEach { WordSuggestions.avro(it, bangla, model) } } / prefixes.size
        println("avro per key %.0f µs".format(micros))
        assertTrue("Avro takes $micros µs a key", micros < 1500)
    }

    @Test fun swipeDecoding() {
        val model = heavyUser()
        val kw = 100f
        val keys = buildMap {
            listOf("qwertyuiop" to 0f, "asdfghjkl" to 0.5f, "zxcvbnm" to 1.5f).forEachIndexed { row, (letters, offset) ->
                letters.forEachIndexed { i, c -> put(c, Pt((i + offset + 0.5f) * kw, (row + 0.5f) * kw * 1.3f)) }
            }
        }
        val stops = "keyboard".map { keys.getValue(it) }
        val path = stops.zipWithNext().flatMap { (a, b) -> (0 until 8).map { t -> Pt(a.x + (b.x - a.x) * t / 8f, a.y + (b.y - a.y) * t / 8f) } } + stops.last()
        val micros = microsPer(20) {
            GlideDecoder.decode(path, keys, kw, { c -> dictionary.wordsStartingWith(c) + model.glideWords(c) })
        }
        println("swipe decode %.0f µs".format(micros))
        assertTrue("a swipe takes $micros µs", micros < 60_000)
    }
}
