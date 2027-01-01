package com.keyora.ime.testing

import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout

/** A pretend game with a chat box at the top: it counts the touches that reach the game and the messages sent. */
class TestGameActivity : Activity() {
    lateinit var chat: EditText
    lateinit var game: View
    /** Touches that began on the game, and whether a finger is on it now. */
    var gameTouches = 0
    var gameHeld = false
    val sent = mutableListOf<String>()

    @SuppressLint("ClickableViewAccessibility", "SetTextI18n")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 27 && intent.getBooleanExtra(OVER_LOCK, false)) { setShowWhenLocked(true); setTurnScreenOn(true) }
        requestedOrientation = if (intent.getBooleanExtra(SIDEWAYS, false)) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        game = View(this).apply {
            setBackgroundColor(Color.rgb(20, 60, 40))
            setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { gameTouches++; gameHeld = true }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> gameHeld = false
                }
                true
            }
        }
        chat = EditText(this).apply {
            inputType = intent.getIntExtra(INPUT, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
            imeOptions = intent.getIntExtra(ACTION, EditorInfo.IME_ACTION_SEND)
            setBackgroundColor(Color.WHITE)
            setTextColor(Color.BLACK)
            setOnEditorActionListener { v, _, _ -> sent += v.text.toString(); text.clear(); true }
        }
        setContentView(FrameLayout(this).apply {
            addView(game)
            addView(chat, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply { topMargin = 120 })
        })
        if (android.os.Build.VERSION.SDK_INT >= 30 && intent.getBooleanExtra(SIDEWAYS, false)) window.decorView.post { window.insetsController?.hide(WindowInsets.Type.systemBars()) }
        chat.requestFocus()
        current = this
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) getSystemService(InputMethodManager::class.java).showSoftInput(chat, 0)
    }

    override fun onDestroy() {
        if (current === this) current = null
        super.onDestroy()
    }

    companion object {
        const val SIDEWAYS = "sideways"
        const val INPUT = "input"
        /** Shows on top of the lock screen, as a call or an alarm does. */
        const val OVER_LOCK = "over_lock"
        const val ACTION = "action"
        @SuppressLint("StaticFieldLeak")
        var current: TestGameActivity? = null
    }
}
