package com.keyora.ime.ui

import android.graphics.Bitmap
import android.graphics.RectF
import com.keyora.ime.features.GlideDecoder

enum class KeyAction {
    CHAR, SHIFT, BACKSPACE, MODE_SWITCH, SPACE, ENTER, EMOJI,
    TOOLS, SMART_TOOL, CALC, SUG, MORE_WORDS, CLIP, CLIP_DISMISS, NOTICE, SEARCH_CLOSE, ADJUST, SEARCH_FIELD, SEARCH_RESULT, VOICE_STOP, VOICE_CANCEL, SHOW_BAR
}

class KeyCell(
    val rect: RectF,
    val label: String,
    val action: KeyAction,
    val value: String = "",
    val isFn: Boolean = false,
    val hint: String? = null,
    /** What holding the key gives, small in its top right corner; a digit there moves the first letter to the left. */
    var topHint: String? = null,
    var sideHint: String? = null,
    val shortcut: String? = null,
    val spoken: String = label
) {
    /** Rows from the bottom, 0 for the space bar's. */
    var row = 0
}

/** One choice in the menu that opens when a key is held. */
internal class HoldOption(val label: String, val text: String? = null, val shortcut: String? = null)

/** What the strip above the keys is showing; the most urgent one wins. */
sealed interface Strip {
    /** Pinned tools, shown while the field is empty. */
    object Tools : Strip
    class Suggestions(val words: List<String>, val replaceLength: Int, val correction: String?, /** Has a button for the ones that don't fit. */ val more: Boolean = false) : Strip
    class Calc(val result: String) : Strip
    class Clip(val label: String, val thumb: Bitmap?) : Strip
    class Notice(val text: String) : Strip
    /** The microphone is in use: what it is doing and the language it listens for. */
    class Voice(val state: String, val language: String) : Strip
    class Search(val query: String, val hint: String, val results: List<String>) : Strip
}

interface KeyoraKeyboardListener {
    fun onCommitText(text: String)
    fun onEnter()
    fun onBackspace()
    fun onDeleteWord()
    fun onMoveCursor(delta: Int)
    fun onShortcut(shortcut: String)
    fun onOpenTools()
    /** A toolbar icon was held: change the bar, with [id] lifted at [x], [y]. Null opens the editor alone. */
    fun onEditBar(id: String?, x: Float, y: Float)
    fun onBarDrag(x: Float, y: Float)
    fun onBarDrop(cancelled: Boolean)
    fun onVoiceStop()
    fun onVoiceCancel()
    fun onOpenVault()
    fun onOpenEmoji()
    fun onOpenEditPad()
    fun onOpenAiRewrite()
    fun onInsertCalc(result: String)
    fun onApplySuggestion(word: String, replaceLength: Int)
    fun onPasteFreshClip()
    fun onDismissStrip()
    fun onSearchResult(index: Int)
    fun onOpenSettings(route: String?)
    fun onAppearanceChanged()
    /** A tap on letter [hit], close to its border with [near]: whether [near] was meant. */
    fun onBorderTap(hit: String, near: String): Boolean = false
    fun onHaptic()
    fun onVoiceInput()
    fun onKeySound(action: KeyAction)
    /** The next language the user picked, or with -1 the one before. */
    fun onSwitchLanguage(step: Int)
    /** Opens Android's input method picker to switch to another keyboard app. */
    fun onSwitchKeyboard()
    /** Backspace dragged left: select this many characters before the cursor. */
    fun onSelectBack(chars: Int)
    /** Backspace released after a drag: delete what is selected. */
    fun onSelectBackDone()
    /** A suggestion was held: forget it if it was learned. False when there is nothing to forget. */
    fun onForgetWord(word: String): Boolean
    /** A finished swipe across the letters; [shift] is 0 off, 1 next letter, 2 caps lock. */
    fun onGlide(path: List<GlideDecoder.Pt>, keys: Map<Char, GlideDecoder.Pt>, keyWidth: Float, shift: Int)
}
