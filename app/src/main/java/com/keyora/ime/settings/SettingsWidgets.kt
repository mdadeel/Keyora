package com.keyora.ime.settings

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.keyora.ime.R
import com.keyora.ime.theme.KeyoraTheme
import com.keyora.ime.theme.KeyoraThemes
import com.keyora.ime.theme.KeyoraType
import com.keyora.ime.ui.KeyoraIcons
import com.keyora.ime.ui.KeyoraKeyboardListener
import com.keyora.ime.ui.KeyoraKeyboardView
import kotlin.math.max

internal fun KeyoraSettingsActivity.rounded(fill: Int, radiusDp: Float, strokeColor: Int = 0, strokeDp: Float = 0f): GradientDrawable =
    GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dpF(radiusDp)
        if (strokeColor != 0 && strokeDp > 0f) {
            setStroke(dpF(strokeDp).toInt().coerceAtLeast(1), strokeColor)
        }
    }

internal fun KeyoraSettingsActivity.ripple(fill: Int, radiusDp: Float, strokeColor: Int = 0, strokeDp: Float = 0f): Drawable {
    val content = rounded(fill, radiusDp, strokeColor, strokeDp)
    val mask = rounded(Color.WHITE, radiusDp)
    return RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(textMain, 0x1A)), content, mask)
}

internal fun KeyoraSettingsActivity.rowRipple(radiusDp: Float = 12f): Drawable =
    RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(textMain, 0x1A)), null, rounded(Color.WHITE, radiusDp))

internal fun KeyoraSettingsActivity.buildHomeHeader(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    setBackgroundColor(bg)
    addView(ImageView(context).apply {
        setImageResource(R.mipmap.ic_launcher)
        contentDescription = "Keyora icon"
        clipToOutline = true
        background = rounded(Color.parseColor("#11151B"), 12f)
        scaleType = ImageView.ScaleType.CENTER_CROP
        layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { rightMargin = dp(12) }
    })
    addView(LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        addView(TextView(context).apply {
            text = "Keyora"
            textSize = 22f
            typeface = KeyoraType.of(context, 700)
            setTextColor(textMain)
        })
        addView(TextView(context).apply {
            text = "Your keyboard, set your way"
            textSize = 12f
            setTextColor(textMuted)
        })
    })
}

internal fun KeyoraSettingsActivity.buildSubpageHeader(title: String): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    setBackgroundColor(bg)
    addView(KeyoraIcons.ToolIconView(context, "prev", textMain).apply {
        contentDescription = "Back"
        // Looks 38dp wide but answers over the full 48dp
        background = InsetDrawable(ripple(secondaryBg, 99f), dp(5))
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { leftMargin = -dp(5); rightMargin = dp(7) }
        setOnClickListener { navigateBack() }
    })
    addView(TextView(context).apply {
        text = title
        textSize = 22f
        typeface = KeyoraType.of(context, 700)
        setTextColor(textMain)
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    })
}

internal fun KeyoraSettingsActivity.card(padH: Int = 16, padV: Int = 14): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    background = rounded(cardBg, 18f, cardStroke, 1f)
    setPadding(dp(padH), dp(padV), dp(padH), dp(padV))
    layoutParams = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(12) }
}

internal fun KeyoraSettingsActivity.divider(): View = View(this).apply {
    setBackgroundColor(cardStroke)
    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1).coerceAtLeast(1)).apply {
        leftMargin = dp(52)
    }
}

internal fun KeyoraSettingsActivity.fullDivider(): View = View(this).apply {
    setBackgroundColor(cardStroke)
    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1).coerceAtLeast(1))
}

/** A titled group: the title sits on the page, its settings in the card under it. */
internal fun KeyoraSettingsActivity.section(root: LinearLayout, title: String, body: LinearLayout.() -> Unit) {
    root.addView(sectionLabel(title).apply { setPadding(dp(6), dp(8), dp(6), dp(8)) })
    root.addView(card(14, 6).apply {
        body()
        // Rows bring their own space; loose text and boxes need some at the card's edges
        fun tight(view: View?, space: Int) = view is EditText || view is Button || space < dp(8)
        val top = if (tight(getChildAt(0), getChildAt(0)?.paddingTop ?: 0)) dp(12) else paddingTop
        val last = getChildAt(childCount - 1)
        setPadding(paddingLeft, top, paddingRight, if (tight(last, last?.paddingBottom ?: 0)) dp(10) else paddingBottom)
    })
}

