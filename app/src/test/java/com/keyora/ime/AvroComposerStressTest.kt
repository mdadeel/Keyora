package com.keyora.ime

import android.view.inputmethod.InputConnection
import com.keyora.ime.features.Avro
import com.keyora.ime.features.AvroComposer
import java.lang.reflect.Proxy
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

/** Random Banglish typing against a text box that ends, clears and moves the word being composed as apps do. */
class AvroComposerStressTest {
    /** A text box: its text, cursor and composing span, driven through the few calls the composer makes. */
    private class Box {
        val text = StringBuilder()
        var cursor = 0
        var span = -1 to -1

        private fun put(new: String, composing: Boolean) {
            val (from, to) = if (span.first >= 0) span else cursor to cursor
            text.replace(from, to, new)
            cursor = from + new.length
            span = if (composing && new.isNotEmpty()) from to cursor else -1 to -1
        }

        val connection = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(InputConnection::class.java)) { _, method, args ->
            when (method.name) {
                "getTextBeforeCursor" -> text.substring(maxOf(0, cursor - args[0] as Int), cursor)
                "setComposingText" -> { put(args[0].toString(), true); true }
                "commitText" -> { put(args[0].toString(), false); true }
                "finishComposingText" -> { span = -1 to -1; true }
                "deleteSurroundingText" -> { 
                    // As Android does: it skips the text being composed
                    val end = if (span.first >= 0) span.first else cursor
                    val n = minOf(end, args[0] as Int)
                    text.delete(end - n, end)
                    cursor -= n
                    if (span.first >= 0) span = span.first - n to span.second - n
                    true
                }
                "beginBatchEdit", "endBatchEdit" -> true
                else -> error("unexpected ${method.name}")
            }
        } as InputConnection
    }

    @Test fun textAroundTheWordIsNeverHarmed() {
        repeat(3000) { seed ->
            val r = Random(seed)
            val box = Box()
            val avro = AvroComposer({ box.connection }, Avro::convert)
            // What must be in the box besides the word being composed
            var kept = ""
            val steps = StringBuilder()
            fun tell() = avro.onSelection(box.cursor, box.cursor, box.span.first, box.span.second)
            repeat(40) {
                val step = r.nextInt(20)
                steps.append(step).append(' ')
                when (step) {
                    in 0..11 -> avro.type("abikhmnorstu"[r.nextInt(12)].toString()) { false }
                    12, 13 -> if (avro.active) avro.backspace()
                    14, 15 -> {
                        kept += avro.shown
                        avro.finish()
                        box.connection.commitText(" ", 1)
                        kept += " "
                    }
                    16 -> if (avro.active) { avro.replaceWith("আমি"); kept += "আমি " }
                    17 -> if (avro.active) avro.cancel()
                    // The app ends the composition but leaves the text
                    18 -> box.span = -1 to -1
                    // The app empties its box, as a chat does after Send
                    else -> { box.text.clear(); box.cursor = 0; box.span = -1 to -1; kept = "" }
                }
                if (r.nextBoolean() || step >= 18) tell()
                assertEquals("seed $seed, steps $steps", kept + avro.shown, box.text.toString())
            }
        }
    }

    @Test fun addressesStayLatin() {
        val box = Box()
        val avro = AvroComposer({ box.connection }, Avro::convert)
        "me@".forEach { avro.type(it.toString()) { false } }
        assertEquals("me@", box.text.toString())
        assertEquals("me@", avro.rawToken)
    }
}
