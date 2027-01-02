package com.keyora.ime.settings

import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.keyora.ime.features.Letters
import com.keyora.ime.features.UserModel
import com.keyora.ime.theme.KeyoraType
import com.keyora.ime.ui.KeyoraIcons
import kotlinx.coroutines.launch

private const val WORDS_SHOWN = 100

internal fun KeyoraSettingsActivity.buildWordsRoute(root: LinearLayout) {
    val model = UserModel.shared(this)
    var learned = model.learned()
    section(root, "Learning") {
        addView(makeToggleRow("Learn new words", "Off: words already learned stay, nothing new is added", prefs.learnWords) { prefs.learnWords = it })
        addView(TextView(context).apply {
            text = "Everything stays on this phone and stops in password fields and private tabs. Hold a suggestion above the keys to forget it."
            textSize = 12.5f
            setTextColor(textMuted)
            setPadding(dp(4), dp(8), dp(4), dp(4))
        })
        addView(TextView(context).apply {
            text = "Words: ${learned.size} · Word pairs: ${model.pairCount()}"
            textSize = 13.5f
            typeface = KeyoraType.of(context, 600)
            setTextColor(accentInk)
            setPadding(dp(4), dp(10), dp(4), dp(2))
        })
    }

    section(root, "Words") {
        val search = makeInput("Search your words…", "")
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fun populate() {
            list.removeAllViews()
            val q = search.text.toString().trim().lowercase()
            val matches = learned.filter { q.isEmpty() || q in it.first.lowercase() }
            matches.take(WORDS_SHOWN).forEachIndexed { i, (word, count) ->
                if (i > 0) list.addView(fullDivider())
                list.addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(TextView(context).apply {
                        text = word
                        textSize = 14.5f
                        setTextColor(textMain)
                        setPadding(dp(4), dp(10), dp(4), dp(10))
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(TextView(context).apply {
                        text = "$count×"
                        textSize = 12.5f
                        setTextColor(textMuted)
                    })
                    addView(KeyoraIcons.ToolIconView(context, "trash", textMuted).apply {
                        contentDescription = "Forget $word"
                        background = rowRipple(99f)
                        setOnClickListener {
                            model.forget(word)
                            model.save()
                            prefs.learnedWords = prefs.learnedWords - word.lowercase()
                            learned = model.learned()
                            populate()
                        }
                    }, LinearLayout.LayoutParams(dp(48), dp(48)))
                })
            }
            val note = when {
                matches.isEmpty() && q.isEmpty() -> "Nothing learned yet. Type with Keyora and your words appear here."
                matches.isEmpty() -> "No matches for “$q”."
                matches.size > WORDS_SHOWN -> "And ${matches.size - WORDS_SHOWN} more. Search to find them."
                else -> return
            }
            list.addView(TextView(context).apply {
                text = note
                textSize = 12.5f
                setTextColor(textMuted)
                setPadding(dp(4), dp(10), dp(4), dp(4))
            })
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = populate()
            override fun afterTextChanged(s: Editable?) = Unit
        })
        addView(actionRow("Add a word", true, accentInk) { showAddWord() })
        addView(actionRow("Export words", learned.isNotEmpty(), accentInk) { exportWords.launch("keyora-words.tsv") })
        addView(actionRow("Import words", true, accentInk) { importWords.launch(arrayOf("text/tab-separated-values", "text/plain", "application/octet-stream")) })
        if (learned.isNotEmpty()) addView(search.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8); bottomMargin = dp(4)
            }
        })
        populate()
        addView(list)
    }
    if (learned.isNotEmpty()) root.addView(pillButton("Forget everything learned", false) { confirmForget() })
}

internal fun KeyoraSettingsActivity.showAddWord() {
    val input = EditText(this).apply { hint = "A name, place or word"; isSingleLine = true; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS }
    val box = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(input) }
    AlertDialog.Builder(this)
        .setTitle("Add a word")
        .setView(box)
        .setNegativeButton("Cancel", null)
        .setPositiveButton("Add") { _, _ ->
            val model = UserModel.shared(this)
            if (model.add(input.text.toString().trim())) {
                prefs.learnedWords = prefs.learnedWords + Letters.lower(input.text.toString().trim())
                model.save()
                renderRoute()
            } else Toast.makeText(this, "Add one word, letters only", Toast.LENGTH_SHORT).show()
        }
        .show()
}

internal fun KeyoraSettingsActivity.confirmForget() {
    AlertDialog.Builder(this)
        .setTitle("Forget learned words?")
        .setMessage("Keyora forgets every word and phrase it learned from your typing. This can't be undone.")
        .setNegativeButton("Cancel", null)
        .setPositiveButton("Forget") { _, _ ->
            UserModel.shared(this).apply { forgetAll(); save() }
            prefs.learnedWords = emptySet()
            renderRoute()
        }
        .show()
}
