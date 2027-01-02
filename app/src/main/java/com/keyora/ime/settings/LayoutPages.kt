package com.keyora.ime.settings

import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.keyora.ime.theme.KeyoraPrefs
import kotlin.math.roundToInt

internal fun KeyoraSettingsActivity.editGamePhrases() {
    val input = EditText(this).apply { setText(prefs.gamePhrases.joinToString(", ")); hint = "gg, help, push"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE }
    val box = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(input) }
    AlertDialog.Builder(this)
        .setTitle("Quick chat, separated by commas")
        .setMessage("Put the ones you use most first: only as many show as fit above the keys.")
        .setView(box)
        .setNegativeButton("Cancel", null)
        .setPositiveButton("Save") { _, _ ->
            prefs.gamePhrases = input.text.toString().replace('\n', ' ').split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            renderRoute()
        }
        .show()
}

internal fun KeyoraSettingsActivity.buildLayoutRoute(root: LinearLayout): View {
    val preview = keyboardPreview()
    val sideways = prefs.landscape
    val games = slotShown?.startsWith("_game") == true
    fun choose(sideways: Boolean, games: Boolean) {
        slotShown = (if (games) "_game" else "") + if (sideways) "_land" else ""
        redraw(SettingsRoute.PREFERENCES)
    }
    root.addView(choiceRow(listOf("Upright", "Sideways", "Games"), { if (games) 2 else if (sideways) 1 else 0 }, quiet = true) {
        if (it == 2) choose(sideways, true) else choose(it == 1, false)
    }.first)
    if (games) root.addView(choiceRow(listOf("Game upright", "Game sideways"), { if (sideways) 1 else 0 }, quiet = true) { choose(it == 1, true) }.first)
    root.addView(cardNote("Each keeps its own layout and size. Adjust, in the keyboard's tools, does this by dragging."))

    section(root, "Layout") {
        val layouts = KeyoraPrefs.LAYOUTS.filter { it != KeyoraPrefs.SPLIT || sideways || resources.configuration.smallestScreenWidthDp >= 480 }
        val labels = layouts.map {
            when (it) {
                KeyoraPrefs.LEFT -> "One-hand L"
                KeyoraPrefs.RIGHT -> "One-hand R"
                KeyoraPrefs.FLOAT -> "Floating"
                else -> it.replaceFirstChar(Char::uppercaseChar)
            }
        }
        addView(choiceRow(labels, { layouts.indexOf(prefs.layoutMode) }) { prefs.layoutMode = layouts[it]; redraw(SettingsRoute.PREFERENCES) }.first)
        fun percent(title: String, note: String?, value: Float, from: Int, to: Int, set: (Float) -> Unit) =
            addView(makeSliderRow(title, note, "${(value * 100).roundToInt()}%", to - from, (value * 100).roundToInt() - from) { p, tv ->
                set((from + p) / 100f)
                tv.text = "${from + p}%"
                preview.refreshAppearance()
            })
        when (prefs.layoutMode) {
            KeyoraPrefs.SPLIT -> {
                percent("Gap in the middle", null, prefs.splitGap, 0, (KeyoraPrefs.MAX_SPLIT_GAP * 100).toInt()) { prefs.splitGap = it; preview.refreshAppearance() }
                addView(makeToggleRow("Space bar in each half", "Off: one space bar across the gap", prefs.splitSpace) { prefs.splitSpace = it; preview.refreshAppearance() })
            }
            KeyoraPrefs.LEFT, KeyoraPrefs.RIGHT -> {
                percent("Width", null, prefs.handWidth, (prefs.minHandWidth * 100).roundToInt(), 85) { prefs.handWidth = it; preview.refreshAppearance() }
                KeyoraPrefs.SIDE_TOOLS.forEach { id ->
                    val name = if (id == "vault") "Clipboard" else id.replaceFirstChar(Char::uppercaseChar)
                    addView(makeToggleRow("$name button beside the keys", null, id in prefs.sideTools) { on ->
                        prefs.sideTools = KeyoraPrefs.SIDE_TOOLS.filter { if (it == id) on else it in prefs.sideTools }
                        preview.refreshAppearance()
                    })
                }
            }
            KeyoraPrefs.FLOAT -> {
                addView(makeSliderRow("Width", "Drag the bar under the keys to move it, its corner to resize it", "${prefs.floatWidthDp.toInt()}dp",
                    (KeyoraPrefs.MAX_FLOAT_DP - KeyoraPrefs.MIN_FLOAT_DP).toInt(), (prefs.floatWidthDp - KeyoraPrefs.MIN_FLOAT_DP).toInt()) { p, tv ->
                    prefs.floatWidthDp = KeyoraPrefs.MIN_FLOAT_DP + p
                    tv.text = "${prefs.floatWidthDp.toInt()}dp"
                    preview.refreshAppearance()
                })
                percent("Solidness", "Lower shows the app through the keyboard", prefs.floatAlpha, 40, 100) { prefs.floatAlpha = it; preview.refreshAppearance() }
            }
        }
        addView(fullDivider())
        addView(makeToggleRow("Number row", "Always show 1–0 above letters", prefs.showNumberRow) {
            prefs.showNumberRow = it
            preview.refreshAppearance()
        })
        if (sideways && !games) {
            addView(fullDivider())
            addView(makeToggleRow("Keep the app on screen", "Android covers it with a full-screen text box otherwise", prefs.showAppBehind) { prefs.showAppBehind = it })
        }
        addView(fullDivider())
        addView(rowTitle("Toolbar"))
        addView(choiceRow(listOf("Wide", "On the left", "Hidden"), { prefs.barMode }) { prefs.barMode = it; redraw(SettingsRoute.PREFERENCES) }.first)
        if (prefs.barMode == 2) addView(cardNote("Suggestions hide too. Tap the small arrow above the keys to bring it back, or hold 123 for the tools."))
    }

    section(root, "Size") {
        if (prefs.layoutMode != KeyoraPrefs.FLOAT) addView(makeSliderRow(
            "Keyboard position",
            "Move the keyboard up from the bottom edge",
            "${prefs.bottomLiftDp.toInt()}dp",
            KeyoraPrefs.MAX_LIFT_DP.toInt(),
            prefs.bottomLiftDp.toInt()
        ) { p, tv ->
            prefs.bottomLiftDp = p.toFloat()
            tv.text = "${p}dp"
            preview.refreshAppearance()
        })
        addView(makeSliderRow(
            "Key height",
            if (sideways) "Kept low enough to leave room for the app" else null,
            "${prefs.keyHeightDp.toInt()}dp",
            (KeyoraPrefs.MAX_KEY_HEIGHT_DP - KeyoraPrefs.MIN_KEY_HEIGHT_DP).toInt(),
            (prefs.keyHeightDp - KeyoraPrefs.MIN_KEY_HEIGHT_DP).toInt()
        ) { p, tv ->
            val v = KeyoraPrefs.MIN_KEY_HEIGHT_DP.toInt() + p
            prefs.keyHeightDp = v.toFloat()
            tv.text = "${v}dp"
            preview.refreshAppearance()
        })
        addView(makeSliderRow(
            "Space between keys",
            null,
            "${prefs.keyGapDp.roundToInt()}dp",
            (KeyoraPrefs.MAX_KEY_GAP_DP - KeyoraPrefs.MIN_KEY_GAP_DP).toInt(),
            (prefs.keyGapDp - KeyoraPrefs.MIN_KEY_GAP_DP).roundToInt()
        ) { p, tv ->
            prefs.keyGapDp = KeyoraPrefs.MIN_KEY_GAP_DP + p
            tv.text = "${prefs.keyGapDp.roundToInt()}dp"
            preview.refreshAppearance()
        })
        addView(fullDivider())
        val slotName = "${if (games) "games, " else ""}${if (sideways) "sideways" else "upright"}"
        addView(actionRow("Reset $slotName", true, accentInk) {
            AlertDialog.Builder(this@buildLayoutRoute)
                .setTitle("Reset $slotName layout?")
                .setMessage("Restores the default size, position, and mode for $slotName typing.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Reset") { _, _ ->
                    prefs.resetSize()
                    redraw(SettingsRoute.PREFERENCES)
                }
                .show()
        })
    }

    section(root, "More") {
        setPadding(0, dp(4), 0, dp(4))
        addView(makeNavRow("keyboard", "Keys", "Text size, popups, hints and borders") { navigateTo(SettingsRoute.KEYS) })
        addView(divider())
        addView(makeNavRow("game", "Games", "Game mode and quick chat") { navigateTo(SettingsRoute.GAMES) })
    }

    root.addView(pillButton("Reset layout and keys", false) {
        AlertDialog.Builder(this)
            .setTitle("Reset layout and keys?")
            .setMessage("Restores all layout sizes, toolbar pins, key font size, hints, borders, and hold timing to their defaults.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Reset") { _, _ ->
                prefs.resetLayoutDefaults()
                renderRoute()
                Toast.makeText(this, "Layout defaults restored", Toast.LENGTH_SHORT).show()
            }
            .show()
    }.apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    })
    return pinnedPreview(preview)
}

