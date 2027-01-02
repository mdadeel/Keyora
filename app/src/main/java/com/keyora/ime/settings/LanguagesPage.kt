package com.keyora.ime.settings

import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.keyora.ime.data.WordLists
import com.keyora.ime.features.Languages
import com.keyora.ime.features.UserModel
import com.keyora.ime.theme.KeyoraPrefs
import com.keyora.ime.theme.KeyoraType
import com.keyora.ime.ui.KeyoraIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun KeyoraSettingsActivity.buildLanguagesRoute(root: LinearLayout) {
    fun note(words: String) = TextView(this).apply {
        text = words
        textSize = 12.5f
        setTextColor(textMuted)
        setPadding(dp(4), 0, dp(4), dp(8))
    }
    val picked = prefs.languages
    section(root, "Your languages") {
        if (picked.size > 1) addView(note("Hold the space bar and slide to switch. Use the arrows to change the order."))
        picked.forEachIndexed { i, code ->
            if (i > 0) addView(fullDivider())
            val language = Languages.of(context, code)
            val missing = language != null && !WordLists.has(context, language)
            val row = when {
                missing && adding == code -> languageRow(Languages.name(context, code), "Word list missing", "Adding…", null)
                missing -> languageRow(Languages.name(context, code), "Word list missing", "Download") { addLanguage(code) }
                else -> languageRow(Languages.name(context, code), if (language == null) builtIn(code) else "On this phone, works offline", "Remove", if (picked.size > 1) ({ removeLanguage(code) }) else null)
            }
            if (picked.size > 1) {
                val moveUp = KeyoraIcons.ToolIconView(context, "up", if (i > 0) textMuted else cardStroke).apply {
                    contentDescription = "Move ${Languages.name(context, code)} up"
                    isEnabled = i > 0
                    if (i > 0) {
                        background = rowRipple(99f)
                        setOnClickListener {
                            val list = picked.toMutableList()
                            list[i] = list[i - 1].also { list[i - 1] = list[i] }
                            prefs.languages = list
                            redrawLanguages()
                        }
                    }
                }
                val moveDown = KeyoraIcons.ToolIconView(context, "down", if (i < picked.lastIndex) textMuted else cardStroke).apply {
                    contentDescription = "Move ${Languages.name(context, code)} down"
                    isEnabled = i < picked.lastIndex
                    if (i < picked.lastIndex) {
                        background = rowRipple(99f)
                        setOnClickListener {
                            val list = picked.toMutableList()
                            list[i] = list[i + 1].also { list[i + 1] = list[i] }
                            prefs.languages = list
                            redrawLanguages()
                        }
                    }
                }
                row.addView(moveUp, LinearLayout.LayoutParams(dp(40), dp(44)))
                row.addView(moveDown, LinearLayout.LayoutParams(dp(40), dp(44)))
            }
            addView(row)
        }
    }

    val layoutSummary = prefs.languages
        .map { if (it == "bn") "bn" else if (Languages.of(this, it) == null) "en" else it }
        .distinct()
        .filter { Languages.of(this, it)?.latin != false }
        .map { code -> layoutName(if (code == "bn") prefs.banglaLayout else prefs.layoutOf(Languages.of(this, code))) }
        .distinct()
        .joinToString(" · ")

    section(root, "Options") {
        addView(makeToggleRow("Remember the language per app", "Each app opens in the language you last used there", prefs.perAppLanguage) { prefs.perAppLanguage = it })
        addView(fullDivider())
        addView(actionRow(if (layoutSummary.isNotEmpty()) "Letter layout ($layoutSummary)" else "Letter layout", true, accentInk) { pickLayoutLanguage() })
        if ("bn" in picked || "banglish" in picked) {
            addView(fullDivider())
            addView(actionRow("Avro typing guide", true, accentInk) { showAvroGuide() })
        }
    }

    section(root, "Add a language") {
        addView(note("Keyora downloads its word list from GitHub once, then it works offline. These languages are in beta: tell us on GitHub what reads wrong."))
        val rest = (listOf("en", "banglish", "bn").map { Triple(it, Languages.name(context, it), builtIn(it)) } +
            Languages.all(context).map { Triple(it.code, it.name, "${it.english}${if (it.code == "vi") " (Telex)" else ""} · ${it.bytes / 1000} KB") })
            .filter { it.first !in picked }
        val searchBox = makeInput("Search languages…", "")
        val listHost = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fun populate(query: String) {
            listHost.removeAllViews()
            val q = query.trim().lowercase()
            val matches = rest.filter { (code, name, detail) ->
                q.isEmpty() || q in name.lowercase() || q in detail.lowercase() || q in code.lowercase()
            }
            if (matches.isEmpty()) {
                listHost.addView(TextView(context).apply {
                    text = "No languages match “$query”."
                    textSize = 13f
                    setTextColor(textMuted)
                    setPadding(dp(4), dp(12), dp(4), dp(12))
                })
                return
            }
            matches.forEachIndexed { i, (code, name, detail) ->
                if (i > 0) listHost.addView(fullDivider())
                listHost.addView(if (adding == code) languageRow(name, detail, "Adding…", null) else languageRow(name, detail, "Add") { addLanguage(code) })
            }
            applyFont(listHost)
        }
        if (rest.size > 6) {
            searchBox.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = populate(s?.toString().orEmpty())
                override fun afterTextChanged(s: Editable?) = Unit
            })
            addView(searchBox)
        }
        populate("")
        addView(listHost)
    }
}

internal fun KeyoraSettingsActivity.builtIn(code: String) = when (code) {
    "banglish" -> "English letters, writes Bangla (Avro): ami is আমি · Built in"
    "bn" -> "Bangla letters on the keys (${layoutName(prefs.banglaLayout)}) · Built in"
    else -> "Built in"
}