internal fun KeyoraSettingsActivity.sectionLabel(text: String) = TextView(this).apply {
    this.text = text
    textSize = 15.5f
    typeface = KeyoraType.of(context, 700)
    setTextColor(textMain)
    ViewCompat.setAccessibilityHeading(this, true)
    setPadding(dp(4), dp(4), dp(4), dp(8))
}

internal fun KeyoraSettingsActivity.fieldLabel(text: String) = TextView(this).apply {
    this.text = text
    textSize = 12f
    typeface = KeyoraType.of(context, 600)
    setTextColor(textMuted)
    setPadding(dp(2), dp(4), 0, dp(4))
}

internal fun KeyoraSettingsActivity.pillButton(label: String, primary: Boolean, fillOverride: Int? = null, onClick: () -> Unit) =
    Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 13.5f
        typeface = KeyoraType.of(context, 600)
        setTextColor(if (primary) accentFg else textMain)
        background = ripple(fillOverride ?: if (primary) accent else secondaryBg, 12f)
        stateListAnimator = null
        setPadding(dp(14), dp(11), dp(14), dp(11))
        minimumHeight = dp(48)
        setOnClickListener { onClick() }
    }

internal fun KeyoraSettingsActivity.makeInput(hintText: String, value: String, password: Boolean = false) = EditText(this).apply {
    hint = hintText
    setText(value)
    textSize = 13.5f
    setTextColor(textMain)
    setHintTextColor(textMuted)
    background = rounded(inputBg, 10f, cardStroke, 1f)
    setPadding(dp(12), dp(11), dp(12), dp(11))
    isSingleLine = true
    inputType = if (password) {
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    } else {
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    }
    layoutParams = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(8) }
}

/** High-contrast, accessible toggle pill (avoids muted Android Switch track alpha). */
internal fun KeyoraSettingsActivity.makeToggleRow(
    title: String,
    subtitle: String? = null,
    initial: Boolean,
    onToggle: (Boolean) -> Unit
): LinearLayout {
    var checked = initial
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isClickable = true
        isFocusable = true
        minimumHeight = dp(48)
        background = rowRipple()
        setPadding(dp(4), dp(10), dp(4), dp(10))
    }

    val textCol = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            rightMargin = dp(12)
        }
        addView(TextView(context).apply {
            text = title
            textSize = 14.5f
            setTextColor(textMain)
        })
        if (!subtitle.isNullOrBlank()) {
            addView(TextView(context).apply {
                text = subtitle
                textSize = 12f
                setTextColor(textMuted)
                setPadding(0, dp(2), 0, 0)
            })
        }
    }

    val track = FrameLayout(this).apply {
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(28))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    val thumb = View(this).apply {
        background = rounded(Color.WHITE, 99f)
        elevation = dpF(1f)
        layoutParams = FrameLayout.LayoutParams(dp(22), dp(22)).apply {
            gravity = Gravity.CENTER_VERTICAL
        }
    }
    track.addView(thumb)

    ViewCompat.setAccessibilityDelegate(row, object : AccessibilityDelegateCompat() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = Switch::class.java.name
            info.isCheckable = true
            info.isChecked = checked
        }
    })

    fun renderState() {
        val offColor = Color.parseColor(if (isDark) "#5C726A" else "#84938C")
        track.background = rounded(if (checked) accent else offColor, 99f)
        thumb.background = rounded(if (checked) accentFg else Color.WHITE, 99f)
        val lp = thumb.layoutParams as FrameLayout.LayoutParams
        lp.marginStart = if (checked) dp(23) else dp(3)
        thumb.layoutParams = lp
        row.contentDescription = title
    }
    renderState()

    row.addView(textCol)
    row.addView(track)
    row.setOnClickListener {
        checked = !checked
        renderState()
        onToggle(checked)
    }
    return row
}

