package com.keyora.ime.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Theme decoration drawn in code (no image files): a backdrop behind the keys, small stickers on key corners,
 * key patterns and a face for the space bar. One Path and one Paint, reused, so nothing is allocated while drawing.
 */
class KeyDecor(private val density: Float) {
    private val path = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var paperShader: Shader? = null
    private fun dp(v: Float) = v * density

    /** Behind everything: clouds, a web, a hex mesh, a ribbon or cotton paper grain. */
    fun backdrop(canvas: Canvas, kind: String?, w: Float, h: Float, ink: Int) {
        paint.style = Paint.Style.FILL
        paint.shader = null
        when (kind) {
            "paper" -> {
                val shader = paperShader ?: paperGrain(density).also { paperShader = it }
                paint.shader = shader
                canvas.drawRect(0f, 0f, w, h, paint)
                paint.shader = null
                // Faint horizontal ruled notebook lines across the sheet
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(0.75f).coerceAtLeast(1f)
                paint.color = ColorUtils.setAlphaComponent(ink, 20)
                val step = dp(26f)
                var y = step
                while (y < h) {
                    canvas.drawLine(0f, y, w, y, paint)
                    y += step
                }
            }
            "clouds" -> {
                // Clouds peek out between the keys; none in the toolbar row, where they'd sit on the icons
                val n = 5
                paint.color = ColorUtils.setAlphaComponent(Color.WHITE, 150)
                for (i in 0 until n - 1) cloud(canvas, w * (i + 1f) / n, h * 0.55f + (i % 2) * dp(40f), dp(11f))
            }
            "web" -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(1f)
                paint.color = ColorUtils.setAlphaComponent(ink, 70)
                web(canvas, 0f, 0f, min(w, h) * 1.1f)
                web(canvas, w, h, min(w, h) * 0.9f)
            }
            "hex" -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(1f)
                paint.color = ColorUtils.setAlphaComponent(ink, 38)
                val r = dp(14f)
                val dx = r * 1.732f
                var row = 0
                var y = 0f
                while (y < h + r) {
                    var x = if (row % 2 == 0) 0f else dx / 2
                    while (x < w + r) { hexagon(canvas, x, y, r); x += dx }
                    y += r * 1.5f
                    row++
                }
            }
            "ribbon" -> {
                paint.color = ColorUtils.setAlphaComponent(ink, 70)
                path.reset()
                val top = dp(6f)
                val band = dp(10f)
                path.moveTo(0f, top)
                var x = 0f
                while (x < w) { path.quadTo(x + dp(20f), top - dp(4f), x + dp(40f), top); x += dp(40f) }
                path.lineTo(w, top + band)
                while (x > 0f) { path.quadTo(x - dp(20f), top + band + dp(4f), x - dp(40f), top + band); x -= dp(40f) }
                path.close()
                canvas.drawPath(path, paint)
                bow(canvas, w * 0.36f, top + band / 2, dp(11f))
                bow(canvas, w * 0.8f, top + band / 2, dp(11f))
            }
        }
    }

    /** Small stickers sitting on a few key corners, clear of the labels in the middle. */
    fun stickers(canvas: Canvas, kind: String?, keys: List<RectF>) {
        if (kind != "sweet" || keys.size < 20) return
        val spots = listOf(2 to "heart", 11 to "star", 16 to "flower", 7 to "bow", 23 to "heart", 26 to "flower", 14 to "star")
        paint.style = Paint.Style.FILL
        for ((i, what) in spots) {
            val r = keys.getOrNull(i) ?: continue
            val x = r.right - dp(2f)
            val y = r.top + dp(2f)
            when (what) {
                "heart" -> { paint.color = Color.parseColor("#FF8FB1"); heart(canvas, x, y, dp(6f)) }
                "star" -> { paint.color = Color.parseColor("#FFD45C"); star(canvas, x, y, dp(7f)) }
                "flower" -> flower(canvas, x, y, dp(6f))
                "bow" -> { paint.color = Color.parseColor("#F7A8C8"); bow(canvas, x, y, dp(8f)) }
            }
        }
    }

    /** A cheerful face for the space bar. */
    fun face(canvas: Canvas, r: RectF, ink: Int) {
        val cx = r.centerX()
        val cy = r.centerY()
        val s = min(r.height() * 0.16f, dp(6f))
        paint.style = Paint.Style.FILL
        paint.color = ink
        canvas.drawCircle(cx - s * 3.2f, cy - s * 0.4f, s * 0.75f, paint)
        canvas.drawCircle(cx + s * 3.2f, cy - s * 0.4f, s * 0.75f, paint)
        paint.color = ColorUtils.setAlphaComponent(Color.parseColor("#FFB3C7"), 220)
        canvas.drawOval(cx - s * 5f, cy + s * 0.5f, cx - s * 2.8f, cy + s * 1.5f, paint)
        canvas.drawOval(cx + s * 2.8f, cy + s * 0.5f, cx + s * 5f, cy + s * 1.5f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = s * 0.45f
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = ink
        canvas.drawArc(cx - s * 1.1f, cy - s * 0.4f, cx + s * 1.1f, cy + s * 1.4f, 20f, 140f, false, paint)
    }

    private fun cloud(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        canvas.drawCircle(cx - r, cy + r * 0.2f, r * 0.75f, paint)
        canvas.drawCircle(cx, cy - r * 0.15f, r, paint)
        canvas.drawCircle(cx + r, cy + r * 0.2f, r * 0.75f, paint)
        canvas.drawRoundRect(cx - r * 1.6f, cy + r * 0.1f, cx + r * 1.6f, cy + r * 0.95f, r * 0.4f, r * 0.4f, paint)
    }

    private fun web(canvas: Canvas, ox: Float, oy: Float, reach: Float) {
        val spokes = 9
        for (i in 0..spokes) {
            val a = Math.toRadians(i * 360.0 / spokes)
            canvas.drawLine(ox, oy, ox + reach * cos(a).toFloat(), oy + reach * sin(a).toFloat(), paint)
        }
        // Rings sag between spokes, like real silk
        var ring = reach / 6
        while (ring < reach) {
            path.reset()
            for (i in 0..spokes) {
                val a = Math.toRadians(i * 360.0 / spokes)
                val x = ox + ring * cos(a).toFloat()
                val y = oy + ring * sin(a).toFloat()
                if (i == 0) path.moveTo(x, y) else {
                    val m = Math.toRadians((i - 0.5) * 360.0 / spokes)
                    path.quadTo(ox + ring * 0.86f * cos(m).toFloat(), oy + ring * 0.86f * sin(m).toFloat(), x, y)
                }
            }
            canvas.drawPath(path, paint)
            ring += reach / 6
        }
    }

    private fun hexagon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        path.reset()
        for (i in 0..6) {
            val a = Math.toRadians(60.0 * i + 30)
            val x = cx + r * cos(a).toFloat()
            val y = cy + r * sin(a).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, paint)
    }

    private fun heart(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        path.reset()
        path.moveTo(cx, cy + s)
        path.cubicTo(cx - s * 1.6f, cy - s * 0.1f, cx - s * 0.7f, cy - s * 1.3f, cx, cy - s * 0.45f)
        path.cubicTo(cx + s * 0.7f, cy - s * 1.3f, cx + s * 1.6f, cy - s * 0.1f, cx, cy + s)
        canvas.drawPath(path, paint)
    }

    private fun star(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        path.reset()
        for (i in 0 until 10) {
            val rad = if (i % 2 == 0) r else r * 0.45f
            val a = Math.toRadians(-90.0 + i * 36)
            val x = cx + rad * cos(a).toFloat()
            val y = cy + rad * sin(a).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun flower(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        paint.color = Color.parseColor("#F9C6D3")
        for (i in 0 until 5) {
            val a = Math.toRadians(-90.0 + i * 72)
            canvas.drawCircle(cx + r * 0.6f * cos(a).toFloat(), cy + r * 0.6f * sin(a).toFloat(), r * 0.5f, paint)
        }
        paint.color = Color.parseColor("#FFE08A")
        canvas.drawCircle(cx, cy, r * 0.35f, paint)
    }

    private fun bow(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        path.reset()
        path.moveTo(cx, cy)
        path.lineTo(cx - s, cy - s * 0.6f)
        path.lineTo(cx - s, cy + s * 0.6f)
        path.close()
        path.moveTo(cx, cy)
        path.lineTo(cx + s, cy - s * 0.6f)
        path.lineTo(cx + s, cy + s * 0.6f)
        path.close()
        canvas.drawPath(path, paint)
        canvas.drawCircle(cx, cy, s * 0.28f, paint)
    }

    companion object {
        /** Repeating tile of subtle cotton-paper speckles and fine fibres. */
        private fun paperGrain(density: Float): Shader {
            val size = (72 * density).toInt().coerceIn(64, 160)
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            var seed = 1337
            fun next(): Float {
                seed = (seed * 1103515245 + 12345) and 0x7fffffff
                return (seed % 1000) / 1000f
            }
            // Warm and pale speckles mimic unbleached cotton stock
            repeat(520) {
                val x = next() * size
                val y = next() * size
                val dark = next() > 0.42f
                p.color = if (dark) Color.argb((10 + next() * 14).toInt(), 92, 74, 52)
                    else Color.argb((14 + next() * 18).toInt(), 255, 252, 245)
                c.drawCircle(x, y, 0.7f + next() * 1.1f, p)
            }
            p.style = Paint.Style.STROKE
            p.strokeWidth = 0.8f
            repeat(40) {
                val x = next() * size
                val y = next() * size
                val len = (3f + next() * 7f) * density
                val ang = next() * Math.PI.toFloat() * 2f
                p.color = Color.argb(12, 108, 88, 62)
                c.drawLine(x, y, x + cos(ang) * len, y + sin(ang) * len, p)
            }
            return BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }

        /** A repeating key pattern in [ink] over [base]: "gingham" or "stripes". */
        fun pattern(kind: String, base: Int, ink: Int, density: Float): Shader {
            val size = (12 * density).toInt().coerceAtLeast(8)
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawColor(base)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            if (kind == "gingham") {
                p.color = ColorUtils.setAlphaComponent(ink, 70)
                c.drawRect(0f, 0f, size / 2f, size.toFloat(), p)
                c.drawRect(0f, 0f, size.toFloat(), size / 2f, p)
            } else {
                p.color = ColorUtils.setAlphaComponent(ink, 110)
                p.strokeWidth = size / 4f
                c.drawLine(-size.toFloat(), size.toFloat(), size.toFloat(), -size.toFloat(), p)
                c.drawLine(0f, size.toFloat(), size.toFloat(), 0f, p)
                c.drawLine(0f, size * 2f, size * 2f, 0f, p)
            }
            return BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }
}