internal fun KeyoraSettingsActivity.languageRow(name: String, detail: String, action: String, onTap: (() -> Unit)?) = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    minimumHeight = dp(52)
    if (onTap != null) background = rowRipple()
    setPadding(dp(4), dp(10), dp(4), dp(10))
    contentDescription = if (action == "Adding…" || onTap != null) "$action $name, $detail" else "$name, $detail"
    isFocusable = true
    addView(LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        addView(TextView(context).apply { text = name; textSize = 14.5f; setTextColor(textMain) })
        addView(TextView(context).apply { text = detail; textSize = 12f; setTextColor(textMuted); setPadding(0, dp(2), 0, 0) })
    })
    if (onTap != null || action == "Adding…") addView(TextView(context).apply {
        text = action
        textSize = 14f
        typeface = KeyoraType.of(context, 600)
        setTextColor(if (action == "Remove" || onTap == null) textMuted else accentInk)
        setPadding(dp(12), dp(6), 0, dp(6))
    })
    onTap?.let { tap -> setOnClickListener { tap() } }
}

internal fun KeyoraSettingsActivity.addLanguage(code: String) {
    if (adding != null) return
    if (code !in prefs.languages && prefs.languages.size >= KeyoraPrefs.MAX_LANGUAGES) {
        Toast.makeText(this, "Up to ${KeyoraPrefs.MAX_LANGUAGES} languages. Remove one first", Toast.LENGTH_SHORT).show()
        return
    }
    val language = Languages.of(this, code)
    if (language == null || WordLists.has(this, language)) return languageAdded(code)
    adding = code
    redrawLanguages()
    lifecycleScope.launch {
        val result = withContext(Dispatchers.IO) { WordLists.download(applicationContext, language) }
        adding = null
        result.onSuccess { languageAdded(code) }.onFailure {
            Log.w("Keyora", "Couldn't download $code", it)
            redrawLanguages()
            val why = if (it is java.io.IOException) "Connect to the internet to add ${language.name}" else "${language.name} didn't download. Try again later"
            Toast.makeText(this@addLanguage, why, Toast.LENGTH_LONG).show()
        }
    }
}

internal fun KeyoraSettingsActivity.languageAdded(code: String) {
    prefs.languages = (prefs.languages + code).distinct()
    UserModel.applyPacks(this, prefs.banglish)
    redrawLanguages()
    Toast.makeText(this, "${Languages.name(this, code)} added", Toast.LENGTH_SHORT).show()
}

internal fun KeyoraSettingsActivity.removeLanguage(code: String) {
    val language = Languages.of(this, code)
    val name = Languages.name(this, code)
    AlertDialog.Builder(this)
        .setTitle("Remove $name?")
        .setMessage(if (language == null) "You can add it back any time." else "Its word list is deleted from this phone. Words Keyora learned from you stay, and you can add it back any time.")
        .setNegativeButton("Cancel", null)
        .setPositiveButton("Remove") { _, _ ->
            prefs.languages = prefs.languages - code
            prefs.languagesOffered += code
            // If the active language was removed, persist the fallback the getter picked
            prefs.language = prefs.language
            UserModel.applyPacks(this, prefs.banglish)
            language?.let { WordLists.remove(this, it) }
            redrawLanguages()
        }
        .show()
}

/** Shows the page again without losing the place in it. */
internal fun KeyoraSettingsActivity.redrawLanguages() = redraw(SettingsRoute.LANGUAGES)

internal fun KeyoraSettingsActivity.pickLayoutLanguage() {
    // Banglish types on the English letters; বাংলা chooses between Probhat and Unijoy
    val codes = prefs.languages.ifEmpty { listOf("en") }.map { if (it == "bn") "bn" else if (Languages.of(this, it) == null) "en" else it }.distinct()
        // The other scripts have one layout each
        .filter { Languages.of(this, it)?.latin != false }
    if (codes.isEmpty()) return Toast.makeText(this, "${Languages.name(this, prefs.language)} has one layout", Toast.LENGTH_SHORT).show()
    if (codes.size == 1) return pickLayout(codes[0])
    AlertDialog.Builder(this)
        .setTitle("Letter layout for")
        .setItems(codes.map { code ->
            val current = if (code == "bn") prefs.banglaLayout else prefs.layoutOf(Languages.of(this, code))
            "${Languages.name(this, code)}: ${layoutName(current)}"
        }.toTypedArray()) { _, i -> pickLayout(codes[i]) }
        .show()
}

internal fun KeyoraSettingsActivity.pickLayout(code: String) {
    if (code == "bn") {
        val options = KeyoraPrefs.BANGLA_LAYOUTS
        AlertDialog.Builder(this)
            .setTitle("বাংলা layout")
            .setSingleChoiceItems(options.map(::layoutName).toTypedArray(), options.indexOf(prefs.banglaLayout)) { d, i ->
                prefs.banglaLayout = options[i]
                d.dismiss()
                redrawLanguages()
            }
            .show()
        return
    }
    val language = Languages.of(this, code)
    val options = (listOfNotNull(language?.layout) + KeyoraPrefs.LATIN_LAYOUTS).distinct()
    AlertDialog.Builder(this)
        .setTitle("${Languages.name(this, code)} letters")
        .setSingleChoiceItems(options.map(::layoutName).toTypedArray(), options.indexOf(prefs.layoutOf(language))) { d, i ->
            prefs.setLayout(language, options[i])
            d.dismiss()
            redrawLanguages()
        }
        .show()
}

internal fun KeyoraSettingsActivity.layoutName(layout: String) = if (layout in KeyoraPrefs.LATIN_LAYOUTS) layout.uppercase() else layout.replaceFirstChar(Char::uppercaseChar)
