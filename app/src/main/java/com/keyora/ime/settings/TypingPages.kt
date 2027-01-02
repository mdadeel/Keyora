package com.keyora.ime.settings

import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.keyora.ime.features.Languages
import com.keyora.ime.R
import com.keyora.ime.theme.KeyoraType
import com.keyora.ime.voice.VoiceModels
import com.keyora.ime.voice.VoicePack
import java.util.Locale
import kotlinx.coroutines.launch

internal fun KeyoraSettingsActivity.buildTypingRoute(root: LinearLayout) {
    section(root, "Try it") {
        addView(makeInput("Type or swipe here to test", ""))
    }

    section(root, "Corrections") {
        addView(rowTitle("Autocorrect"))
        addView(choiceRow(listOf("Off", "Gentle", "Strong"), { if (!prefs.autoCorrect) 0 else if (prefs.strongCorrect) 2 else 1 }) {
            prefs.autoCorrect = it > 0
            prefs.strongCorrect = it == 2
        }.first)
        addView(cardNote("Gentle fixes only sure slips like “teh”. Banglish is never changed. Press delete right after a fix to undo it."))
        addView(fullDivider())
        addView(makeToggleRow("Auto-capitals", "Start sentences with a capital letter", prefs.autoCapitals) { prefs.autoCapitals = it })
    }

    section(root, "Suggestions") {
        addView(makeToggleRow("Word suggestions", "Offer words above the keys while you type", prefs.wordSuggestions) { prefs.wordSuggestions = it })
        addView(fullDivider())
        addView(makeToggleRow("Emoji suggestions", "Type love and ❤️ waits above the keys", prefs.emojiSuggestions) { prefs.emojiSuggestions = it })
        addView(fullDivider())
        addView(makeToggleRow("Calculator", "Type 24*15= and the answer waits above the keys", prefs.inlineCalc) { prefs.inlineCalc = it })
    }

    section(root, "Swipe") {
        addView(makeToggleRow("Swipe typing", "Slide across the letters to type a word", prefs.glideTyping) { prefs.glideTyping = it })
    }

    section(root, "More") {
        setPadding(0, dp(4), 0, dp(4))
        addView(makeNavRow("edit_pad", "Gestures & shortcuts", "Space bar, delete and text shortcuts") { navigateTo(SettingsRoute.GESTURES) })
    }
}

internal fun KeyoraSettingsActivity.buildGesturesRoute(root: LinearLayout) {
    section(root, "Space bar") {
        addView(makeToggleRow("Slide to move the cursor", null, prefs.spaceCursor) { prefs.spaceCursor = it })
        addView(fullDivider())
        addView(makeToggleRow("Double-space full stop", "Tap space twice to end a sentence", prefs.doubleSpacePeriod) { prefs.doubleSpacePeriod = it })
    }

    section(root, "Delete") {
        addView(makeToggleRow("Slide to delete whole words", "Off: letter by letter", prefs.backspaceWords) { prefs.backspaceWords = it })
        addView(fullDivider())
        addView(rowTitle("Speed when held"))
        addView(choiceRow(listOf("Slow", "Normal", "Fast"), { prefs.backspaceSpeed }) { prefs.backspaceSpeed = it }.first)
    }

    section(root, "Text shortcuts") {
        addView(TextView(context).apply {
            text = "Type a short word and its full text appears first on the strip, e.g. “addr” for your address."
            textSize = 12.5f
            setTextColor(textMuted)
            setPadding(dp(4), 0, dp(4), dp(8))
        })
        prefs.textShortcuts.toSortedMap().forEach { (key, value) ->
            addView(actionRow("$key → ${value.replace('\n', ' ')}", true) {
                showEditShortcut(key, value)
            })
            addView(fullDivider())
        }
        addView(actionRow("Add a shortcut", true, accentInk) { showAddShortcut() })
    }

    root.addView(foldCard("Gesture guide", null, null) {
        val rows = listOf(
            "Hold a key" to "Numbers and symbols. Z, X, C, V and A also offer undo, cut, copy, paste and select all",
            "Spacebar slide" to "Slide left or right to move the cursor",
            "Hold the spacebar, then slide" to "Shows your languages above the bar. Slide to one and let go to switch",
            "Backspace drag" to "Slide left from backspace to select what to delete, slide back to select less, lift to delete. Undo brings it back",
            "Hold ?123" to "Opens the tools, also while the toolbar is hidden",
            "Hold a toolbar icon" to "Lifts it so you can drag it. Move it along the bar, or drop it below to take it off",
            "Hold a suggestion" to "Forgets a word Keyora learned, like a typo that keeps coming back"
        )
        rows.forEachIndexed { idx, (key, desc) ->
            if (idx > 0) addView(fullDivider())
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(4), dp(10), dp(4), dp(10))
                addView(TextView(context).apply {
                    text = key
                    textSize = 14f
                    typeface = KeyoraType.of(context, 600)
                    setTextColor(textMain)
                })
                addView(TextView(context).apply {
                    text = desc
                    textSize = 12.5f
                    setTextColor(textMuted)
                    setPadding(0, dp(2), 0, 0)
                })
            })
        }
    })
}

