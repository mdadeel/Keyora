package com.keyora.ime.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

/**
 * Shared rounded-geometry vector icons for both the Smartbar Strip and Quick Tools drawer.
 */
object KeyoraIcons {

    data class ToolMeta(val id: String, val label: String)

    val PINNABLE_TOOLS: List<ToolMeta> = listOf(
        ToolMeta("vault", "Clipboard"),
        ToolMeta("voice", "Voice"),
        ToolMeta("avro", "বাংলা"),
        ToolMeta("ctrl", "Shortcuts"),
        ToolMeta("edit_pad", "Edit"),
        ToolMeta("ai", "AI"),
        ToolMeta("emoji", "Emoji"),
        ToolMeta("num_row", "Number row"),
        ToolMeta("adjust", "Adjust"),
        ToolMeta("theme", "Theme"),
        ToolMeta("hints", "Hints"),
        ToolMeta("undo", "Undo"),
        ToolMeta("incog", "Pause clips"),
        ToolMeta("settings", "Settings")
    )

    val VALID_IDS: Set<String> = PINNABLE_TOOLS.map { it.id }.toSet()

    fun drawToolIcon(
        canvas: Canvas,
        id: String,
        cx: Float,
        cy: Float,
        r: Float,
        density: Float,
        color: Int,
        strokePaint: Paint,
        fillPaint: Paint
    ) {
        fun dp(v: Float) = v * density
        strokePaint.color = color
        strokePaint.strokeWidth = dp(1.55f)
        fillPaint.color = color

        when (id) {
            "adjust" -> {
                val head = r * 0.42f
                canvas.drawLine(cx, cy - r * 0.95f, cx, cy + r * 0.95f, strokePaint)
                for (end in floatArrayOf(-1f, 1f)) {
                    val tip = cy + end * r * 0.95f
                    canvas.drawLine(cx, tip, cx - head, tip - end * head, strokePaint)
                    canvas.drawLine(cx, tip, cx + head, tip - end * head, strokePaint)
                }
            }
            "search" -> {
                canvas.drawCircle(cx - r * 0.15f, cy - r * 0.15f, r * 0.62f, strokePaint)
                canvas.drawLine(cx + r * 0.32f, cy + r * 0.32f, cx + r * 0.85f, cy + r * 0.85f, strokePaint)
            }
            "keyboard" -> {
                canvas.drawRoundRect(cx - r * 1.1f, cy - r * 0.75f, cx + r * 1.1f, cy + r * 0.75f, dp(3f), dp(3f), strokePaint)
                for (i in -1..1) canvas.drawCircle(cx + i * r * 0.55f, cy - r * 0.2f, dp(1.1f), fillPaint)
                canvas.drawLine(cx - r * 0.5f, cy + r * 0.3f, cx + r * 0.5f, cy + r * 0.3f, strokePaint)
            }
            "backspace" -> {
                val outline = Path().apply {
                    moveTo(cx - r * 1.1f, cy)
                    lineTo(cx - r * 0.42f, cy - r * 0.72f)
                    lineTo(cx + r * 1.05f, cy - r * 0.72f)
                    lineTo(cx + r * 1.05f, cy + r * 0.72f)
                    lineTo(cx - r * 0.42f, cy + r * 0.72f)
                    close()
                }
                canvas.drawPath(outline, strokePaint)
                val mid = cx + r * 0.3f
                val arm = r * 0.26f
                canvas.drawLine(mid - arm, cy - arm, mid + arm, cy + arm, strokePaint)
                canvas.drawLine(mid + arm, cy - arm, mid - arm, cy + arm, strokePaint)
            }
            "tools" -> {
                val s = r * 0.78f
                val g = r * 0.18f
                canvas.drawRoundRect(cx - s - g, cy - s - g, cx - g, cy - g, dp(2f), dp(2f), strokePaint)
                canvas.drawRoundRect(cx + g, cy - s - g, cx + s + g, cy - g, dp(2f), dp(2f), strokePaint)
                canvas.drawRoundRect(cx - s - g, cy + g, cx - g, cy + s + g, dp(2f), dp(2f), strokePaint)
                canvas.drawCircle(cx + g + s / 2f, cy + g + s / 2f, s / 2.1f, fillPaint)
            }
            "vault" -> {
                canvas.drawRoundRect(cx - r * 0.55f, cy - r * 0.55f, cx + r * 0.85f, cy + r * 0.9f, dp(2.5f), dp(2.5f), strokePaint)
                val back = Path().apply {
                    moveTo(cx - r * 0.85f, cy + r * 0.45f)
                    lineTo(cx - r * 0.85f, cy - r * 0.7f)
                    quadTo(cx - r * 0.85f, cy - r * 0.9f, cx - r * 0.65f, cy - r * 0.9f)
                    lineTo(cx + r * 0.45f, cy - r * 0.9f)
                }
                canvas.drawPath(back, strokePaint)
            }
            "ctrl" -> {
                canvas.drawRoundRect(cx - r * 1.1f, cy - r * 0.95f, cx + r * 1.1f, cy + r * 0.95f, dp(3.5f), dp(3.5f), strokePaint)
                val chev = Path().apply {
                    moveTo(cx - r * 0.45f, cy + r * 0.12f)
                    lineTo(cx, cy - r * 0.35f)
                    lineTo(cx + r * 0.45f, cy + r * 0.12f)
                }
                canvas.drawPath(chev, strokePaint)
                canvas.drawCircle(cx, cy + r * 0.48f, dp(1.1f), fillPaint)
            }
            "edit_pad" -> {
                val a = r * 0.32f
                val d = r * 0.95f
                val top = Path().apply { moveTo(cx, cy - d); lineTo(cx + a, cy - d + a * 1.2f); lineTo(cx - a, cy - d + a * 1.2f); close() }
                val bot = Path().apply { moveTo(cx, cy + d); lineTo(cx + a, cy + d - a * 1.2f); lineTo(cx - a, cy + d - a * 1.2f); close() }
                val lft = Path().apply { moveTo(cx - d, cy); lineTo(cx - d + a * 1.2f, cy - a); lineTo(cx - d + a * 1.2f, cy + a); close() }
                val rgt = Path().apply { moveTo(cx + d, cy); lineTo(cx + d - a * 1.2f, cy - a); lineTo(cx + d - a * 1.2f, cy + a); close() }
                canvas.drawPath(top, fillPaint)
                canvas.drawPath(bot, fillPaint)
                canvas.drawPath(lft, fillPaint)
                canvas.drawPath(rgt, fillPaint)
                canvas.drawCircle(cx, cy, dp(1.8f), fillPaint)
            }
            "ai" -> {
                // Four-point star; the waist keeps the arms from thinning to a hairline
                val x = cx - r * 0.12f
                val y = cy - r * 0.12f
                val s = r * 0.88f
                val waist = r * 0.14f
                val p = Path().apply {
                    moveTo(x, y - s)
                    quadTo(x + waist, y - waist, x + s, y)
                    quadTo(x + waist, y + waist, x, y + s)
                    quadTo(x - waist, y + waist, x - s, y)
                    quadTo(x - waist, y - waist, x, y - s)
                    close()
                }
                canvas.drawPath(p, fillPaint)
                fillPaint.alpha = 165
                canvas.drawCircle(cx + r * 0.72f, cy + r * 0.65f, dp(1.7f), fillPaint)
                fillPaint.alpha = 255
            }
            "emoji" -> {
                canvas.drawRoundRect(cx - r * 0.95f, cy - r * 0.95f, cx + r * 0.95f, cy + r * 0.95f, r * 0.52f, r * 0.52f, strokePaint)
                canvas.drawCircle(cx - r * 0.34f, cy - r * 0.22f, dp(1.15f), fillPaint)
                canvas.drawCircle(cx + r * 0.34f, cy - r * 0.22f, dp(1.15f), fillPaint)
                val smile = RectF(cx - r * 0.44f, cy - r * 0.08f, cx + r * 0.44f, cy + r * 0.52f)
                canvas.drawArc(smile, 18f, 144f, false, strokePaint)
            }
            "num_row" -> {
                // Top bar representing number row + two lower rows
                canvas.drawRoundRect(cx - r, cy - r * 0.85f, cx + r, cy - r * 0.25f, dp(1.8f), dp(1.8f), fillPaint)
                canvas.drawLine(cx - r * 0.9f, cy + r * 0.25f, cx + r * 0.9f, cy + r * 0.25f, strokePaint)
                canvas.drawLine(cx - r * 0.9f, cy + r * 0.78f, cx + r * 0.9f, cy + r * 0.78f, strokePaint)
            }
            "theme" -> {
                // Half-filled circle
                canvas.drawCircle(cx, cy, r * 0.9f, strokePaint)
                val oval = RectF(cx - r * 0.9f, cy - r * 0.9f, cx + r * 0.9f, cy + r * 0.9f)
                canvas.drawArc(oval, 90f, 180f, true, fillPaint)
            }
            "hints" -> {
                // Keycap with corner hint dot
                canvas.drawRoundRect(cx - r * 0.95f, cy - r * 0.82f, cx + r * 0.95f, cy + r * 0.82f, dp(3f), dp(3f), strokePaint)
                canvas.drawCircle(cx + r * 0.42f, cy - r * 0.32f, dp(1.5f), fillPaint)
                canvas.drawLine(cx - r * 0.38f, cy + r * 0.32f, cx + r * 0.1f, cy + r * 0.32f, strokePaint)
            }
            "undo" -> {
                val arc = RectF(cx - r * 0.65f, cy - r * 0.35f, cx + r * 0.85f, cy + r * 0.95f)
                canvas.drawArc(arc, -155f, 195f, false, strokePaint)
                val arrow = Path().apply {
                    moveTo(cx - r * 0.42f, cy - r * 0.75f)
                    lineTo(cx - r * 0.85f, cy - r * 0.22f)
                    lineTo(cx - r * 0.22f, cy - r * 0.08f)
                }
                canvas.drawPath(arrow, strokePaint)
            }
            "incog" -> {
                // Minimal hat & glasses silhouette
                canvas.drawLine(cx - r, cy - r * 0.12f, cx + r, cy - r * 0.12f, strokePaint)
                canvas.drawRoundRect(cx - r * 0.52f, cy - r * 0.88f, cx + r * 0.52f, cy - r * 0.12f, dp(2f), dp(2f), fillPaint)
                canvas.drawCircle(cx - r * 0.42f, cy + r * 0.46f, r * 0.32f, strokePaint)
                canvas.drawCircle(cx + r * 0.42f, cy + r * 0.46f, r * 0.32f, strokePaint)
                canvas.drawLine(cx - r * 0.1f, cy + r * 0.46f, cx + r * 0.1f, cy + r * 0.46f, strokePaint)
            }
            "avro" -> {
                // The Bangla letter অ, drawn as text in the icon's colour
                fillPaint.textSize = r * 1.85f
                fillPaint.textAlign = Paint.Align.CENTER
                canvas.drawText("অ", cx, cy + r * 0.62f, fillPaint)
                fillPaint.textAlign = Paint.Align.LEFT
            }
            "voice" -> {
                // Microphone: capsule, cradle and stand
                canvas.drawRoundRect(cx - r * 0.36f, cy - r * 0.98f, cx + r * 0.36f, cy + r * 0.28f, r * 0.36f, r * 0.36f, strokePaint)
                canvas.drawArc(RectF(cx - r * 0.72f, cy - r * 0.5f, cx + r * 0.72f, cy + r * 0.62f), 0f, 180f, false, strokePaint)
                canvas.drawLine(cx, cy + r * 0.62f, cx, cy + r * 0.98f, strokePaint)
                canvas.drawLine(cx - r * 0.38f, cy + r * 0.98f, cx + r * 0.38f, cy + r * 0.98f, strokePaint)
            }
            "sound" -> {
                // Speaker with two waves
                canvas.drawPath(Path().apply {
                    moveTo(cx - r * 0.95f, cy - r * 0.32f)
                    lineTo(cx - r * 0.55f, cy - r * 0.32f)
                    lineTo(cx - r * 0.05f, cy - r * 0.78f)
                    lineTo(cx - r * 0.05f, cy + r * 0.78f)
                    lineTo(cx - r * 0.55f, cy + r * 0.32f)
                    lineTo(cx - r * 0.95f, cy + r * 0.32f)
                    close()
                }, strokePaint)
                for (w in floatArrayOf(0.42f, 0.82f)) canvas.drawArc(RectF(cx - r * w, cy - r * w, cx + r * w, cy + r * w), -42f, 84f, false, strokePaint)
            }
            "settings" -> {
                canvas.drawCircle(cx, cy, r * 0.42f, strokePaint)
                canvas.drawCircle(cx, cy, r * 0.82f, strokePaint)
                strokePaint.strokeWidth = dp(2.1f)
                for (i in 0 until 6) {
                    val ang = Math.toRadians((i * 60).toDouble())
                    val x1 = (cx + Math.cos(ang) * r * 0.72f).toFloat()
                    val y1 = (cy + Math.sin(ang) * r * 0.72f).toFloat()
                    val x2 = (cx + Math.cos(ang) * r * 1.02f).toFloat()
                    val y2 = (cy + Math.sin(ang) * r * 1.02f).toFloat()
                    canvas.drawLine(x1, y1, x2, y2, strokePaint)
                }
            }
        }
    }

    class ToolIconView(
        context: Context,
        private val toolId: String,
        private val tintColor: Int
    ) : View(context) {
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val density = resources.displayMetrics.density

        override fun onDraw(canvas: Canvas) {
            val r = minOf(minOf(width, height) / 2f * 0.78f, 9f * density)
            drawToolIcon(canvas, toolId, width / 2f, height / 2f, r, density, tintColor, strokePaint, fillPaint)
        }
    }
}
