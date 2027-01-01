package com.keyora.ime

import android.content.Context
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.keyora.ime.theme.KeyoraPrefs
import kotlinx.coroutines.CoroutineScope

/** What the parts of the keyboard ask of the service they work for. */
internal interface ImeHost {
    val context: Context
    val prefs: KeyoraPrefs
    val scope: CoroutineScope
    /** The text box being typed in; null when there is none. */
    val connection: InputConnection?
    val editor: EditorInfo?
    /** A box that takes words: not a password, email or link. */
    val smartField: Boolean
    /** The keyboard is on screen. */
    val showing: Boolean

    /** The last [n] characters before the cursor. */
    fun before(n: Int = 64): String
    fun hasSelection(): Boolean
    /** Works out again what the strip shows. */
    fun refresh()
    fun showNotice(text: String, ms: Long = 4500, onTap: (() -> Unit)? = null)
    /** Takes a message off the strip. */
    fun clearNotice()
    /** Keeps the বাংলা word being composed as it is. */
    fun finishWord()
    /** The text changed by something other than typing: nothing from before can be undone or replaced. */
    fun clearTypingState()
    /** We just added text that ends with a space of ours, which punctuation may replace. */
    fun addedSpace()
}
