package com.keyora.ime.settings

import android.widget.LinearLayout
import android.widget.TextView
import com.keyora.ime.features.KeyFeedback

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
        // Two rows, so the names stay readable on narrow phones
        val rows = names.chunked(3)
        val refreshers = mutableListOf<() -> Unit>()
        rows.forEach { row ->
            val (view, refresh) = choiceRow(row.map { KeyFeedback.SOUNDS.getValue(it) }, { row.indexOf(prefs.keySoundName) }) {
                prefs.keySoundName = row[it]
                refreshers.forEach { r -> r() }
                feedback.preview()
            }
            refreshers += refresh
            addView(view)
        }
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
