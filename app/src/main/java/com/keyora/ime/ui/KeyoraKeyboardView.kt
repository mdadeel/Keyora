package com.keyora.ime.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator
import android.view.accessibility.AccessibilityEvent
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import com.keyora.ime.data.WordLists
import com.keyora.ime.features.GlideDecoder
import com.keyora.ime.features.Language
import com.keyora.ime.features.Languages
import com.keyora.ime.features.Letters
import com.keyora.ime.theme.KeyoraPrefs
import com.keyora.ime.theme.KeyoraTheme
import com.keyora.ime.theme.KeyoraThemes
import com.keyora.ime.theme.KeyoraType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

enum class KeyAction {
    CHAR, SHIFT, BACKSPACE, MODE_SWITCH, SPACE, ENTER, EMOJI,
    TOOLS, SMART_TOOL, CALC, SUG, CLIP, CLIP_DISMISS, NOTICE, SEARCH_CLOSE, ADJUST, SEARCH_FIELD, SEARCH_RESULT, VOICE_STOP, VOICE_CANCEL
}

class KeyCell(
    val rect: RectF,
    val label: String,
    val action: KeyAction,
    val value: String = "",
    val isFn: Boolean = false,
    val hint: String? = null,
    /** What holding the key gives, small in its top right corner; a digit there moves the first letter to the left. */
    var topHint: String? = null,
    var sideHint: String? = null,
    val shortcut: String? = null,
    val spoken: String = label
) {
    /** Rows from the bottom, 0 for the space bar's. */
    var row = 0
}

/** One choice in the menu that opens when a key is held. */
private class HoldOption(val label: String, val text: String? = null, val shortcut: String? = null)

/** What the strip above the keys is showing; the most urgent one wins. */
sealed interface Strip {
    /** Pinned tools, shown while the field is empty. */
    object Tools : Strip
    class Suggestions(val words: List<String>, val replaceLength: Int, val correction: String?) : Strip
    class Calc(val result: String) : Strip
    class Clip(val label: String, val thumb: Bitmap?) : Strip
    class Notice(val text: String) : Strip
    /** The microphone is in use: what it is doing and the language it listens for. */
    class Voice(val state: String, val language: String) : Strip
    class Search(val query: String, val hint: String, val results: List<String>) : Strip
}

interface KeyoraKeyboardListener {
    fun onCommitText(text: String)
    fun onEnter()
    fun onBackspace()
    fun onDeleteWord()
    fun onMoveCursor(delta: Int)
    fun onShortcut(shortcut: String)
    fun onOpenTools()
    /** A toolbar icon was held: change the bar, with [id] lifted at [x], [y]. Null opens the editor alone. */
    fun onEditBar(id: String?, x: Float, y: Float)
    fun onBarDrag(x: Float, y: Float)
    fun onBarDrop(cancelled: Boolean)
    fun onVoiceStop()
    fun onVoiceCancel()
    fun onOpenVault()
    fun onOpenEmoji()
    fun onOpenEditPad()
    fun onOpenAiRewrite()
    fun onInsertCalc(result: String)
    fun onApplySuggestion(word: String, replaceLength: Int)
    fun onPasteFreshClip()
    fun onDismissStrip()
    fun onSearchResult(index: Int)
    fun onOpenSettings(route: String?)
    fun onAppearanceChanged()
    fun onHaptic()
    fun onVoiceInput()
    fun onKeySound(action: KeyAction)
    /** The next language the user picked, or with -1 the one before. */
    fun onSwitchLanguage(step: Int)
    /** Opens Android's input method picker to switch to another keyboard app. */
    fun onSwitchKeyboard()
    /** Backspace dragged left: select this many characters before the cursor. */
    fun onSelectBack(chars: Int)
    /** Backspace released after a drag: delete what is selected. */
    fun onSelectBackDone()
    /** A suggestion was held: forget it if it was learned. False when there is nothing to forget. */
    fun onForgetWord(word: String): Boolean
    /** A finished swipe across the letters; [shift] is 0 off, 1 next letter, 2 caps lock. */
    fun onGlide(path: List<GlideDecoder.Pt>, keys: Map<Char, GlideDecoder.Pt>, keyWidth: Float, shift: Int)
}

/**
 * The keyboard, drawn on one Canvas.
 * Every finger is tracked on its own: when a second finger lands, the first key is typed at once, so fast
 * typing keeps every letter in order.
 */