internal fun KeyoraSettingsActivity.buildKeysRoute(root: LinearLayout): View {
    val preview = keyboardPreview()
    section(root, "Text") {
        addView(makeSliderRow(
            "Key font size",
            null,
            "${(prefs.keyFontScale * 100).toInt()}%",
            50,
            ((prefs.keyFontScale - 0.8f) * 100f).toInt()
        ) { p, tv ->
            val pct = 80 + p
            prefs.keyFontScale = pct / 100f
            tv.text = "$pct%"
            preview.refreshAppearance()
        })
        addView(fullDivider())
        addView(makeToggleRow(
            "Follow device font",
            "Clamped so keys never overflow",
            prefs.followDeviceFontClamped
        ) {
            prefs.followDeviceFontClamped = it
            preview.refreshAppearance()
        })
    }

    section(root, "Look") {
        addView(makeToggleRow("Key hints", "What holding a key gives, in its corner", prefs.showShortcutHints) { prefs.showShortcutHints = it; preview.refreshAppearance() })
        addView(fullDivider())
        addView(makeToggleRow("Key borders", "An outline around keys, in themes that have none", prefs.keyBorders) { prefs.keyBorders = it; preview.refreshAppearance() })
    }

    section(root, "Pressing") {
        addView(makeToggleRow("Popup on press", "Show the letter above your finger", prefs.keyPopup) { prefs.keyPopup = it })
        addView(fullDivider())
        addView(rowTitle("Hold a key for more characters"))
        addView(choiceRow(listOf("Short", "Medium", "Long"), { prefs.holdDelay }) { prefs.holdDelay = it }.first)
        addView(fullDivider())
        addView(makeInput("Try it: press or hold a key", ""))
    }
    return pinnedPreview(preview)
}

