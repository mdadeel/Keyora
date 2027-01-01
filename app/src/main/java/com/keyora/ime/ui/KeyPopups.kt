package com.keyora.ime.ui

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.RectF
import android.view.animation.PathInterpolator
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max

/** What opens above a held key: the letter, its other characters, and the languages above the space bar. */
internal class KeyPopups(private val state: KeyboardState, private val brush: Brush) {
    private val theme get() = state.theme
    private val width get() = state.width
    private val density get() = state.density
    private val fill = brush.fill
    private val stroke = brush.stroke
    private val textPaint = brush.textPaint
    private val iconPaint = brush.iconPaint
    private val iconFillPaint = brush.iconFillPaint
    private val keyFont = brush.keyFont
    private val labelFont = brush.labelFont
    private fun dp(v: Float) = state.dp(v)
    private fun drawFitted(canvas: Canvas, text: String, cx: Float, cy: Float, size: Float, maxW: Float, optical: Boolean = false) =
        brush.drawFitted(canvas, text, cx, cy, size, maxW, optical)
    val popupRect = RectF()
    val shadowRect = RectF()

    private fun popupPanel(canvas: Canvas, r: RectF, alpha: Float) {
        val a = alpha.coerceIn(0f, 1f)
        val radius = dp(14f)
        // Two lightweight layered shadows avoid GPU blur stalls from setShadowLayer / saveLayerAlpha
        val shadowBase = if (theme.isDark) 0x40000000 else 0x1A000000
        fill.color = shadowBase
        fill.alpha = (fill.alpha * a).toInt()
        shadowRect.set(r.left - dp(1f), r.top + dp(2f), r.right + dp(1f), r.bottom + dp(5f))
        canvas.drawRoundRect(shadowRect, radius + dp(1f), radius + dp(1f), fill)
        shadowRect.set(r.left, r.top + dp(1f), r.right, r.bottom + dp(2.5f))
        canvas.drawRoundRect(shadowRect, radius, radius, fill)

        // See-through keys get a solid popup: the key colour laid over the background, so text stays readable
        fill.color = ColorUtils.compositeColors(theme.keyBg, ColorUtils.setAlphaComponent(if (theme.bgMid != 0) theme.bgMid else theme.bg, 255))
        fill.alpha = (255 * a).toInt()
        canvas.drawRoundRect(r, radius, radius, fill)
        stroke.color = theme.divider
        stroke.alpha = (stroke.alpha * a).toInt()
        stroke.strokeWidth = dp(0.7f)
        canvas.drawRoundRect(r, radius, radius, stroke)
        fill.alpha = 255
        stroke.alpha = 255
    }

    /** Scales a popup out from its key without offscreen saveLayer allocation. */
    private fun popIn(canvas: Canvas, since: Long, r: RectF, pivotX: Float): Float {
        val t = (since / POP_MS).coerceIn(0f, 1f)
        canvas.save()
        if (t >= 1f) return 1f
        val s = 0.84f + 0.16f * POP.getInterpolation(t)
        canvas.scale(s, s, pivotX, r.bottom)
        return minOf(1f, t * 2.4f)
    }

    fun drawBubble(canvas: Canvas, touch: Touch, now: Long): Boolean {
        val cell = touch.cell
        val w = max(dp(46f), cell.rect.width() + dp(10f))
        val h = dp(52f)
        val left = (cell.rect.centerX() - w / 2f).coerceIn(dp(3f), width - w - dp(3f))
        val top = (cell.rect.top - h - dp(5f)).coerceAtLeast(dp(1f))
        popupRect.set(left, top, left + w, top + h)
        val alpha = popIn(canvas, now - touch.downAt, popupRect, cell.rect.centerX())
        popupPanel(canvas, popupRect, alpha)
        textPaint.typeface = keyFont
        textPaint.color = theme.keyText
        textPaint.alpha = (textPaint.alpha * alpha).toInt()
        drawFitted(canvas, cell.label, popupRect.centerX(), popupRect.centerY(), dp(29f), w)
        textPaint.alpha = 255
        canvas.restore()
        return (now - touch.downAt) < POP_MS
    }

