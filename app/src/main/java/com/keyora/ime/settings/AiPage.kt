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
import com.keyora.ime.ai.ByokAiClient
import com.keyora.ime.theme.KeyoraType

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
    presets.forEach { (label, url, mdl) ->
        chipRow.addView(TextView(this).apply {
            text = label
            textSize = 12.5f
            typeface = KeyoraType.of(context, 600)
            setTextColor(textMain)
            background = rounded(secondaryBg, 99f)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(8) }
            setOnClickListener {
                baseUrlInput.setText(url)
                modelInput.setText(mdl)
            }
        })
    }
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
        if (!ByokAiClient.isHttpsUrl(url)) {
            Toast.makeText(this, "Base URL must start with https://", Toast.LENGTH_SHORT).show()
            return@pillButton
        }
        ai.baseUrl = url
        ai.model = modelInput.text.toString()
        ai.apiKey = apiKeyInput.text.toString()
        Toast.makeText(this, "AI settings saved", Toast.LENGTH_SHORT).show()
        renderRoute()
    }.apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = if (ai.isConfigured) dp(8) else 0 }
    })

    if (ai.isConfigured) {
        formCard.addView(pillButton("Clear API Key", false) {
            ai.apiKey = ""
            Toast.makeText(this, "API key cleared", Toast.LENGTH_SHORT).show()
            renderRoute()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        })
    }
    root.addView(formCard)
}