class KeyoraKeyboardView(
    context: Context,
    private val prefs: KeyoraPrefs,
    private val listener: KeyoraKeyboardListener,
    /** Look-only copy for the settings screen: no touch, no gesture-bar space. */
    private val preview: Boolean = false,
    /** Draws this theme instead of the chosen one, for a small picture of it: no photo, hints or moved keys. */
    private val sample: KeyoraTheme? = null
) : View(context) {

    private var theme = sample ?: prefs.theme
    private var shiftState = 0 // 0=off, 1=one, 2=caps
    private var symPage = 0    // 0=alpha, 1=sym1, 2=sym2, 3=number pad
    private var ctrlActive = false
    private var strip: Strip = Strip.Tools
    /** While true the strip holds the position and size buttons, above live keys. */
    private var adjusting = false
    /** A finger moving or pinching the keyboard while adjusting; null otherwise. */
    private var adjustDrag: AdjustDrag? = null
    /** The finger carrying a toolbar icon over the open editor; -1 when none is. */
    private var barFinger = -1
    private var enterLabel = "Return"
    private var commaKey = ","
    private var numeric = false
    /** Passwords and email addresses are in Latin letters whatever the language. */
    private var latinOnly = false
    private var navBarInsetPx = 0

    /** What this view sits in; it moves and sizes the keyboard while floating. */
    var frame: KeyboardFrame? = null
    private val floating: Boolean get() = !preview && sample == null && prefs.layoutMode == KeyoraPrefs.FLOAT

    // Sideways there is little height to spare, so the keyboard can't be lifted far
    private val liftPx: Int
        get() = if (preview || sample != null || floating) 0 else dp(minOf(prefs.bottomLiftDp, resources.configuration.screenHeightDp * 0.25f)).toInt()

    /** Space kept free below the last row for the system gesture bar. */
    val bottomClearPx: Int
        get() = if (floating) dp(FLOAT_BAR_DP).toInt() else (if (preview) dp(4f).toInt() else if (navBarInsetPx > 0) navBarInsetPx else dp(38f).toInt()) + liftPx

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * density

    // Screen coordinates stay put while the keyboard window itself grows and shrinks under the finger
    private fun rawX(event: MotionEvent, index: Int): Float =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) event.getRawX(index)
        else event.getX(index) + (event.rawX - event.getX(0))
    private fun rawY(event: MotionEvent, index: Int): Float =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) event.getRawY(index)
        else event.getY(index) + (event.rawY - event.getY(0))

    /** The strip stays away while the toolbar is hidden, except when it has something that needs an answer. */
    private val stripShown: Boolean
        get() = prefs.barMode != 2 || adjusting || strip.let { it is Strip.Search || it is Strip.Voice || it is Strip.Notice }
    private val stripH: Float get() = dp(if (stripShown) 46f else 4f)
    private val rowGap: Float get() = dp(prefs.keyGapDp + 3.5f)

    /** The chosen key height, reduced on short (sideways) screens so the text box stays visible. */
    private val keyHeightDp: Float
        get() {
            val screenDp = resources.configuration.screenHeightDp
            val rows = if (prefs.showNumberRow) 5 else 4
            val roomDp = (screenDp * 0.7f) - (stripH + rows * rowGap + dp(12f) + bottomClearPx) / density
            return minOf(prefs.keyHeightDp.toFloat(), maxOf(roomDp / rows, 28f))
        }
    private val keyGap: Float get() = dp(prefs.keyGapDp)
    private val padX = dp(5f)

    private val keys = mutableListOf<KeyCell>()
    private val stripKeys = mutableListOf<KeyCell>()
    /** The layouts and other choices over the keys while adjusting. */
    private val adjustKeys = mutableListOf<KeyCell>()
    /** The bar under a floating keyboard: dock, adjust, drag and resize. */
    private val floatKeys = mutableListOf<KeyCell>()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val iconFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val scratch = RectF()

    private val keyFont = KeyoraType.of(context, 500)
    private val labelFont = KeyoraType.of(context, 600)

    private var stripAlpha = 1f
    private var stripAnimator: ValueAnimator? = null
    /** How loud the voice is, 0 to 1, smoothed. */
    private var voiceLevel = 0f
    private val releases = HashMap<RectF, Long>()
    private val liveTouches = ArrayList<Touch>(4)
    private val toFinish = ArrayList<Touch>(4)
    private val popupRect = RectF()
    private val shadowRect = RectF()
    private val shiftPath = Path()
    private val thumbMatrix = Matrix()
    private var cachedThumbBitmap: Bitmap? = null
    private var cachedThumbW = 0f
    private var cachedThumbH = 0f
    private var cachedThumbShader: BitmapShader? = null
    private var lastFrameMs = 0L
    private var lastBubbleCell: KeyCell? = null
    private var lastBubbleAt = 0L

    private var bgShader: Shader? = null
    private var glassShader: Shader? = null
    private val decor = KeyDecor(resources.displayMetrics.density)
    private var gingham: Shader? = null
    private var stripes: Shader? = null
    private var photo: Bitmap? = null
    private var photoStamp = 0L
    private var memoryReleased = false
    private val photoDst = RectF()
    private val photoSrc = android.graphics.Rect()
    private val keyRects = ArrayList<RectF>()
    /** Per letter key: the top corner left for a sticker, 1 right, -1 left, 0 neither. */
    private val freeCorners = ArrayList<Int>()
    private val glassMatrix = Matrix()
    private var plateDark = 0
    /** Light and shade of a keycap: its dished top, its rim and its walls; one unit tall, stretched to each key. */
    private val capDish = shade(0f to 0x12000000, 0.4f to 0x00000000, 1f to 0x24FFFFFF)
    private val capRim = shade(0f to 0xD9FFFFFF.toInt(), 0.35f to 0x26FFFFFF, 1f to 0x0D000000)
    private val capWall = shade(0f to 0x00000000, 0.55f to 0x0A000000, 1f to 0x38000000)
    private val plateShade = shade(0f to 0x40000000, 0.08f to 0x0D000000, 1f to 0x14FFFFFF)
    // Varied dash cadence + round cap reads as a hand-inked pen stroke instead of a uniform box
    private val dashEffect = DashPathEffect(floatArrayOf(dp(11f), dp(2.8f), dp(4.5f), dp(2.4f)), 0f)

    private class Touch(val cell: KeyCell, val downX: Float) {
        val downAt = SystemClock.uptimeMillis()
        var holdAt = 0L
        /** Where the selection pill is drawn; glides towards holdIndex. */
        var holdPos = 0f
        var lastX = downX
        var accum = 0f
        var dragging = false
        /** Space held first: the languages to slide between instead of moving the cursor. */
        var rail: Rail? = null
        var hold: List<HoldOption>? = null
        var holdIndex = 0
        /** Already typed (or cancelled); ignore the rest of this finger's movement. */
        var done = false
        /** Finger positions while it might be a swipe across the letters. */
        var path: ArrayList<GlideDecoder.Pt>? = null
        /** Characters selected by dragging backspace. */
        var selected = 0
        var gliding = false
    }

    /** The picked languages above a held space bar. Letting go picks [index]; [startX] is where the slide began. */
    private class Rail(val names: List<String>, val ready: List<Boolean>, val start: Int, val startX: Float) {
        val at = SystemClock.uptimeMillis()
        var index = start
        /** Where the pill is drawn; glides towards [index]. */
        var pos = start.toFloat()
    }

    /** One finger on the top handle resizes, anywhere else it moves and docks; a second finger makes it a resizing pinch. */
    private class AdjustDrag {
        var resizing = false
        var startHeight = 0f
        var startX = 0f
        var startY = 0f
        var startLift = 0f
        var lastLift = 0f
        var startMode = KeyoraPrefs.FULL
        var lastMode = KeyoraPrefs.FULL
        /** Dragging the inner edge: how wide one hand's keys are, or how far apart the halves. */
        var widening = false
        var startShare = 0f
        var lastHeight = 0f
        var pinchDist = 0f
        var pinchHeight = 0f
        var moved = false
    }

    /** A finger on the floating keyboard's bar, moving it or, from the corner, resizing it. */
    private class FloatDrag(val resizing: Boolean, val x: Float, val y: Float, val left: Float, val top: Float, val width: Float, val keyHeight: Float)
    private var floatDrag: FloatDrag? = null

    /** The last swipe's trail, kept briefly so it fades out after the finger lifts. */
    private var fadingTrail: List<GlideDecoder.Pt>? = null
    private var trailFadeAt = 0L
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    /** Bangla letters on the keys (Probhat) rather than Latin ones. */
    private val banglaKeys: Boolean get() = prefs.probhat && !numeric && !latinOnly
    private val avroKeys: Boolean get() = prefs.avro && !numeric && !latinOnly
    private val digits: List<String> get() = if (banglaKeys || avroKeys) BANGLA_NUMBERS else NUMBERS

    private val language: Language? get() = Languages.of(context, prefs.language)

    /** The language, or null in English with only the built-in ones: a theme may draw its face on the space bar then. */
    private val languageName: String?
        get() = if (prefs.language != "en" || prefs.languages.any { Languages.of(context, it) != null }) Languages.name(context, prefs.language) else null

    /** The letter rows on screen now, plain or shifted. */
    private var letterRows: List<List<String>> = LETTERS

    fun setVoiceLevel(level: Float) {
        voiceLevel += (level - voiceLevel) * 0.4f
        invalidate()
    }

    private fun canGlide(cell: KeyCell) = prefs.glideTyping && !prefs.bangla && symPage == 0 && cell.action == KeyAction.CHAR &&
        cell.value.length == 1 && cell.value[0].isLetter() && touches.isEmpty()

    private val touches = LinkedHashMap<Int, Touch>()
    private val handler = Handler(Looper.getMainLooper())
    private var pendingHold: Runnable? = null
    private var pendingRepeat: Runnable? = null
    private var lastShiftTapMs = 0L
    private val a11y = KeyAccessibility()

    init {
        if (preview) importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        else ViewCompat.setAccessibilityDelegate(this, a11y)
        // Reserve room above the gesture bar and keyboard switcher
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            val next = maxOf(nav, dp(34f).toInt())
            if (next != navBarInsetPx) {
                navBarInsetPx = next
                requestLayout()
            }
            insets
        }
    }

    // ===== State from the service =====

    fun activateCtrl() {
        ctrlActive = true
        invalidate()
    }

    fun refreshAppearance() {
        theme = sample ?: prefs.theme
        restyle()
        rebuild()
        requestLayout()
    }

    /** Called when a new text field gets focus. */
    fun startField(enterLabel: String, commaKey: String, numeric: Boolean, latinOnly: Boolean) {
        this.enterLabel = enterLabel
        this.commaKey = commaKey
        this.numeric = numeric
        this.latinOnly = latinOnly
        symPage = if (numeric) NUMPAD else 0
        shiftState = 0
        ctrlActive = false
        adjusting = false
        cancelTouches()
        refreshAppearance()
    }

    /** Turns shift on or off for the next letter; caps lock always wins. */
    fun setAutoShift(on: Boolean) {
        val next = if (on) 1 else 0
        if (shiftState == 2 || shiftState == next) return
        shiftState = next
        rebuild()
    }

    fun clearShift() {
        if (shiftState == 0) return
        shiftState = 0
        rebuild()
    }

    fun startAdjust() {
        adjusting = true
        adjustDrag = null
        rebuild()
        requestLayout()
    }

    private fun adjust(step: String) {
        when (step) {
            "lower" -> if (floating) prefs.floatY += 0.1f else prefs.bottomLiftDp -= 8f
            "higher" -> if (floating) prefs.floatY -= 0.1f else prefs.bottomLiftDp += 8f
            "smaller" -> prefs.keyHeightDp -= 2f
            "bigger" -> prefs.keyHeightDp += 2f
            "side" -> prefs.layoutMode = if (prefs.oneHand == 1) KeyoraPrefs.RIGHT else KeyoraPrefs.LEFT
            in KeyoraPrefs.LAYOUTS -> prefs.layoutMode = step
            "dock" -> prefs.layoutMode = KeyoraPrefs.FULL
            "num_row" -> prefs.showNumberRow = !prefs.showNumberRow
            "bar" -> prefs.barMode = (prefs.barMode + 1) % 3
            "gap" -> prefs.keyGapDp = if (prefs.keyGapDp >= KeyoraPrefs.MAX_KEY_GAP_DP) KeyoraPrefs.MIN_KEY_GAP_DP else prefs.keyGapDp + 1.5f
            "space" -> prefs.splitSpace = !prefs.splitSpace
            "adjust" -> return startAdjust()
            // By finger these two are drags; TalkBack taps them
            "float_move" -> prefs.floatX = if (prefs.floatX < 0.5f) 1f else 0f
            "float_size" -> prefs.floatWidthDp = if (prefs.floatWidthDp >= width / density + 40f || prefs.floatWidthDp >= KeyoraPrefs.MAX_FLOAT_DP) KeyoraPrefs.MIN_FLOAT_DP else prefs.floatWidthDp + 40f
            "reset" -> prefs.resetSize()
            else -> adjusting = false
        }
        listener.onAppearanceChanged()
    }

    fun setStrip(next: Strip) {
        // The position and size buttons stay put until "Done", so the toolbar never swaps out mid-drag
        if (adjusting && next !is Strip.Search) return
        val cur = strip
        if (next is Strip.Suggestions && cur is Strip.Suggestions &&
            next.words == cur.words && next.replaceLength == cur.replaceLength && next.correction == cur.correction
        ) return
        val animate = next.javaClass != cur.javaClass
        // The keys change only around search (enter reads "See all"); otherwise lay out just the strip
        val keysChange = next is Strip.Search || cur is Strip.Search
        val oldH = stripH
        strip = next
        // A hidden toolbar makes room for a message, search or the microphone, and closes up again
        if (stripH != oldH) requestLayout()
        if (keysChange || keys.isEmpty() || stripH != oldH) rebuild() else {
            stripKeys.clear()
            layoutStrip(width.toFloat())
            a11y.invalidateRoot()
            invalidate()
        }
        if (animate) {
            stripAnimator?.cancel()
            stripAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 180
                interpolator = EMPHASIZED
                addUpdateListener {
                    stripAlpha = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
    }

    /** Your photo, decoded once at about the keyboard's size; reloaded only when the file changes. */
    private fun loadPhoto() {
        val file = java.io.File(context.filesDir, KeyoraPrefs.PHOTO_FILE)
        if (sample != null || !prefs.bgPhoto || !file.exists()) { clearPhoto(); return }
        if (photo != null && photoStamp == file.lastModified()) return
        photoStamp = file.lastModified()
        photo?.recycle()
        photo = runCatching { decodePhoto(file) }.getOrNull()
    }

    /** Decodes the saved photo with a power-of-two sample so it is no larger than the keyboard needs. */
    private fun decodePhoto(file: java.io.File): Bitmap? {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val metrics = resources.displayMetrics
        val target = maxOf(
            width.takeIf { it > 0 } ?: metrics.widthPixels,
            height.takeIf { it > 0 } ?: (metrics.heightPixels / 2)
        ).coerceAtLeast(1)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= target) sample *= 2
        return android.graphics.BitmapFactory.decodeFile(
            file.path,
            android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        )
    }

    private fun clearPhoto() {
        photo?.recycle()
        photo = null
        photoStamp = 0L
    }

    /** Drops large bitmaps while the keyboard is hidden; the background reloads when the keyboard shows again. */
    fun releaseMemory() {
        clearPhoto()
        bgShader = null
        glassShader = null
        gingham = null
        stripes = null
        cachedThumbBitmap = null
        cachedThumbShader = null
        cachedThumbW = 0f
        cachedThumbH = 0f
        memoryReleased = true
        invalidate()
    }

    fun restoreAfterMemoryTrim() {
        if (!memoryReleased) return
        memoryReleased = false
        restyle()
        invalidate()
    }

    /** Gradients, patterns and the photo: only when the theme or size changes, never per keystroke. */
    private fun restyle() {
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
        loadPhoto()
    }

    private fun rebuild() {
        layoutKeys(width, height)
        layoutAdjustKeys()
        layoutFloatBar()
        keyRects.clear()
        freeCorners.clear()
        for (k in keys) {
            if (k.action == KeyAction.CHAR && !k.isFn) {
                keyRects.add(k.rect)
                freeCorners.add(if (k.topHint == null) 1 else if (k.sideHint == null) -1 else 0)
            }
        }
        val tops = keys.map { it.rect.top }.distinct().sorted()
        for (k in keys) k.row = tops.size - 1 - tops.indexOf(k.rect.top)
        board.setEmpty()
        for (k in keys) board.union(k.rect)
        board.inset(-dp(3f), -dp(4f))
        // A drag that starts on backspace is at the screen's edge, where it would count as the back gesture
        if (!preview && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            systemGestureExclusionRects = keys.filter { it.action == KeyAction.BACKSPACE }.map { k -> Rect().also { k.rect.roundOut(it); it.right = width } }
        }
        a11y.invalidateRoot()
        invalidate()
    }

    /** The plate some themes set their keys in. */
    private val board = RectF()

    // ===== Layout =====

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val keyH = dp(keyHeightDp)
        val numH = if (prefs.showNumberRow) dp(keyHeightDp - 8f) + rowGap else 0f
        val total = stripH + numH + 4 * keyH + 3 * rowGap + dp(12f) + bottomClearPx
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), total.toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        restyle()
        rebuild()
    }

    private fun layoutKeys(w: Int, h: Int) {
        keys.clear()
        stripKeys.clear()
        if (w <= 0 || h <= 0) return
        layoutStrip(w.toFloat())

        // One-handed: the keys take part of the width on one side; the rest holds "other side", the user's tools and "full width"
        val fullW = w - padX * 2
        val split = symPage != NUMPAD && splitNow
        val hand = if (sample != null) 0 else prefs.oneHand
        val usableW = if (hand == 0) fullW else fullW * prefs.handWidth
        val sideW = fullW - usableW - keyGap
        val kx = if (hand == 2) padX + sideW + keyGap else padX
        val keyH = dp(keyHeightDp)
        var y = stripH + dp(5f)
        val keysTop = y
        fun sideButtons() {
            if (hand == 0) return
            val sx = if (hand == 2) padX else kx + usableW + keyGap
            val end = keys.maxOf { it.rect.bottom }
            val tools = prefs.sideTools
            val each = (end - keysTop + rowGap) / (tools.size + 2)
            fun slot(i: Int) = RectF(sx, keysTop + i * each, sx + sideW, keysTop + (i + 1) * each - rowGap)
            keys += KeyCell(slot(0), if (hand == 1) "right" else "left", KeyAction.ADJUST, "side", isFn = true, spoken = "Move keyboard to the other side")
            tools.forEachIndexed { i, id -> keys += KeyCell(slot(i + 1), id, KeyAction.SMART_TOOL, id, isFn = true, spoken = TOOL_NAMES.getValue(id)) }
            keys += KeyCell(slot(tools.size + 1), "full", KeyAction.ADJUST, "full", isFn = true, spoken = "Full width keyboard")
        }

        fun row(chars: List<String>, left: Float, width: Float, height: Float) {
            val kw = (width - keyGap * (chars.size - 1)) / chars.size
            chars.forEachIndexed { i, ch ->
                val x = left + i * (kw + keyGap)
                keys += charCell(RectF(x, y, x + kw, y + height), ch)
            }
        }

        if (prefs.showNumberRow) {
            val nh = dp(keyHeightDp - 8f)
            row(digits, kx, usableW, nh)
            y += nh + rowGap
        }
        if (symPage == NUMPAD) return layoutNumpad(kx, usableW, keyH, y).also { sideButtons() }
        val rows = when (symPage) {
            1 -> listOf(digits) + SYMBOLS_1.drop(1).map { r -> if (banglaKeys || avroKeys) r.map { if (it == "$") "৳" else it } else r }
            2 -> SYMBOLS_2
            else -> when {
                banglaKeys -> layout(context, prefs.banglaLayout).let { if (shiftState > 0) it.second else it.first }
                else -> prefs.layoutOf(language).let { if (it == "qwerty") LETTERS else layout(context, it).first }
            }
        }
        if (symPage == 0) letterRows = rows
        row(rows[0], kx, usableW, keyH)
        y += keyH + rowGap
        // Only a 9-key row is inset, like the letters' middle row
        val inset = if (rows[1].size < rows[0].size) usableW * 0.05f else 0f
        row(rows[1], kx + inset, usableW - inset * 2, keyH)
        y += keyH + rowGap

        val fnW = usableW * 0.132f
        val shiftLabel = when (symPage) { 1 -> "=\\<"; 2 -> "?123"; else -> "" }
        val shiftSpoken = when {
            symPage == 1 -> "More symbols"
            symPage == 2 -> "Numbers"
            shiftState == 2 -> "Caps lock on"
            shiftState == 1 -> "Shift on"
            else -> "Shift"
        }
        keys += KeyCell(RectF(kx, y, kx + fnW, y + keyH), shiftLabel, KeyAction.SHIFT, isFn = true, spoken = shiftSpoken)
        row(rows[2], kx + fnW + keyGap, usableW - fnW * 2 - keyGap * 2, keyH)
        keys += KeyCell(RectF(kx + usableW - fnW, y, kx + usableW, y + keyH), "", KeyAction.BACKSPACE, isFn = true, spoken = "Delete")
        y += keyH + rowGap

        var x = kx
        fun bottom(width: Float, make: (RectF) -> KeyCell) {
            keys += make(RectF(x, y, x + width, y + keyH))
            x += width + keyGap
        }
        val modeW = usableW * 0.11f
        val smallW = usableW * 0.085f
        val enterW = usableW * 0.19f
        bottom(modeW) { KeyCell(it, if (symPage == 0 || numeric) digits.take(3).joinToString("") else if (banglaKeys) "কখগ" else "ABC", KeyAction.MODE_SWITCH, isFn = true, spoken = if (symPage == 0) "Numbers and symbols" else "Letters") }
        bottom(smallW) { KeyCell(it, commaKey, KeyAction.CHAR, commaKey, isFn = true).withHints() }
        // Email and web addresses rarely want an emoji
        bottom(smallW) { if (commaKey == ",") KeyCell(it, "", KeyAction.EMOJI, isFn = true, spoken = "Emoji") else KeyCell(it, ".com", KeyAction.CHAR, ".com", isFn = true) }
        bottom(usableW - modeW - smallW * 3 - enterW - keyGap * 5) { KeyCell(it, Languages.name(context, prefs.language), KeyAction.SPACE, " ", spoken = if (languageName == null) "Space" else "Space, ${if (prefs.probhat) "Bangla" else if (prefs.avro) "Banglish" else language?.english ?: "English"}. Hold, then slide to switch language") }
        bottom(smallW) { KeyCell(it, if (banglaKeys && commaKey == ",") "।" else ".", KeyAction.CHAR, ".", isFn = true).withHints() }
        bottom(enterW) { KeyCell(it, if (strip is Strip.Search) "See all" else enterLabel, KeyAction.ENTER) }
        if (split) splitApart(w.toFloat())
        sideButtons()
    }

    /** Phone-style 3x4 pad for number, phone and date fields, with big keys. */
    private fun layoutNumpad(kx: Float, usableW: Float, keyH: Float, top: Float) {
        var y = top
        val sideW = usableW * 0.22f
        val digitW = (usableW - sideW - keyGap * 3) / 3
        val grid = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf(",", "0", "."))
        val side = listOf("-", "+", "", "")
        grid.forEachIndexed { r, digits ->
            digits.forEachIndexed { i, d ->
                val x = kx + i * (digitW + keyGap)
                keys += KeyCell(RectF(x, y, x + digitW, y + keyH), d, KeyAction.CHAR, d, isFn = d == "," || d == ".")
            }
            val sx = kx + usableW - sideW
            val rect = RectF(sx, y, sx + sideW, y + keyH)
            keys += when (r) {
                2 -> KeyCell(rect, "", KeyAction.BACKSPACE, isFn = true, spoken = "Delete")
                3 -> KeyCell(rect, enterLabel, KeyAction.ENTER)
                else -> KeyCell(rect, side[r], KeyAction.CHAR, side[r], isFn = true)
            }
            y += keyH + rowGap
        }
        // Symbols stay one tap away for "*", "#" and "/" in phone and date fields
        keys.first { it.label == "," }.let { keys[keys.indexOf(it)] = KeyCell(it.rect, "!#", KeyAction.MODE_SWITCH, isFn = true, spoken = "Symbols") }
    }

    /**
     * Opens a gap down the middle: each half of the keyboard is squeezed towards its own edge.
     * The space bar stretches across the gap and stays one key.
     */
    private fun splitApart(w: Float) {
        val mid = w / 2
        val gap = w * prefs.splitGap
        fun move(x: Float) = if (x <= mid) padX + (x - padX) * (mid - gap / 2 - padX) / (mid - padX)
            else mid + gap / 2 + (x - mid) * (w - padX - mid - gap / 2) / (w - padX - mid)
        val squeeze = (mid - gap / 2 - padX) / (mid - padX)
        keys.forEach { cell ->
            val r = cell.rect
            if (cell.action == KeyAction.SPACE) {
                r.left = move(r.left)
                r.right = move(r.right)
            } else {
                // Keys keep their shape and follow their centre; a key centred on the middle joins the left half
                val half = r.width() * squeeze / 2
                val c = move(r.centerX())
                r.left = c - half
                r.right = c + half
            }
        }
        if (!prefs.splitSpace || gap <= keyGap) return
        val at = keys.indexOfFirst { it.action == KeyAction.SPACE }
        val bar = keys[at]
        fun half(left: Float, right: Float) = KeyCell(RectF(left, bar.rect.top, right, bar.rect.bottom), bar.label, bar.action, bar.value, spoken = bar.spoken)
        keys[at] = half(bar.rect.left, mid - gap / 2)
        keys.add(at + 1, half(mid + gap / 2, bar.rect.right))
    }

    /** Split was picked and the screen has room for two halves. */
    private val splitNow: Boolean
        get() = sample == null && prefs.layoutMode == KeyoraPrefs.SPLIT && (resources.configuration.screenWidthDp >= SPLIT_MIN_DP || (preview && prefs.landscape))

    /** The keys themselves, without the buttons beside a one-handed keyboard. */
    private fun typingArea(): RectF? {
        val area = RectF()
        for (k in keys) if (k.action != KeyAction.ADJUST && k.action != KeyAction.SMART_TOOL) area.union(k.rect)
        return area.takeIf { !it.isEmpty }
    }

    /** Where the handle for the width of one hand's keys or of the gap is; null when there is nothing to widen. */
    private fun widthHandleX(area: RectF): Float? = when {
        splitNow -> width / 2f + width * prefs.splitGap / 2f + dp(30f)
        prefs.oneHand == 1 -> area.right - dp(14f)
        prefs.oneHand == 2 -> area.left + dp(14f)
        else -> null
    }

    private fun handleY(area: RectF): Float = (stripH + dp(36f) + (adjustKeys.minOfOrNull { it.rect.top } ?: area.bottom)) / 2f

    private fun layoutAdjustKeys() {
        adjustKeys.clear()
        if (!adjusting) return
        val area = typingArea() ?: return
        val layouts = KeyoraPrefs.LAYOUTS.filter { it != KeyoraPrefs.SPLIT || resources.configuration.screenWidthDp >= SPLIT_MIN_DP }
        val rest = listOfNotNull("gap", "bar", "space".takeIf { splitNow })
        // All in one row where it is wide enough to tap
        val rows = if (area.width() / (layouts.size + rest.size) >= dp(48f)) listOf(layouts + rest) else listOf(layouts, rest)
        val h = dp(36f)
        rows.asReversed().forEachIndexed { up, row ->
            val each = area.width() / row.size
            val bottom = area.bottom - dp(3f) - up * h
            row.forEachIndexed { i, id ->
                val (label, spoken) = when (id) {
                    "gap" -> "Gap ${prefs.keyGapDp.roundToInt()}" to "Space between keys, ${prefs.keyGapDp.roundToInt()} of ${KeyoraPrefs.MAX_KEY_GAP_DP.roundToInt()}. Tap for more"
                    "bar" -> listOf("Bar: wide", "Bar: left", "Bar: off")[prefs.barMode].let { it to "Toolbar, ${listOf("across the keyboard", "together on the left", "hidden")[prefs.barMode]}. Tap to change" }
                    "space" -> (if (prefs.splitSpace) "2 spaces" else "1 space") to if (prefs.splitSpace) "A space bar in each half. Tap for one" else "One space bar. Tap for one in each half"
                    else -> LAYOUT_NAMES.getValue(id).let { it to "$it layout" + if (id == prefs.layoutMode) ", selected" else "" }
                }
                adjustKeys += KeyCell(RectF(area.left + i * each + dp(2f), bottom - h + dp(4f), area.left + (i + 1) * each - dp(2f), bottom), label, KeyAction.ADJUST, id, spoken = spoken)
            }
        }
    }

    private fun layoutFloatBar() {
        floatKeys.clear()
        if (!floating || width == 0) return
        val top = height - dp(FLOAT_BAR_DP)
        val side = dp(48f)
        fun cell(left: Float, right: Float, icon: String, spoken: String) { floatKeys += KeyCell(RectF(left, top, right, height.toFloat()), icon, KeyAction.ADJUST, icon, spoken = spoken) }
        cell(0f, side, "dock", "Dock the keyboard at the bottom")
        cell(side, width - side * 2, "float_move", "Drag to move the keyboard. Double tap to send it to the other side")
        cell(width - side * 2, width - side, "adjust", "Adjust position and size")
        cell(width - side, width.toFloat(), "float_size", "Drag to resize the keyboard. Double tap for the next width")
    }

    private fun charCell(rect: RectF, ch: String): KeyCell {
        val label = if (symPage == 0 && shiftState > 0) Letters.upper(ch) else ch
        val shortcut = if (symPage == 0) SHORTCUTS[ch] else null
        return KeyCell(rect, label, KeyAction.CHAR, label, hint = shortcut?.badge?.takeIf { hintsFit }, shortcut = shortcut?.id).withHints()
    }

    private val hintsFit get() = prefs.showShortcutHints && keyHeightDp >= 38f

    private fun KeyCell.withHints() = apply {
        if (!hintsFit) return@apply
        val held = holdOptions(this).mapNotNull { it.text }
        topHint = held.firstOrNull()
        sideHint = if (topHint?.first()?.isDigit() == true) held.firstOrNull { !it.first().isDigit() } else null
    }

    private fun layoutStrip(w: Float) {
        if (!stripShown) return
        val top = dp(5f)
        val bottom = stripH - dp(3f)
        val iconW = dp(42f)
        fun tool(id: String, left: Float, width: Float) =
            KeyCell(RectF(left, top, left + width, bottom), "", if (id == "tools") KeyAction.TOOLS else KeyAction.SMART_TOOL, id, spoken = TOOL_NAMES[id] ?: id)

        if (adjusting) {
            val steps = listOf("lower", "higher", "smaller", "bigger", "num_row", "reset", "done")
            val each = (w - padX * 2) / steps.size
            steps.forEachIndexed { i, step ->
                val x = padX + i * each
                // The label of an adjust button is the name of its icon
                stripKeys += KeyCell(RectF(x, top, x + each, bottom), step, KeyAction.ADJUST, step, spoken = ADJUST_NAMES.getValue(step))
            }
            return
        }
        val s = strip
        if (s is Strip.Tools) {
            val ids = prefs.smartbarPinned
            val centres = barCentres(ids.size, w, dp(ToolsPanel.EDGE), dp(ToolsPanel.GAP), prefs.barMode != 0)
            ids.forEachIndexed { i, id -> stripKeys += tool(id, centres[i] - dp(ToolsPanel.EDGE), dp(ToolsPanel.EDGE * 2)) }
            return
        }
        if (s is Strip.Voice) {
            stripKeys += KeyCell(RectF(padX, top, w - padX - dp(50f), bottom), s.state, KeyAction.VOICE_STOP, spoken = "${s.state}, ${s.language}. Stop and keep the text")
            stripKeys += KeyCell(RectF(w - padX - dp(46f), top, w - padX, bottom), "", KeyAction.VOICE_CANCEL, spoken = "Cancel and remove the text")
            return
        }
        if (s is Strip.Search) {
            stripKeys += KeyCell(RectF(padX, top, padX + iconW, bottom), "", KeyAction.SEARCH_CLOSE, spoken = "Close search")
            val fieldW = if (s.query.isEmpty()) w - padX * 2 - iconW else dp(96f)
            var x = padX + iconW
            stripKeys += KeyCell(RectF(x, top, x + fieldW, bottom), s.query, KeyAction.SEARCH_FIELD, spoken = "Search: ${s.query}")
            x += fieldW + dp(6f)
            textPaint.typeface = labelFont
            textPaint.textSize = dp(13f)
            s.results.forEachIndexed { i, result ->
                val isWord = result.any { it.isLetterOrDigit() && it.code < 0x2000 }
                val cw = if (isWord) (textPaint.measureText(result) + dp(20f)).coerceAtMost(dp(120f)) else dp(40f)
                if (x + cw > w - padX) return
                stripKeys += KeyCell(RectF(x, top, x + cw, bottom), ellipsize(result, cw - dp(16f)), KeyAction.SEARCH_RESULT, i.toString(), spoken = result)
                x += cw
            }
            return
        }

        // The two ends of the bar stay where they are; Tools takes the left one if it sits between them
        val bar = prefs.smartbarPinned
        val atEnd = bar.first() == "tools" || bar.last() == "tools"
        stripKeys += tool(if (atEnd) bar.first() else "tools", padX, iconW)
        // A toolbar kept together has both ends on the left
        val together = prefs.barMode != 0
        if (bar.size > 1) stripKeys += tool(bar.last(), if (together) padX + iconW else w - padX - iconW, iconW)
        val left = padX + iconW * (if (together && bar.size > 1) 2 else 1) + dp(4f)
        val right = if (bar.size > 1 && !together) w - padX - iconW - dp(4f) else w - padX
        when (s) {
            is Strip.Calc -> stripKeys += KeyCell(RectF(left, top, right, bottom), "= ${s.result}", KeyAction.CALC, s.result, spoken = "Insert ${s.result}")
            is Strip.Notice -> stripKeys += KeyCell(RectF(left, top, right, bottom), s.text, KeyAction.NOTICE)
            is Strip.Clip -> {
                val closeW = dp(34f)
                stripKeys += KeyCell(RectF(left, top, right - closeW, bottom), s.label, KeyAction.CLIP, spoken = "Paste ${s.label}")
                stripKeys += KeyCell(RectF(right - closeW, top, right, bottom), "", KeyAction.CLIP_DISMISS, spoken = "Dismiss")
            }
            is Strip.Suggestions -> {
                val avail = (right - left).coerceAtLeast(1f)
                textPaint.typeface = labelFont
                textPaint.textSize = dp(15f)
                val pad = dp(16f)
                val minW = dp(52f)
                val maxW = avail * 0.62f
                val chosen = ArrayList<Pair<String, Float>>()
                var used = 0f
                for (word in s.words) {
                    val natural = (textPaint.measureText(word) + pad).coerceIn(minW, maxW)
                    if (chosen.isNotEmpty() && used + natural > avail) break
                    chosen += word to natural
                    used += natural
                }
                if (chosen.isEmpty() && s.words.isNotEmpty()) chosen += s.words.first() to avail
                val extra = ((avail - used) / max(chosen.size, 1)).coerceAtLeast(0f)
                var x = left
                chosen.forEach { (word, width) ->
                    val wSlot = width + extra
                    stripKeys += KeyCell(RectF(x, top, x + wSlot, bottom), ellipsize(word, wSlot - dp(12f)), KeyAction.SUG, word, spoken = word)
                    x += wSlot
                }
            }
            else -> Unit
        }
    }

    private fun ellipsize(text: String, width: Float) =
        TextUtils.ellipsize(text.replace('\n', ' '), textPaint, width, TextUtils.TruncateAt.END).toString()

    // ===== Drawing =====

    override fun onDraw(canvas: Canvas) {
        val shader = bgShader
        val pic = photo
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
            fill.color = theme.board
            canvas.drawRoundRect(board, dp(12f), dp(12f), fill)
            drawShade(canvas, board, dp(12f), plateShade, fill)
        }
        liveTouches.clear()
        for (t in touches.values) {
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
        val fontScale = prefs.effectiveFontScale(context)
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
            animating = (if (hold != null) drawHoldMenu(canvas, activeChar, hold, now, dtSec) else prefs.keyPopup && drawBubble(canvas, activeChar, now)) || animating
        } else {
            lastBubbleCell?.let { cell ->
                val t = (now - lastBubbleAt) / BUBBLE_FADE_MS
                if (t < 1f) {
                    drawFadingBubble(canvas, cell, 1f - t)
                    animating = true
                } else {
                    lastBubbleCell = null
                }
            }
        }
        for (t in liveTouches) t.rail?.let { animating = drawRail(canvas, t.cell.rect, it, now, dtSec) || animating }
        if (animating) postInvalidateOnAnimation() else releases.clear()
    }

    /**
     * Adjust mode changes what the keys do, so dim them inside a frame: the handle on its top edge resizes, the
     * middle moves. Drawn only; touches still pass through to the adjust handlers.
     */
    private fun drawAdjustGuide(canvas: Canvas) {
        val area = typingArea() ?: return
        val inset = dp(2f)
        val left = area.left - inset
        val right = area.right + inset
        val top = stripH + inset
        val bottom = area.bottom + inset
        val radius = dp(12f)

        fill.shader = null
        fill.color = ColorUtils.setAlphaComponent(theme.bg, 170)
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, fill)
        stroke.color = theme.accent
        stroke.strokeWidth = dp(2f)
        stroke.pathEffect = null
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, stroke)

        val middle = (left + right) / 2f
        fun handle(icon: String, cy: Float, r: Float, cx: Float = middle) {
            fill.color = ColorUtils.setAlphaComponent(theme.accent, 255)
            canvas.drawCircle(cx, cy, r, fill)
            KeyoraIcons.drawToolIcon(canvas, icon, cx, cy, r * 0.5f, density, theme.accentFg, iconPaint, iconFillPaint)
        }
        val drag = adjustDrag
        handle("bigger", top + dp(18f), dp(if (drag?.resizing == true) 18f else 15f))
        val y = handleY(area)
        handle("move", y, dp(if (drag != null && !drag.resizing && !drag.widening) 20f else 17f))
        widthHandleX(area)?.let { handle("full", y, dp(if (drag?.widening == true) 18f else 15f), it) }
        for (cell in adjustKeys) {
            val on = cell.value == prefs.layoutMode
            fill.color = if (on) theme.accent else ColorUtils.compositeColors(theme.keyBg, ColorUtils.setAlphaComponent(theme.bg, 255))
            canvas.drawRoundRect(cell.rect, dp(10f), dp(10f), fill)
            stroke.color = theme.divider
            stroke.strokeWidth = dp(1f)
            canvas.drawRoundRect(cell.rect, dp(10f), dp(10f), stroke)
            textPaint.typeface = labelFont
            textPaint.color = if (on) theme.accentFg else theme.keyText
            drawFitted(canvas, cell.label, cell.rect.centerX(), cell.rect.centerY(), dp(13f), cell.rect.width() - dp(8f))
        }
    }

    private fun drawFloatBar(canvas: Canvas) {
        for (cell in floatKeys) {
            val r = cell.rect
            if (cell.value == "float_move") {
                fill.color = if (floatDrag?.resizing == false) theme.accent else theme.keySub
                canvas.drawRoundRect(r.centerX() - dp(22f), r.centerY() - dp(2.5f), r.centerX() + dp(22f), r.centerY() + dp(2.5f), dp(3f), dp(3f), fill)
            } else KeyoraIcons.drawToolIcon(canvas, cell.label, r.centerX(), r.centerY(), dp(7.5f), density, theme.keyText, iconPaint, iconFillPaint)
        }
    }

    /** [press] runs 0..1 while held and dips below 0 as the key springs back. */
    private fun drawKey(canvas: Canvas, cell: KeyCell, press: Float, fontScale: Float, index: Int) {
        val round = theme.roundFn && cell.isFn && cell.action != KeyAction.SPACE
        var radius = if (theme.pillKeys) minOf(dp(14f), cell.rect.height() * 0.38f)
            else minOf(dp(9.5f), cell.rect.height() * 0.24f)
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
            val lip = if (theme.keycap) ColorUtils.blendARGB(base, plateDark, 0.3f) // walls pick up the plate's colour
                else if (theme.bevelColor != 0 && !accented) theme.bevelColor
                else ColorUtils.blendARGB(base, android.graphics.Color.BLACK, if (theme.isDark) 0.44f else 0.22f)
            if (theme.keyShadow != 0 && glow < 1f) {
                fill.color = theme.keyShadow
                canvas.drawRoundRect(scratch.left, scratch.top + dp(1.2f), scratch.right, scratch.bottom + dp(1.2f), radius, radius, fill)
                // A second, lower one softens the edge
                if (theme.keycap) canvas.drawRoundRect(scratch.left, scratch.top + dp(2f), scratch.right, scratch.bottom + dp(2.4f), radius, radius, fill)
            }
            fill.color = lip
            canvas.drawRoundRect(scratch, radius, radius, fill)
            if (theme.keycap) drawShade(canvas, scratch, radius, capWall, fill)
            scratch.top += pressDrop - bevel * 0.3f * (1f - glow)
            scratch.bottom -= bevel * (1f - 0.72f * glow)
            if (theme.sideDp > 0f) {
                // Sloped sides, like a tall keycap seen from above
                scratch.inset(dp(theme.sideDp), 0f)
                scratch.top += dp(theme.sideDp) * 0.5f
                radius = maxOf(radius - dp(theme.sideDp) * 0.6f, dp(3f))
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
            val light = if (ColorUtils.calculateLuminance(base) < 0.2) 0x70 else 0xFF
            drawShade(canvas, scratch, radius, capDish, fill, light)
            stroke.strokeWidth = dp(1f)
            scratch.inset(dp(0.5f), dp(0.5f))
            drawShade(canvas, scratch, radius - dp(0.5f), capRim, stroke, light)
            scratch.inset(-dp(0.5f), -dp(0.5f))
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
                val size = dp(if (letter) 22.5f else 14f) * fontScale
                // Anchor comma/period low near the baseline; optically centre other punctuation (_ ' ")
                val optical = letter && cell.label.none { it.isLetterOrDigit() } && cell.label != "," && cell.label != "."
                // Bangla letters are tall: a little lower, they clear the hints above
                val drop = if (banglaKeys && symPage == 0 && !cell.isFn && cell.topHint != null) dp(3f) else 0f
                drawFitted(canvas, cell.label, cx, cy + drop, size, cell.rect.width() - dp(6f), optical)
            }
        }
        if (sample == null && cell.topHint != null) {
            val size = if (banglaKeys && symPage == 0) minOf(8.5f, keyHeightDp * 0.17f) else minOf(10f, keyHeightDp * 0.2f)
            val edge = dp(if (banglaKeys && symPage == 0) 2.5f else 4f)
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
            canvas.drawText(it, cx, scratch.bottom - dp(4f), textPaint)
        }
        canvas.restore()
    }

    /** A top-to-bottom gradient one pixel tall, for [drawShade]. */
    private fun shade(vararg stops: Pair<Float, Int>): Shader =
        LinearGradient(0f, 0f, 0f, 1f, IntArray(stops.size) { stops[it].second }, FloatArray(stops.size) { stops[it].first }, Shader.TileMode.CLAMP)

    /** Lays [shader] over [r], stretched to its height; nothing is allocated while drawing. */
    private fun drawShade(canvas: Canvas, r: RectF, radius: Float, shader: Shader, paint: Paint, alpha: Int = 0xFF) {
        glassMatrix.setScale(1f, r.height())
        glassMatrix.postTranslate(0f, r.top)
        shader.setLocalMatrix(glassMatrix)
        paint.shader = shader
        paint.alpha = alpha
        canvas.drawRoundRect(r, radius, radius, paint)
        paint.shader = null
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

    /** Draws centred text, shrinking it when it would not fit in [maxW]. */
    private fun drawFitted(canvas: Canvas, text: String, cx: Float, cy: Float, size: Float, maxW: Float, optical: Boolean = false) {
        textPaint.textSize = size
        val w = textPaint.measureText(text)
        if (w > maxW) textPaint.textSize = size * maxW / w
        val y = if (optical) {
            textPaint.getTextBounds(text, 0, text.length, inkBounds)
            cy - inkBounds.exactCenterY()
        } else cy - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(text, cx, y, textPaint)
    }

    private val inkBounds = Rect()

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
                label(ellipsize(cell.label, textW), theme.keyText, 13.5f, x + dp(8f), textW + 1f, Paint.Align.LEFT)
                fill.color = theme.accent
                fill.alpha = alpha
                canvas.drawRoundRect(r.right - pasteW - dp(4f), r.top + dp(5f), r.right - dp(4f), r.bottom - dp(5f), dp(8f), dp(8f), fill)
                label("Paste", theme.accentFg, 13f, r.right - dp(4f) - pasteW / 2)
            }
            KeyAction.ADJUST -> {
                val done = cell.value == "done"
                val atLimit = when (cell.value) {
                    "lower" -> if (floating) prefs.floatY >= 1f else prefs.bottomLiftDp <= 0f
                    "higher" -> if (floating) prefs.floatY <= 0f else prefs.bottomLiftDp >= KeyoraPrefs.MAX_LIFT_DP
                    "smaller" -> prefs.keyHeightDp <= KeyoraPrefs.MIN_KEY_HEIGHT_DP
                    "bigger" -> prefs.keyHeightDp >= KeyoraPrefs.MAX_KEY_HEIGHT_DP
                    else -> false
                }
                panel(if (done) theme.accent else if (pressed) theme.keyActive else theme.keyBg, dp(3f))
                val ink = if (done) theme.accentFg else theme.keyText
                KeyoraIcons.drawToolIcon(canvas, cell.label, cx, cy, dp(8.2f), density, if (atLimit) ColorUtils.setAlphaComponent(ink, 80) else ink, iconPaint, iconFillPaint)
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

    private fun drawBubble(canvas: Canvas, touch: Touch, now: Long): Boolean {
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

    private fun drawFadingBubble(canvas: Canvas, cell: KeyCell, alpha: Float) {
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
    private fun holdDirection(cell: KeyCell) = if (cell.rect.centerX() > width / 2f) -1 else 1

    private fun drawHoldMenu(canvas: Canvas, touch: Touch, options: List<HoldOption>, now: Long, dtSec: Float): Boolean {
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
    private fun drawRail(canvas: Canvas, bar: RectF, rail: Rail, now: Long, dtSec: Float): Boolean {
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

    // ===== Touch =====

    /** The key under the finger, or the closest one: gaps and edges never swallow a tap. */
    private fun keyAt(x: Float, y: Float): KeyCell? {
        if (stripShown && y < stripH) return stripKeys.firstOrNull { x >= it.rect.left && x < it.rect.right }
        if (floatKeys.isNotEmpty() && y >= floatKeys[0].rect.top) return floatKeys.firstOrNull { x < it.rect.right } ?: floatKeys.last()
        adjustKeys.firstOrNull { it.rect.contains(x, y) }?.let { return it }
        // Below the last row is the system gesture area
        if (y > height - bottomClearPx + dp(10f)) return null
        return keys.minByOrNull {
            val dx = max(0f, max(it.rect.left - x, x - it.rect.right))
            val dy = max(0f, max(it.rect.top - y, y - it.rect.bottom))
            dx * dx + dy * dy
        }
    }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean =
        (!preview && a11y.dispatchHoverEvent(event)) || super.dispatchHoverEvent(event)

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (preview) return false
        val index = event.actionIndex
        if (barFinger != -1 && event.actionMasked != MotionEvent.ACTION_DOWN) {
            val at = event.findPointerIndex(barFinger)
            when {
                event.actionMasked == MotionEvent.ACTION_CANCEL || at < 0 -> { barFinger = -1; listener.onBarDrop(true) }
                event.actionMasked == MotionEvent.ACTION_MOVE -> listener.onBarDrag(event.getX(at), event.getY(at))
                index == at && (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_POINTER_UP) -> {
                    barFinger = -1
                    listener.onBarDrop(false)
                }
            }
            return true
        }
        barFinger = -1
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) cancelTouches(redraw = false)
                // Rolling from one key to the next: type the held key first
                toFinish.clear()
                toFinish.addAll(touches.values)
                for (t in toFinish) finish(t)
                toFinish.clear()
                val cell = keyAt(event.getX(index), event.getY(index))
                if (floatDrag != null) return true
                val grabbed = cell in floatKeys && (cell?.value == "float_move" || cell?.value == "float_size")
                // While adjusting, the middle of a floating keyboard moves it too
                val overKeys = adjusting && floating && cell !in adjustKeys && cell !in floatKeys && event.getY(index) >= stripH + dp(ADJUST_HANDLE_DP)
                if (grabbed || overKeys) {
                    val (left, top) = frame?.place() ?: return true
                    floatDrag = FloatDrag(cell?.value == "float_size", rawX(event, index), rawY(event, index), left, top, width / density, prefs.keyHeightDp)
                    listener.onHaptic()
                    invalidate()
                    return true
                }
                // Adjusting: over the keys a finger drags the keyboard; the strip's buttons still tap
                val isSideButton = cell?.action == KeyAction.ADJUST && (cell.value == "side" || cell.value == "full")
                if (adjusting && (cell == null || (cell.rect.top >= stripH && !isSideButton && cell !in adjustKeys && cell !in floatKeys))) {
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        adjustDrag = AdjustDrag().apply {
                            startX = rawX(event, index); startY = rawY(event, index)
                            startLift = prefs.bottomLiftDp; lastLift = startLift
                            startMode = prefs.layoutMode; lastMode = startMode
                            startHeight = prefs.keyHeightDp; lastHeight = startHeight
                            resizing = event.getY(index) < stripH + dp(ADJUST_HANDLE_DP)
                            startShare = if (splitNow) prefs.splitGap else prefs.handWidth
                            widening = !resizing && typingArea()?.let(::widthHandleX)?.let { abs(it - event.getX(index)) < dp(24f) } == true
                        }
                        listener.onHaptic()
                    } else {
                        // A second finger in: the distance between the two sets the key height
                        val ad = adjustDrag
                        if (ad != null && event.pointerCount >= 2) {
                            val d = kotlin.math.hypot(rawX(event, 0) - rawX(event, 1), rawY(event, 0) - rawY(event, 1))
                            if (ad.pinchDist == 0f) { ad.pinchDist = d; ad.pinchHeight = prefs.keyHeightDp }
                        }
                    }
                    invalidate()
                    return true
                }
                if (cell == null) return true
                val touch = Touch(cell, event.getX(index))
                if (canGlide(cell)) touch.path = arrayListOf(GlideDecoder.Pt(event.getX(index), event.getY(index)))
                touches[event.getPointerId(index)] = touch
                listener.onHaptic()
                listener.onKeySound(cell.action)
                if (cell.action == KeyAction.BACKSPACE) {
                    listener.onBackspace()
                    startRepeat()
                } else {
                    startHold(touch)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                floatDrag?.let { fd ->
                    val dx = rawX(event, 0) - fd.x
                    val dy = rawY(event, 0) - fd.y
                    if (fd.resizing) {
                        prefs.floatWidthDp = fd.width + dx / density
                        prefs.keyHeightDp = fd.keyHeight + dy / density / (if (prefs.showNumberRow) 5 else 4)
                        frame?.hold(fd.left, fd.top)
                        requestLayout()
                    } else frame?.hold(fd.left + dx, fd.top + dy)
                    return true
                }
                val ad = adjustDrag
                if (adjusting && ad != null) {
                    if (event.pointerCount >= 2) {
                        // Two fingers: the pinch sets the key height
                        if (ad.pinchDist > 0f) {
                            val d = kotlin.math.hypot(rawX(event, 0) - rawX(event, 1), rawY(event, 0) - rawY(event, 1))
                            resizeTo(ad, ad.pinchHeight * d / ad.pinchDist)
                        }
                        invalidate()
                        return true
                    }
                    val dx = rawX(event, 0) - ad.startX
                    val dy = rawY(event, 0) - ad.startY
                    if (ad.resizing) {
                        // Shared between the rows, so the top edge stays under the finger
                        resizeTo(ad, ad.startHeight - dy / density / (if (prefs.showNumberRow) 5 else 4))
                        invalidate()
                        return true
                    }
                    if (!ad.moved && kotlin.math.hypot(dx, dy) > dp(8f)) ad.moved = true
                    if (ad.widening) {
                        // The gap grows on both sides of the middle, so its edge stays under the finger at twice the share
                        if (splitNow) prefs.splitGap = ad.startShare + dx * 2 / width
                        else prefs.handWidth = ad.startShare + (if (prefs.oneHand == 1) dx else -dx) / width
                        rebuild()
                        return true
                    }
                    // Up and down: the keyboard follows the finger
                    val lift = (ad.startLift - dy / density).coerceIn(0f, KeyoraPrefs.MAX_LIFT_DP)
                    if (abs(lift - ad.lastLift) >= 0.5f) {
                        ad.lastLift = lift
                        prefs.bottomLiftDp = lift
                        requestLayout()
                    }
                    // Side to side: dock to a hand; the "other side" and "full width" keys still tap
                    val mode = when {
                        ad.startMode == KeyoraPrefs.SPLIT -> ad.startMode
                        dx > width * 0.15f -> KeyoraPrefs.RIGHT
                        dx < -width * 0.15f -> KeyoraPrefs.LEFT
                        else -> ad.startMode
                    }
                    if (mode != ad.lastMode) {
                        ad.lastMode = mode
                        ad.moved = true
                        prefs.layoutMode = mode
                        listener.onHaptic()
                        rebuild()
                    }
                    invalidate()
                    return true
                }
                for (i in 0 until event.pointerCount) {
                    val touch = touches[event.getPointerId(i)]?.takeIf { !it.done } ?: continue
                    if (touch.path != null && touch.hold == null && touches.size == 1) {
                        trackGlide(touch, event, i)
                        if (touch.gliding) continue
                    }
                    move(touch, event.getX(i))
                }
                // Dragging backspace or the cursor changes nothing on the keyboard itself: leave the frame to the app
                if (touches.values.none { it.gliding || it.hold != null || it.rail != null }) return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (floatDrag != null) {
                    // The first finger is the one being followed
                    if (event.actionMasked == MotionEvent.ACTION_UP || index == 0) endFloatDrag()
                    return true
                }
                val ad = adjustDrag
                if (adjusting && ad != null) {
                    if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) {
                        // One finger lifts while two are down: keep dragging with the one that stays
                        val left = if (index == 0) 1 else 0
                        ad.pinchDist = 0f
                        ad.resizing = false
                        ad.widening = false
                        ad.startX = rawX(event, left); ad.startY = rawY(event, left)
                        ad.startLift = ad.lastLift; ad.startMode = ad.lastMode
                        invalidate()
                        return true
                    }
                    adjustDrag = null
                    if (ad.moved) listener.onAppearanceChanged()
                    invalidate()
                    return true
                }
                // A quick flick can end before its last movement was reported
                touches[event.getPointerId(index)]?.let { if (it.cell.action == KeyAction.SPACE && !it.done) move(it, event.getX(index)) }
                touches.remove(event.getPointerId(index))?.let(::finish)
            }
            MotionEvent.ACTION_CANCEL -> cancelTouches()
        }
        invalidate()
        return true
    }

    private fun endFloatDrag() {
        floatDrag = null
        frame?.release()
        invalidate()
    }

    /** Sets the key height while a finger is still down; the new size arrives through [onSizeChanged]. */
    private fun resizeTo(ad: AdjustDrag, height: Float) {
        val h = height.coerceIn(KeyoraPrefs.MIN_KEY_HEIGHT_DP, KeyoraPrefs.MAX_KEY_HEIGHT_DP)
        if (abs(h - ad.lastHeight) < 0.25f) return
        ad.lastHeight = h
        ad.moved = true
        prefs.keyHeightDp = h
        requestLayout()
    }

    private fun trackGlide(touch: Touch, event: MotionEvent, i: Int) {
        val path = touch.path ?: return
        // Historical points keep the trail smooth on fast swipes
        for (h in 0 until event.historySize) path += GlideDecoder.Pt(event.getHistoricalX(i, h), event.getHistoricalY(i, h))
        path += GlideDecoder.Pt(event.getX(i), event.getY(i))
        if (!touch.gliding) {
            val start = path.first()
            val moved = kotlin.math.hypot(event.getX(i) - start.x, event.getY(i) - start.y)
            // Further than a little over half a key: a swipe, not a sloppy tap
            if (moved > touch.cell.rect.width() * 0.75f) {
                touch.gliding = true
                stopHold()
            }
        }
    }

    private var dragHapticAt = 0L

    private fun move(touch: Touch, x: Float) {
        val hold = touch.hold
        when {
            hold != null -> {
                val moved = holdDirection(touch.cell) * (x - touch.downX) / dp(HOLD_CELL_DP)
                val next = moved.roundToInt().coerceIn(0, hold.lastIndex)
                if (next != touch.holdIndex) {
                    touch.holdIndex = next
                    listener.onHaptic()
                }
            }
            touch.cell.action == KeyAction.SPACE -> {
                val rail = touch.rail
                if (rail != null) {
                    val next = railIndex(rail.start, x - rail.startX, dp(RAIL_STEP_DP), rail.names.size)
                    if (next != rail.index) {
                        rail.index = next
                        listener.onHaptic()
                    }
                    touch.lastX = x
                    return
                }
                val moved = abs(x - touch.downX)
                if (moved > dp(12f)) stopHold()
                if (!prefs.spaceCursor) return
                if (!touch.dragging) {
                    touch.lastX = x
                    // A shorter slide is a sloppy tap and still types a space
                    if (moved > dp(CURSOR_START_DP)) touch.dragging = true
                    return
                }
                touch.accum += x - touch.lastX
                touch.lastX = x
                val step = dp(9f)
                while (abs(touch.accum) >= step) {
                    val dir = if (touch.accum > 0) 1 else -1
                    touch.accum -= dir * step
                    listener.onMoveCursor(dir)
                }
            }
            touch.cell.action == KeyAction.BACKSPACE -> {
                // Drag left to select letter by letter, back right to select less; lifting deletes the selection
                if (!touch.dragging && abs(x - touch.downX) > dp(12f)) {
                    touch.dragging = true
                    stopRepeat()
                }
                if (!touch.dragging) return
                val chars = dragCount(touch.downX - dp(12f) - x, dp(if (prefs.backspaceWords) 26f else 9f), touch.selected)
                if (chars != touch.selected) {
                    touch.selected = chars
                    listener.onSelectBack(chars)
                    // A fast drag passes many letters; one buzz for each would blur into a rattle
                    val now = SystemClock.uptimeMillis()
                    if (now - dragHapticAt >= 45L) {
                        dragHapticAt = now
                        listener.onHaptic()
                    }
                }
            }
        }
    }

    /** Types the key under a finger that lifted, or that another finger overtook. */
    private fun finish(touch: Touch) {
        if (touch.done) return
        touch.done = true
        stopHold()
        stopRepeat()
        releases[touch.cell.rect] = SystemClock.uptimeMillis()
        if (prefs.keyPopup && touch.cell.action == KeyAction.CHAR && !touch.gliding && touch.hold == null) {
            lastBubbleCell = touch.cell
            lastBubbleAt = SystemClock.uptimeMillis()
        }
        val hold = touch.hold
        val path = touch.path
        when {
            touch.gliding && path != null -> {
                fadingTrail = path
                trailFadeAt = SystemClock.uptimeMillis()
                val letters = keys.filter { it.action == KeyAction.CHAR && it.value.length == 1 && it.value[0].isLetter() }
                val firstLetter = letters.firstOrNull() ?: return
                val centres = letters.associate { Letters.lower(it.value)[0] to GlideDecoder.Pt(it.rect.centerX(), it.rect.centerY()) }
                listener.onGlide(path, centres, firstLetter.rect.width(), shiftState)
                if (shiftState == 1) {
                    shiftState = 0
                    rebuild()
                }
            }
            hold != null -> {
                val option = hold[touch.holdIndex]
                if (option.shortcut != null) listener.onShortcut(option.shortcut) else commitChar(option.text!!)
                ctrlActive = false
            }
            touch.dragging && touch.cell.action == KeyAction.BACKSPACE -> listener.onSelectBackDone()
            // Held: the finger chose a language or changed its mind, but never typed a space
            touch.rail != null -> touch.rail?.let { if (it.index != it.start) listener.onSwitchLanguage(it.index - it.start) }
            touch.dragging || touch.cell.action == KeyAction.BACKSPACE -> Unit
            else -> tap(touch.cell)
        }
        invalidate()
    }

    private fun cancelTouches(redraw: Boolean = true) {
        stopHold()
        stopRepeat()
        // The system took the touch away mid-drag: put the cursor back, delete nothing
        if (touches.values.any { it.dragging && !it.done && it.cell.action == KeyAction.BACKSPACE }) {
            listener.onSelectBack(0)
            listener.onSelectBackDone()
        }
        touches.clear()
        adjustDrag = null
        if (floatDrag != null) endFloatDrag()
        if (redraw) invalidate()
    }

    override fun onDetachedFromWindow() {
        cancelTouches()
        stripAnimator?.cancel()
        super.onDetachedFromWindow()
    }

    private fun startRepeat() {
        var count = 0
        val speed = prefs.backspaceSpeed
        val wordsAfter = intArrayOf(30, 22, 14)[speed]
        val task = object : Runnable {
            override fun run() {
                count++
                // Whole words once it is clear the user wants a lot gone
                if (count > wordsAfter) listener.onDeleteWord() else listener.onBackspace()
                if (count % 3 == 0) listener.onHaptic()
                handler.postDelayed(this, if (count > wordsAfter) longArrayOf(220L, 140L, 90L)[speed] else longArrayOf(90L, 55L, 32L)[speed])
            }
        }
        pendingRepeat = task
        handler.postDelayed(task, 360L)
    }

    private fun stopRepeat() {
        pendingRepeat?.let(handler::removeCallbacks)
        pendingRepeat = null
    }

    private fun startHold(touch: Touch) {
        stopHold()
        if (touch.cell.action == KeyAction.SPACE) {
            // Holding space first turns a slide into switching the language; a quick slide moves the cursor
            if (prefs.languages.size < 2) return
            val task = Runnable {
                if (touch.done) return@Runnable
                val picked = prefs.languages
                touch.rail = Rail(
                    picked.map { Languages.name(context, it) },
                    picked.map { code -> Languages.of(context, code)?.let { WordLists.has(context, it) } != false },
                    picked.indexOf(prefs.language).coerceAtLeast(0), touch.lastX
                )
                listener.onHaptic()
                invalidate()
            }
            pendingHold = task
            handler.postDelayed(task, HOLD_MS)
            return
        }
        if (touch.cell.action == KeyAction.SUG) {
            val task = Runnable {
                if (touch.done || !listener.onForgetWord(touch.cell.value)) return@Runnable
                touch.done = true
                listener.onHaptic()
            }
            pendingHold = task
            handler.postDelayed(task, 600L)
            return
        }
        if (isTool(touch.cell)) {
            val task = Runnable {
                if (touch.done) return@Runnable
                touch.done = true
                barFinger = touches.entries.firstOrNull { it.value === touch }?.key ?: return@Runnable
                touches.clear()
                listener.onEditBar(touch.cell.value, touch.cell.rect.centerX(), touch.cell.rect.centerY())
                invalidate()
            }
            pendingHold = task
            handler.postDelayed(task, HOLD_MS)
            return
        }
        if (touch.cell.action == KeyAction.MODE_SWITCH) {
            val task = Runnable {
                if (touch.done) return@Runnable
                touch.done = true
                listener.onHaptic()
                listener.onOpenTools()
            }
            pendingHold = task
            handler.postDelayed(task, HOLD_MS)
            return
        }
        val options = holdOptions(touch.cell)
        if (options.isEmpty()) return
        val task = Runnable {
            touch.hold = options
            touch.holdAt = SystemClock.uptimeMillis()
            listener.onHaptic()
            invalidate()
        }
        pendingHold = task
        handler.postDelayed(task, prefs.holdDelayMs)
    }

    private fun isTool(cell: KeyCell) = cell.action == KeyAction.TOOLS || cell.action == KeyAction.SMART_TOOL

    private fun stopHold() {
        pendingHold?.let(handler::removeCallbacks)
        pendingHold = null
    }

    private fun holdOptions(cell: KeyCell): List<HoldOption> {
        if (cell.action != KeyAction.CHAR) return emptyList()
        val key = Letters.lower(cell.value)
        val upper = cell.value != key
        val options = mutableListOf<HoldOption>()
        SHORTCUTS[key]?.takeIf { cell.shortcut != null }?.let { options += HoldOption(it.badge, shortcut = it.id) }
        val digit = letterRows[0].indexOfFirst { Letters.lower(it) == key }.takeIf { symPage == 0 && it < NUMBERS.size } ?: -1
        if (digit >= 0 && !prefs.showNumberRow) {
            for (it in setOf(digits[digit], NUMBERS[digit])) options += HoldOption(it, it)
        }
        BANGLA_NUMBERS.indexOf(key).takeIf { it >= 0 }?.let { options += HoldOption(NUMBERS[it], NUMBERS[it]) }
        // The language's own letters first, unless they have a key
        val own = language?.letters.orEmpty().map { it.toString() }.filter { it != key && Letters.fold(it).startsWith(key) && letterRows.none { row -> it in row } }
        // On the Bangla keys, the letter that shift would give comes first
        val shifted = if (banglaKeys && symPage == 0) layout(context, prefs.banglaLayout).let { (plain, shift) ->
            plain.flatten().zip(shift.flatten()).firstNotNullOfOrNull { (a, b) -> if (a == key) b else if (b == key) a else null }
        } else null
        (listOfNotNull(shifted) + own + HOLD_CHARS[key].orEmpty().split(' '))
            .distinct()
            // Stray accents stay off English keys, but a language keeps its own letters (é, ñ, ą…)
            .filter { it.isNotEmpty() && it != key && it.none { c -> Letters.isAccentedLatin(c) && c !in language?.letters.orEmpty() } }
            // ü on German or ñ on Spanish has a key of its own
            .filter { letter -> letterRows.none { row -> letter in row } }
            .forEach {
                val ch = if (upper && it != "ß") Letters.upper(it) else it
                options += HoldOption(ch, ch)
            }
        return options.take(7)
    }

    private fun commitChar(text: String) {
        // Drop one-shot shift first without wiping release-spring rects on Latin letters
        if (shiftState == 1) {
            shiftState = 0
            if (symPage == 0 && !banglaKeys) dropShiftInPlace() else rebuild()
        }
        listener.onCommitText(text)
    }

    /** Updates letter labels in place so release spring animations survive the first capitalized letter. */
    private fun dropShiftInPlace() {
        for (i in keys.indices) {
            val c = keys[i]
            if (c.action == KeyAction.CHAR && c.value.any { it.isUpperCase() }) {
                val lower = Letters.lower(c.value)
                keys[i] = KeyCell(c.rect, lower, c.action, lower, c.isFn, hint = c.hint, shortcut = c.shortcut, spoken = lower).withHints()
            } else if (c.action == KeyAction.SHIFT && symPage == 0 && c.spoken != "Shift") {
                keys[i] = KeyCell(c.rect, c.label, c.action, c.value, c.isFn, hint = c.hint, shortcut = c.shortcut, spoken = "Shift")
            }
        }
        a11y.invalidateRoot()
        invalidate()
    }

    private fun tap(cell: KeyCell) {
        // While adjusting, only the adjust buttons answer; the keys wait for a drag
        if (adjusting && cell.action != KeyAction.ADJUST) return
        when (cell.action) {
            KeyAction.CHAR ->
                if (ctrlActive && cell.shortcut != null) {
                    ctrlActive = false
                    listener.onShortcut(cell.shortcut)
                } else {
                    commitChar(cell.value)
                }
            KeyAction.SPACE -> {
                // Back to letters after a symbol and a space
                if (symPage > 0 && !numeric) {
                    symPage = 0
                    rebuild()
                }
                listener.onCommitText(" ")
            }
            KeyAction.ENTER -> listener.onEnter()
            KeyAction.BACKSPACE -> listener.onBackspace()
            KeyAction.SHIFT -> {
                if (symPage > 0) {
                    symPage = if (symPage == 1) 2 else 1
                } else {
                    val now = SystemClock.uptimeMillis()
                    shiftState = when {
                        shiftState == 2 -> 0
                        now - lastShiftTapMs < 300L -> 2
                        else -> 1 - shiftState
                    }
                    lastShiftTapMs = now
                }
                rebuild()
            }
            KeyAction.MODE_SWITCH -> {
                symPage = when {
                    symPage == NUMPAD -> 1
                    symPage == 0 -> 1
                    numeric -> NUMPAD
                    else -> 0
                }
                rebuild()
            }
            KeyAction.EMOJI -> listener.onOpenEmoji()
            KeyAction.TOOLS -> listener.onOpenTools()
            KeyAction.SMART_TOOL -> smartTool(cell.value)
            KeyAction.CALC -> listener.onInsertCalc(cell.value)
            KeyAction.SUG -> listener.onApplySuggestion(cell.value, (strip as? Strip.Suggestions)?.replaceLength ?: 0)
            KeyAction.CLIP -> listener.onPasteFreshClip()
            KeyAction.CLIP_DISMISS, KeyAction.NOTICE, KeyAction.SEARCH_CLOSE -> listener.onDismissStrip()
            KeyAction.SEARCH_RESULT -> listener.onSearchResult(cell.value.toInt())
            KeyAction.VOICE_STOP -> listener.onVoiceStop()
            KeyAction.VOICE_CANCEL -> listener.onVoiceCancel()
            KeyAction.ADJUST -> adjust(cell.value)
            KeyAction.SEARCH_FIELD -> Unit
        }
    }

    private fun smartTool(id: String) {
        when (id) {
            "vault" -> listener.onOpenVault()
            "voice" -> listener.onVoiceInput()
            "avro" -> listener.onSwitchLanguage(1)
            "switch_kb" -> listener.onSwitchKeyboard()
            "ctrl" -> { ctrlActive = !ctrlActive; invalidate() }
            "edit_pad" -> listener.onOpenEditPad()
            "ai" -> listener.onOpenAiRewrite()
            "emoji" -> listener.onOpenEmoji()
            "adjust" -> startAdjust()
            "num_row" -> { prefs.showNumberRow = !prefs.showNumberRow; listener.onAppearanceChanged() }
            "theme" -> { prefs.themeId = KeyoraThemes.next(prefs.themeId); listener.onAppearanceChanged() }
            "hints" -> { prefs.showShortcutHints = !prefs.showShortcutHints; listener.onAppearanceChanged() }
            "undo", "one_hand", "float", "game" -> listener.onShortcut(id)
            "incog" -> { prefs.incognito = !prefs.incognito; invalidate() }
            "settings" -> listener.onOpenSettings("home")
        }
    }

    /** Gives TalkBack one node per key, since the Canvas has no child views. */
    private inner class KeyAccessibility : ExploreByTouchHelper(this) {
        private fun cells() = stripKeys + adjustKeys + keys + floatKeys

        override fun getVirtualViewAt(x: Float, y: Float): Int =
            keyAt(x, y)?.let { cells().indexOf(it) }?.takeIf { it >= 0 } ?: HOST_ID

        override fun getVisibleVirtualViews(ids: MutableList<Int>) {
            ids += cells().indices
        }

        override fun onPopulateEventForVirtualView(id: Int, event: AccessibilityEvent) {
            event.contentDescription = cells().getOrNull(id)?.spoken.orEmpty()
        }

        @Suppress("DEPRECATION") // ExploreByTouchHelper still needs parent bounds
        override fun onPopulateNodeForVirtualView(id: Int, node: AccessibilityNodeInfoCompat) {
            val cell = cells().getOrNull(id)
            node.contentDescription = cell?.spoken?.ifEmpty { "Key" } ?: "Key"
            node.className = "android.widget.Button"
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
            if (cell != null && (isTool(cell) || cell.action == KeyAction.MODE_SWITCH || holdOptions(cell).isNotEmpty())) {
                node.addAction(AccessibilityNodeInfoCompat.ACTION_LONG_CLICK)
            }
            val toggleOn = when {
                cell?.action == KeyAction.SHIFT && symPage == 0 -> shiftState > 0
                cell?.action == KeyAction.SMART_TOOL -> when (cell.value) {
                    "ctrl" -> ctrlActive
                    "num_row" -> prefs.showNumberRow
                    "hints" -> prefs.showShortcutHints
                    "incog" -> prefs.incognito
                    "avro" -> prefs.bangla
                    "one_hand", "float", "game" -> prefs.toolOn(cell.value)
                    else -> null
                }
                else -> null
            }
            if (toggleOn != null) {
                node.isCheckable = true
                node.isChecked = toggleOn
            }
            node.setBoundsInParent(Rect().also { (cell?.rect ?: RectF(0f, 0f, 1f, 1f)).roundOut(it) })
        }

        override fun onPerformActionForVirtualView(id: Int, action: Int, arguments: Bundle?): Boolean {
            val cell = cells().getOrNull(id) ?: return false
            return when (action) {
                AccessibilityNodeInfoCompat.ACTION_CLICK -> {
                    tap(cell)
                    true
                }
                AccessibilityNodeInfoCompat.ACTION_LONG_CLICK -> {
                    if (isTool(cell)) {
                        listener.onEditBar(null, 0f, 0f)
                        true
                    } else if (cell.action == KeyAction.MODE_SWITCH) {
                        listener.onOpenTools()
                        true
                    } else if (cell.action == KeyAction.SUG) {
                        val forgot = listener.onForgetWord(cell.value)
                        if (forgot) listener.onHaptic()
                        forgot
                    } else {
                        val options = holdOptions(cell)
                        if (options.isEmpty()) return false
                        val touch = Touch(cell, cell.rect.centerX()).apply {
                            hold = options
                            holdAt = SystemClock.uptimeMillis()
                        }
                        touches[0] = touch
                        listener.onHaptic()
                        invalidate()
                        true
                    }
                }
                else -> false
            }
        }
    }

    private class Shortcut(val badge: String, val id: String)

    private companion object {
        const val NUMPAD = 3
        const val TRAIL_POINTS = 70
        const val TRAIL_FADE_MS = 200f
        const val PRESS_MS = 45f
        const val RELEASE_MS = 220f
        const val POP_MS = 95f
        const val BUBBLE_FADE_MS = 110f
        /** Fast start, long soft landing. */
        val EMPHASIZED = PathInterpolator(0.2f, 0f, 0f, 1f)
        /** Ease out with a slight overshoot for popups. */
        val POP = PathInterpolator(0.34f, 1.56f, 0.64f, 1f)
        const val HOLD_CELL_DP = 42f
        const val CURSOR_START_DP = 20f
        /** Finger travel from one language to the next. */
        const val RAIL_STEP_DP = 48f
        /** Holding the space bar or a toolbar icon; long enough that a slow tap still counts as one. */
        const val HOLD_MS = 450L

        val LETTERS = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").map { row -> row.map(Char::toString) }
        // Gboard-style pages: the most used symbols on the first, maths, money and marks on the second
        val SYMBOLS_1 = listOf("1234567890", "@#\$%&-+()/", "*':;!?").map { row -> row.map(Char::toString) }
        val SYMBOLS_2 = listOf("~`|•√π÷×¶∆", "£€¥৳^°={}\\", "%©®™✓[]").map { row -> row.map(Char::toString) }
        val NUMBERS = LETTERS[0].indices.map { ((it + 1) % 10).toString() }
        val BANGLA_NUMBERS = LETTERS[0].indices.map { ('০' + (it + 1) % 10).toString() }
        /** Screens at least this wide (dp) can split the keyboard: any phone held sideways. */
        const val SPLIT_MIN_DP = 480
        /** The bar under a floating keyboard. */
        const val FLOAT_BAR_DP = 34f
        val LAYOUT_NAMES = mapOf(
            KeyoraPrefs.FULL to "Full", KeyoraPrefs.SPLIT to "Split", KeyoraPrefs.LEFT to "Left", KeyoraPrefs.RIGHT to "Right", KeyoraPrefs.FLOAT to "Float"
        )

        private val layouts = HashMap<String, Pair<List<List<String>>, List<List<String>>>>()

        /** Letter rows from assets/layouts/<name>.txt: plain keys and shifted keys per row. */
        fun layout(context: Context, name: String) = layouts.getOrPut(name) {
            val rows = context.assets.open("layouts/$name.txt").bufferedReader().readLines()
                .filter { it.isNotBlank() && !it.startsWith("#") }
                .map { line -> line.split('|').map { half -> half.trim().split(Regex("\\s+")) } }
            rows.map { it[0] } to rows.map { it.getOrNull(1) ?: it[0] }
        }

        val SHORTCUTS = mapOf(
            "x" to Shortcut("cut", "cut"), "c" to Shortcut("copy", "copy"), "v" to Shortcut("paste", "paste"),
            "z" to Shortcut("undo", "undo"), "a" to Shortcut("all", "selectall")
        )
        val HOLD_CHARS = mapOf(
            "a" to "à á â ä ã å", "e" to "é è ê ë ē", "i" to "í ì î ï", "o" to "ó ò ô ö õ ø", "u" to "ú ù û ü",
            "y" to "ý ÿ", "n" to "ñ ń", "c" to "ç ć č", "s" to "ß ś š", "z" to "ž ź ż",
            "." to "? ! , ' : ; …", "," to "; : ' \"", "@" to "# _ -", "/" to "\\ ÷ |",
            "$" to "৳ € £ ¥ ₹ ¢", "৳" to "$ € £ ¥ ₹ ¢", "-" to "_ – — ·", "?" to "¿", "!" to "¡", "\"" to "“ ” « »", "'" to "\" ‘ ’ `",
            "%" to "‰", "&" to "§ ¶", "*" to "★ † ‡", "+" to "± ×", "(" to "[ { <", ")" to "] } >",
            "=" to "≠ ≈ ≤ ≥", "#" to "№", ".com" to ".com.bd .net .org .edu",
            // Probhat & Unijoy: related letters, independent vowels for kars, and rare Desktop AltGr forms
            "ু" to "উ ূ", "ূ" to "ঊ ু", "ি" to "ই ী", "ী" to "ঈ ি", "ৃ" to "ঋ", "ে" to "এ ৈ", "ৈ" to "ঐ ে", "ো" to "ও ৌ ৗ", "ৌ" to "ঔ ো",
            "ন" to "ঙ ঞ ং", "ত" to "ৎ", "্" to "্র ্য র্ ্ব ্ম ক্ষ জ্ঞ", "র" to "্র র্", "য়" to "্য",
            "স" to "শ ৡ ৣ", "া" to "অ আ ঌ ৠ", "ড" to "ড় ৄ ৢ", "ঢ" to "ঢ়", "হ" to "ঽ", "জ" to "জ্ঞ", "1" to "¹ ½ ⅓ ¼", "2" to "² ⅔", "3" to "³ ¾", "0" to "° ∅"
        )
        /** The band under the strip, in dp, where a drag resizes instead of moving. */
        const val ADJUST_HANDLE_DP = 38f
        val ADJUST_NAMES = mapOf(
            "lower" to "Move the keyboard down",
            "higher" to "Move the keyboard up",
            "smaller" to "Shorter keys",
            "bigger" to "Taller keys",
            "num_row" to "Number row",
            "reset" to "Reset size and position",
            "done" to "Done"
        )
        val TOOL_NAMES = mapOf(
            "tools" to "All tools", "vault" to "Clipboard", "voice" to "Voice typing", "avro" to "Next language", "switch_kb" to "Switch keyboard", "ctrl" to "Shortcut keys", "edit_pad" to "Text editing",
            "ai" to "Quiet AI", "emoji" to "Emoji", "num_row" to "Number row", "adjust" to "Adjust position and size", "theme" to "Change theme",
            "hints" to "Key hints", "undo" to "Undo", "incog" to "Pause clipboard", "settings" to "Settings",
            "one_hand" to "One-handed keyboard", "float" to "Floating keyboard", "game" to "Game mode for this app"
        )
    }
}

/**
 * How many characters a backspace drag of [px] selects: one per [step] at first, then faster, so a long line needs
 * one short swipe. A finger resting between two letters keeps [current] instead of flickering.
 */
internal fun dragCount(px: Float, step: Float, current: Int): Int {
    val steps = (px / step).coerceAtLeast(0f)
    val exact = if (steps <= 8f) steps else 8f + (steps - 8f) * 2.2f
    return if (exact < current && exact > current - 0.35f) current else exact.toInt()
}

/** The language a slide of [dx] from [start] reaches, one per [step]; it stops at either end. */
internal fun railIndex(start: Int, dx: Float, step: Float, size: Int): Int = (start + (dx / step).roundToInt()).coerceIn(0, size - 1)