    fun drawFadingBubble(canvas: Canvas, cell: KeyCell, alpha: Float) {
        val w = max(dp(46f), cell.rect.width() + dp(10f))
        val h = dp(52f)
        val left = (cell.rect.centerX() - w / 2f).coerceIn(dp(3f), width - w - dp(3f))
        val top = (cell.rect.top - h - dp(5f)).coerceAtLeast(dp(1f))
        popupRect.set(left, top, left + w, top + h)
        val s = 0.94f + 0.06f * alpha
        canvas.save()
        canvas.scale(s, s, cell.rect.centerX(), popupRect.bottom)
        popupPanel(canvas, popupRect, alpha)
        textPaint.typeface = keyFont
        textPaint.color = theme.keyText
        textPaint.alpha = (textPaint.alpha * alpha).toInt()
        drawFitted(canvas, cell.label, popupRect.centerX(), popupRect.centerY(), dp(29f), w)
        textPaint.alpha = 255
        canvas.restore()
    }

    /** Menus open towards the middle of the screen so they always fit. */
    fun holdDirection(cell: KeyCell) = if (cell.rect.centerX() > width / 2f) -1 else 1

    /** Screen bounds for option [index] inside [cell]'s hold menu, shared by drawing and TalkBack. */
    fun holdOptionRect(cell: KeyCell, count: Int, index: Int, out: RectF) {
        val cw = dp(HOLD_CELL_DP)
        val h = dp(50f)
        val total = cw * count + dp(8f)
        val dir = holdDirection(cell)
        val start = cell.rect.centerX() - dir * (cw / 2 + dp(4f))
        val left = (if (dir > 0) start else start - total).coerceIn(dp(3f), width - total - dp(3f))
        val top = (cell.rect.top - h - dp(5f)).coerceAtLeast(dp(1f))
        val slot = if (dir > 0) index else count - 1 - index
        val x = left + dp(4f) + slot * cw
        out.set(x, top + dp(4f), x + cw, top + h - dp(4f))
    }

    fun drawHoldMenu(canvas: Canvas, touch: Touch, options: List<HoldOption>, now: Long, dtSec: Float): Boolean {
        val cw = dp(HOLD_CELL_DP)
        val h = dp(50f)
        val total = cw * options.size + dp(8f)
        val dir = holdDirection(touch.cell)
        val start = touch.cell.rect.centerX() - dir * (cw / 2 + dp(4f))
        val left = (if (dir > 0) start else start - total).coerceIn(dp(3f), width - total - dp(3f))
        val top = (touch.cell.rect.top - h - dp(5f)).coerceAtLeast(dp(1f))
        popupRect.set(left, top, left + total, top + h)
        val alpha = popIn(canvas, now - touch.holdAt, popupRect, touch.cell.rect.centerX())
        popupPanel(canvas, popupRect, alpha)
        // Frame-rate-independent pill glide so 60Hz, 90Hz and 120Hz feel identical
        val lerp = 1f - exp(-24f * dtSec)
        touch.holdPos += (touch.holdIndex - touch.holdPos) * lerp
        val gliding = abs(touch.holdIndex - touch.holdPos) > 0.01f
        if (!gliding) touch.holdPos = touch.holdIndex.toFloat()
        val pillSlot = if (dir > 0) touch.holdPos else options.size - 1 - touch.holdPos
        val px = left + dp(4f) + pillSlot * cw
        fill.color = theme.accent
        fill.alpha = (fill.alpha * alpha).toInt()
        canvas.drawRoundRect(px, top + dp(4f), px + cw, top + h - dp(4f), dp(10f), dp(10f), fill)
        fill.alpha = 255
        options.forEachIndexed { i, option ->
            val slot = if (dir > 0) i else options.size - 1 - i
            val x = left + dp(4f) + slot * cw
            val selected = i == touch.holdIndex
            textPaint.typeface = if (option.shortcut != null) labelFont else keyFont
            textPaint.color = if (selected) theme.accentFg else theme.keyText
            textPaint.alpha = (textPaint.alpha * alpha).toInt()
            drawFitted(canvas, option.label, x + cw / 2, top + h / 2, dp(if (option.shortcut != null) 13f else 23f), cw - dp(5f))
        }
        textPaint.alpha = 255
        canvas.restore()
        return (now - touch.holdAt) < POP_MS || gliding
    }

