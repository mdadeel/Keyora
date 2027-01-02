package com.keyora.ime.settings

import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.keyora.ime.ai.ByokAiClient
import com.keyora.ime.theme.KeyoraType
import kotlinx.coroutines.launch

internal fun KeyoraSettingsActivity.buildAiRoute(root: LinearLayout) {
    val statusCard = card(14, 12).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(View(context).apply {
            background = rounded(if (ai.isConfigured) success else textMuted, 99f)
            layoutParams = LinearLayout.LayoutParams(dp(9), dp(9)).apply { rightMargin = dp(10) }
        })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(context).apply {
                text = if (ai.isConfigured) "API key saved securely" else "No API key configured"
                textSize = 14f
                typeface = KeyoraType.of(context, 600)
                setTextColor(textMain)
            })
            addView(TextView(context).apply {
                text = "Direct HTTPS · Encrypted with Android Keystore"
                textSize = 12f
                setTextColor(textMuted)
            })
        })
    }
    root.addView(statusCard)

    section(root, "Where your text goes") {
        addView(TextView(context).apply {
            text = "Straight from this phone to the provider you choose below, with your own key. There is no Keyora server in between.\n\n" +
                "The keyboard shows you the text first and sends it only when you tap a style. After that, the provider's own privacy policy applies."
            textSize = 13f
            setTextColor(textMuted)
            setLineSpacing(0f, 1.2f)
        })
    }

    val formCard = card()
    root.addView(sectionLabel("Provider"))
    val baseUrlInput = makeInput("https://openrouter.ai/api/v1", ai.baseUrl)
    val modelInput = makeInput("openai/gpt-4o-mini", ai.model)
    val apiKeyInput = makeInput("Paste API key", ai.apiKey, password = true)

    val presets = listOf(
        Triple("OpenRouter", "https://openrouter.ai/api/v1", "openai/gpt-4o-mini"),
        Triple("OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
        Triple("Groq", "https://api.groq.com/openai/v1", "llama-3.1-8b-instant")
    )
    val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    val chipViews = mutableListOf<Pair<String, TextView>>()
    fun refreshChips() {
        val currentUrl = baseUrlInput.text.toString().trim().trimEnd('/')
        chipViews.forEach { (url, tv) ->
            val on = currentUrl.equals(url, ignoreCase = true)
            tv.isSelected = on
            tv.setTextColor(if (on) accentInk else textMain)
            tv.background = ripple(secondaryBg, 99f, if (on) accentInk else cardStroke, if (on) 1.5f else 0f)
        }
    }
    presets.forEach { (label, url, mdl) ->
        val tv = TextView(this).apply {
            text = label
            textSize = 12.5f
            typeface = KeyoraType.of(context, 600)
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(38)
            setPadding(dp(14), dp(7), dp(14), dp(7))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(8) }
            setOnClickListener {
                baseUrlInput.setText(url)
                modelInput.setText(mdl)
                refreshChips()
            }
        }
        chipViews += url to tv
        chipRow.addView(tv)
    }
    refreshChips()
    formCard.addView(HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) }
        addView(chipRow)
    })

    formCard.addView(fieldLabel("Base URL (OpenAI-compatible)"))
    formCard.addView(baseUrlInput)
    formCard.addView(fieldLabel("Model ID"))
    formCard.addView(modelInput)
    formCard.addView(fieldLabel("API Key"))
    formCard.addView(apiKeyInput)

    var showKey = false
    formCard.addView(TextView(this).apply {
        text = "Show API Key"
        textSize = 12.5f
        typeface = KeyoraType.of(context, 600)
        setTextColor(accentInk)
        setPadding(dp(2), dp(2), dp(2), dp(12))
        setOnClickListener {
            showKey = !showKey
            apiKeyInput.inputType = if (showKey) {
                // Still a password to the keyboard, so it is never learned or saved
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            } else {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            apiKeyInput.setSelection(apiKeyInput.text.length)
            text = if (showKey) "Hide API Key" else "Show API Key"
        }
    })

    formCard.addView(pillButton("Save AI Settings", true) {
        val url = baseUrlInput.text.toString().trim().trimEnd('/')
        val mdl = modelInput.text.toString().trim()
        val key = apiKeyInput.text.toString().trim()
        if (!ByokAiClient.isHttpsUrl(url)) {
            Toast.makeText(this, "Base URL must start with https://", Toast.LENGTH_SHORT).show()
            return@pillButton
        }
        if (mdl.isEmpty()) {
            Toast.makeText(this, "Enter a model ID", Toast.LENGTH_SHORT).show()
            return@pillButton
        }
        ai.baseUrl = url
        ai.model = mdl
        ai.apiKey = key
        Toast.makeText(this, if (key.isEmpty()) "Saved without an API key" else "AI settings saved", Toast.LENGTH_SHORT).show()
        renderRoute()
    }.apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) }
    })

    val testButton = pillButton("Test connection", false) {}
    testButton.setOnClickListener {
        val url = baseUrlInput.text.toString().trim().trimEnd('/')
        val key = apiKeyInput.text.toString().trim()
        testButton.isEnabled = false
        testButton.text = "Testing…"
        lifecycleScope.launch {
            val result = ai.testConnection(url, key)
            if (isFinishing || isDestroyed) return@launch
            testButton.isEnabled = true
            testButton.text = "Test connection"
            result.onSuccess {
                Toast.makeText(this@buildAiRoute, "Connection succeeded", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(this@buildAiRoute, err.message ?: "Connection failed", Toast.LENGTH_LONG).show()
            }
        }
    }
    formCard.addView(testButton.apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = if (ai.isConfigured) dp(8) else 0 }
    })

    if (ai.isConfigured) {
        formCard.addView(pillButton("Clear API Key", false) {
            AlertDialog.Builder(this@buildAiRoute)
                .setTitle("Clear API key?")
                .setMessage("Removes the saved key from this phone. Quiet AI will stay off until you add another key.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Clear") { _, _ ->
                    ai.apiKey = ""
                    Toast.makeText(this@buildAiRoute, "API key cleared", Toast.LENGTH_SHORT).show()
                    renderRoute()
                }
                .show()
        }.apply {
            setTextColor(danger)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        })
    }
    root.addView(formCard)
}
