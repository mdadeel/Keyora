package com.keyora.ime.settings

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.keyora.ime.features.KeyFeedback
import com.keyora.ime.features.Languages
import com.keyora.ime.features.UserModel
import com.keyora.ime.theme.KeyoraPrefs
import com.keyora.ime.theme.KeyoraThemes
import com.keyora.ime.theme.KeyoraType
import com.keyora.ime.ui.KeyoraIcons
import com.keyora.ime.updates.UpdateChecker
import com.keyora.ime.voice.VoiceModels

internal fun KeyoraSettingsActivity.buildHomeRoute(root: LinearLayout) {
    val enabled = isKeyoraEnabled()
    val selected = isKeyoraSelected()
    val versionCode = currentVersionCode()
    val lastSeen = prefs.lastSeenVersionCode
    val clips = vault.count()
    val learnedCount = UserModel.shared(this).learnedCount()

    if (!(enabled && selected)) {
        showingSetup = true
        return buildSetup(root, enabled)
    }

    // Returning users who already set up Keyora before guided onboarding existed skip straight to Home
    if (lastSeen == 0 && (learnedCount > 0 || clips > 0)) prefs.onboardingDone = true
    // 1.6.0 and older didn't note their version, but Android knows an update from a first install
    val updated = lastSeen == 0 && runCatching { packageManager.getPackageInfo(packageName, 0).run { lastUpdateTime > firstInstallTime } }.getOrDefault(false)
    if (lastSeen == 0 && !updated && versionCode > 0) prefs.lastSeenVersionCode = versionCode
    val showWhatsNew = updated || KeyoraPrefs.shouldShowWhatsNew(lastSeen, versionCode)
    if (showWhatsNew) prefs.onboardingDone = true

    showingSetup = !prefs.onboardingDone
    if (showingSetup) return buildOnboardingFinish(root)

    if (showWhatsNew) {
        section(root, "Updated to ${currentVersion()}") {
            addView(TextView(context).apply {
                text = "Your learned words ($learnedCount), clipboard pins, theme and settings stayed intact."
                textSize = 13.5f
                setTextColor(textMain)
                setPadding(dp(4), dp(2), dp(4), dp(8))
            })
            listOf(
                "12 more languages in beta, such as Russian, Hindi, Arabic and Korean. Add them in Languages",
                "If Keyora has your phone's own language, it offers to add it here",
                "Shorter settings pages: gestures, keys, games, voice typing and backup have their own",
                "Swiping and Banglish suggestions pick everyday words more often",
                "Offline voice typing in more than 70 languages. Tap Voice and Keyora offers yours"
            ).forEach { line ->
                addView(TextView(context).apply {
                    text = "•  $line"
                    textSize = 12.5f
                    setTextColor(textMuted)
                    setPadding(dp(4), dp(2), dp(4), dp(2))
                })
            }
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(10), 0, 0)
                addView(pillButton("Dismiss", true) {
                    prefs.lastSeenVersionCode = versionCode
                    renderRoute()
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
                addView(pillButton("Your words", false) {
                    prefs.lastSeenVersionCode = versionCode
                    navigateTo(SettingsRoute.WORDS)
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            })
        }
    }

    val ofPhone = Languages.ofPhone(Languages.phoneTags(), Languages.all(this))
    (ofPhone + Languages.ofPhone(Languages.countryTags(), Languages.all(this))).firstOrNull { it.code !in prefs.languages && it.code !in prefs.languagesOffered }?.let { language ->
        section(root, "Type in ${language.name}?") {
            addView(TextView(context).apply {
                text = (if (language in ofPhone) "Your phone uses ${language.english}, and Keyora can too." else "Many people where you are write ${language.english}, and Keyora can too.") +
                    " The ${language.bytes / 1000} KB word list is downloaded once."
                textSize = 13.5f
                setTextColor(textMain)
                setPadding(dp(4), dp(2), dp(4), dp(10))
            })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(pillButton("Add ${language.name}", true) {
                    navigateTo(SettingsRoute.LANGUAGES)
                    addLanguage(language.code)
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
                addView(pillButton("No thanks", false) {
                    prefs.languagesOffered += language.code
                    renderRoute()
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            })
        }
    }

    root.addView(makeInput("Try it: type here", "").apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        background = rounded(cardBg, 14f, cardStroke, 1f)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        (layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(12)
    })

    // Grouped navigation cards in Keyora's default design language
    val typingStatus = buildList {
        add(if (prefs.autoCorrect) "Autocorrect on" else "Autocorrect off")
        add(if (prefs.glideTyping) "Swipe on" else "Swipe off")
    }.joinToString(" · ")
    val soundStatus = listOf(
        if (prefs.keySound) KeyFeedback.SOUNDS.getValue(prefs.keySoundName) + " sound" else "Sound off",
        if (prefs.hapticEnabled) "Vibration on" else "Vibration off"
    ).joinToString(" · ")
    val groups = listOf(
        listOf(
            Triple("avro", SettingsRoute.LANGUAGES, prefs.languages.joinToString(" · ") { Languages.name(this, it) }),
            Triple("edit_pad", SettingsRoute.TYPING, typingStatus),
            Triple("num_row", SettingsRoute.PREFERENCES, if (prefs.showNumberRow) "Number row on" else "Number row off")
        ),
        listOf(
            Triple("theme", SettingsRoute.THEME, if (prefs.themeId == KeyoraThemes.AUTO) "Follows your phone" else prefs.theme.name),
            Triple("sound", SettingsRoute.FEEDBACK, soundStatus)
        ),
        listOfNotNull(
            Triple("vault", SettingsRoute.VAULT, if (prefs.incognito) "Paused, $clips saved" else "$clips saved"),
            Triple("words", SettingsRoute.WORDS, if (prefs.learnWords) "$learnedCount learned" else "Learning off, $learnedCount kept"),
            Triple("voice", SettingsRoute.VOICE, if (prefs.voiceTest) "Offline, on this phone" else "Your phone's speech service").takeIf { VoiceModels.supported(this) },
            Triple("ai", SettingsRoute.AI, if (ai.isConfigured) "Ready" else "Needs your API key")
        ),
        listOf(
            Triple("download", SettingsRoute.BACKUP, "Save or restore your settings and words"),
            Triple("incog", SettingsRoute.PRIVACY, "Offline · No ads · No tracking"),
            Triple("keyboard", SettingsRoute.ABOUT,
                if (UpdateChecker.isNewer(prefs.lastNotifiedUpdate, currentVersion())) "Update ${prefs.lastNotifiedUpdate} is available" else "Version, updates and licences")
        )
    )
    groups.forEach { rows ->
        root.addView(card(0, 4).apply {
            rows.forEachIndexed { i, (icon, route, status) ->
                if (i > 0) addView(divider())
                addView(makeNavRow(icon, route.title, status) { navigateTo(route) })
            }
        })
    }
}

internal fun KeyoraSettingsActivity.buildSetup(root: LinearLayout, enabled: Boolean) {
    val hasBanglaLocale = Languages.phoneTags().any { it.startsWith("bn") } || Languages.countryTags().any { it.startsWith("bn") }
    root.addView(TextView(this).apply {
        text = if (hasBanglaLocale) "Type Bangla and English without fighting autocorrect" else "A fast, private keyboard that stays offline"
        textSize = 26f
        typeface = KeyoraType.of(context, 700)
        setTextColor(textMain)
        setPadding(dp(4), dp(12), dp(4), dp(8))
    })
    root.addView(LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(dp(4), 0, dp(4), dp(14))
        listOf("Offline", "No ads", "No account").forEachIndexed { i, label ->
            addView(TextView(context).apply {
                text = label
                textSize = 12f
                typeface = KeyoraType.of(context, 600)
                setTextColor(accentInk)
                background = rounded(secondaryBg, 99f)
                setPadding(dp(12), dp(5), dp(12), dp(5))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (i > 0) marginStart = dp(8)
            })
        }
    })
    root.addView(card(8, 8).apply { addView(keyboardPreview()) })

    fun step(done: Boolean, current: Boolean, title: String, detail: String, button: String, run: () -> Unit) = card(18, 16).apply {
        alpha = if (current || done) 1f else 0.5f
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            if (done) addView(KeyoraIcons.ToolIconView(context, "done", accentInk).apply {
                importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { rightMargin = dp(8) })
            addView(TextView(context).apply {
                text = title
                textSize = 17f
                typeface = KeyoraType.of(context, 700)
                setTextColor(if (done) accentInk else textMain)
            })
        })
        if (done) return@apply
        addView(TextView(context).apply {
            text = detail
            textSize = 14f
            setTextColor(textMuted)
            setPadding(0, dp(6), 0, dp(14))
        })
        addView(pillButton(button, current, onClick = run).apply { isEnabled = current })
    }
    root.addView(step(enabled, !enabled, "1. Turn on Keyora", "Android shows a standard warning for every keyboard you add. Keyora keeps what you type on this phone.", "Open keyboard settings") {
        startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
    })
    root.addView(step(false, enabled, "2. Choose Keyora", "Pick Keyora from the list to start typing with it.", "Choose keyboard") {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
    })
}

internal fun KeyoraSettingsActivity.buildOnboardingFinish(root: LinearLayout) {
    root.addView(LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(8), dp(4), dp(10))
        addView(TextView(context).apply {
            text = "You are set"
            textSize = 26f
            typeface = KeyoraType.of(context, 700)
            setTextColor(textMain)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(TextView(context).apply {
            text = "Skip"
            textSize = 14f
            typeface = KeyoraType.of(context, 600)
            setTextColor(accentInk)
            setPadding(dp(12), dp(8), dp(4), dp(8))
            setOnClickListener {
                prefs.onboardingDone = true
                renderRoute()
            }
        })
    })

    section(root, "Try mixed typing") {
        addView(TextView(context).apply {
            text = "On the English keyboard, mix in Bangla in English letters. Try “ami kal office e jabo, meeting ta importnat”: only the English typo is fixed, and one backspace undoes it."
            textSize = 13f
            setTextColor(textMuted)
            setPadding(dp(4), 0, dp(4), dp(8))
        })
        addView(makeInput("Tap here to test Keyora", "").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        })
    }

    section(root, "Type in Bangla") {
        addView(TextView(context).apply {
            text = "Banglish: English letters, type ami for আমি (Avro). বাংলা: Bangla letters on the keys (Probhat). Hold the space bar to switch."
            textSize = 12.5f
            setTextColor(textMuted)
            setPadding(dp(4), 0, dp(4), dp(8))
        })
    }

    section(root, "Pick a theme") {
        val preview = keyboardPreview()
        addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
        val starterIds = listOf(KeyoraThemes.AUTO, "keyora-day", "liquid-glass-dark", "shapla", "arc-armor", "clover-jelly")
        val chipViews = mutableListOf<Pair<String, TextView>>()
        fun refreshChips() {
            chipViews.forEach { (id, tv) ->
                val selected = prefs.themeId == id
                tv.isSelected = selected
                tv.typeface = KeyoraType.of(this@buildOnboardingFinish, if (selected) 700 else 500)
                tv.setTextColor(if (selected) accentInk else textMain)
                tv.background = ripple(if (selected) secondaryBg else cardBg, 99f, if (selected) accentInk else cardStroke, if (selected) 1.5f else 1f)
            }
        }
        addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                starterIds.forEachIndexed { i, id ->
                    val label = if (id == KeyoraThemes.AUTO) "Auto" else KeyoraThemes.byId(id).name
                    val swatchColor = if (id == KeyoraThemes.AUTO) accent else KeyoraThemes.byId(id).accent
                    val tv = TextView(context).apply {
                        text = label
                        textSize = 12.5f
                        gravity = Gravity.CENTER_VERTICAL
                        minHeight = dp(40)
                        setPadding(dp(12), dp(7), dp(12), dp(7))
                        val dot = rounded(swatchColor, 99f, cardStroke, 0.8f).apply { setBounds(0, 0, dp(10), dp(10)) }
                        compoundDrawablePadding = dp(7)
                        setCompoundDrawablesRelative(dot, null, null, null)
                        setOnClickListener {
                            prefs.themeId = id
                            refreshChips()
                            preview.refreshAppearance()
                        }
                    }
                    chipViews += id to tv
                    addView(tv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        if (i > 0) marginStart = dp(6)
                    })
                }
            })
        })
        refreshChips()
    }

    root.addView(pillButton("Finish & open settings", true) {
        prefs.onboardingDone = true
        renderRoute()
    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        bottomMargin = dp(8)
    })

    root.addView(LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(pillButton("Your words", false) {
            prefs.onboardingDone = true
            navigateTo(SettingsRoute.WORDS)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        addView(pillButton("Why it's private", false) {
            prefs.onboardingDone = true
            navigateTo(SettingsRoute.PRIVACY)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    })
}
