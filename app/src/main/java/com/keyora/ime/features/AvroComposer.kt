package com.keyora.ime.features

import android.view.inputmethod.InputConnection

/**
 * Banglish: Latin letters typed one by one, shown in the text box as the বাংলা word they spell until the word ends.
 * It keeps its own view of what it put there, because apps clear, move and replace a composing word as they like.
 */
internal class AvroComposer(private val connection: () -> InputConnection?, private val best: (String) -> String) {
    /** The Latin letters of the word being composed. */
    var letters = ""
        private set
    /** The Bangla text last put in the field for [letters]. */
    var shown = ""
        private set
    /** A URL or email token typed in Banglish: kept in Latin letters until the next whitespace. */
    var rawToken: String? = null
    /** True after setComposingText and before we finish the composition. */
    private var composing = false
    /** True only while the app's selection callback confirms our composing span covers [shown]. */
    private var spanActive = false
    /** The app says the composition is over though the word is still there; composing on would add it a second time. */
    private var ended = false
    /** Guards our own InputConnection edits from being read as a tap or move elsewhere. */
    var updating = false
        private set

    val active: Boolean get() = letters.isNotEmpty()

    /** A finished word and the text before it. */
    class Finished(val before: String, val word: String)
    /** What a pick from the strip replaced: the letters typed for it and the text before it. */
    class Replaced(val letters: String, val before: String)

    fun reset() {
        letters = ""
        shown = ""
        composing = false
        spanActive = false
        ended = false
        rawToken = null
    }

    private fun before(n: Int): String = connection()?.getTextBeforeCursor(n, 0)?.toString().orEmpty()
    private fun intact(): Boolean = shown.isNotEmpty() && before(shown.length + 64).endsWith(shown)

    inline fun <T> whileUpdating(block: () -> T): T {
        val previous = updating
        updating = true
        try {
            return block()
        } finally {
            updating = previous
        }
    }

    private inline fun edit(block: (InputConnection) -> Unit) {
        val ic = connection() ?: return
        whileUpdating {
            ic.beginBatchEdit()
            try {
                block(ic)
            } finally {
                ic.endBatchEdit()
            }
        }
    }

    /** Takes [length] letters of ours out. Deleting skips text being composed, so that has to end first. */
    private fun erase(ic: InputConnection, length: Int) {
        ic.finishComposingText()
        ic.deleteSurroundingText(length, 0)
    }

    /** Types [text] into the word, or starts one. False when it isn't part of a word: end it with [finish] first. */
    fun type(text: String, hasSelection: () -> Boolean): Boolean {
        if (text.length == 1 && letters.isNotEmpty() && Avro.startsRawToken(letters, text[0])) {
            val raw = letters + text
            abandonToLatin(raw)
            rawToken = raw
            return true
        }
        if (!Avro.isWordKey(text)) return false
        // A selection is replaced by the new word; a composition the app cleared or replaced is dropped
        if (hasSelection()) replaceSelection() else dropIfReplaced()
        letters += text
        show()
        return true
    }

    /** Deletes the selected text, ending the composition. */
    fun replaceSelection() {
        val was = composing
        reset()
        val ic = connection() ?: return
        whileUpdating {
            if (was) ic.finishComposingText()
            ic.commitText("", 1)
        }
    }

    /** Forgets the word when the app took it out of the field. */
    fun dropIfReplaced() {
        if (!composing && letters.isNotEmpty() && shown.isNotEmpty() && !intact()) reset()
    }

    /** Takes back the last letter. */
    fun backspace() {
        letters = letters.dropLast(1)
        if (letters.isEmpty()) cancel() else show()
    }

    /** Updates the composition to the current best spelling of [letters], replacing our previous display. */
    private fun show() {
        if (connection() == null) return
        val display = best(letters)
        val previous = shown
        val wasComposing = composing
        // While composing, setComposingText replaces the active span atomically without delete races
        val left = (!wasComposing || ended) && intact()
        ended = false
        shown = display
        composing = true
        edit { ic ->
            if (left) erase(ic, previous.length)
            ic.setComposingText(display, 1)
        }
    }

    /**
     * Replaces the Bangla preview with the original Latin letters plus [raw] (a trigger like @, : or .) and ends
     * the composition, so a URL or email typed in Banglish stays as typed.
     */
    private fun abandonToLatin(raw: String) {
        if (connection() == null) return
        val length = shown.length
        val was = composing
        val span = spanActive
        val intact = intact()
        reset()
        edit { ic ->
            when {
                intact && was && span -> {
                    ic.setComposingText(raw, 1)
                    ic.finishComposingText()
                }
                intact -> {
                    erase(ic, length)
                    ic.commitText(raw, 1)
                }
                else -> {
                    if (was) ic.finishComposingText()
                    ic.commitText(raw, 1)
                }
            }
        }
    }

    /** Removes the composed word from the field and ends the composition. */
    fun cancel() {
        val length = shown.length
        val was = composing
        val span = spanActive
        val intact = intact()
        reset()
        edit { ic ->
            when {
                was && span -> {
                    ic.setComposingText("", 1)
                    ic.finishComposingText()
                }
                intact -> erase(ic, length)
                was -> ic.finishComposingText()
            }
        }
    }

    /** Keeps the word as it is and ends the composition. Null when there was none, or the app had changed it. */
    fun finish(): Finished? {
        rawToken = null
        if (letters.isEmpty()) return null
        val word = shown
        val was = composing
        val intact = intact()
        val beforeAll = before(maxOf(word.length, 1) + 64)
        reset()
        if (was) connection()?.let { whileUpdating { it.finishComposingText() } }
        return if (intact) Finished(beforeAll.removeSuffix(word), word) else null
    }

    /** Puts [word] and a space in place of the word being composed. */
    fun replaceWith(word: String): Replaced {
        val length = shown.length
        val live = composing && !ended
        val intact = intact()
        val beforeAll = before(maxOf(length, 1) + 64)
        val out = Replaced(letters, if (intact) beforeAll.removeSuffix(shown) else beforeAll)
        reset()
        edit { ic ->
            if (!live && intact) erase(ic, length)
            ic.commitText("$word ", 1)
        }
        return out
    }

    /** The app's callback for a moved cursor, which also tells whether our composing span is still live. */
    fun onSelection(start: Int, end: Int, candidatesStart: Int, candidatesEnd: Int) {
        if (!updating && (start != end || (candidatesStart == -1 && shown.isNotEmpty() && !intact()))) {
            // A tap elsewhere, a selection, or the app ended or replaced our composed word
            val was = composing
            reset()
            if (was) whileUpdating { connection()?.finishComposingText() }
            return
        }
        ended = composing && candidatesStart == -1
        spanActive = shown.isNotEmpty() && candidatesStart >= 0 && candidatesEnd > candidatesStart &&
            candidatesEnd - candidatesStart == shown.length && start == end && start == candidatesEnd
    }
}
