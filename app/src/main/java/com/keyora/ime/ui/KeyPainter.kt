package com.keyora.ime.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import androidx.core.graphics.ColorUtils
import com.keyora.ime.features.GlideDecoder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

/** Draws the keyboard: its background, the keys, the strip above them and the frame for resizing. */
internal class KeyPainter(private val state: KeyboardState, private val layout: KeyLayout, private val brush: Brush, private val popups: KeyPopups) {
    private val theme get() = state.theme
    private val shiftState get() = state.shiftState
    private val symPage get() = state.symPage
    private val ctrlActive get() = state.ctrlActive
    private val strip get() = state.strip
    private val adjusting get() = state.adjusting
    private val boxDrag get() = state.boxDrag
    private val prefs get() = state.prefs
    private val sample get() = state.sample
    private val context get() = state.context
    private val width get() = state.width
    private val height get() = state.height
    private val density get() = state.density
    private val keyHeightDp get() = state.keyHeightDp
    private val banglaKeys get() = state.banglaKeys
    private val languageName get() = state.languageName
    private val fill = brush.fill
    private val stroke = brush.stroke
    private val textPaint = brush.textPaint
    private val iconPaint = brush.iconPaint
    private val iconFillPaint = brush.iconFillPaint
    private val scratch = brush.scratch
    private val keyFont = brush.keyFont
    private val labelFont = brush.labelFont
    private val glassMatrix = brush.glassMatrix
    private val keys get() = layout.keys
    private val stripKeys get() = layout.stripKeys
    private val adjustKeys get() = layout.adjustKeys
    private val floatKeys get() = layout.floatKeys
    private val keyRects get() = layout.keyRects
    private val freeCorners get() = layout.freeCorners
    private val board get() = layout.board
    private fun dp(v: Float) = state.dp(v)
    private fun drawFitted(canvas: Canvas, text: String, cx: Float, cy: Float, size: Float, maxW: Float, optical: Boolean = false) =
        brush.drawFitted(canvas, text, cx, cy, size, maxW, optical)
    private fun shade(vararg stops: Pair<Float, Int>) = brush.shade(*stops)
    private fun drawShade(canvas: Canvas, r: RectF, radius: Float, shader: Shader, paint: Paint, alpha: Int = 0xFF) = brush.drawShade(canvas, r, radius, shader, paint, alpha)
    private val photo = BackgroundPhoto(state)

    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    var stripAlpha = 1f
    /** How loud the voice is, 0 to 1, smoothed. */
    var voiceLevel = 0f
    val releases = HashMap<RectF, Long>()
    private val liveTouches = ArrayList<Touch>(4)
    private val shiftPath = Path()
    private val thumbMatrix = Matrix()
    private var cachedThumbBitmap: Bitmap? = null
    private var cachedThumbW = 0f
    private var cachedThumbH = 0f
    private var cachedThumbShader: BitmapShader? = null
    private var cachedFontScale = prefs.effectiveFontScale(context)
    private var lastFrameMs = 0L
    var lastBubbleCell: KeyCell? = null
    var lastBubbleAt = 0L
    private var bgShader: Shader? = null
    private var glassShader: Shader? = null
    private val decor = KeyDecor(density)
    private var gingham: Shader? = null
    private var stripes: Shader? = null
    private val photoDst = RectF()
    private val photoSrc = android.graphics.Rect()
    private var plateDark = 0
    /** Light and shade of a keycap: its dished top, its rim, its front/back walls and its left/right slopes; one unit square, stretched to each key. */
    private val capDish = shade(0f to 0x1A000000, 0.34f to 0x00000000, 0.80f to 0x1CFFFFFF, 1f to 0x0D000000)
    private val capRim = shade(0f to 0x70FFFFFF, 0.28f to 0x14FFFFFF, 0.78f to 0x08000000, 1f to 0x26000000)
    private val capWall = shade(0f to 0x06FFFFFF, 0.45f to 0x0D000000, 0.82f to 0x2E000000, 1f to 0x4A000000)
    private val capSide = LinearGradient(0f, 0f, 1f, 0f, intArrayOf(0x22FFFFFF, 0x00000000, 0x00000000, 0x2E000000), floatArrayOf(0f, 0.22f, 0.78f, 1f), Shader.TileMode.CLAMP)
    private val plateShade = shade(0f to 0x52000000, 0.06f to 0x18000000, 0.90f to 0x0A000000, 1f to 0x1EFFFFFF)
    private val capBaseRect = RectF()
    private val sideMatrix = Matrix()
    private val pbtGrain: BitmapShader by lazy {
        val size = 48
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        var seed = 0x51A7C3
        for (y in 0 until size) for (x in 0 until size) {
            seed = seed * 1103515245 + 12345
            val v = (seed ushr 16) and 0xFF
            bmp.setPixel(x, y, if (v > 128) android.graphics.Color.argb((v - 128) / 5, 255, 255, 255) else android.graphics.Color.argb((128 - v) / 5, 0, 0, 0))
        }
        BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }
    // Varied dash cadence + round cap reads as a hand-inked pen stroke instead of a uniform box
    private val dashEffect = DashPathEffect(floatArrayOf(dp(11f), dp(2.8f), dp(4.5f), dp(2.4f)), 0f)
    /** The last swipe's trail, kept briefly so it fades out after the finger lifts. */
    var fadingTrail: List<GlideDecoder.Pt>? = null
    var trailFadeAt = 0L
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    /** Draws everything; true while something still moves. */
    fun draw(canvas: Canvas, touches: Collection<Touch>): Boolean {
        val shader = bgShader
        val pic = photo.bitmap
        fill.alpha = 255
        if (pic != null) {
            // Centre-crop the photo, then a veil in the theme colour so the keys stay readable
            val scale = maxOf(width / pic.width.toFloat(), height / pic.height.toFloat())
            val sw = (width / scale).toInt()
            val sh = (height / scale).toInt()
            photoSrc.set((pic.width - sw) / 2, (pic.height - sh) / 2, (pic.width + sw) / 2, (pic.height + sh) / 2)
            photoDst.set(0f, 0f, width.toFloat(), height.toFloat())
            canvas.drawBitmap(pic, photoSrc, photoDst, fill)
            canvas.drawColor(ColorUtils.setAlphaComponent(theme.bg, 90))
        } else if (shader == null) canvas.drawColor(theme.bg) else {
            fill.shader = shader
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
            fill.shader = null
        }
        if (pic == null) decor.backdrop(canvas, theme.decor, width.toFloat(), height.toFloat(), theme.keyBorder.takeIf { it != 0 } ?: theme.keyText)
        if (pic == null && theme.board != 0) {
            val boardR = dp(13f)
            // Subtle case lift shadow
            fill.color = 0x28000000
            canvas.drawRoundRect(board.left, board.top + dp(1.5f), board.right, board.bottom + dp(1.5f), boardR, boardR, fill)
            // Recessed matte plate body + depth gradient
            fill.color = theme.board
            canvas.drawRoundRect(board, boardR, boardR, fill)
            drawShade(canvas, board, boardR, plateShade, fill)
            // Outer machined bezel rim + recessed inner groove
            stroke.strokeWidth = dp(1f)
            stroke.color = 0x22FFFFFF
            canvas.drawRoundRect(board.left + dp(0.5f), board.top + dp(0.5f), board.right - dp(0.5f), board.bottom - dp(0.5f), boardR - dp(0.5f), boardR - dp(0.5f), stroke)
            stroke.color = 0x36000000
            canvas.drawRoundRect(board.left + dp(1.5f), board.top + dp(1.5f), board.right - dp(1.5f), board.bottom - dp(1.5f), boardR - dp(1.5f), boardR - dp(1.5f), stroke)
        }
        liveTouches.clear()
        for (t in touches) {
            if (!t.done) liveTouches.add(t)
        }

        // New strip content slides up a few dp as it fades in
        canvas.save()
        canvas.translate(0f, (1f - stripAlpha) * dp(5f))
        for (cell in stripKeys) {
            var stripPressed = false
            for (t in liveTouches) {
                if (!t.gliding && t.cell.rect === cell.rect) { stripPressed = true; break }
            }
            drawStripCell(canvas, cell, stripPressed)
        }
        canvas.restore()

        val now = SystemClock.uptimeMillis()
        val dtSec = if (lastFrameMs == 0L) 1f / 60f else ((now - lastFrameMs) / 1000f).coerceIn(0.001f, 0.05f)
        lastFrameMs = now
        val fontScale = cachedFontScale
        var animating = false
        for (index in keys.indices) {
            val cell = keys[index]
            // Quick ease in on press; on release a damped spring that overshoots once, like a physical key
            var down = -1L
            for (t in liveTouches) {
                if (!t.gliding && t.cell.rect === cell.rect) { down = t.downAt; break }
            }
            val press = if (down >= 0L) {
                val t = ((now - down) / PRESS_MS).coerceIn(0f, 1f)
                if (t < 1f) animating = true
                1f - (1f - t) * (1f - t)
            } else {
                val rel = releases[cell.rect] ?: 0L
                val t = (now - rel) / RELEASE_MS
                if (rel > 0L && t < 1f) { animating = true; exp(-6.2f * t) * cos(2.6f * PI.toFloat() * t) } else 0f
            }
            drawKey(canvas, cell, press, fontScale, index)
        }
        if (prefs.themeCharms) decor.stickers(canvas, theme.decor, keyRects, freeCorners)
        if (adjusting) drawAdjustGuide(canvas)
        if (floatKeys.isNotEmpty()) drawFloatBar(canvas)
        var glide: Touch? = null
        var activeChar: Touch? = null
        for (t in liveTouches) {
            if (glide == null && t.gliding) glide = t
            if (activeChar == null && t.cell.action == KeyAction.CHAR && !t.gliding) activeChar = t
        }
        if (glide != null) drawTrail(canvas, glide.path.orEmpty(), 1f)
        else fadingTrail?.let {
            val t = (now - trailFadeAt) / TRAIL_FADE_MS
            if (t < 1f) { drawTrail(canvas, it, 1f - t); animating = true } else fadingTrail = null
        }
        if (activeChar != null) {
            val hold = activeChar.hold
            animating = (if (hold != null) popups.drawHoldMenu(canvas, activeChar, hold, now, dtSec) else prefs.keyPopup && popups.drawBubble(canvas, activeChar, now)) || animating
        } else {
            lastBubbleCell?.let { cell ->
                val t = (now - lastBubbleAt) / BUBBLE_FADE_MS
                if (t < 1f) {
                    popups.drawFadingBubble(canvas, cell, 1f - t)
                    animating = true
                } else {
                    lastBubbleCell = null
                }
            }
        }
        for (t in liveTouches) t.rail?.let { animating = popups.drawRail(canvas, t.cell.rect, it, now, dtSec) || animating }
        if (!animating) releases.clear()
        return animating
    }

