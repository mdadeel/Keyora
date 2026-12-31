package com.keyora.ime.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Outline
import android.graphics.Region
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.keyora.ime.theme.KeyoraPrefs

/** Where a floating keyboard's edge goes along [free] pixels of room, as a share of it; close to either end it snaps there. */
internal fun floatShare(at: Float, free: Float, snap: Float): Float = when {
    free <= 0f || at <= snap -> 0f
    at >= free - snap -> 1f
    else -> at / free
}

/**
 * Holds the keys and the panel over them. Docked, it is as tall as the keys. Floating, it fills the screen, shows
 * nothing outside the keyboard and lets touches there through to the app (see [touchable]).
 */
@SuppressLint("ViewConstructor")
class KeyboardFrame(
    context: Context,
    private val prefs: KeyoraPrefs,
    private val keyboard: KeyoraKeyboardView,
    drawer: View
) : FrameLayout(context) {
    private val panel = FrameLayout(context)
    private val density = resources.displayMetrics.density
    private var navLeft = 0
    private var navRight = 0
    private var navBottom = 0
    private var top = 0

    /** Where a finger is holding the keyboard, until it lets go. */
    private var heldX: Float? = null
    private var heldY = 0f

    val floating: Boolean get() = prefs.layoutMode == KeyoraPrefs.FLOAT

    init {
        panel.addView(keyboard, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        panel.addView(drawer, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        panel.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, 16f * density)
        }
        addView(panel)
        keyboard.frame = this
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            navLeft = bars.left
            navRight = bars.right
            navBottom = bars.bottom
            top = bars.top
            if (floating) requestLayout()
            insets
        }
    }

    private val freeX get() = (width - navLeft - navRight - panel.width).coerceAtLeast(0)
    private val freeY get() = (height - top - navBottom - panel.height).coerceAtLeast(0)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        if (!floating) {
            panel.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), getChildMeasureSpec(heightMeasureSpec, 0, ViewGroup.LayoutParams.WRAP_CONTENT))
            return setMeasuredDimension(w, panel.measuredHeight)
        }
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) resources.displayMetrics.heightPixels else MeasureSpec.getSize(heightMeasureSpec)
        val panelW = minOf((prefs.floatWidthDp * density).toInt(), w - navLeft - navRight)
        panel.measure(MeasureSpec.makeMeasureSpec(panelW, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.AT_MOST))
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val on = floating
        panel.clipToOutline = on
        panel.elevation = if (on) 8f * density else 0f
        keyboard.alpha = if (on) prefs.floatAlpha else 1f
        if (!on) return panel.layout(0, 0, panel.measuredWidth, panel.measuredHeight)
        val roomX = (r - l - navLeft - navRight - panel.measuredWidth).coerceAtLeast(0)
        val roomY = (b - t - top - navBottom - panel.measuredHeight).coerceAtLeast(0)
        val x = navLeft + (heldX?.toInt()?.coerceIn(0, roomX) ?: (prefs.floatX * roomX).toInt())
        val y = top + (if (heldX != null) heldY.toInt().coerceIn(0, roomY) else (prefs.floatY * roomY).toInt())
        panel.layout(x, y, x + panel.measuredWidth, y + panel.measuredHeight)
    }

    /** The keyboard's place now, for [hold]. */
    fun place(): Pair<Float, Float> = (panel.left - navLeft).toFloat() to (panel.top - top).toFloat()

    /** Keeps the top left corner at [x], [y] while a finger moves or resizes the keyboard. */
    fun hold(x: Float, y: Float) {
        heldX = x
        heldY = y
        requestLayout()
    }

    fun release() {
        if (heldX == null) return
        val (x, y) = place()
        prefs.floatX = floatShare(x, freeX.toFloat(), SNAP_DP * density)
        prefs.floatY = floatShare(y, freeY.toFloat(), SNAP_DP * density)
        heldX = null
        requestLayout()
    }

    /** The part of the window that takes touches while floating. */
    fun touchable(region: Region) {
        val at = IntArray(2)
        panel.getLocationInWindow(at)
        region.set(at[0], at[1], at[0] + panel.width, at[1] + panel.height)
    }

    private companion object {
        const val SNAP_DP = 14f
    }
}