internal fun KeyoraSettingsActivity.makeSliderRow(
    title: String,
    subtitle: String? = null,
    initialText: String,
    max: Int,
    progress: Int,
    onProgress: (Int, TextView) -> Unit
): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dp(4), dp(8), dp(4), dp(8))
    val valueView = TextView(context).apply {
        text = initialText
        textSize = 13f
        typeface = KeyoraType.of(context, 600)
        setTextColor(accentInk)
    }
    addView(LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(context).apply {
                text = title
                textSize = 14.5f
                setTextColor(textMain)
            })
            if (!subtitle.isNullOrBlank()) {
                addView(TextView(context).apply {
                    text = subtitle
                    textSize = 12f
                    setTextColor(textMuted)
                })
            }
        })
        addView(valueView)
    })
    addView(SeekBar(context).apply {
        this.max = max
        this.progress = progress
        contentDescription = title
        progressTintList = ColorStateList.valueOf(accent)
        thumbTintList = ColorStateList.valueOf(accent)
        setPadding(dp(4), dp(10), dp(4), dp(2))
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                onProgress(p, valueView)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })
    })
}

internal fun KeyoraSettingsActivity.makeNavRow(
    icon: String,
    title: String,
    subtitle: String,
    onClick: () -> Unit
): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    isClickable = true
    isFocusable = true
    minimumHeight = dp(56)
    background = rowRipple()
    contentDescription = "$title, $subtitle"
    setPadding(dp(14), dp(11), dp(14), dp(11))
    setOnClickListener { onClick() }

    addView(KeyoraIcons.ToolIconView(context, icon, textMain).apply {
        background = rounded(secondaryBg, 11f)
        layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { rightMargin = dp(12) }
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    })

    addView(LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        addView(TextView(context).apply {
            text = title
            textSize = 15f
            typeface = KeyoraType.of(context, 600)
            setTextColor(textMain)
        })
        addView(TextView(context).apply {
            text = subtitle
            textSize = 12.5f
            setTextColor(textMuted)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(1), 0, 0)
        })
    })

    addView(KeyoraIcons.ToolIconView(context, "next", textMuted).apply {
        layoutParams = LinearLayout.LayoutParams(dp(16), dp(16)).apply { leftMargin = dp(8) }
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    })
}

