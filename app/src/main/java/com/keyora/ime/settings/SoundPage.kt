package com.keyora.ime.settings

import android.view.Gravity
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.keyora.ime.features.KeyFeedback
import com.keyora.ime.theme.KeyoraType

internal fun KeyoraSettingsActivity.buildFeedbackRoute(root: LinearLayout) {
    // First, so the keyboard never covers it
    section(root, "Try it") {
        addView(makeInput("Type here to hear and feel it", ""))
    }

    section(root, "Sound") {
        addView(makeToggleRow("Sound on keypress", "Stays quiet while your phone is on silent", prefs.keySound) {
            prefs.keySound = it
            if (it) feedback.preview()
            renderRoute()
        })
        if (!prefs.keySound) return@section
        addView(fullDivider())
        val names = KeyFeedback.SOUNDS.keys.toList()
        val tiles = mutableListOf<Pair<String, TextView>>()
        fun refreshSounds() {
            tiles.forEach { (id, tv) ->
                val on = prefs.keySoundName == id
                tv.isSelected = on
                tv.typeface = KeyoraType.of(this@buildFeedbackRoute, if (on) 700 else 500)
                tv.setTextColor(if (on) textMain else textMuted)
                tv.background = ripple(if (on) cardBg else secondaryBg, 12f, if (on) accentInk else cardStroke, if (on) 1.8f else 1f)
            }
        }
        val grid = GridLayout(context).apply {
            columnCount = 2
            setPadding(dp(2), dp(8), dp(2), dp(6))
            names.forEach { id ->
                val label = KeyFeedback.SOUNDS.getValue(id)
                val tv = TextView(context).apply {
                    text = label
                    textSize = 13.5f
                    gravity = Gravity.CENTER
                    minHeight = dp(48)
                    isClickable = true
                    isFocusable = true
                    contentDescription = "$label sound"
                    layoutParams = GridLayout.LayoutParams().apply {
                        width = 0
                        columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                        setMargins(dp(4), dp(4), dp(4), dp(4))
                    }
                    setOnClickListener {
                        prefs.keySoundName = id
                        refreshSounds()
                        feedback.preview()
                    }
                }
                tiles += id to tv
                addView(tv)
            }
        }
        refreshSounds()
        addView(grid)
        addView(fullDivider())
        addView(makeSliderRow("Volume", null, "${prefs.keySoundVolume}%", 19, prefs.keySoundVolume / 5 - 1) { p, tv ->
            val v = (p + 1) * 5
            prefs.keySoundVolume = v
            tv.text = "$v%"
            feedback.preview()
        })
    }

    section(root, "Vibration") {
        addView(makeToggleRow("Vibrate on keypress", "A tap you can feel for each key", prefs.hapticEnabled) {
            prefs.hapticEnabled = it
            feedback.buzz(root)
            renderRoute()
        })
        if (!prefs.hapticEnabled) return@section
        addView(fullDivider())
        addView(choiceRow(listOf("Phone", "Light", "Medium", "Strong"), { prefs.hapticLevel }) {
            prefs.hapticLevel = it
            feedback.buzz(root)
        }.first)
        addView(TextView(context).apply {
            text = "Phone uses the keyboard tap set in your phone's own settings."
            textSize = 12f
            setTextColor(textMuted)
            setPadding(dp(4), 0, dp(4), dp(6))
        })
    }
}
