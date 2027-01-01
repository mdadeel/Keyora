package com.keyora.ime.features

import android.os.SystemClock
import android.text.InputType
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import com.keyora.ime.ImeHost
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Moving the cursor, selecting and deleting in the text box, and what Undo puts back. */
internal class TextEdits(private val host: ImeHost) {

    // ===== Deleted text =====

    /** What the last run of deleting took away, for Undo; only until something else is typed or the field closes. */
    private var deleted = ""
    /** The text before the cursor right after it. */
    private var deletedAt = ""

    /** Call before deleting [text] from the end of [before]. Deletes in a row add up. */
    fun keepDeleted(text: String, before: String) {
        if (!host.smartField || text.isEmpty()) return
        deleted = if (deleted.isNotEmpty() && before.takeLast(UNDO_CONTEXT) == deletedAt) text + deleted else text
        deletedAt = before.dropLast(text.length).takeLast(UNDO_CONTEXT)
    }

    fun keepSelected() {
        val text = runCatching { host.connection?.getSelectedText(0)?.toString() }.getOrNull() ?: return
        // The selection isn't part of the text before the cursor
        if (host.smartField) { deleted = text; deletedAt = host.before(UNDO_CONTEXT) }
    }

    /**
     * Undo, or redo. Android says a menu action worked as soon as it is sent, so what the text does is the only answer.
     * Our own copy of deleted text comes last: putting it back is an edit too, which the app's next undo would take away.
     */
    fun undo(ic: InputConnection, redo: Boolean) {
        val was = contents(ic)
        ic.performContextMenuAction(if (redo) android.R.id.redo else android.R.id.undo)
        if (contents(ic) != was) {
            deleted = ""
            return
        }
        // A terminal takes Ctrl+Z as "stop this program"
        if (host.editor?.inputType == InputType.TYPE_NULL) return
        sendKey(ic, KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON or if (redo) KeyEvent.META_SHIFT_ON else 0)
        host.scope.launch {
            // Keys take their own way into the app, so the answer isn't there yet
            delay(KEY_MS)
            if (contents(ic) != was) deleted = "" else if (!redo) restoreDeleted(ic)
            host.refresh()
        }
    }

    private fun contents(ic: InputConnection): String =
        ic.getExtractedText(ExtractedTextRequest(), 0)?.text?.toString() ?: (host.before(2000) + "\n" + ic.getTextAfterCursor(2000, 0))

    /** Puts the last deleted text back if the cursor is still where it was. */
    private fun restoreDeleted(ic: InputConnection): Boolean {
        val text = deleted
        deleted = ""
        if (text.isEmpty() || host.hasSelection() || host.before(UNDO_CONTEXT) != deletedAt) return false
        return ic.commitText(text, 1)
    }

    /** The text box closed: what was typed there is not kept. */
    fun reset() {
        endDrag()
        deleted = ""
    }

    // ===== Backspace dragged left =====

    /** Where the cursor was when the drag began; -1 when there is none. */
    private var anchor = -1
    /** The text when the drag began, so each step of it doesn't ask the app again. */
    private var dragText: CharSequence = ""
    private var dragOffset = 0
    val dragging: Boolean get() = anchor >= 0

    fun endDrag() { anchor = -1 }

    /** Selects [chars] letters, or words if the user likes that better, before where the drag began. */
    fun selectBack(chars: Int) {
        val ic = host.connection ?: return
        if (!dragging) {
            host.finishWord()
            host.clearTypingState()
            val extracted = ic.getExtractedText(ExtractedTextRequest(), 0) ?: return
            dragText = extracted.text ?: return
            dragOffset = extracted.startOffset
            anchor = extracted.selectionEnd.coerceIn(0, dragText.length)
        }
        // Never split a Bangla conjunct/vowel sign or an emoji
        val start = if (host.prefs.backspaceWords) (0 until chars).fold(anchor) { at, _ -> TextRules.wordLeft(dragText, at) }
            else TextRules.floorGraphemeBoundary(dragText, (anchor - chars).coerceAtLeast(0))
        ic.setSelection(dragOffset + start, dragOffset + anchor)
    }

    fun selectBackDone() {
        if (!dragging) return
        endDrag()
        dragText = ""
        // Dragged back to the start: nothing selected, nothing deleted
        if (host.hasSelection()) {
            keepSelected()
            host.connection?.commitText("", 1)
        }
        host.refresh()
    }

    // ===== Cursor and selection =====