/** The real keyboard, drawn with the current settings but not touchable. */
internal fun KeyoraSettingsActivity.keyboardPreview(sample: KeyoraTheme? = null): KeyoraKeyboardView {
    // Never called in preview mode, so a do-nothing stand-in is enough
    val unused = java.lang.reflect.Proxy.newProxyInstance(classLoader, arrayOf(KeyoraKeyboardListener::class.java)) { _, _, _ -> null }
    return KeyoraKeyboardView(this, prefs, unused as KeyoraKeyboardListener, preview = true, sample = sample).apply {
        clipToOutline = true
        background = rounded(bg, 14f)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
}

/** A card that shows [title] and [peek] until tapped, then [body], which is built the first time it opens. */
internal fun KeyoraSettingsActivity.foldCard(title: String, note: String?, peek: View?, body: LinearLayout.() -> Unit): LinearLayout = card(12, 6).apply {
    val chevron = KeyoraIcons.ToolIconView(context, "down", textMuted).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    val inside = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    val header = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(48)
        background = rowRipple()
        isClickable = true
        isFocusable = true
        addView(TextView(context).apply {
            text = title
            textSize = 15f
            typeface = KeyoraType.of(context, 600)
            setTextColor(textMain)
            setPadding(dp(4), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        note?.let { addView(TextView(context).apply { tag = "note"; text = it; textSize = 12.5f; setTextColor(textMuted); setPadding(0, 0, dp(4), 0) }) }
        addView(chevron, LinearLayout.LayoutParams(dp(28), dp(28)))
    }
    fun show(open: Boolean) {
        if (open && inside.childCount == 0) { inside.body(); applyFont(inside) }
        inside.visibility = if (open) View.VISIBLE else View.GONE
        peek?.visibility = if (open) View.GONE else View.VISIBLE
        chevron.rotation = if (open) 180f else 0f
        header.contentDescription = "$title, ${if (open) "expanded" else "collapsed"}"
    }
    header.setOnClickListener {
        val open = openFolds.add(title)
        if (!open) openFolds.remove(title)
        show(open)
    }
    addView(header)
    peek?.let { addView(it) }
    addView(inside)
    show(title in openFolds)
}

internal fun KeyoraSettingsActivity.cardNote(note: String) = TextView(this).apply {
    text = note
    textSize = 12.5f
    setTextColor(textMuted)
    setPadding(dp(4), dp(2), dp(4), dp(8))
}

/** Collapsible explanation tucked at the bottom of the card or section it explains. */
internal fun KeyoraSettingsActivity.readMore(text: String): LinearLayout {
    val body = TextView(this).apply {
        this.text = text
        textSize = 12.5f
        setTextColor(textMuted)
        setLineSpacing(0f, 1.18f)
        visibility = View.GONE
        setPadding(dp(4), dp(2), dp(4), dp(8))
    }
    val chevron = KeyoraIcons.ToolIconView(this, "down", accentInk).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    val label = TextView(this).apply {
        this.text = "Read more"
        textSize = 12.5f
        typeface = KeyoraType.of(context, 600)
        setTextColor(accentInk)
    }
    val trigger = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(40)
        background = rowRipple(8f)
        isClickable = true
        isFocusable = true
        setPadding(dp(4), dp(4), dp(8), dp(4))
        addView(label)
        addView(chevron, LinearLayout.LayoutParams(dp(18), dp(18)).apply { leftMargin = dp(4) })
    }
    var open = false
    fun update() {
        body.visibility = if (open) View.VISIBLE else View.GONE
        label.text = if (open) "Read less" else "Read more"
        chevron.rotation = if (open) 180f else 0f
        trigger.contentDescription = if (open) "Read less" else "Read more"
    }
    update()
    trigger.setOnClickListener {
        open = !open
        update()
    }
    return LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(trigger, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(body)
    }
}

internal fun KeyoraSettingsActivity.rowTitle(title: String) = TextView(this).apply {
    text = title
    textSize = 14.5f
    setTextColor(textMain)
    setPadding(dp(4), dp(10), dp(4), 0)
}

/**
 * One bar split into choices, with one chosen. Returns the row and a function that redraws which one is chosen.
 * [quiet] is for tabs: they pick what the page shows and change no setting, so they stay uncoloured.
 */
internal fun KeyoraSettingsActivity.choiceRow(labels: List<String>, selected: () -> Int, quiet: Boolean = false, onPick: (Int) -> Unit): Pair<LinearLayout, () -> Unit> {
    val buttons = labels.map { label ->
        TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minHeight = dp(48)
        }
    }
    val refresh = {
        buttons.forEachIndexed { i, b ->
            val on = i == selected()
            b.isSelected = on
            b.typeface = KeyoraType.of(this, if (on) 700 else 500)
            b.setTextColor(if (!on) textMuted else if (quiet) textMain else accentFg)
            // The chosen part looks 42dp high but every part answers over 48dp
            b.background = if (on) InsetDrawable(ripple(if (quiet) cardBg else accent, 9f), dp(3)) else InsetDrawable(rowRipple(9f), dp(3))
            b.contentDescription = if (on) "${b.text}, selected" else b.text
        }
    }
    refresh()
    val row = LinearLayout(this).apply {
        setPadding(dp(4), dp(8), dp(4), dp(8))
        addView(LinearLayout(context).apply {
            background = rounded(secondaryBg, 12f)
            buttons.forEachIndexed { i, b ->
                b.setOnClickListener { onPick(i); refresh() }
                addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    return row to refresh
}

/** [preview] in a card that the page keeps above its scrolling list. */
internal fun KeyoraSettingsActivity.pinnedPreview(preview: View) = card(8, 8).apply {
    addView(preview)
    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        .apply { setMargins(dp(16), dp(2), dp(16), dp(8)) }
}

/** A tappable text row inside a card. */
internal fun KeyoraSettingsActivity.actionRow(label: String, enabled: Boolean, color: Int = textMain, onTap: () -> Unit) = TextView(this).apply {
    text = label
    textSize = 14f
    typeface = KeyoraType.of(context, 600)
    setTextColor(color)
    alpha = if (enabled) 1f else 0.4f
    gravity = Gravity.CENTER_VERTICAL
    minHeight = dp(48)
    maxLines = 1
    ellipsize = TextUtils.TruncateAt.END
    setPadding(dp(4), dp(12), dp(4), dp(12))
    if (enabled) {
        background = rowRipple()
        isClickable = true
        isFocusable = true
        setOnClickListener { onTap() }
    }
}
