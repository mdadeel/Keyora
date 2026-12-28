package com.keyora.ime.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.TextView
import com.keyora.ime.theme.KeyoraTheme
import com.keyora.ime.theme.KeyoraType

/** Shared building blocks for the panels that open over the keyboard. */
class PanelKit(val context: Context, val theme: KeyoraTheme) {
    private val density = context.resources.displayMetrics.density
    fun dp(v: Int): Int = (v * density).toInt()

    fun shape(fill: Int, radius: Int, strokeColor: Int = 0): GradientDrawable = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radius * density
        if (strokeColor != 0) setStroke(dp(2), strokeColor)
    }

    fun pressable(fill: Int, radius: Int, strokeColor: Int = 0): Drawable =
        RippleDrawable(ColorStateList.valueOf(theme.keyActive), shape(fill, radius, strokeColor), shape(-1, radius))

    fun text(value: String, size: Float, color: Int = theme.keyText, weight: Int = 500): TextView = TextView(context).apply {
        text = value
        textSize = size
        typeface = KeyoraType.of(context, weight)
        setTextColor(color)
        includeFontPadding = false
    }

    fun button(label: String, size: Float = 13f, active: Boolean = false, spoken: String = label, onClick: () -> Unit): TextView =
        text(label, size, if (active) theme.accentFg else theme.keyText, 600).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            contentDescription = spoken
            isSelected = active
            background = pressable(if (active) theme.accent else theme.keyBg, 11)
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener { onClick() }
        }

    /** Puts the icon [id] before a button's label. */
    fun lead(button: TextView, id: String, color: Int = theme.keyText) {
        val side = dp(15)
        button.setCompoundDrawablesRelative(KeyoraIcons.IconDrawable(id, density, color).apply { setBounds(0, 0, side, side) }, null, null, null)
        button.compoundDrawablePadding = dp(5)
    }

    fun icon(id: String, spoken: String, active: Boolean = false, onClick: () -> Unit): View = KeyoraIcons.ToolIconView(context, id, if (active) theme.accentFg else theme.keyText).apply {
        contentDescription = spoken
        background = pressable(if (active) theme.accent else theme.keyFnBg, 11)
        setOnClickListener { onClick() }
    }
}