    /** Gradients, patterns and the photo: only when the theme or size changes, never per keystroke. */
    fun restyle() {
        cachedFontScale = prefs.effectiveFontScale(context)
        plateDark = ColorUtils.blendARGB(theme.board, android.graphics.Color.BLACK, 0.45f)
        bgShader = when {
            height <= 0 || (theme.bg2 == theme.bg && theme.bgMid == 0) -> null
            // Three colours run corner to corner, which reads as light moving through glass
            theme.bgMid != 0 -> LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), theme.bgColors, null, Shader.TileMode.CLAMP)
            else -> LinearGradient(0f, 0f, 0f, height.toFloat(), theme.bg, theme.bg2, Shader.TileMode.CLAMP)
        }
        // One shader for every glass key, moved to each key with a matrix: no allocation while drawing
        glassShader = if (!theme.glass) null else LinearGradient(0f, 0f, 0f, dp(keyHeightDp),
            ColorUtils.blendARGB(theme.keyBg, android.graphics.Color.WHITE, if (theme.isDark) 0.16f else 0.45f), theme.keyBg, Shader.TileMode.CLAMP)
        if (theme.patterned) {
            val ink = theme.accent
            gingham = KeyDecor.pattern("gingham", theme.palette?.first() ?: theme.keyBg, ink, density)
            stripes = KeyDecor.pattern("stripes", android.graphics.Color.WHITE, ink, density)
        } else { gingham = null; stripes = null }
        photo.load()
    }

    /** Drops the large pictures; [restyle] brings them back. */
    fun releaseMemory() {
        photo.clear()
        bgShader = null
        glassShader = null
        gingham = null
        stripes = null
        cachedThumbBitmap = null
        cachedThumbShader = null
        cachedThumbW = 0f
        cachedThumbH = 0f
    }

    /** Adjust mode changes what the keys do, so dim them inside the frame that a finger pulls or moves. */
    private fun drawAdjustGuide(canvas: Canvas) {
        val f = layout.resizeFrame() ?: return
        val radius = dp(14f)
        fill.shader = null
        fill.color = ColorUtils.setAlphaComponent(theme.bg, 205)
        canvas.drawRoundRect(f, radius, radius, fill)
        stroke.color = theme.accent
        stroke.strokeWidth = dp(1.5f)
        stroke.pathEffect = null
        canvas.drawRoundRect(f, radius, radius, stroke)
        val drag = boxDrag
        for (cell in adjustKeys) {
            val x = cell.rect.centerX()
            val y = cell.rect.centerY()
            val edges = layout.grabbed(cell)
            if (edges == null) drawAdjustButton(canvas, cell, held = cell.value == "move" && drag?.edges == 0) else drawHandle(canvas, f, edges, x, y, drag?.edges == edges)
        }
    }

    private fun drawAdjustButton(canvas: Canvas, cell: KeyCell, held: Boolean) {
        val r = cell.rect
        val y = r.centerY()
        val on = cell.value == "move" || (cell.value == "num_row" && prefs.showNumberRow)
        val ink = if (on) theme.accentFg else theme.keyText
        val face = if (on) theme.accent else ColorUtils.compositeColors(theme.keyBg, ColorUtils.setAlphaComponent(theme.bg, 255))
        val end = cell.value == "reset" || cell.value == "done"
        textPaint.typeface = labelFont
        if (cell.value == "move") {
            // Above it, so the number stays in sight of the finger pulling an edge
            textPaint.color = theme.keyText
            drawFitted(canvas, "Key height ${keyHeightDp.roundToInt()}", r.centerX(), r.top - dp(7f), dp(13f), dp(160f))
            fill.color = face
            canvas.drawCircle(r.centerX(), y, dp(if (held) 22f else 19f), fill)
        } else {
            fill.color = face
            scratch.set(r.left + dp(2f), r.top + dp(4f), r.right - dp(2f), r.bottom - dp(4f))
            // Runs under − and +, so the three are one control
            if (cell.value == "gap") scratch.inset(-dp(11f), 0f)
            val corner = if (end) scratch.height() / 2f else dp(9f)
            canvas.drawRoundRect(scratch, corner, corner, fill)
        }
        textPaint.color = ink
        // Where the keyboard is narrow there is room for the word or the icon, not both
        val both = end && r.width() >= dp(84f)
        if (cell.label.isEmpty() || both) KeyoraIcons.drawToolIcon(canvas, cell.value, if (both) r.left + dp(24f) else r.centerX(), y, dp(8f), density, ink, iconPaint, iconFillPaint)
        if (cell.label.isNotEmpty()) drawFitted(canvas, cell.label, if (both) r.centerX() + dp(12f) else r.centerX(), y, dp(13f), r.width() - dp(if (both) 44f else 10f))
    }

    /** A thick stroke along the frame: a bend at a corner, a bar on a side. */
    private fun drawHandle(canvas: Canvas, f: RectF, edges: Int, x: Float, y: Float, held: Boolean) {
        val r = dp(14f)
        val across = edges and (PULL_LEFT or PULL_RIGHT)
        val upright = edges and (PULL_TOP or PULL_BOTTOM)
        stroke.color = theme.accent
        stroke.strokeWidth = dp(if (held) 7f else 5f)
        stroke.strokeCap = Paint.Cap.ROUND
        if (across != 0 && upright != 0) {
            val cx = if (across == PULL_LEFT) f.left + r else f.right - r
            val cy = if (upright == PULL_TOP) f.top + r else f.bottom - r
            scratch.set(cx - r, cy - r, cx + r, cy + r)
            canvas.drawArc(scratch, if (upright == PULL_TOP) (if (across == PULL_LEFT) 180f else 270f) else if (across == PULL_LEFT) 90f else 0f, 90f, false, stroke)
        } else {
            val half = dp(if (held) 18f else 14f)
            if (upright != 0) canvas.drawLine(x - half, y, x + half, y, stroke) else canvas.drawLine(x, y - half, x, y + half, stroke)
        }
        stroke.strokeCap = Paint.Cap.BUTT
    }

    private fun drawFloatBar(canvas: Canvas) {
        val drag = boxDrag
        val whole = RectF(dp(4f), dp(4f), width - dp(4f), height - dp(4f))
        for (cell in floatKeys) {
            val r = cell.rect
            val edges = layout.grabbed(cell)
            when {
                edges != null -> if (!adjusting) drawHandle(canvas, whole, edges, r.centerX(), r.centerY(), drag?.edges == edges)
                cell.value == "move" -> {
                    fill.color = if (drag?.edges == 0) theme.accent else theme.keySub
                    canvas.drawRoundRect(r.centerX() - dp(22f), r.centerY() - dp(2.5f), r.centerX() + dp(22f), r.centerY() + dp(2.5f), dp(3f), dp(3f), fill)
                }
                else -> KeyoraIcons.drawToolIcon(canvas, cell.label, r.centerX(), r.centerY(), dp(7.5f), density, theme.keyText, iconPaint, iconFillPaint)
            }
        }
        if (drag?.docking != true) return
        fill.color = ColorUtils.setAlphaComponent(theme.accent, 225)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
        textPaint.typeface = labelFont
        textPaint.color = theme.accentFg
        drawFitted(canvas, "Let go to dock", width / 2f, height / 2f, dp(18f), width - dp(24f))
    }

    /** [press] runs 0..1 while held and dips below 0 as the key springs back. */
    private fun drawKey(canvas: Canvas, cell: KeyCell, press: Float, fontScale: Float, index: Int) {
        val round = theme.roundFn && cell.isFn && cell.action != KeyAction.SPACE
        var radius = when {
            theme.pillKeys -> minOf(dp(14f), cell.rect.height() * 0.38f)
            theme.keycap -> minOf(dp(7.5f), cell.rect.height() * 0.22f)
            else -> minOf(dp(9.5f), cell.rect.height() * 0.24f)
        }
        val glow = press.coerceIn(0f, 1f)
        val isEnter = cell.action == KeyAction.ENTER
        val capsLock = cell.action == KeyAction.SHIFT && shiftState == 2 && symPage == 0
        val shiftOn = cell.action == KeyAction.SHIFT && shiftState == 1 && symPage == 0
        val shiftAccent = capsLock || (shiftOn && theme.accentShift)
        val accented = isEnter || shiftAccent || (theme.accentSpace && cell.action == KeyAction.SPACE)
        val base = when {
            accented -> theme.accent
            shiftOn -> theme.keyBg
            cell.isFn && theme.capFn != 0 && cell.action != KeyAction.SPACE -> theme.capFn
            theme.rows != null -> theme.rows!!.let { it[(it.size - 1 - cell.row).coerceAtLeast(0)] }
            theme.palette != null -> theme.palette!!.let { it[(index * 5) % it.size] }
            cell.isFn -> theme.keyFnBg
            else -> theme.keyBg
        }
        // Every few keys of a patterned theme wear gingham or stripes
        val pattern = if (!theme.patterned || accented || cell.action == KeyAction.SPACE || glow > 0.5f) null
            else when (index % 5) { 1 -> gingham; 3 -> stripes; else -> null }
        val fg = if (accented) theme.accentFg else theme.inkOn(base)
        val sub = if (fg == theme.keyText) theme.keySub else ColorUtils.setAlphaComponent(fg, 0xA6)
        val down = if (accented) ColorUtils.blendARGB(theme.accent, theme.keyText, 0.22f) else if (fg != theme.keyText) ColorUtils.blendARGB(base, fg, 0.22f) else theme.keyActive

        scratch.set(cell.rect)
        if (round) {
            val side = minOf(scratch.width(), scratch.height())
            scratch.set(scratch.centerX() - side / 2, scratch.centerY() - side / 2, scratch.centerX() + side / 2, scratch.centerY() + side / 2)
            radius = side / 2
        }
        val bevel = if (theme.bevelDp > 0f && !theme.glass) dp(theme.bevelDp) else 0f
        val scale = if (bevel > 0f) 1f - 0.03f * press else 1f - 0.06f * press
        // Tactile keycap press: the face sinks downward into its bottom lip
        val pressDrop = bevel * 0.6f * glow
        canvas.save()
        canvas.scale(scale, scale, cell.rect.centerX(), cell.rect.centerY())
        if (bevel > 0f) {
            val lip = if (theme.keycap) ColorUtils.blendARGB(base, plateDark, 0.34f) // walls pick up the plate's colour
                else if (theme.bevelColor != 0 && !accented) theme.bevelColor
                else ColorUtils.blendARGB(base, android.graphics.Color.BLACK, if (theme.isDark) 0.44f else 0.22f)
            if (theme.keyShadow != 0 && glow < 1f) {
                if (theme.keycap) {
                    // Tight contact shadow directly beneath the skirt + softer lower penumbra
                    fill.color = ColorUtils.setAlphaComponent(android.graphics.Color.BLACK, ((0x58) * (1f - glow)).toInt())
                    canvas.drawRoundRect(scratch.left - dp(0.3f), scratch.top + dp(1.2f), scratch.right + dp(0.3f), scratch.bottom + dp(1.5f), radius, radius, fill)
                    fill.color = ColorUtils.setAlphaComponent(android.graphics.Color.BLACK, ((0x32) * (1f - glow)).toInt())
                    canvas.drawRoundRect(scratch.left - dp(0.8f), scratch.top + dp(2.0f), scratch.right + dp(0.8f), scratch.bottom + dp(3.0f), radius + dp(0.5f), radius + dp(0.5f), fill)
                } else {
                    fill.color = theme.keyShadow
                    canvas.drawRoundRect(scratch.left, scratch.top + dp(1.2f), scratch.right, scratch.bottom + dp(1.2f), radius, radius, fill)
                }
            }
            capBaseRect.set(scratch)
            val baseRadius = radius
            fill.color = lip
            canvas.drawRoundRect(scratch, radius, radius, fill)
            if (theme.keycap) {
                drawShade(canvas, scratch, radius, capWall, fill)
                // Left-to-right lighting on the tapered side skirts
                sideMatrix.setScale(scratch.width(), 1f)
                sideMatrix.postTranslate(scratch.left, 0f)
                capSide.setLocalMatrix(sideMatrix)
                fill.shader = capSide
                fill.alpha = if (ColorUtils.calculateLuminance(base) < 0.2) 0x80 else 0xFF
                canvas.drawRoundRect(scratch, radius, radius, fill)
                fill.shader = null
                fill.alpha = 255
            }
            // Keep the cap seated cleanly inside the plate well instead of floating above the row
            scratch.top += pressDrop * 0.85f
            scratch.bottom -= bevel * (1f - 0.72f * glow)
            if (theme.sideDp > 0f) {
                // Keep narrow phone keys square-ish while showing sculpted tapered walls
                val sideInset = if (theme.keycap) minOf(dp(theme.sideDp * 0.68f), scratch.width() * 0.085f) else dp(theme.sideDp)
                scratch.inset(sideInset, 0f)
                scratch.top += if (theme.keycap) sideInset * 0.35f else dp(theme.sideDp) * 0.5f
                radius = maxOf(radius - sideInset * 0.45f, dp(3f))
            }
            if (theme.keycap && !round) {
                // Subtle diagonal corner bevel creases joining the base corners to the top face corners
                val cOff = baseRadius * 0.28f
                val tOff = radius * 0.28f
                stroke.strokeWidth = dp(0.85f)
                val creaseLight = if (ColorUtils.calculateLuminance(base) < 0.2) 0x1AFFFFFF else 0x38FFFFFF
                stroke.color = creaseLight
                canvas.drawLine(capBaseRect.left + cOff, capBaseRect.top + cOff, scratch.left + tOff, scratch.top + tOff, stroke)
                canvas.drawLine(capBaseRect.right - cOff, capBaseRect.top + cOff, scratch.right - tOff, scratch.top + tOff, stroke)
                stroke.color = 0x26000000
                canvas.drawLine(capBaseRect.left + cOff, capBaseRect.bottom - cOff, scratch.left + tOff, scratch.bottom - tOff, stroke)
                canvas.drawLine(capBaseRect.right - cOff, capBaseRect.bottom - cOff, scratch.right - tOff, scratch.bottom - tOff, stroke)
            }
        } else if (theme.keyShadow != 0 && !cell.isFn && glow < 1f) {
            fill.color = theme.keyShadow
            canvas.drawRoundRect(scratch.left, scratch.top + dp(1f), scratch.right, scratch.bottom + dp(1f), radius, radius, fill)
        }
        fill.color = ColorUtils.blendARGB(base, down, glow)
        val glassFace = glassShader?.takeIf { glow < 0.5f && !accented && base == theme.keyBg }
        if (glassFace != null) {
            glassMatrix.setTranslate(0f, scratch.top)
            glassFace.setLocalMatrix(glassMatrix)
            fill.shader = glassFace
            // The shader carries its own transparency; a see-through paint would apply it twice
            fill.alpha = 255
        }
        if (pattern != null) fill.shader = pattern
        canvas.drawRoundRect(scratch, radius, radius, fill)
        fill.shader = null
        val face = fill.color
        if (theme.keycap) {
            // Dark plastic reflects less
            val darkCap = ColorUtils.calculateLuminance(base) < 0.2
            val light = if (darkCap) 0x7A else 0xFF
            // Subtle matte PBT plastic micro-grain
            fill.shader = pbtGrain
            fill.alpha = if (darkCap) 0x4A else 0x62
            canvas.drawRoundRect(scratch, radius, radius, fill)
            fill.shader = null
            fill.alpha = 255
            // Spherical/cylindrical dish shading
            drawShade(canvas, scratch, radius, capDish, fill, light)
            // Soft feathered rim catchlight
            stroke.strokeWidth = dp(0.9f)
            scratch.inset(dp(0.45f), dp(0.45f))
            drawShade(canvas, scratch, radius - dp(0.45f), capRim, stroke, light)
            scratch.inset(-dp(0.45f), -dp(0.45f))
            // Delicate front-lip specular ridge where the dish curves into the south skirt
            canvas.save()
            canvas.clipRect(scratch.left + radius * 0.6f, scratch.bottom - dp(2.2f), scratch.right - radius * 0.6f, scratch.bottom)
            stroke.color = if (darkCap) 0x1CFFFFFF else 0x44FFFFFF
            stroke.strokeWidth = dp(0.8f)
            canvas.drawRoundRect(scratch.left + dp(0.4f), scratch.top + dp(0.4f), scratch.right - dp(0.4f), scratch.bottom - dp(0.4f), radius, radius, stroke)
            canvas.restore()
            // Tactile molded homing bars on F and J
            if (symPage == 0 && !banglaKeys && (cell.value == "f" || cell.value == "j")) {
                val barW = dp(7.5f)
                val barH = dp(1.4f)
                val barY = scratch.bottom - dp(4.5f)
                fill.color = 0x33000000
                canvas.drawRoundRect(scratch.centerX() - barW / 2f, barY + dp(0.55f), scratch.centerX() + barW / 2f, barY + barH + dp(0.55f), barH, barH, fill)
                fill.color = if (darkCap) 0x40FFFFFF else 0x7AFFFFFF
                canvas.drawRoundRect(scratch.centerX() - barW / 2f, barY, scratch.centerX() + barW / 2f, barY + barH, barH, barH, fill)
            }
        }
        if (theme.keyTexture != null && !accented && glow < 0.7f) {
            decor.keyOverlay(canvas, theme.keyTexture, scratch, radius, face, plain = cell.hint == null)
        }
        // On the darker keys of a light theme the highlight reads as a stray white arc
        if (theme.sheen != 0 && !accented && (!cell.isFn || theme.glass || theme.isDark)) {
            // Rim light along the top edge only: reads as a lit, slightly domed key
            canvas.save()
            canvas.clipRect(scratch.left, scratch.top, scratch.right, scratch.top + radius)
            stroke.color = theme.sheen
            stroke.strokeWidth = dp(1f)
            canvas.drawRoundRect(scratch.left + dp(0.5f), scratch.top + dp(0.5f), scratch.right - dp(0.5f), scratch.bottom - dp(0.5f), radius, radius, stroke)
            canvas.restore()
        }
        if (shiftOn && !theme.accentShift) {
            stroke.color = theme.accent
            stroke.strokeWidth = dp(1.5f)
            canvas.drawRoundRect(scratch, radius, radius, stroke)
        } else if (theme.keyBorder != 0) {
            stroke.color = theme.keyBorder
            stroke.strokeWidth = dp(theme.borderDp)
            if (theme.dashedBorder) {
                stroke.strokeCap = Paint.Cap.ROUND
                stroke.pathEffect = dashEffect
            }
            canvas.drawRoundRect(scratch, radius, radius, stroke)
            if (theme.dashedBorder) {
                stroke.pathEffect = null
                stroke.strokeCap = Paint.Cap.BUTT
            }
        }
        if (ctrlActive && cell.shortcut != null) {
            stroke.color = theme.accent
            stroke.strokeWidth = dp(1.8f)
            canvas.drawRoundRect(scratch, radius, radius, stroke)
        }

        val cx = scratch.centerX()
        val cy = scratch.centerY()
        when {
            prefs.themeCharms && cell.action == KeyAction.SPACE && languageName == null && (theme.decor == "clover" || theme.decor == "doodle" || theme.decor == "plush") ->
                decor.mascotSpace(canvas, theme.decor, scratch, theme.keyText)
            prefs.themeCharms && theme.face && cell.action == KeyAction.SPACE && languageName == null -> decor.face(canvas, scratch, theme.keyText)
            cell.action == KeyAction.SHIFT && symPage == 0 -> drawShiftIcon(canvas, cx, cy, dp(8f), fg, shiftState > 0, shiftState == 2)
            cell.action == KeyAction.BACKSPACE -> KeyoraIcons.drawToolIcon(canvas, "backspace", cx, cy, dp(8.5f), density, fg, iconPaint, iconFillPaint)
            cell.action == KeyAction.ADJUST || cell.action == KeyAction.SMART_TOOL -> KeyoraIcons.drawToolIcon(canvas, cell.label, cx, cy, minOf(dp(9f), scratch.height() * 0.3f), density, fg, iconPaint, iconFillPaint)
            cell.action == KeyAction.EMOJI -> KeyoraIcons.drawToolIcon(canvas, "emoji", cx, cy, dp(8.5f), density, fg, iconPaint, iconFillPaint)
            else -> {
                val letter = cell.action == KeyAction.CHAR
                textPaint.typeface = if (letter) keyFont else labelFont
                val isHasanta = banglaKeys && symPage == 0 && !cell.isFn && cell.value == "\u09CD"
                textPaint.color = when {
                    cell.action == KeyAction.SPACE -> if (accented) fg else sub
                    isHasanta -> theme.accentText
                    else -> fg
                }
                val wanted = dp(if (letter) 22.5f else 14f) * fontScale
                // On narrow keys every letter shrinks to what W and M need, so they stay one size
                val size = if (letter && symPage == 0 && !banglaKeys) minOf(wanted, (cell.rect.width() - dp(6f)) / 0.9f) else wanted
                // Anchor comma/period low near the baseline; optically centre other punctuation (_ ' ")
                val optical = letter && cell.label.none { it.isLetterOrDigit() } && cell.label != "," && cell.label != "."
                // Bangla letters are tall: a little lower, they clear the hints above
                val drop = if (state.twoLayers && symPage == 0 && !cell.isFn && cell.topHint != null) dp(3f) else 0f
                // Subtle dye-sub / double-shot legend depth on keycaps
                if (theme.keycap) {
                    val darkCap = ColorUtils.calculateLuminance(base) < 0.2
                    textPaint.setShadowLayer(dp(0.6f), 0f, dp(if (darkCap) -0.5f else 0.6f), if (darkCap) 0x55000000 else 0x55FFFFFF)
                }
                drawFitted(canvas, cell.label, cx, cy + drop, size, cell.rect.width() - dp(6f), optical)
                if (theme.keycap) textPaint.clearShadowLayer()
            }
        }
        if (sample == null && cell.topHint != null) {
            val size = if (state.twoLayers && symPage == 0) minOf(8.5f, keyHeightDp * 0.17f) else minOf(10f, keyHeightDp * 0.2f)
            val edge = dp(if (state.twoLayers && symPage == 0) 2.5f else 4f)
            textPaint.typeface = labelFont
            textPaint.color = sub
            textPaint.textSize = dp(size)
            val y = scratch.top + dp(size + 2f)
            textPaint.textAlign = Paint.Align.RIGHT
            cell.topHint?.let { canvas.drawText(it, scratch.right - edge, y, textPaint) }
            textPaint.textAlign = Paint.Align.LEFT
            cell.sideHint?.let { canvas.drawText(it, scratch.left + edge, y, textPaint) }
            textPaint.textAlign = Paint.Align.CENTER
        }
        if (sample == null) cell.hint?.let {
            textPaint.typeface = labelFont
            textPaint.color = if (ctrlActive) theme.accentText else sub
            textPaint.textSize = dp(8f)
            if (textPaint.measureText(it) < scratch.width()) canvas.drawText(it, cx, scratch.bottom - dp(4f), textPaint)
        }
        canvas.restore()
    }

    /** The swipe trail: thin and faint at its tail, full at the finger. */
    private fun drawTrail(canvas: Canvas, path: List<GlideDecoder.Pt>, opacity: Float) {
        val from = maxOf(1, path.size - TRAIL_POINTS)
        val n = (path.size - from).coerceAtLeast(1)
        trailPaint.color = theme.accent
        for (i in from until path.size) {
            val f = (i - from + 1f) / n
            trailPaint.alpha = (255 * f * opacity * 0.85f).toInt()
            trailPaint.strokeWidth = dp(2f) + dp(4.5f) * f
            canvas.drawLine(path[i - 1].x, path[i - 1].y, path[i].x, path[i].y, trailPaint)
        }
    }

    private fun drawStripCell(canvas: Canvas, cell: KeyCell, pressed: Boolean) {
        val r = cell.rect
        val cx = r.centerX()
        val cy = r.centerY()
        val alpha = (stripAlpha * 255).toInt()
        val pill = dp(11f)

        fun panel(color: Int, inset: Float = 0f) {
            fill.color = color
            fill.alpha = fill.alpha * alpha / 255
            canvas.drawRoundRect(r.left + inset, r.top, r.right - inset, r.bottom, pill, pill, fill)
        }
        fun label(text: String, color: Int, size: Float, x: Float = cx, maxW: Float = r.width() - dp(10f), align: Paint.Align = Paint.Align.CENTER) {
            textPaint.typeface = labelFont
            textPaint.color = color
            textPaint.alpha = textPaint.alpha * alpha / 255
            textPaint.textAlign = align
            drawFitted(canvas, text, x, cy, dp(size), maxW)
            textPaint.textAlign = Paint.Align.CENTER
        }

        when (cell.action) {
            KeyAction.SHOW_BAR -> {
                fill.color = if (pressed) theme.keyActive else theme.keyFnBg
                canvas.drawRoundRect(cx - dp(26f), r.top + dp(3f), cx + dp(26f), r.bottom - dp(1f), pill, pill, fill)
                iconPaint.color = theme.keyText
                iconPaint.strokeWidth = dp(1.8f)
                canvas.drawLine(cx - dp(5f), cy + dp(3f), cx, cy - dp(1.5f), iconPaint)
                canvas.drawLine(cx, cy - dp(1.5f), cx + dp(5f), cy + dp(3f), iconPaint)
            }
            KeyAction.TOOLS, KeyAction.SMART_TOOL -> {
                val active = when (cell.value) {
                    "ctrl" -> ctrlActive
                    "num_row" -> prefs.showNumberRow
                    "hints" -> prefs.showShortcutHints
                    "incog" -> prefs.incognito
                    "avro" -> prefs.bangla
                    else -> prefs.toolOn(cell.value)
                }
                if (active || pressed) {
                    fill.color = if (active) theme.accent else theme.keyFnBg
                    canvas.drawRoundRect(cx - dp(18f), r.top + dp(2f), cx + dp(18f), r.bottom - dp(2f), pill, pill, fill)
                }
                KeyoraIcons.drawToolIcon(canvas, cell.value, cx, cy, dp(8.2f), density, if (active) theme.accentFg else theme.keyText, iconPaint, iconFillPaint)
            }
            KeyAction.SUG -> {
                val s = strip as? Strip.Suggestions
                val isFix = s?.correction != null && cell.value == s.correction
                val isTop = s?.correction == null && s?.words?.firstOrNull() == cell.value
                when {
                    pressed -> panel(theme.keyActive, dp(3f))
                    isFix || isTop -> {
                        val tint = ColorUtils.setAlphaComponent(theme.accent, if (theme.isDark) 0x42 else 0x2E)
                        panel(tint, dp(3f))
                        if (isFix) {
                            stroke.color = ColorUtils.setAlphaComponent(theme.accent, 0x80)
                            stroke.alpha = (stroke.alpha * alpha / 255)
                            stroke.strokeWidth = dp(1f)
                            canvas.drawRoundRect(r.left + dp(3f), r.top, r.right - dp(3f), r.bottom, pill, pill, stroke)
                            stroke.alpha = 255
                        }
                        fill.alpha = 255
                    }
                }
                label(cell.label, theme.keyText, 15f)
            }
            KeyAction.MORE_WORDS -> {
                if (pressed) panel(theme.keyActive)
                label(cell.label, theme.keyText, 20f)
            }
            KeyAction.CALC -> {
                panel(theme.accent)
                label(cell.label, theme.accentFg, 16f)
            }
            KeyAction.NOTICE -> {
                panel(theme.keyBg)
                label(cell.label, theme.keyText, 13f)
            }
            KeyAction.CLIP -> {
                panel(if (pressed) theme.keyActive else theme.keyBg)
                var x = r.left + dp(5f)
                (strip as? Strip.Clip)?.thumb?.let {
                    val side = r.height() - dp(8f)
                    drawThumb(canvas, it, RectF(x, r.top + dp(4f), x + side, r.top + dp(4f) + side), alpha)
                    x += side
                }
                val pasteW = dp(56f)
                val textW = r.right - pasteW - x - dp(16f)
                textPaint.typeface = labelFont
                textPaint.textSize = dp(13.5f)
                label(layout.ellipsize(cell.label, textW), theme.keyText, 13.5f, x + dp(8f), textW + 1f, Paint.Align.LEFT)
                fill.color = theme.accent
                fill.alpha = alpha
                canvas.drawRoundRect(r.right - pasteW - dp(4f), r.top + dp(5f), r.right - dp(4f), r.bottom - dp(5f), dp(8f), dp(8f), fill)
                label("Paste", theme.accentFg, 13f, r.right - dp(4f) - pasteW / 2)
            }
            KeyAction.ADJUST -> {
                val on = cell.value == prefs.layoutMode
                panel(if (on) theme.accent else if (pressed) theme.keyActive else theme.keyBg, dp(2f))
                label(cell.label, if (on) theme.accentFg else theme.keyText, 13f)
            }
            KeyAction.SEARCH_FIELD -> {
                val hint = (strip as? Strip.Search)?.hint.orEmpty()
                panel(theme.keyBg)
                if (cell.label.isEmpty()) label(hint, theme.keySub, 14f, r.left + dp(12f), align = Paint.Align.LEFT)
                else label("${cell.label}|", theme.keyText, 14f)
            }
            KeyAction.SEARCH_RESULT -> {
                if (pressed) panel(theme.keyActive)
                label(cell.label, theme.keyText, if (cell.rect.width() <= dp(41f)) 24f else 13f, maxW = r.width())
            }
            KeyAction.VOICE_STOP -> {
                panel(if (pressed) theme.keyActive else theme.keyBg)
                val mic = r.left + dp(22f)
                fill.color = ColorUtils.setAlphaComponent(theme.accent, 0x38)
                canvas.drawCircle(mic, cy, dp(10f) + dp(8f) * voiceLevel, fill)
                KeyoraIcons.drawToolIcon(canvas, "voice", mic, cy, dp(8.2f), density, theme.accentText, iconPaint, iconFillPaint)
                val text = r.left + dp(46f)
                textPaint.typeface = labelFont
                textPaint.textAlign = Paint.Align.LEFT
                textPaint.color = theme.keyText
                textPaint.textSize = dp(13f)
                canvas.drawText(cell.label, text, cy - dp(1.5f), textPaint)
                textPaint.color = theme.keySub
                textPaint.textSize = dp(10.5f)
                canvas.drawText((strip as? Strip.Voice)?.language.orEmpty(), text, cy + dp(12f), textPaint)
                textPaint.textAlign = Paint.Align.CENTER
                KeyoraIcons.drawToolIcon(canvas, "stop", r.right - dp(22f), cy, dp(8.2f), density, theme.keyText, iconPaint, iconFillPaint)
            }
            KeyAction.SEARCH_CLOSE, KeyAction.CLIP_DISMISS, KeyAction.VOICE_CANCEL -> {
                if (pressed) panel(theme.keyActive)
                KeyoraIcons.drawToolIcon(canvas, "close", cx, cy, dp(8.2f), density, theme.keyText, iconPaint, iconFillPaint)
            }
            else -> label(cell.label, theme.keyText, 14f)
        }
    }

    private fun drawThumb(canvas: Canvas, bitmap: Bitmap, dst: RectF, alpha: Int) {
        val shader = if (cachedThumbBitmap === bitmap && cachedThumbW == dst.width() && cachedThumbH == dst.height() && cachedThumbShader != null) {
            cachedThumbShader!!
        } else {
            BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also {
                cachedThumbBitmap = bitmap
                cachedThumbW = dst.width()
                cachedThumbH = dst.height()
                cachedThumbShader = it
            }
        }
        val scale = max(dst.width() / bitmap.width, dst.height() / bitmap.height)
        thumbMatrix.setScale(scale, scale)
        thumbMatrix.postTranslate(dst.centerX() - bitmap.width * scale / 2, dst.centerY() - bitmap.height * scale / 2)
        shader.setLocalMatrix(thumbMatrix)
        thumbPaint.shader = shader
        thumbPaint.alpha = alpha
        canvas.drawRoundRect(dst, dp(7f), dp(7f), thumbPaint)
    }

    private fun drawShiftIcon(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int, filled: Boolean, caps: Boolean) {
        val foot = cy + r * (if (caps) 0.5f else 0.85f)
        shiftPath.reset()
        shiftPath.moveTo(cx, cy - r)
        shiftPath.lineTo(cx + r, cy + r * 0.08f)
        shiftPath.lineTo(cx + r * 0.48f, cy + r * 0.08f)
        shiftPath.lineTo(cx + r * 0.48f, foot)
        shiftPath.lineTo(cx - r * 0.48f, foot)
        shiftPath.lineTo(cx - r * 0.48f, cy + r * 0.08f)
        shiftPath.lineTo(cx - r, cy + r * 0.08f)
        shiftPath.close()
        iconPaint.color = color
        iconPaint.strokeWidth = dp(1.75f)
        canvas.drawPath(shiftPath, iconPaint)
        if (filled) {
            iconFillPaint.color = color
            canvas.drawPath(shiftPath, iconFillPaint)
        }
        if (caps) canvas.drawLine(cx - r * 0.5f, cy + r * 1.02f, cx + r * 0.5f, cy + r * 1.02f, iconPaint)
    }

    private companion object {
        const val TRAIL_POINTS = 70
        const val TRAIL_FADE_MS = 200f
        const val PRESS_MS = 45f
        const val RELEASE_MS = 220f
        const val BUBBLE_FADE_MS = 110f
    }
}
