package com.keyora.ime.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.View

/**
 * Shared rounded-geometry vector icons for both the Smartbar Strip and Quick Tools drawer.
 */
object KeyoraIcons {

    data class ToolMeta(val id: String, val label: String)

    val PINNABLE_TOOLS: List<ToolMeta> = listOf(
        ToolMeta("vault", "Clipboard"),
        ToolMeta("voice", "Voice"),
        ToolMeta("avro", "Language"),
        ToolMeta("switch_kb", "Switch keyboard"),
        ToolMeta("ctrl", "Shortcuts"),
        ToolMeta("edit_pad", "Edit"),
        ToolMeta("ai", "AI"),
        ToolMeta("emoji", "Emoji"),
        ToolMeta("num_row", "Number row"),
        ToolMeta("adjust", "Adjust"),
        ToolMeta("one_hand", "One hand"),
        ToolMeta("float", "Floating"),
        ToolMeta("game", "Game mode"),
        ToolMeta("theme", "Theme"),
        ToolMeta("hints", "Hints"),
        ToolMeta("undo", "Undo"),
        ToolMeta("incog", "Pause clips"),
        ToolMeta("settings", "Settings")
    )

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
        /** A line with an arrow head at its second end; points are in units of [r] from the centre. */
        fun arrow(x1: Float, y1: Float, x2: Float, y2: Float) {
            val len = kotlin.math.hypot(x2 - x1, y2 - y1)
            val ux = (x2 - x1) / len * 0.36f
            val uy = (y2 - y1) / len * 0.36f
            fun line(ax: Float, ay: Float, bx: Float, by: Float) = canvas.drawLine(cx + ax * r, cy + ay * r, cx + bx * r, cy + by * r, strokePaint)
            line(x1, y1, x2, y2)
            line(x2, y2, x2 - ux - uy, y2 - uy + ux)
            line(x2, y2, x2 - ux + uy, y2 - uy - ux)
        }

        /** Straight line; points are in units of [r] from the centre. */
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = canvas.drawLine(cx + x1 * r, cy + y1 * r, cx + x2 * r, cy + y2 * r, strokePaint)
        /** "<" at [x] when [side] is -1, ">" when it is 1. */
        fun chevron(x: Float, side: Float) {
            line(x - side * 0.28f, -0.6f, x + side * 0.28f, 0f)
            line(x + side * 0.28f, 0f, x - side * 0.28f, 0.6f)
        }
        fun clipboard() {
            canvas.drawRoundRect(cx - r * 0.78f, cy - r * 0.72f, cx + r * 0.78f, cy + r * 0.98f, dp(2.5f), dp(2.5f), strokePaint)
            canvas.drawRoundRect(cx - r * 0.36f, cy - r * 1.0f, cx + r * 0.36f, cy - r * 0.48f, dp(1.5f), dp(1.5f), fillPaint)
        }