internal fun KeyoraSettingsActivity.buildVoiceRoute(root: LinearLayout) {
    section(root, "On this phone") {
        addView(makeToggleRow("Offline voice typing", "Hears which language you speak and adds punctuation, without sending your voice anywhere", prefs.voiceTest) {
            prefs.voiceTest = it
            // Turned off here, Voice doesn't ask again
            prefs.voiceOffered = if (it) emptySet() else VoiceModels.PACKS.flatMap { pack -> pack.languages }.toSet()
            if (it) VoiceModels.fetchMissing(context) else VoiceModels.remove(context)
            redraw(SettingsRoute.VOICE)
        })
        val usedMb = VoiceModels.usedBytes(context) / 1_000_000
        addView(cardNote(
            when {
                !prefs.voiceTest -> "While this is off, Voice uses your phone's own speech service."
                VoiceModels.ready(context) -> "Ready. Tap Voice above the keys and speak. Using about $usedMb MB on this phone."
                else -> "Downloads ${VoiceModels.missing(context, VoiceModels.languages(prefs)).sumOf { it.bytes } / 1_000_000} MB by itself, once, on Wi-Fi. Until then Voice uses your phone's own speech service."
            }
        ))
    }
    if (!prefs.voiceTest) return
    fun name(language: String) = if (language == "bn") "Bangla" else Locale.forLanguageTag(language.substringBefore('-')).getDisplayLanguage(Locale.ENGLISH)
    val spoken = (Languages.phoneTags() + Languages.countryTags()).map { tag -> tag.substringBefore('-').let { if (it == "nb" || it == "nn") "no" else it } }
    // The languages of the user lead, also where several share a model
    val yours = VoiceModels.languages(prefs) + spoken
    fun place(language: String) = yours.indexOf(language.substringBefore('-')).let { if (it < 0) yours.size else it }
    fun row(pack: VoicePack, into: LinearLayout) {
        val names = pack.languages.sortedBy(::place).map(::name).distinct()
        val note = if (pack.name == "bn.tzf") "and English words mixed in" else names.drop(1).joinToString().ifEmpty { null }?.let { "also $it" }
        val downloading = VoiceModels.isDownloading(pack)
        val installed = VoiceModels.isInstalled(this, pack)
        val status = when {
            downloading -> "Downloading…"
            installed -> "Ready"
            else -> "${pack.bytes / 1_000_000} MB"
        }
        into.addView(languageRow(names[0], listOfNotNull(status, note).joinToString(" · "), if (downloading) "Adding…" else if (installed) "Remove" else "Add") {
            if (downloading) return@languageRow
            if (installed) {
                prefs.voiceOffered += pack.languages
                VoiceModels.remove(this, pack) {
                    if (!isFinishing && !isDestroyed) redraw(SettingsRoute.VOICE)
                }
            } else {
                VoiceModels.fetch(this, pack) { ok ->
                    if (!isFinishing && !isDestroyed) {
                        if (!ok) Toast.makeText(this, "Couldn't download ${names[0]}. Check your connection and try again", Toast.LENGTH_LONG).show()
                        redraw(SettingsRoute.VOICE)
                    }
                }
                redraw(SettingsRoute.VOICE)
            }
        })
    }
    val (first, others) = VoiceModels.PACKS.partition { pack -> VoiceModels.added(this, pack) || pack.languages.any { place(it) < yours.size } }
    section(root, "For you") {
        first.sortedBy { pack -> pack.languages.minOf(::place) }.forEachIndexed { i, pack ->
            if (i > 0) addView(fullDivider())
            row(pack, this)
        }
        addView(cardNote("Add only what you speak: each one takes space. Turn one off to free it again."))
    }
    section(root, "All languages") {
        others.sortedBy { name(it.languages[0]) }.forEachIndexed { i, pack ->
            if (i > 0) addView(fullDivider())
            row(pack, this)
        }
        addView(cardNote("You can speak these even without a keyboard for them. Keyora also offers one when it hears it."))
    }
}

