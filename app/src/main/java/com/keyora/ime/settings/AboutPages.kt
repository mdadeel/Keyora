package com.keyora.ime.settings

import android.content.Intent
import android.graphics.Color
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.keyora.ime.R
import com.keyora.ime.features.UserModel
import com.keyora.ime.theme.KeyoraPrefs
import com.keyora.ime.theme.KeyoraThemes
import com.keyora.ime.theme.KeyoraType
import com.keyora.ime.updates.AutoUpdate
import com.keyora.ime.updates.UpdateCheck
import com.keyora.ime.updates.UpdateChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun KeyoraSettingsActivity.buildAboutRoute(root: LinearLayout) {
    val version = currentVersion()
    fun wide() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
    root.addView(card().apply {
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(16), dp(20), dp(16), dp(20))
        addView(keyoraIcon(56, 16f).apply {
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply { bottomMargin = dp(10) }
        })
        addView(TextView(context).apply {
            text = "Keyora Keyboard"
            gravity = Gravity.CENTER
            textSize = 18f
            typeface = KeyoraType.of(context, 700)
            setTextColor(textMain)
        })
        addView(TextView(context).apply {
            text = "Version $version"
            gravity = Gravity.CENTER
            textSize = 12.5f
            setTextColor(textMuted)
            setPadding(0, dp(2), 0, 0)
        })
    })

    section(root, "Updates") {
        val status = TextView(context).apply {
            text = "Version $version"
            textSize = 13f
            setTextColor(textMuted)
            setPadding(dp(4), 0, dp(4), dp(8))
        }
        var checkButton: Button? = null
        checkButton = pillButton("Check for updates", true) {
            val button = checkButton ?: return@pillButton
            button.isEnabled = false
            button.text = "Checking…"
            status.text = "Checking GitHub…"
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) { UpdateChecker.check(version) }
                if (isFinishing || isDestroyed) return@launch
                button.isEnabled = true
                button.text = "Check for updates"
                when (result) {
                    is UpdateCheck.Available -> {
                        status.text = "Keyora ${result.info.version} is available."
                        updateSheet(result.info).showAvailable()
                    }
                    UpdateCheck.UpToDate -> {
                        status.text = "You're up to date (version $version)."
                        Toast.makeText(this@buildAboutRoute, "Keyora is up to date", Toast.LENGTH_SHORT).show()
                    }
                    UpdateCheck.Failed -> {
                        status.text = "Couldn't check right now. Check your connection and try again."
                        Toast.makeText(this@buildAboutRoute, "Couldn't check for updates", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        addView(checkButton, wide())
        addView(status)
        if (AutoUpdate.supported) {
            addView(makeToggleRow(
                "Update automatically",
                "Installs new versions on Wi-Fi while your phone lies unused",
                prefs.autoUpdate
            ) { toggleAutoUpdate(it) })
            addView(fullDivider())
        }
        addView(makeToggleRow(
            "Notify me about updates",
            "Checks GitHub about once a day when a new version is out",
            prefs.updateAlerts
        ) { toggleUpdateAlerts(it) })
        addView(cardNote("Keyora checks the public GitHub release page for new versions."))
    }

    root.addView(card(0, 4).apply {
        addView(makeNavRow("incog", "Why Keyora is private", "Offline · No ads · No tracking") { navigateTo(SettingsRoute.PRIVACY) })
    })

    section(root, "More") {
        addView(actionRow("Open-source licences", true) {
            AlertDialog.Builder(this@buildAboutRoute)
                .setTitle("Open-source licences")
                .setMessage(assets.open("licenses.txt").bufferedReader().readText())
                .setPositiveButton("Close", null)
                .show()
        })
        addView(fullDivider())
        addView(actionRow("Report an issue on GitHub", true, accentInk) {
            openRelease("https://github.com/mdadeel/Keyora/issues")
        })
        addView(fullDivider())
        addView(actionRow("Phone keyboard settings", true) { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) })
        addView(fullDivider())
        addView(actionRow("Reset settings", true, danger) { confirmReset() })
    }
}

private fun KeyoraSettingsActivity.confirmReset() {
    AlertDialog.Builder(this)
        .setTitle("Reset preferences?")
        .setMessage("Restores the theme, layout and typing defaults. Your learned words, shortcuts, clipboard and API key are kept.")
        .setNegativeButton("Cancel", null)
        .setPositiveButton("Reset") { _, _ ->
            prefs.themeId = KeyoraThemes.AUTO
            prefs.autoCorrect = true
            prefs.autoCapitals = true
            prefs.doubleSpacePeriod = true
            prefs.emojiSuggestions = true
            prefs.glideTyping = true
            prefs.languages = listOf("en", "banglish", "bn")
            prefs.language = "en"
            prefs.latinLayout = "qwerty"
            prefs.keySound = false
            prefs.resetLayoutDefaults()
            prefs.hapticEnabled = true
            prefs.hapticLevel = 2
            prefs.keySoundName = "soft"
            prefs.keySoundVolume = 50
            prefs.wordSuggestions = true
            prefs.learnWords = true
            prefs.inlineCalc = true
            prefs.clipOnStrip = true
            prefs.clipRetentionHours = 0
            prefs.banglaLayout = "probhat"
            prefs.skinTone = 0
            prefs.skipOtp = true
            prefs.incognito = false
            prefs.bgPhoto = false
            runCatching { java.io.File(filesDir, KeyoraPrefs.PHOTO_FILE).delete() }
            UserModel.applyPacks(this, prefs.banglish)
            Toast.makeText(this, "Preferences reset", Toast.LENGTH_SHORT).show()
            renderRoute()
        }
        .show()
}

internal fun KeyoraSettingsActivity.buildPrivacyRoute(root: LinearLayout) {
    fun bullets(items: List<String>, target: LinearLayout) {
        items.forEach { bullet ->
            target.addView(TextView(target.context).apply {
                text = "•  $bullet"
                textSize = 13.5f
                setTextColor(textMain)
                setLineSpacing(0f, 1.18f)
                setPadding(dp(4), dp(4), dp(4), dp(4))
            })
        }
    }

    section(root, "Why Keyora is private") {
        bullets(listOf(
            "Core typing (English, Banglish, বাংলা, swipe, autocorrect) works 100% offline",
            "No ads, no account, no analytics, and no Keyora servers",
            "Open source under GPL-3.0 so anyone can inspect the code",
            "Android cloud backup is turned off for Keyora data"
        ), this)
    }

    section(root, "Manage") {
        setPadding(0, dp(4), 0, dp(4))
        addView(makeNavRow("words", "Your words", "Export, import or forget learned words") { navigateTo(SettingsRoute.WORDS) })
        addView(divider())
        addView(makeNavRow("vault", "Clipboard", "Retention, OTP skipping and clearing") { navigateTo(SettingsRoute.VAULT) })
        addView(divider())
        addView(makeNavRow("ai", "Quiet AI", "BYOK API key and provider URL") { navigateTo(SettingsRoute.AI) })
        addView(divider())
        addView(makeNavRow("keyboard", "About", "Version, updates and licences") { navigateTo(SettingsRoute.ABOUT) })
    }

    section(root, "What stays on this phone") {
        addView(cardNote(
            listOf(
                "•  Learned words and Avro choices stay in a local file you can export or delete",
                "•  Learning stops in password fields, private tabs, and when paused",
                "•  Copied text and photos stay on this phone until you delete them",
                "•  One-time codes, passwords and API keys it recognises aren't saved to the clipboard, unless you turn that off"
            ).joinToString("\n")
        ))
    }

    section(root, "Optional network uses") {
        addView(cardNote(
            listOf(
                "•  Downloading an extra language's word list from GitHub, and a better one on Wi-Fi after an update of Keyora (SHA-256 verified, then offline)",
                "•  Checking GitHub for updates when you tap Check for updates, or turn on update alerts or automatic updates (signature checked before installing)",
                "•  Voice typing, which uses your phone's speech service after you tap Voice, until you add Keyora's offline one",
                "•  Downloading the models for offline voice typing from Hugging Face (SHA-256 verified), only when you add them; with them your voice stays on this phone",
                "•  Quiet AI, which shows your text first and sends it directly to your provider with your encrypted API key",
                "",
                "Keyora only uses the internet for the optional actions above."
            ).joinToString("\n")
        ))
    }
}
