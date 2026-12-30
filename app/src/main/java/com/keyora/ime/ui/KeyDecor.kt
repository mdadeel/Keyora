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
    private var plushShader: Shader? = null
    private fun dp(v: Float) = v * density

    /** Behind everything: clouds, jamdani weave, rickshaw paint, mangrove roots, a ribbon, cotton paper grain, polka dots, doodles, or plush puffs. */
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
            "jamdani" -> {
                // Woven buti: staggered stepped diamonds with a gold knot, fainter behind the toolbar icons
                val stepX = dp(30f)
                val stepY = dp(19f)
                var row = 0
                var y = dp(4f)
                while (y < h + stepY) {
                    var x = if (row % 2 == 0) 0f else stepX / 2
                    while (x < w + stepX) { buti(canvas, x, y, dp(8f), if (y < dp(46f)) 70 else 150); x += stepX }
                    y += stepY
                    row++
                }
            }
            "rickshaw" -> {
                // Painted corner flowers under a bunting of scallops, like the hood of a rickshaw
                val red = Color.parseColor("#D8432B")
                val marigold = Color.parseColor("#F7BE3B")
                val pink = Color.parseColor("#F28AA5")
                paintedFlower(canvas, 0f, h, dp(40f), red, marigold)
                paintedFlower(canvas, w, h, dp(40f), pink, red)
                paintedFlower(canvas, 0f, h * 0.45f, dp(22f), marigold, red)
                paintedFlower(canvas, w, h * 0.45f, dp(22f), marigold, red)
                val n = (w / dp(20f)).toInt().coerceAtLeast(1)
                val each = w / n
                for (i in 0 until n) {
                    paint.color = when (i % 3) { 0 -> red; 1 -> marigold; else -> pink }
                    canvas.drawCircle(each * (i + 0.5f), 0f, each * 0.36f, paint)
                }
            }
            "mangrove" -> {
                // Trunks between the toolbar icons, standing on arched prop roots, with fireflies near the mud
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.color = ColorUtils.setAlphaComponent(Color.parseColor("#6FAE84"), 105)
                val gap = w / 6
                for (k in 0..6) {
                    val x = gap * k
                    val fork = h - dp(if (k % 2 == 0) 84f else 72f)
                    paint.strokeWidth = dp(3f)
                    canvas.drawLine(x, 0f, x, fork + dp(14f), paint)
                    paint.strokeWidth = dp(1.8f)
                    for (side in intArrayOf(-1, 1)) for (n in 1..3) {
                        val reach = side * gap * 0.24f * n
                        path.reset()
                        path.moveTo(x, fork + dp(14f) - dp(9f) * n)
                        path.cubicTo(x + reach * 0.7f, fork + dp(4f), x + reach, fork + dp(26f), x + reach * 1.08f, h)
                        canvas.drawPath(path, paint)
                    }
                }
                paint.style = Paint.Style.FILL
                paint.color = ColorUtils.setAlphaComponent(Color.parseColor("#F0B94A"), 200)
                for (k in 0..5) canvas.drawCircle(gap * (k + 0.5f), h - dp(20f + (k * 17) % 34), dp(1.7f), paint)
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
            "clover" -> {
                // Faint matcha polka dots behind the translucent jelly keys
                paint.color = ColorUtils.setAlphaComponent(Color.parseColor("#8EBC7E"), 42)
                val step = dp(24f)
                var row = 0
                var y = dp(48f)
                while (y < h) {
                    var x = if (row % 2 == 0) dp(12f) else dp(24f)
                    while (x < w) {
                        canvas.drawCircle(x, y, dp(2.2f), paint)
                        x += step
                    }
                    y += step * 0.9f
                    row++
                }
                paint.color = ColorUtils.setAlphaComponent(Color.parseColor("#9DD18B"), 58)
                clover(canvas, w * 0.08f, h * 0.88f, dp(12f))
                clover(canvas, w * 0.92f, h * 0.42f, dp(10f))
            }
            "doodle" -> {
                // Editorial sketchbook dot-grid + delicate inked corner accents
                paint.style = Paint.Style.FILL
                paint.color = ColorUtils.setAlphaComponent(ink, 26)
                val step = dp(18f)
                var y = dp(48f)
                while (y < h) {
                    var x = dp(10f)
                    while (x < w) {
                        canvas.drawCircle(x, y, dp(1.05f), paint)
                        x += step
                    }
                    y += step
                }
                outlinedSparkle(canvas, w * 0.05f, h * 0.36f, dp(5.5f), Color.parseColor("#F7A8BE"), ink)
                outlinedSparkle(canvas, w * 0.95f, h * 0.54f, dp(6f), Color.parseColor("#B5DCF7"), ink)
                outlinedCrescent(canvas, w * 0.13f, h * 0.92f, dp(5.2f), Color.parseColor("#FFE48F"), ink)
            }
            "plush" -> {
                // Soft rosy cotton puffs peeking between capsule keys
                paint.color = ColorUtils.setAlphaComponent(Color.WHITE, 95)
                for (i in 0..4) {
                    val x = w * (0.08f + i * 0.21f)
                    val y = h * (if (i % 2 == 0) 0.48f else 0.78f)
                    canvas.drawCircle(x, y, dp(14f), paint)
                }
            }
        }
    }

    /** Soft interior overlay drawn on top of a key's fill: velvety grain ("plush") or droplet sheen ("jelly"). [plain] keys have no label at the bottom. */
    fun keyOverlay(canvas: Canvas, kind: String?, r: RectF, radius: Float, face: Int, plain: Boolean) {
        when (kind) {
            "crumb" -> {
                paint.shader = null
                paint.style = Paint.Style.FILL
                paint.color = 0x66A8601F
                canvas.drawCircle(r.left + dp(5f), r.bottom - dp(6f), dp(1f), paint)
                canvas.drawCircle(r.right - dp(5f), r.centerY() + dp(4f), dp(0.8f), paint)
                canvas.drawCircle(r.left + r.width() * 0.68f, r.bottom - dp(4f), dp(0.7f), paint)
            }
            "cat" -> {
                // Ears stand on the key's top corners, in the colour of the key
                paint.shader = null
                paint.style = Paint.Style.FILL
                val w = dp(8.5f)
                val h = dp(5f)
                for (side in intArrayOf(1, -1)) {
                    val x = if (side == 1) r.left + dp(3f) else r.right - dp(3f)
                    fun ear(inset: Float) {
                        path.reset()
                        path.moveTo(x + side * inset, r.top + dp(4f))
                        path.quadTo(x + side * inset, r.top - h + inset, x + side * (inset + dp(1.5f)), r.top - h + inset * 1.6f)
                        path.quadTo(x + side * w * 0.7f, r.top - h * 0.5f + inset, x + side * (w - inset), r.top + dp(0.6f))
                        path.close()
                        canvas.drawPath(path, paint)
                    }
                    paint.color = face
                    ear(0f)
                    paint.color = 0xFFF6B7C6.toInt()
                    canvas.save()
                    canvas.clipRect(r.left, r.top - h, r.right, r.top + dp(0.6f))
                    ear(dp(1.5f))
                    canvas.restore()
                }
                // Whiskers, where no label needs the room
                if (!plain) return
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = dp(0.8f)
                paint.color = 0x403E3437
                val y = r.bottom - dp(8f)
                for (d in intArrayOf(0, 1)) {
                    canvas.drawLine(r.left + dp(1.5f), y + dp(3f) * d, r.left + dp(5.5f), y + dp(2.2f) * d + dp(0.4f), paint)
                    canvas.drawLine(r.right - dp(1.5f), y + dp(3f) * d, r.right - dp(5.5f), y + dp(2.2f) * d + dp(0.4f), paint)
                }
                paint.style = Paint.Style.FILL
            }
            "plush" -> {
                val shader = plushShader ?: plushGrain(density).also { plushShader = it }
                paint.style = Paint.Style.FILL
                paint.shader = shader
                paint.alpha = 255
                canvas.drawRoundRect(r, radius, radius, paint)
                paint.shader = null
            }
            "jelly" -> {
                // Glossy top-left droplet arc + tiny dewdrop sparkle for translucent jelly depth
                paint.shader = null
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = dp(1.8f)
                paint.color = ColorUtils.setAlphaComponent(Color.WHITE, 195)
                val inset = dp(2.4f)
                val arcSpan = min(r.width() * 0.34f, dp(12f))
                path.reset()
                path.moveTo(r.left + inset + dp(1.5f), r.top + radius * 0.72f)
                path.quadTo(r.left + inset + dp(1.5f), r.top + inset, r.left + inset + arcSpan, r.top + inset)
                canvas.drawPath(path, paint)
                // Tiny bottom rim bounce light
                paint.strokeWidth = dp(1.2f)
                paint.color = ColorUtils.setAlphaComponent(Color.WHITE, 120)
                canvas.drawLine(r.centerX() - arcSpan * 0.45f, r.bottom - inset, r.centerX() + arcSpan * 0.45f, r.bottom - inset, paint)
                paint.style = Paint.Style.FILL
                paint.color = ColorUtils.setAlphaComponent(Color.WHITE, 210)
                canvas.drawCircle(r.right - dp(5f), r.top + dp(5.5f), dp(1.2f), paint)
            }
            "doodle" -> {
                // Crisp comic highlight ticks along top-left corner for a hand-printed sticker feel
                paint.shader = null
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = dp(1.4f)
                paint.color = ColorUtils.setAlphaComponent(Color.WHITE, 225)
                val ix = r.left + dp(4.5f)
                val iy = r.top + dp(4.5f)
                canvas.drawLine(ix, iy + dp(5f), ix, iy + dp(1.5f), paint)
                canvas.drawLine(ix + dp(1.5f), iy, ix + min(r.width() * 0.24f, dp(8.5f)), iy, paint)
                paint.style = Paint.Style.FILL
                paint.color = ColorUtils.setAlphaComponent(Color.parseColor("#1F1C24"), 24)
                canvas.drawCircle(r.right - dp(5.5f), r.bottom - dp(5f), dp(1.05f), paint)
            }
        }
    }

    /** Up to three small charms on key corners, all one size, clear of the letters, in the top corner each key leaves free: 1 right, -1 left, 0 neither. */
    fun stickers(canvas: Canvas, kind: String?, keys: List<RectF>, freeCorners: List<Int>) {
        val charms = CHARMS[kind] ?: return
        if (keys.size < 20) return
        val r = dp(4.4f)
        for ((i, what) in charms) {
            val key = keys.getOrNull(i) ?: continue
            paint.style = Paint.Style.FILL
            paint.shader = null
            val x = when (freeCorners[i]) { 1 -> key.right - dp(6f); -1 -> key.left + dp(6f); else -> continue }
            charm(canvas, what, x, key.top + dp(6f), r)
        }
    }

    private fun charm(canvas: Canvas, what: String, x: Float, y: Float, r: Float) {
        val ink = Color.parseColor("#1F1C24")
        when (what) {
            "heart" -> { paint.color = Color.parseColor("#FF8FB1"); heart(canvas, x, y, r) }
            "star" -> { paint.color = Color.parseColor("#FFD45C"); star(canvas, x, y, r) }
            "flower" -> flower(canvas, x, y, r)
            "clover" -> { paint.color = Color.parseColor("#5FAF55"); clover(canvas, x, y, r) }
            "berry" -> berry(canvas, x, y, r)
            "paw" -> paw(canvas, x, y, r)
            "bow" -> { paint.color = Color.parseColor("#F59CB9"); bow(canvas, x, y, r) }
            "ink heart" -> outlinedHeart(canvas, x, y, r, Color.parseColor("#F7A8BE"), ink)
            "ink moon" -> outlinedCrescent(canvas, x, y, r, Color.parseColor("#FFE48F"), ink)
            "ink star" -> outlinedStar(canvas, x, y, r, Color.parseColor("#B5DCF7"), ink)
        }
    }

    /** Original cute mascot face for the space bar, matched to theme decor ("clover", "doodle", "plush"). */
    fun mascotSpace(canvas: Canvas, kind: String?, r: RectF, ink: Int) {
        val cx = r.centerX()
        val cy = r.centerY()
        val s = min(r.height() * 0.25f, dp(10.5f))
        paint.shader = null
        when (kind) {
            "clover" -> {
                // Soft translucent white kitty face with tiny 4-leaf clover ear charm
                paint.style = Paint.Style.FILL
                paint.color = ColorUtils.setAlphaComponent(Color.WHITE, 230)
                kittyHead(canvas, cx, cy, s)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(1.1f)
                paint.color = ColorUtils.setAlphaComponent(Color.parseColor("#6BA363"), 200)
                kittyHead(canvas, cx, cy, s)
                paint.style = Paint.Style.FILL
                paint.color = Color.parseColor("#2A422E")
                canvas.drawCircle(cx - s * 0.42f, cy - s * 0.04f, s * 0.13f, paint)
                canvas.drawCircle(cx + s * 0.42f, cy - s * 0.04f, s * 0.13f, paint)
                paint.color = ColorUtils.setAlphaComponent(Color.parseColor("#FFB7C8"), 215)
                canvas.drawOval(cx - s * 0.82f, cy + s * 0.06f, cx - s * 0.44f, cy + s * 0.28f, paint)
                canvas.drawOval(cx + s * 0.44f, cy + s * 0.06f, cx + s * 0.82f, cy + s * 0.28f, paint)
                wMouth(canvas, cx, cy + s * 0.18f, s * 0.22f, Color.parseColor("#2A422E"))
                paint.style = Paint.Style.FILL
                paint.color = Color.parseColor("#7BC96F")
                clover(canvas, cx + s * 0.72f, cy - s * 0.64f, s * 0.34f)
            }
            "doodle" -> {
                // Editorial comic critter peeking over a soft inked horizon with tiny paws and catchlights
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(1f)
                paint.strokeCap = Paint.Cap.ROUND
                paint.color = ColorUtils.setAlphaComponent(ink, 75)
                val lineY = cy + s * 0.68f
                canvas.drawLine(cx - s * 2.5f, lineY, cx - s * 0.95f, lineY, paint)
                canvas.drawLine(cx + s * 0.95f, lineY, cx + s * 2.5f, lineY, paint)
                // Soft pastel halo behind the critter
                paint.style = Paint.Style.FILL
                paint.color = ColorUtils.setAlphaComponent(Color.parseColor("#FCE4EA"), 210)
                canvas.drawCircle(cx, cy - s * 0.04f, s * 1.08f, paint)
                // Head
                paint.color = Color.parseColor("#FFFDF9")
                kittyHead(canvas, cx, cy, s)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(1.4f)
                paint.strokeJoin = Paint.Join.ROUND
                paint.color = ink
                kittyHead(canvas, cx, cy, s)
                // Tiny inner ear blush triangles
                paint.style = Paint.Style.FILL
                paint.color = ColorUtils.setAlphaComponent(Color.parseColor("#F7A8BE"), 190)
                canvas.drawCircle(cx - s * 0.6f, cy - s * 0.56f, s * 0.13f, paint)
                canvas.drawCircle(cx + s * 0.6f, cy - s * 0.56f, s * 0.13f, paint)
                // Eyes with white catchlight dots
                paint.color = ink
                canvas.drawCircle(cx - s * 0.42f, cy - s * 0.05f, s * 0.14f, paint)
                canvas.drawCircle(cx + s * 0.42f, cy - s * 0.05f, s * 0.14f, paint)
                paint.color = Color.WHITE
                canvas.drawCircle(cx - s * 0.46f, cy - s * 0.1f, s * 0.05f, paint)
                canvas.drawCircle(cx + s * 0.38f, cy - s * 0.1f, s * 0.05f, paint)
                // Warm oval blush + sweet w mouth
                paint.color = ColorUtils.setAlphaComponent(Color.parseColor("#F7A8BE"), 225)
                canvas.drawOval(cx - s * 0.8f, cy + s * 0.07f, cx - s * 0.44f, cy + s * 0.3f, paint)
                canvas.drawOval(cx + s * 0.44f, cy + s * 0.07f, cx + s * 0.8f, cy + s * 0.3f, paint)
                wMouth(canvas, cx, cy + s * 0.17f, s * 0.2f, ink)
                // Little rounded paws resting at the bottom edge
                for (side in intArrayOf(-1, 1)) {
                    val px = cx + side * s * 0.46f
                    val py = lineY - s * 0.02f
                    paint.style = Paint.Style.FILL
                    paint.color = Color.parseColor("#FFFDF9")
                    canvas.drawOval(px - s * 0.22f, py - s * 0.15f, px + s * 0.22f, py + s * 0.15f, paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = dp(1.2f)
                    paint.color = ink
                    canvas.drawOval(px - s * 0.22f, py - s * 0.15f, px + s * 0.22f, py + s * 0.15f, paint)
                }
                // Flanking inked comic accents
                outlinedSparkle(canvas, cx - s * 2.05f, cy - s * 0.24f, dp(4.5f), Color.parseColor("#B5DCF7"), ink)
                outlinedHeart(canvas, cx + s * 2.05f, cy - s * 0.12f, dp(4.1f), Color.parseColor("#F7A8BE"), ink)
                paint.style = Paint.Style.FILL
                paint.color = Color.parseColor("#FFE082")
                canvas.drawCircle(cx - s * 1.55f, cy + s * 0.25f, dp(1.9f), paint)
                canvas.drawCircle(cx + s * 1.55f, cy - s * 0.48f, dp(1.7f), paint)
            }
            "plush" -> {
                // Soft pastel plush kitty head with sky-blue bow and whiskers
                paint.style = Paint.Style.FILL
                paint.color = Color.parseColor("#FFF8F9")
                kittyHead(canvas, cx, cy, s)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(1f)
                paint.color = ColorUtils.setAlphaComponent(Color.parseColor("#D99AA8"), 190)
                kittyHead(canvas, cx, cy, s)
                paint.style = Paint.Style.FILL
                paint.color = Color.parseColor("#4A2F35")
                canvas.drawCircle(cx - s * 0.42f, cy - s * 0.04f, s * 0.12f, paint)
                canvas.drawCircle(cx + s * 0.42f, cy - s * 0.04f, s * 0.12f, paint)
                paint.color = ColorUtils.setAlphaComponent(Color.parseColor("#FFA6BA"), 225)
                canvas.drawOval(cx - s * 0.82f, cy + s * 0.07f, cx - s * 0.45f, cy + s * 0.29f, paint)
                canvas.drawOval(cx + s * 0.45f, cy + s * 0.07f, cx + s * 0.82f, cy + s * 0.29f, paint)
                wMouth(canvas, cx, cy + s * 0.17f, s * 0.2f, Color.parseColor("#4A2F35"))
                // Tiny sky-blue bow on the right ear
                paint.style = Paint.Style.FILL
                paint.color = Color.parseColor("#9CCDF5")
                bow(canvas, cx + s * 0.62f, cy - s * 0.68f, s * 0.42f)
                // Soft side whiskers
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(0.95f)
                paint.strokeCap = Paint.Cap.ROUND
                paint.color = ColorUtils.setAlphaComponent(Color.parseColor("#593B41"), 160)
                canvas.drawLine(cx - s * 0.96f, cy + s * 0.02f, cx - s * 1.28f, cy - s * 0.06f, paint)
                canvas.drawLine(cx - s * 0.96f, cy + s * 0.2f, cx - s * 1.28f, cy + s * 0.26f, paint)
                canvas.drawLine(cx + s * 0.96f, cy + s * 0.02f, cx + s * 1.28f, cy - s * 0.06f, paint)
                canvas.drawLine(cx + s * 0.96f, cy + s * 0.2f, cx + s * 1.28f, cy + s * 0.26f, paint)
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

    private fun clover(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        for (i in 0 until 4) {
            val a = Math.toRadians(45.0 + i * 90)
            canvas.drawCircle(cx + r * 0.48f * cos(a).toFloat(), cy + r * 0.48f * sin(a).toFloat(), r * 0.45f, paint)
        }
    }

    private fun sparkle(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        path.reset()
        path.moveTo(cx, cy - r)
        path.quadTo(cx, cy, cx + r, cy)
        path.quadTo(cx, cy, cx, cy + r)
        path.quadTo(cx, cy, cx - r, cy)
        path.quadTo(cx, cy, cx, cy - r)
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun crescent(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        path.reset()
        path.moveTo(cx + r * 0.25f, cy - r * 0.95f)
        path.cubicTo(cx - r * 1.1f, cy - r * 0.85f, cx - r * 1.1f, cy + r * 0.95f, cx + r * 0.35f, cy + r * 0.9f)
        path.cubicTo(cx - r * 0.45f, cy + r * 0.55f, cx - r * 0.45f, cy - r * 0.45f, cx + r * 0.25f, cy - r * 0.95f)
        path.close()
        canvas.drawPath(path, paint)
    }

    /** Strokes the most recently drawn [path] with a fine comic-ink outline. */
    private fun inkPath(canvas: Canvas, ink: Int) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(0.85f)
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = ink
        canvas.drawPath(path, paint)
    }

    private fun outlinedHeart(canvas: Canvas, cx: Float, cy: Float, s: Float, fill: Int, ink: Int) {
        paint.style = Paint.Style.FILL; paint.color = fill; heart(canvas, cx, cy, s); inkPath(canvas, ink)
    }

    private fun outlinedStar(canvas: Canvas, cx: Float, cy: Float, r: Float, fill: Int, ink: Int) {
        paint.style = Paint.Style.FILL; paint.color = fill; star(canvas, cx, cy, r); inkPath(canvas, ink)
    }

    private fun outlinedSparkle(canvas: Canvas, cx: Float, cy: Float, r: Float, fill: Int, ink: Int) {
        paint.style = Paint.Style.FILL; paint.color = fill; sparkle(canvas, cx, cy, r); inkPath(canvas, ink)
    }

    private fun outlinedCrescent(canvas: Canvas, cx: Float, cy: Float, r: Float, fill: Int, ink: Int) {
        paint.style = Paint.Style.FILL; paint.color = fill; crescent(canvas, cx, cy, r); inkPath(canvas, ink)
    }

    private fun berry(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        paint.color = Color.parseColor("#F07C94")
        path.reset()
        path.moveTo(cx, cy + r)
        path.cubicTo(cx - r * 1.15f, cy + r * 0.2f, cx - r * 0.9f, cy - r * 0.7f, cx, cy - r * 0.5f)
        path.cubicTo(cx + r * 0.9f, cy - r * 0.7f, cx + r * 1.15f, cy + r * 0.2f, cx, cy + r)
        path.close()
        canvas.drawPath(path, paint)
        paint.color = Color.parseColor("#92C98A")
        canvas.drawOval(cx - r * 0.65f, cy - r * 0.85f, cx + r * 0.65f, cy - r * 0.35f, paint)
    }

    private fun paw(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        paint.color = Color.parseColor("#F5C375")
        canvas.drawOval(cx - r * 0.65f, cy - r * 0.1f, cx + r * 0.65f, cy + r * 0.72f, paint)
        canvas.drawCircle(cx - r * 0.62f, cy - r * 0.38f, r * 0.28f, paint)
        canvas.drawCircle(cx - r * 0.18f, cy - r * 0.65f, r * 0.28f, paint)
        canvas.drawCircle(cx + r * 0.28f, cy - r * 0.62f, r * 0.28f, paint)
        canvas.drawCircle(cx + r * 0.66f, cy - r * 0.32f, r * 0.26f, paint)
    }

    private fun kittyHead(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        // Soft round head with tiny triangular ears
        path.reset()
        path.moveTo(cx - s * 0.92f, cy - s * 0.2f)
        path.lineTo(cx - s * 0.78f, cy - s * 0.92f)
        path.lineTo(cx - s * 0.3f, cy - s * 0.62f)
        path.quadTo(cx, cy - s * 0.74f, cx + s * 0.3f, cy - s * 0.62f)
        path.lineTo(cx + s * 0.78f, cy - s * 0.92f)
        path.lineTo(cx + s * 0.92f, cy - s * 0.2f)
        path.cubicTo(cx + s * 1.1f, cy + s * 0.48f, cx + s * 0.55f, cy + s * 0.72f, cx, cy + s * 0.72f)
        path.cubicTo(cx - s * 0.55f, cy + s * 0.72f, cx - s * 1.1f, cy + s * 0.48f, cx - s * 0.92f, cy - s * 0.2f)
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun wMouth(canvas: Canvas, cx: Float, cy: Float, s: Float, ink: Int) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(1.1f)
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = ink
        path.reset()
        path.moveTo(cx - s, cy - s * 0.2f)
        path.quadTo(cx - s * 0.5f, cy + s * 0.65f, cx, cy)
        path.quadTo(cx + s * 0.5f, cy + s * 0.65f, cx + s, cy - s * 0.2f)
        canvas.drawPath(path, paint)
    }

    /** One jamdani motif: a diamond outline, a smaller one inside and a gold knot. */
    private fun buti(canvas: Canvas, cx: Float, cy: Float, r: Float, alpha: Int) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(1.1f)
        paint.color = ColorUtils.setAlphaComponent(Color.parseColor("#D13A52"), alpha)
        for (s in 0..1) {
            val d = r * (1f - s * 0.45f)
            path.reset()
            path.moveTo(cx, cy - d)
            path.lineTo(cx + d, cy)
            path.lineTo(cx, cy + d)
            path.lineTo(cx - d, cy)
            path.close()
            canvas.drawPath(path, paint)
        }
        paint.style = Paint.Style.FILL
        paint.color = ColorUtils.setAlphaComponent(Color.parseColor("#E9B66B"), alpha)
        canvas.drawCircle(cx, cy, dp(1.4f), paint)
    }

    private fun paintedFlower(canvas: Canvas, cx: Float, cy: Float, r: Float, outer: Int, inner: Int) {
        for (ring in 0..1) {
            val reach = if (ring == 0) r else r * 0.62f
            paint.color = if (ring == 0) outer else inner
            for (i in 0 until 12) {
                canvas.save()
                canvas.rotate(i * 30f + ring * 15f, cx, cy)
                canvas.drawOval(cx - reach * 0.17f, cy - reach, cx + reach * 0.17f, cy, paint)
                canvas.restore()
            }
        }
        paint.color = Color.parseColor("#FFF3D6")
        canvas.drawCircle(cx, cy, r * 0.2f, paint)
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
        /** Which letter key (0 = Q) wears what, by theme decoration. Three at most, so they read as accents. */
        val CHARMS: Map<String, List<Pair<Int, String>>> = mapOf(
            "sweet" to listOf(2 to "heart", 14 to "star", 23 to "flower"),
            "clover" to listOf(3 to "clover", 17 to "clover", 21 to "clover"),
            "doodle" to listOf(8 to "ink heart", 11 to "ink moon", 23 to "ink star"),
            "plush" to listOf(1 to "berry", 15 to "bow", 22 to "paw")
        )

        /** Repeating velvet/fluff tile for plush pastel keycaps. */
        private fun plushGrain(density: Float): Shader {
            val size = (56 * density).toInt().coerceIn(48, 128)
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            var seed = 4242
            fun next(): Float {
                seed = (seed * 1103515245 + 12345) and 0x7fffffff
                return (seed % 1000) / 1000f
            }
            repeat(420) {
                val x = next() * size
                val y = next() * size
                val light = next() > 0.45f
                p.color = if (light) Color.argb((18 + next() * 20).toInt(), 255, 252, 253)
                    else Color.argb((10 + next() * 14).toInt(), 182, 118, 134)
                c.drawCircle(x, y, 0.7f + next() * 1.15f, p)
            }
            return BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }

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
