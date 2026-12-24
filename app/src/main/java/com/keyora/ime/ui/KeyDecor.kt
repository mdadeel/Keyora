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

    /** Behind everything: clouds, a web, a hex mesh, a ribbon, cotton paper grain, polka dots, doodles, or plush puffs. */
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
                // Stealthy crimson corner webs + faint vertical silk threads along the top edge
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(1f)
                paint.color = ColorUtils.setAlphaComponent(Color.parseColor("#D92638"), 78)
                web(canvas, 0f, 0f, min(w, h) * 0.95f)
                web(canvas, w, h, min(w, h) * 0.85f)
                paint.color = ColorUtils.setAlphaComponent(Color.WHITE, 36)
                paint.strokeWidth = dp(0.8f)
                canvas.drawLine(w * 0.22f, 0f, w * 0.22f, dp(36f), paint)
                canvas.drawLine(w * 0.72f, 0f, w * 0.72f, dp(28f), paint)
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

    /** Soft interior overlay drawn on top of a key's fill: velvety grain ("plush") or droplet sheen ("jelly"). */
    fun keyOverlay(canvas: Canvas, kind: String?, r: RectF, radius: Float) {
        when (kind) {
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

    /** Small stickers sitting on a few key corners, clear of the labels and any top-right [hinted] digits. */
    fun stickers(canvas: Canvas, kind: String?, keys: List<RectF>, hinted: List<Boolean>? = null) {
        if (keys.size < 20) return
        paint.style = Paint.Style.FILL
        paint.shader = null
        when (kind) {
            "sweet" -> {
                val spots = listOf(2 to "heart", 11 to "star", 16 to "flower", 7 to "bow", 23 to "heart", 26 to "flower", 14 to "star")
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
            "clover" -> {
                val spots = listOf(0 to "clover", 3 to "sparkle", 8 to "star", 10 to "clover", 15 to "sparkle", 17 to "clover", 21 to "star", 25 to "sparkle")
                for ((i, what) in spots) {
                    val r = keys.getOrNull(i) ?: continue
                    val x = if (hinted?.getOrNull(i) == true) r.left + dp(5.5f) else r.right - dp(3.5f)
                    val y = r.top + dp(4.5f)
                    when (what) {
                        "clover" -> { paint.color = Color.parseColor("#7BC96F"); clover(canvas, x, y, dp(4.4f)) }
                        "sparkle" -> { paint.color = Color.WHITE; sparkle(canvas, x, y, dp(4.2f)) }
                        "star" -> { paint.color = Color.parseColor("#FFE27A"); star(canvas, x, y, dp(4.2f)) }
                    }
                }
            }
            "doodle" -> {
                val ink = Color.parseColor("#1F1C24")
                val spots = listOf(2 to "heart", 8 to "sparkle", 11 to "moon", 14 to "flower", 19 to "star", 23 to "sparkle", 26 to "heart")
                for ((i, what) in spots) {
                    val r = keys.getOrNull(i) ?: continue
                    val x = if (hinted?.getOrNull(i) == true) r.left + dp(5.8f) else r.right - dp(3.5f)
                    val y = r.top + dp(4.2f)
                    when (what) {
                        "heart" -> outlinedHeart(canvas, x, y, dp(4f), Color.parseColor("#F7A8BE"), ink)
                        "sparkle" -> outlinedSparkle(canvas, x, y, dp(4.6f), Color.parseColor("#B5DCF7"), ink)
                        "moon" -> outlinedCrescent(canvas, x, y, dp(4.2f), Color.parseColor("#FFE48F"), ink)
                        "star" -> outlinedStar(canvas, x, y, dp(4.4f), Color.parseColor("#FFE082"), ink)
                        "flower" -> {
                            flower(canvas, x, y, dp(4f))
                            paint.style = Paint.Style.STROKE
                            paint.strokeWidth = dp(0.75f)
                            paint.color = ink
                            canvas.drawCircle(x, y, dp(1.5f), paint)
                            paint.style = Paint.Style.FILL
                        }
                    }
                }
            }
            "plush" -> {
                val charms = listOf("berry", "paw", "bow", "flower", "cherry", "fish", "bow", "paw", "flower", "berry")
                for (i in keys.indices) {
                    if (i % 3 != 0) continue
                    val r = keys[i]
                    // Sit neatly above the letter when hints are hidden; tuck top-left when hints are shown
                    val x = if (hinted?.getOrNull(i) == true) r.left + dp(6.5f) else r.centerX()
                    val y = r.top + dp(6f)
                    when (charms[(i / 3) % charms.size]) {
                        "berry" -> berry(canvas, x, y, dp(3.9f))
                        "cherry" -> cherry(canvas, x, y, dp(3.7f))
                        "paw" -> paw(canvas, x, y, dp(3.7f))
                        "bow" -> { paint.color = Color.parseColor("#F59CB9"); bow(canvas, x, y, dp(4.6f)) }
                        "flower" -> flower(canvas, x, y, dp(3.7f))
                        "fish" -> fish(canvas, x, y, dp(4f))
                    }
                }
            }
            "web" -> {
                // Original crimson arachnid emblems & silver silk glints on outer corners, clear of labels
                val spots = listOf(1 to "spider", 8 to "glint", 18 to "spider", 24 to "mask", 10 to "glint")
                for ((i, what) in spots) {
                    val r = keys.getOrNull(i) ?: continue
                    val x = if (hinted?.getOrNull(i) == true) r.left + dp(5.5f) else r.right - dp(4.5f)
                    val y = r.top + dp(5.5f)
                    when (what) {
                        "spider" -> spiderEmblem(canvas, x, y, dp(4.8f), Color.parseColor("#D92638"))
                        "mask" -> miniMaskBadge(canvas, x, y, dp(4.4f))
                        "glint" -> {
                            paint.style = Paint.Style.FILL
                            paint.color = ColorUtils.setAlphaComponent(Color.WHITE, 145)
                            sparkle(canvas, x, y, dp(3.4f))
                        }
                    }
                }
            }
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
            "web" -> {
                // Original crimson masked silhouette with subtle web crosshairs and angular white eyes
                paint.style = Paint.Style.FILL
                paint.color = Color.parseColor("#C41E30")
                canvas.drawOval(cx - s * 0.86f, cy - s * 0.9f, cx + s * 0.86f, cy + s * 0.9f, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(0.75f)
                paint.color = ColorUtils.setAlphaComponent(Color.BLACK, 115)
                canvas.drawLine(cx, cy - s * 0.9f, cx, cy + s * 0.9f, paint)
                canvas.drawArc(cx - s * 0.86f, cy - s * 0.9f, cx + s * 0.86f, cy + s * 0.9f, 200f, 140f, false, paint)
                canvas.drawLine(cx - s * 0.78f, cy - s * 0.25f, cx + s * 0.78f, cy - s * 0.25f, paint)
                canvas.drawLine(cx - s * 0.72f, cy + s * 0.35f, cx + s * 0.72f, cy + s * 0.35f, paint)
                // Crisp angular white hero eyes with dark rim
                maskEyes(canvas, cx, cy - s * 0.05f, s * 0.95f)
                // Subtle dangling silk strands flanking the emblem
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(0.8f)
                paint.color = ColorUtils.setAlphaComponent(Color.WHITE, 90)
                canvas.drawLine(cx - s * 1.8f, cy - s * 0.2f, cx - s * 1.3f, cy - s * 0.2f, paint)
                canvas.drawLine(cx + s * 1.3f, cy - s * 0.2f, cx + s * 1.8f, cy - s * 0.2f, paint)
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

    private fun cherry(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(0.9f)
        paint.color = Color.parseColor("#8BC285")
        canvas.drawLine(cx - r * 0.45f, cy + r * 0.25f, cx, cy - r * 0.9f, paint)
        canvas.drawLine(cx + r * 0.45f, cy + r * 0.3f, cx, cy - r * 0.9f, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#EA758D")
        canvas.drawCircle(cx - r * 0.45f, cy + r * 0.35f, r * 0.48f, paint)
        canvas.drawCircle(cx + r * 0.45f, cy + r * 0.4f, r * 0.48f, paint)
    }

    private fun paw(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        paint.color = Color.parseColor("#F5C375")
        canvas.drawOval(cx - r * 0.65f, cy - r * 0.1f, cx + r * 0.65f, cy + r * 0.72f, paint)
        canvas.drawCircle(cx - r * 0.62f, cy - r * 0.38f, r * 0.28f, paint)
        canvas.drawCircle(cx - r * 0.18f, cy - r * 0.65f, r * 0.28f, paint)
        canvas.drawCircle(cx + r * 0.28f, cy - r * 0.62f, r * 0.28f, paint)
        canvas.drawCircle(cx + r * 0.66f, cy - r * 0.32f, r * 0.26f, paint)
    }

    private fun fish(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        paint.color = Color.parseColor("#9CC8E8")
        canvas.drawOval(cx - r * 0.8f, cy - r * 0.48f, cx + r * 0.48f, cy + r * 0.48f, paint)
        path.reset()
        path.moveTo(cx + r * 0.35f, cy)
        path.lineTo(cx + r * 0.95f, cy - r * 0.45f)
        path.lineTo(cx + r * 0.95f, cy + r * 0.45f)
        path.close()
        canvas.drawPath(path, paint)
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

    private fun spiderEmblem(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawOval(cx - r * 0.26f, cy - r * 0.42f, cx + r * 0.26f, cy - r * 0.04f, paint)
        canvas.drawOval(cx - r * 0.34f, cy - r * 0.08f, cx + r * 0.34f, cy + r * 0.56f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(0.9f)
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        val legY = floatArrayOf(-0.22f, -0.04f, 0.14f, 0.34f)
        val kneeY = floatArrayOf(-0.62f, -0.34f, 0.02f, 0.42f)
        val tipY = floatArrayOf(-0.92f, -0.58f, 0.46f, 0.88f)
        val kneeX = floatArrayOf(0.58f, 0.72f, 0.72f, 0.58f)
        val tipX = floatArrayOf(0.46f, 0.92f, 0.9f, 0.48f)
        for (side in intArrayOf(-1, 1)) {
            for (i in 0..3) {
                path.reset()
                path.moveTo(cx + side * r * 0.2f, cy + r * legY[i])
                path.lineTo(cx + side * r * kneeX[i], cy + r * kneeY[i])
                path.lineTo(cx + side * r * tipX[i], cy + r * tipY[i])
                canvas.drawPath(path, paint)
            }
        }
    }

    private fun miniMaskBadge(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#C41E30")
        canvas.drawCircle(cx, cy, r, paint)
        maskEyes(canvas, cx, cy, r * 1.15f)
    }

    private fun maskEyes(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        for (side in intArrayOf(-1, 1)) {
            path.reset()
            path.moveTo(cx + side * s * 0.16f, cy + s * 0.12f)
            path.quadTo(cx + side * s * 0.2f, cy - s * 0.28f, cx + side * s * 0.66f, cy - s * 0.24f)
            path.quadTo(cx + side * s * 0.64f, cy + s * 0.16f, cx + side * s * 0.16f, cy + s * 0.12f)
            path.close()
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = (s * 0.1f).coerceAtLeast(dp(0.65f))
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = Color.parseColor("#111417")
            canvas.drawPath(path, paint)
        }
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