    fun moveCursor(delta: Int) {
        host.finishWord()
        val ic = host.connection ?: return
        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0) ?: return
        val text = extracted.text ?: return
        val next = TextRules.moveCursor(text, extracted.selectionStart, delta)
        val at = extracted.startOffset + next
        ic.setSelection(at, at)
    }

    /** Select is on in the Edit panel: moving extends the selection. */
    var selecting = false
        set(on) { field = on; from = -1 }
    /** The end of the selection that stays while [selecting]. */
    private var from = -1

    /** One step of the Edit panel's arrows. */
    fun move(way: String) {
        host.finishWord()
        host.clearTypingState()
        val ic = host.connection ?: return
        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
        val text = extracted?.text
        val code = when (way) {
            "up" -> KeyEvent.KEYCODE_DPAD_UP
            "down" -> KeyEvent.KEYCODE_DPAD_DOWN
            "home" -> KeyEvent.KEYCODE_MOVE_HOME
            "end" -> KeyEvent.KEYCODE_MOVE_END
            else -> 0
        }
        if (text == null) {
            if (code != 0) sendKey(ic, code)
            return
        }
        val start = minOf(extracted.selectionStart, extracted.selectionEnd).coerceIn(0, text.length)
        val end = maxOf(extracted.selectionStart, extracted.selectionEnd).coerceIn(0, text.length)
        // The user may have moved the selection by hand since the last step
        if (selecting && from - extracted.startOffset != start && from - extracted.startOffset != end) from = extracted.startOffset + start
        val head = if (selecting && from - extracted.startOffset == end || !selecting && way in BACK) start else end
        if (code != 0) {
            // With nowhere to go, an arrow key would leave the text box
            if (code == KeyEvent.KEYCODE_DPAD_UP && head == 0 || code == KeyEvent.KEYCODE_DPAD_DOWN && head == text.length) return
            return sendKey(ic, code, if (selecting) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0)
        }
        val to = when (way) {
            // As everywhere, an arrow without Select first lets go of the selection
            "left" -> if (!selecting && start != end) start else TextRules.moveCursor(text, head, -1)
            "right" -> if (!selecting && start != end) end else TextRules.moveCursor(text, head, 1)
            "word_left" -> TextRules.wordLeft(text, head)
            "word_right" -> TextRules.wordRight(text, head)
            else -> return
        }
        val at = extracted.startOffset + to
        ic.setSelection(if (selecting) from else at, at)
    }

    /** Moves the cursor or selection to what [pick] makes of the text and the selection in it; null leaves it. */
    fun select(pick: (CharSequence, Int, Int) -> Pair<Int, Int>?) {
        val ic = host.connection ?: return
        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0) ?: return
        val text = extracted.text ?: return
        // Selected backwards, the start comes after the end
        val from = minOf(extracted.selectionStart, extracted.selectionEnd).coerceIn(0, text.length)
        val to = maxOf(extracted.selectionStart, extracted.selectionEnd).coerceIn(0, text.length)
        val (start, end) = pick(text, from, to) ?: return
        ic.setSelection(extracted.startOffset + start, extracted.startOffset + end)
    }

    /** Deletes the text between the line breaks around the cursor; on an empty line, the break before it. */
    fun deleteLine(ic: InputConnection) {
        host.clearTypingState()
        ic.beginBatchEdit()
        try {
            val hadSelection = host.hasSelection()
            val selected = if (hadSelection) runCatching { ic.getSelectedText(0)?.toString() }.getOrNull().orEmpty() else ""
            if (hadSelection) ic.commitText("", 1)
            // shortcut: 2000 characters each way, a longer line takes a second tap
            val before = host.before(2000)
            val after = ic.getTextAfterCursor(2000, 0)?.toString().orEmpty()
            val (left, right, removed) = deletedLineText(before, selected, after)
            if (host.smartField && removed.isNotEmpty()) {
                deleted = removed
                deletedAt = before.dropLast(left).takeLast(UNDO_CONTEXT)
            }
            if (left + right > 0) ic.deleteSurroundingText(left, right)
        } finally {
            ic.endBatchEdit()
        }
    }

    private fun sendKey(ic: InputConnection, code: Int, meta: Int = 0) {
        val now = SystemClock.uptimeMillis()
        fun send(action: Int, key: Int, held: Int) = ic.sendKeyEvent(
            KeyEvent(now, now, action, key, 0, held, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE)
        )
        // Android's own text boxes extend a selection only after seeing shift itself go down
        val shift = meta and KeyEvent.META_SHIFT_LEFT_ON != 0
        if (shift) send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, meta)
        send(KeyEvent.ACTION_DOWN, code, meta)
        send(KeyEvent.ACTION_UP, code, meta)
        if (shift) send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT, 0)
    }

    companion object {
        private const val UNDO_CONTEXT = 64
        private const val KEY_MS = 150L
        private val BACK = setOf("left", "up", "home", "word_left")

        /** Returns (deleteLeft, deleteRight, removedText) for deleting the current line and any prior selection. */
        internal fun deletedLineText(before: String, selected: String, after: String): Triple<Int, Int, String> {
            val leftPart = before.substringAfterLast('\n')
            val rightPart = after.substringBefore('\n')
            return if (leftPart.isEmpty() && rightPart.isEmpty() && selected.isEmpty() && before.isNotEmpty()) {
                Triple(1, 0, before.takeLast(1))
            } else {
                Triple(leftPart.length, rightPart.length, leftPart + selected + rightPart)
            }
        }
    }
}
