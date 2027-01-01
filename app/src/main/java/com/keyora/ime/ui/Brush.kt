package com.keyora.ime.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextPaint
import com.keyora.ime.theme.KeyoraType

/** The pens every part of the keyboard is drawn with; kept, so nothing is allocated while drawing. */
internal class Brush(context: Context) {
    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    val iconFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    val scratch = RectF()
    val keyFont = KeyoraType.of(context, 500)
    val labelFont = KeyoraType.of(context, 600)
    val glassMatrix = Matrix()
    private val inkBounds = Rect()

    /** A top-to-bottom gradient one pixel tall, for [drawShade]. */
    fun shade(vararg stops: Pair<Float, Int>): Shader =
        LinearGradient(0f, 0f, 0f, 1f, IntArray(stops.size) { stops[it].second }, FloatArray(stops.size) { stops[it].first }, Shader.TileMode.CLAMP)

    /** Lays [shader] over [r], stretched to its height; nothing is allocated while drawing. */
    fun drawShade(canvas: Canvas, r: RectF, radius: Float, shader: Shader, paint: Paint, alpha: Int = 0xFF) {
        glassMatrix.setScale(1f, r.height())
        glassMatrix.postTranslate(0f, r.top)
        shader.setLocalMatrix(glassMatrix)
        paint.shader = shader
        paint.alpha = alpha
        canvas.drawRoundRect(r, radius, radius, paint)
        paint.shader = null
    }

    /** Draws centred text, shrinking it when it would not fit in [maxW]. */
    fun drawFitted(canvas: Canvas, text: String, cx: Float, cy: Float, size: Float, maxW: Float, optical: Boolean = false) {
        textPaint.textSize = size
        val w = textPaint.measureText(text)
        if (w > maxW) textPaint.textSize = size * maxW / w
        val y = if (optical) {
            textPaint.getTextBounds(text, 0, text.length, inkBounds)
            cy - inkBounds.exactCenterY()
        } else cy - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(text, cx, y, textPaint)
    }
}