internal fun KeyoraSettingsActivity.buildBackupRoute(root: LinearLayout) {
    section(root, "One file for a new phone") {
        addView(TextView(context).apply {
            text = "Holds your settings, shortcuts and learned words. Copied text goes in only if you choose; copied photos and the AI key never do."
            textSize = 12.5f
            setTextColor(textMuted)
            setPadding(dp(4), 0, dp(4), dp(8))
        })
        addView(actionRow("Save a backup", true, accentInk) { backupClips = false; saveBackup.launch("keyora-backup.json") })
        addView(fullDivider())
        addView(actionRow("Save a backup with copied text", true, accentInk) {
            AlertDialog.Builder(this@buildBackupRoute)
                .setTitle("Include copied text?")
                .setMessage("Everything in your clipboard history goes into the file as plain text, including anything private you copied. Keep the file somewhere safe. Copied photos aren't included.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Include it") { _, _ -> backupClips = true; saveBackup.launch("keyora-backup.json") }
                .show()
        })
        addView(fullDivider())
        addView(actionRow("Restore from a backup", true, accentInk) {
            AlertDialog.Builder(this@buildBackupRoute)
                .setTitle("Restore a backup?")
                .setMessage("Your current settings, shortcuts and learned words are replaced by the ones in the file. Any copied text in it is added to your clipboard.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Choose file") { _, _ -> openBackup.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
                .show()
        })
    }
}

/** Offline mini reference for Banglish (Avro); opens from the Languages page. */
internal fun KeyoraSettingsActivity.showAvroGuide() {
    val guide = """
        Banglish (Avro) turns Latin letters into বাংলা as you type. বাংলা types letters directly (Probhat).

        Consonants (capital letters matter)
        k ক · kh খ · g গ · gh ঘ · Ng ঙ · c চ · ch ছ · j জ · jh ঝ · NG ঞ
        T ট · Th ঠ · D ড · Dh ঢ · N ণ · t ত · th থ · d দ · dh ধ · n ন · p প · ph/f ফ · b ব · bh/v ভ · m ম
        z য · r র · l ল · sh/S শ · Sh ষ · R ড় · Rh ঢ় · y/Y য়

        Vowels (alone → vowel, after a consonant → kar)
        o অ · a আ/া · i ই/ি · I, ee ঈ/ী · u, oo উ/ু · U ঊ/ূ · rri ঋ/ৃ · e এ/ে · OI ঐ/ৈ · O ও/ো · OU ঔ/ৌ
        o after a consonant is usually silent: kemon → কেমন

        Joining and signs
        kkh or kx → ক্ষ · gg → জ্ঞ · ng → ং · ^ → ঁ · : → ঃ · $ → ৳ · t`` → ৎ · ,, → ্‌
        Consonant + r → র-ফলা (kri → ক্রি) · + y → য-ফলা (kya → ক্যা) · rr after a vowel → রেফ (korrmo → কর্ম)
        Clusters join automatically: onto → অন্ত, sk → স্ক, bondhu → বন্ধু. The offline word list picks real spellings: amra → আমরা, bhalo → ভালো, ag`lano → আগলানো.

        Escaping and symbols
        After a consonant, ` makes the next vowel stand alone: ek`i → একই, k`i → কই, am`ra → আমরা
        ` also gives a literal symbol: :` → :, ^` → ^, .` → .
        On the keyboard, tap 123 → More symbols for `, or hold ' and slide to `.

        Numbers
        0–9 → ০–৯. A full stop between digits stays . (1.5 → ১.৫).

        Everything here works offline, and the suggestion you pick is remembered on this phone.
    """.trimIndent()
    AlertDialog.Builder(this)
        .setTitle("Avro typing guide")
        .setMessage(guide)
        .setPositiveButton("Close", null)
        .show()
}

internal fun KeyoraSettingsActivity.showAddShortcut() = showEditShortcut(null, "")

internal fun KeyoraSettingsActivity.showEditShortcut(existingKey: String?, existingValue: String) {
    val key = EditText(this).apply {
        hint = "Shortcut, e.g. addr"
        setText(existingKey.orEmpty())
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    }
    val value = EditText(this).apply {
        hint = "Full text"
        setText(existingValue)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
    }
    val box = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), 0)
        addView(key)
        addView(value)
    }
    AlertDialog.Builder(this)
        .setTitle(if (existingKey == null) "New text shortcut" else "Edit shortcut")
        .setView(box)
        .apply {
            if (existingKey != null) setNeutralButton("Delete") { _, _ ->
                prefs.textShortcuts = prefs.textShortcuts - existingKey
                renderRoute()
            }
        }
        .setNegativeButton("Cancel", null)
        .setPositiveButton("Save") { _, _ ->
            // Only letters: the strip matches the word being typed
            val raw = key.text.toString().trim().lowercase()
            val k = raw.filter { it.isLetter() || it == '\'' }
            val v = value.text.toString().trim()
            if (k.isEmpty() || v.isEmpty()) return@setPositiveButton Toast.makeText(this, "Add both a shortcut and its text", Toast.LENGTH_SHORT).show()
            if (k != raw) Toast.makeText(this, "Saved as “$k” (shortcuts use letters only)", Toast.LENGTH_SHORT).show()
            val base = if (existingKey != null && existingKey != k) prefs.textShortcuts - existingKey else prefs.textShortcuts
            prefs.textShortcuts = base + (k to v)
            renderRoute()
        }
        .show()
}
