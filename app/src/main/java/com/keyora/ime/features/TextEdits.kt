package com.keyora.ime.features

import android.os.SystemClock
import android.view.KeyEvent
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import com.keyora.ime.ImeHost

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

    /** Puts the last deleted text back if the cursor is still where it was. */
    fun restoreDeleted(ic: InputConnection): Boolean {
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

    /** Ctrl+Z, or Ctrl+Shift+Z, for apps without an undo of their own. */
    fun sendUndoKey(ic: InputConnection, redo: Boolean) {
        val now = SystemClock.uptimeMillis()
        val meta = KeyEvent.META_CTRL_ON or if (redo) KeyEvent.META_SHIFT_ON else 0
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_Z, 0, meta))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_Z, 0, meta))
    }

    companion object {
        private const val UNDO_CONTEXT = 64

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