internal fun KeyoraSettingsActivity.buildGamesRoute(root: LinearLayout) {
    section(root, "Game mode") {
        addView(cardNote("Open a game's chat, then tap Game mode in Keyora's tools. That game gets a small floating keyboard with its own size and place, and your quick chat one tap away."))
        addView(fullDivider())
        val apps = prefs.gameApps.toList().sorted()
        if (apps.isEmpty()) {
            addView(actionRow("Game mode isn't on in any app", false) {})
        } else {
            apps.forEachIndexed { idx, pkg ->
                if (idx > 0) addView(fullDivider())
                val appName = runCatching {
                    packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
                }.getOrDefault(pkg)
                addView(actionRow("$appName — turn off", true, textMain) {
                    prefs.gameApps = prefs.gameApps - pkg
                    renderRoute()
                })
            }
            if (apps.size > 1) {
                addView(fullDivider())
                addView(actionRow("Turn off in all ${apps.size} apps", true, danger) {
                    AlertDialog.Builder(this@buildGamesRoute)
                        .setTitle("Turn off Game mode everywhere?")
                        .setMessage("Removes Game mode from all ${apps.size} apps.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Turn off") { _, _ ->
                            prefs.gameApps = emptySet()
                            renderRoute()
                        }
                        .show()
                })
            }
        }
        addView(fullDivider())
        addView(actionRow("Quick chat: ${prefs.gamePhrases.joinToString(", ").ifEmpty { "none" }}", true, accentInk) { editGamePhrases() })
    }
}