    /** The picked languages in a row above the space bar, with a pill on the one letting go picks. */
    fun drawRail(canvas: Canvas, bar: RectF, rail: Rail, now: Long, dtSec: Float): Boolean {
        val h = dp(44f)
        val pad = dp(4f)
        val iconRoom = dp(16f)
        textPaint.typeface = labelFont
        textPaint.textSize = dp(13.5f)
        val widths = rail.names.mapIndexed { i, name -> max(dp(44f), textPaint.measureText(name) + dp(22f) + if (rail.ready[i]) 0f else iconRoom) }
        val lefts = widths.runningFold(0f) { x, w -> x + w }
        val room = width - dp(6f)
        val shown = minOf(lefts.last() + pad * 2, room)
        val left = (bar.centerX() - shown / 2f).coerceIn(dp(3f), max(dp(3f), width - shown - dp(3f)))
        val top = (bar.top - h - dp(8f)).coerceAtLeast(dp(1f))
        popupRect.set(left, top, left + shown, top + h)
        val alpha = popIn(canvas, now - rail.at, popupRect, bar.centerX())
        popupPanel(canvas, popupRect, alpha)

        rail.pos += (rail.index - rail.pos) * if (ValueAnimator.areAnimatorsEnabled()) 1f - exp(-24f * dtSec) else 1f
        val gliding = abs(rail.index - rail.pos) > 0.01f
        if (!gliding) rail.pos = rail.index.toFloat()
        val a = rail.pos.toInt().coerceIn(0, widths.lastIndex)
        val b = minOf(a + 1, widths.lastIndex)
        val part = rail.pos - a
        val pillX = lefts[a] + (lefts[b] - lefts[a]) * part
        val pillW = widths[a] + (widths[b] - widths[a]) * part
        // More languages than fit: keep the pill in the middle until an end is reached
        val scroll = (pillX + pillW / 2f - (shown - pad * 2) / 2f).coerceIn(0f, max(0f, lefts.last() - (shown - pad * 2)))
        val x0 = left + pad - scroll
        canvas.clipRect(left + dp(1f), top, left + shown - dp(1f), top + h)
        fill.color = theme.accent
        fill.alpha = (fill.alpha * alpha).toInt()
        canvas.drawRoundRect(x0 + pillX, top + pad, x0 + pillX + pillW, top + h - pad, dp(10f), dp(10f), fill)
        fill.alpha = 255
        rail.names.forEachIndexed { i, name ->
            val chosen = i == rail.index
            val ready = rail.ready[i]
            val ink = if (chosen) theme.accentFg else if (ready) theme.keyText else theme.keySub
            val cx = x0 + lefts[i] + widths[i] / 2f
            textPaint.color = ink
            textPaint.alpha = (textPaint.alpha * alpha).toInt()
            val textX = if (ready) cx else cx - iconRoom / 2f
            canvas.drawText(name, textX, top + h / 2f - (textPaint.descent() + textPaint.ascent()) / 2f, textPaint)
            // Its words aren't on the phone yet
            if (!ready) KeyoraIcons.drawToolIcon(canvas, "download", x0 + lefts[i] + widths[i] - dp(16f), top + h / 2f, dp(5f), density, ink, iconPaint, iconFillPaint)
            if (i == rail.start) {
                fill.color = if (chosen) theme.accentFg else theme.accent
                canvas.drawCircle(cx, top + h - dp(8f), dp(1.6f), fill)
            }
        }
        fill.alpha = 255
        textPaint.alpha = 255
        canvas.restore()
        return now - rail.at < POP_MS || gliding
    }

    companion object {
        const val HOLD_CELL_DP = 42f
        private const val POP_MS = 95f
        /** Ease out with a slight overshoot for popups. */
        private val POP = PathInterpolator(0.34f, 1.56f, 0.64f, 1f)
    }
}