        when (id) {
            "close" -> {
                line(-0.62f, -0.62f, 0.62f, 0.62f)
                line(-0.62f, 0.62f, 0.62f, -0.62f)
            }
            "add" -> {
                line(-0.7f, 0f, 0.7f, 0f)
                line(0f, -0.7f, 0f, 0.7f)
            }
            "pencil" -> {
                canvas.drawPath(Path().apply {
                    moveTo(cx - r * 0.9f, cy + r * 0.9f)
                    lineTo(cx - r * 0.78f, cy + r * 0.3f)
                    lineTo(cx + r * 0.42f, cy - r * 0.9f)
                    lineTo(cx + r * 0.9f, cy - r * 0.42f)
                    lineTo(cx - r * 0.3f, cy + r * 0.78f)
                    close()
                }, strokePaint)
                line(0.12f, -0.6f, 0.6f, -0.12f)
            }
            "stop" -> canvas.drawRoundRect(cx - r * 0.6f, cy - r * 0.6f, cx + r * 0.6f, cy + r * 0.6f, dp(2f), dp(2f), fillPaint)
            "download" -> {
                arrow(0f, -0.9f, 0f, 0.4f)
                line(-0.75f, 0.9f, 0.75f, 0.9f)
            }
            "trash" -> {
                line(-0.85f, -0.58f, 0.85f, -0.58f)
                line(-0.3f, -0.92f, 0.3f, -0.92f)
                canvas.drawPath(Path().apply {
                    moveTo(cx - r * 0.62f, cy - r * 0.58f)
                    lineTo(cx - r * 0.5f, cy + r * 0.92f)
                    lineTo(cx + r * 0.5f, cy + r * 0.92f)
                    lineTo(cx + r * 0.62f, cy - r * 0.58f)
                }, strokePaint)
            }
            "pin", "unpin" -> {
                line(-0.5f, -0.9f, 0.5f, -0.9f)
                canvas.drawPath(Path().apply {
                    moveTo(cx - r * 0.32f, cy - r * 0.9f)
                    lineTo(cx - r * 0.32f, cy - r * 0.2f)
                    lineTo(cx - r * 0.68f, cy + r * 0.22f)
                    lineTo(cx + r * 0.68f, cy + r * 0.22f)
                    lineTo(cx + r * 0.32f, cy - r * 0.2f)
                    lineTo(cx + r * 0.32f, cy - r * 0.9f)
                }, strokePaint)
                line(0f, 0.22f, 0f, 0.98f)
                if (id == "unpin") line(-0.95f, -0.85f, 0.95f, 0.95f)
            }
            // Text editing
            "prev" -> chevron(0f, -1f)
            "next" -> chevron(0f, 1f)
            "word_left" -> { chevron(-0.35f, -1f); chevron(0.4f, -1f) }
            "word_right" -> { chevron(-0.4f, 1f); chevron(0.35f, 1f) }
            "home" -> {
                line(-0.95f, -0.75f, -0.95f, 0.75f)
                arrow(0.95f, 0f, -0.55f, 0f)
            }
            "end" -> {
                line(0.95f, -0.75f, 0.95f, 0.75f)
                arrow(-0.95f, 0f, 0.55f, 0f)
            }
            "selectall" -> {
                for (sx in floatArrayOf(-1f, 1f)) for (sy in floatArrayOf(-1f, 1f)) {
                    line(sx * 0.95f, sy * 0.95f, sx * 0.45f, sy * 0.95f)
                    line(sx * 0.95f, sy * 0.95f, sx * 0.95f, sy * 0.45f)
                }
                canvas.drawRoundRect(cx - r * 0.48f, cy - r * 0.48f, cx + r * 0.48f, cy + r * 0.48f, dp(1.5f), dp(1.5f), fillPaint)
            }
            "selectword" -> {
                for (side in floatArrayOf(-1f, 1f)) {
                    line(side * 0.95f, -0.85f, side * 0.95f, 0.85f)
                    line(side * 0.95f, -0.85f, side * 0.65f, -0.85f)
                    line(side * 0.95f, 0.85f, side * 0.65f, 0.85f)
                }
                canvas.drawRoundRect(cx - r * 0.58f, cy - r * 0.26f, cx + r * 0.58f, cy + r * 0.26f, dp(1.5f), dp(1.5f), fillPaint)
            }
            "cut" -> {
                for (side in floatArrayOf(-1f, 1f)) {
                    canvas.drawCircle(cx + side * r * 0.52f, cy + r * 0.62f, r * 0.32f, strokePaint)
                    line(side * 0.33f, 0.36f, side * -0.58f, -0.95f)
                }
            }
            "copy" -> {
                canvas.drawRoundRect(cx - r * 0.55f, cy - r * 0.55f, cx + r * 0.85f, cy + r * 0.9f, dp(2.5f), dp(2.5f), strokePaint)
                canvas.drawPath(Path().apply {
                    moveTo(cx - r * 0.85f, cy + r * 0.45f)
                    lineTo(cx - r * 0.85f, cy - r * 0.7f)
                    quadTo(cx - r * 0.85f, cy - r * 0.9f, cx - r * 0.65f, cy - r * 0.9f)
                    lineTo(cx + r * 0.45f, cy - r * 0.9f)
                }, strokePaint)
            }
            "paste" -> {
                clipboard()
                arrow(0f, -0.25f, 0f, 0.68f)
            }
            "delete_word" -> {
                line(-0.95f, 0.8f, 0.95f, 0.8f)
                line(-0.42f, -0.75f, 0.42f, 0.2f)
                line(-0.42f, 0.2f, 0.42f, -0.75f)
            }
            "delete_line" -> {
                line(-0.95f, -0.8f, 0.95f, -0.8f)
                line(-0.95f, 0.8f, 0.95f, 0.8f)
                line(-0.95f, 0f, -0.05f, 0f)
                line(0.35f, -0.3f, 0.95f, 0.3f)
                line(0.35f, 0.3f, 0.95f, -0.3f)
            }
            // Quiet AI
            "shorten" -> {
                line(-0.95f, -0.45f, 0.95f, -0.45f)
                line(-0.95f, 0.45f, 0.05f, 0.45f)
            }
            "expand" -> for (y in floatArrayOf(-0.8f, 0f, 0.8f)) line(-0.95f, y, 0.95f, y)
            "work" -> {
                canvas.drawRoundRect(cx - r * 0.98f, cy - r * 0.5f, cx + r * 0.98f, cy + r * 0.85f, dp(2.5f), dp(2.5f), strokePaint)
                canvas.drawRoundRect(cx - r * 0.38f, cy - r * 0.9f, cx + r * 0.38f, cy - r * 0.5f, dp(1.5f), dp(1.5f), strokePaint)
                line(-0.98f, 0.12f, 0.98f, 0.12f)
            }
            "chat" -> canvas.drawPath(Path().apply {
                addRoundRect(cx - r * 0.98f, cy - r * 0.85f, cx + r * 0.98f, cy + r * 0.5f, dp(3.5f), dp(3.5f), Path.Direction.CW)
                moveTo(cx - r * 0.45f, cy + r * 0.5f)
                lineTo(cx - r * 0.45f, cy + r * 0.98f)
                lineTo(cx + r * 0.05f, cy + r * 0.5f)
            }, strokePaint)
            "list" -> for (y in floatArrayOf(-0.7f, 0f, 0.7f)) {
                canvas.drawCircle(cx - r * 0.85f, cy + y * r, dp(1.2f), fillPaint)
                line(-0.4f, y, 0.95f, y)
            }
            // Adjust mode
            "lower" -> {
                arrow(0f, -0.95f, 0f, 0.5f)
                canvas.drawLine(cx - r * 0.75f, cy + r * 0.95f, cx + r * 0.75f, cy + r * 0.95f, strokePaint)
            }
            "higher" -> {
                arrow(0f, 0.95f, 0f, -0.5f)
                canvas.drawLine(cx - r * 0.75f, cy - r * 0.95f, cx + r * 0.75f, cy - r * 0.95f, strokePaint)
            }
            "smaller" -> {
                arrow(0f, -1.1f, 0f, -0.3f)
                arrow(0f, 1.1f, 0f, 0.3f)
                canvas.drawLine(cx - r * 0.75f, cy, cx + r * 0.75f, cy, strokePaint)
            }
            "bigger" -> {
                arrow(0f, -0.35f, 0f, -1.1f)
                arrow(0f, 0.35f, 0f, 1.1f)
                canvas.drawLine(cx - r * 0.75f, cy, cx + r * 0.75f, cy, strokePaint)
            }
            "one_hand" -> {
                canvas.drawRoundRect(cx - r * 1.1f, cy - r * 0.8f, cx + r * 1.1f, cy + r * 0.8f, dp(3f), dp(3f), strokePaint)
                canvas.drawRoundRect(cx - r * 0.2f, cy - r * 0.4f, cx + r * 0.75f, cy + r * 0.4f, dp(1.5f), dp(1.5f), fillPaint)
            }
            "float" -> {
                canvas.drawRoundRect(cx - r * 1.1f, cy - r * 0.9f, cx + r * 1.1f, cy + r * 0.9f, dp(3f), dp(3f), strokePaint)
                canvas.drawRoundRect(cx - r * 0.5f, cy - r * 0.2f, cx + r * 0.75f, cy + r * 0.55f, dp(1.5f), dp(1.5f), fillPaint)
            }
            "dock" -> {
                arrow(0f, -0.95f, 0f, 0.35f)
                line(-0.95f, 0.9f, 0.95f, 0.9f)
            }
            "float_size" -> {
                line(-0.7f, 0.8f, 0.8f, -0.7f)
                line(0.05f, 0.8f, 0.8f, 0.05f)
            }
            "game" -> {
                canvas.drawRoundRect(cx - r * 1.15f, cy - r * 0.65f, cx + r * 1.15f, cy + r * 0.7f, r * 0.65f, r * 0.65f, strokePaint)
                line(-0.8f, 0f, -0.2f, 0f)
                line(-0.5f, -0.3f, -0.5f, 0.3f)
                canvas.drawCircle(cx + r * 0.35f, cy + r * 0.2f, r * 0.13f, fillPaint)
                canvas.drawCircle(cx + r * 0.72f, cy - r * 0.15f, r * 0.13f, fillPaint)
            }
            "full" -> {
                arrow(0f, 0f, -1.1f, 0f)
                arrow(0f, 0f, 1.1f, 0f)
            }
            "left" -> arrow(0.9f, 0f, -0.9f, 0f)
            "right" -> arrow(-0.9f, 0f, 0.9f, 0f)
            "adjust", "move" -> {
                arrow(0f, 0f, -1.1f, 0f)
                arrow(0f, 0f, 1.1f, 0f)
                arrow(0f, 0f, 0f, -1.1f)
                arrow(0f, 0f, 0f, 1.1f)
            }
            "reset" -> {
                canvas.drawArc(RectF(cx - r * 0.85f, cy - r * 0.85f, cx + r * 0.85f, cy + r * 0.85f), -60f, 300f, false, strokePaint)
                val x = cx + r * 0.42f
                val y = cy - r * 0.74f
                canvas.drawLine(x, y, x, y - r * 0.45f, strokePaint)
                canvas.drawLine(x, y, x - r * 0.45f, y + r * 0.1f, strokePaint)
            }
            "done" -> {
                strokePaint.strokeWidth = dp(2.1f)
                canvas.drawLine(cx - r * 0.8f, cy + r * 0.05f, cx - r * 0.22f, cy + r * 0.62f, strokePaint)
                canvas.drawLine(cx - r * 0.22f, cy + r * 0.62f, cx + r * 0.85f, cy - r * 0.55f, strokePaint)
            }
            "words" -> {
                // An open book
                canvas.drawLine(cx, cy - r * 0.6f, cx, cy + r * 0.85f, strokePaint)
                for (side in floatArrayOf(-1f, 1f)) canvas.drawPath(Path().apply {
                    moveTo(cx, cy - r * 0.6f)
                    quadTo(cx + side * r * 0.5f, cy - r * 0.95f, cx + side * r, cy - r * 0.75f)
                    lineTo(cx + side * r, cy + r * 0.65f)
                    quadTo(cx + side * r * 0.5f, cy + r * 0.45f, cx, cy + r * 0.85f)
                }, strokePaint)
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
                clipboard()
                line(-0.36f, 0.02f, 0.36f, 0.02f)
                line(-0.36f, 0.48f, 0.12f, 0.48f)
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
                // A text cursor with an arrow on each side
                canvas.drawLine(cx, cy - r * 0.9f, cx, cy + r * 0.9f, strokePaint)
                for (y in floatArrayOf(-0.9f, 0.9f)) canvas.drawLine(cx - r * 0.32f, cy + y * r, cx + r * 0.32f, cy + y * r, strokePaint)
                for (side in floatArrayOf(-1f, 1f)) for (y in floatArrayOf(-0.35f, 0.35f))
                    canvas.drawLine(cx + side * r * 1.05f, cy, cx + side * r * 0.68f, cy + y * r, strokePaint)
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
            "undo", "redo" -> {
                canvas.save()
                if (id == "redo") canvas.scale(-1f, 1f, cx, cy)
                val arc = RectF(cx - r * 0.65f, cy - r * 0.35f, cx + r * 0.85f, cy + r * 0.95f)
                canvas.drawArc(arc, -155f, 195f, false, strokePaint)
                val arrow = Path().apply {
                    moveTo(cx - r * 0.42f, cy - r * 0.75f)
                    lineTo(cx - r * 0.85f, cy - r * 0.22f)
                    lineTo(cx - r * 0.22f, cy - r * 0.08f)
                }
                canvas.drawPath(arrow, strokePaint)
                canvas.restore()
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
                // A globe: switches between the languages the user picked
                canvas.drawCircle(cx, cy, r * 0.92f, strokePaint)
                canvas.drawOval(cx - r * 0.42f, cy - r * 0.92f, cx + r * 0.42f, cy + r * 0.92f, strokePaint)
                canvas.drawLine(cx - r * 0.92f, cy, cx + r * 0.92f, cy, strokePaint)
            }
            "switch_kb" -> {
                // Rounded keyboard outline with key dots and swap indicator
                canvas.drawRoundRect(cx - r * 0.96f, cy - r * 0.62f, cx + r * 0.96f, cy + r * 0.56f, dp(2.2f), dp(2.2f), strokePaint)
                val dotR = dp(0.95f)
                for (row in -1..0) {
                    val dy = cy - r * 0.22f + (row + 1) * r * 0.34f
                    for (col in -2..2) canvas.drawCircle(cx + col * r * 0.3f, dy, dotR, fillPaint)
                }
                canvas.drawLine(cx - r * 0.42f, cy + r * 0.34f, cx + r * 0.42f, cy + r * 0.34f, strokePaint)
                arrow(cx - r * 0.32f, cy + r * 0.92f, cx + r * 0.32f, cy + r * 0.92f)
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

    /** The same icons beside a label, as a compound drawable. */
    class IconDrawable(private val id: String, private val density: Float, private val color: Int) : Drawable() {
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun draw(canvas: Canvas) =
            drawToolIcon(canvas, id, bounds.exactCenterX(), bounds.exactCenterY(), minOf(bounds.width(), bounds.height()) / 2f * 0.84f, density, color, strokePaint, fillPaint)

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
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
