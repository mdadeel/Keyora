package com.keyora.ime.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.animation.PathInterpolator
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import com.keyora.ime.data.WordLists
import com.keyora.ime.features.GlideDecoder
import com.keyora.ime.features.Languages
import com.keyora.ime.features.Letters
import com.keyora.ime.theme.KeyoraPrefs
import com.keyora.ime.theme.KeyoraTheme
import com.keyora.ime.theme.KeyoraThemes
import com.keyora.ime.ui.KeyboardState.Companion.NUMPAD
import kotlin.math.abs
import kotlin.math.roundToInt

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

    private val state = KeyboardState(context, prefs, preview, sample)
    private val brush = Brush(context)
    private val layout = KeyLayout(state, brush)
    private val popups = KeyPopups(state, brush)
    private val painter = KeyPainter(state, layout, brush, popups)

    private var theme by state::theme
    private var shiftState by state::shiftState
    private var symPage by state::symPage
    private var ctrlActive by state::ctrlActive
    private val strip get() = state.strip
    private var adjusting by state::adjusting
    private var boxDrag by state::boxDrag
    private var enterLabel by state::enterLabel
    private var commaKey by state::commaKey
    private var numeric by state::numeric
    private var latinOnly by state::latinOnly
    private var navBarInsetPx by state::navBarInsetPx
    private var stripAlpha by painter::stripAlpha
    private var fadingTrail by painter::fadingTrail
    private var trailFadeAt by painter::trailFadeAt
    private var lastBubbleCell by painter::lastBubbleCell
    private var lastBubbleAt by painter::lastBubbleAt
    private val releases get() = painter.releases
    private val density get() = state.density
    private val floating get() = state.floating
    private val maxLiftDp get() = state.maxLiftDp
    private val stripH get() = state.stripH
    private val rowGap get() = state.rowGap
    private val keyHeightDp get() = state.keyHeightDp
    private val tallestKeyDp get() = state.tallestKeyDp
    private val keyRows get() = state.keyRows
    private val splitNow get() = state.splitNow
    private val banglaKeys get() = state.banglaKeys
    private val keys get() = layout.keys
    private val stripKeys get() = layout.stripKeys
    private val adjustKeys get() = layout.adjustKeys
    private val floatKeys get() = layout.floatKeys
    private fun dp(v: Float) = state.dp(v)
    private var barPeek
        get() = state.barPeek
        set(v) {
            if (state.barPeek == v) return
            state.barPeek = v
            requestLayout()
            rebuild()
        }
    /** Space kept free below the last row for the system gesture bar. */
    val bottomClearPx: Int get() = state.bottomClearPx

    /** The finger carrying a toolbar icon over the open editor; -1 when none is. */
    private var barFinger = -1

    /** What this view sits in; it moves and sizes the keyboard while floating. */
    var frame: KeyboardFrame? = null

    // Screen coordinates stay put while the keyboard window itself grows and shrinks under the finger
    private fun rawX(event: MotionEvent, index: Int): Float =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) event.getRawX(index)
        else event.getX(index) + (event.rawX - event.getX(0))
    private fun rawY(event: MotionEvent, index: Int): Float =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) event.getRawY(index)
        else event.getY(index) + (event.rawY - event.getY(0))

    private var stripAnimator: ValueAnimator? = null
    private val toFinish = ArrayList<Touch>(4)

    private var memoryReleased = false

    fun setVoiceLevel(level: Float) {
        painter.voiceLevel += (level - painter.voiceLevel) * 0.4f
        invalidate()
    }

    private fun canGlide(cell: KeyCell) = prefs.glideTyping && !prefs.bangla && state.language?.glides != false && symPage == 0 && cell.action == KeyAction.CHAR &&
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
        painter.restyle()
        rebuild()
        requestLayout()
    }

    /** Called when a new text field gets focus. */
    fun startField(enterLabel: String, commaKey: String, numeric: Boolean, latinOnly: Boolean) {
        state.enterLabel = enterLabel
        state.commaKey = commaKey
        state.numeric = numeric
        state.latinOnly = latinOnly
        symPage = if (numeric) NUMPAD else 0
        shiftState = 0
        shiftByHand = false
        ctrlActive = false
        adjusting = false
        cancelTouches()
        refreshAppearance()
    }

    /** What [setAutoShift] last asked for, and whether the user has changed shift since. */
    private var autoShift = false
    private var shiftByHand = false

    /** Turns shift on or off for the next letter. Caps lock always wins, and so does the user until the text changes. */
    fun setAutoShift(on: Boolean) {
        if (on == autoShift && shiftByHand) return
        autoShift = on
        shiftByHand = false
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
        boxDrag = null
        rebuild()
        requestLayout()
    }

    private fun adjust(step: String) {
        when (step) {
            "side" -> prefs.layoutMode = if (prefs.oneHand == 1) KeyoraPrefs.RIGHT else KeyoraPrefs.LEFT
            in KeyoraPrefs.LAYOUTS -> prefs.layoutMode = step
            "dock" -> prefs.layoutMode = KeyoraPrefs.FULL
            "num_row" -> prefs.showNumberRow = !prefs.showNumberRow
            "bar" -> { prefs.barMode = (prefs.barMode + 1) % 3; barPeek = false }
            "gap" -> return // only says how wide it is
            "gap_less", "gap_more" -> prefs.keyGapDp = (prefs.keyGapDp + if (step == "gap_more") 1f else -1f).coerceIn(KeyoraPrefs.MIN_KEY_GAP_DP, KeyoraPrefs.MAX_KEY_GAP_DP)
            "space" -> prefs.splitSpace = !prefs.splitSpace
            "adjust" -> return startAdjust()
            "alpha" -> prefs.floatAlpha = if (prefs.floatAlpha <= 0.45f) 1f else prefs.floatAlpha - 0.15f
            // By finger these are drags; TalkBack taps them, going round from the largest to the smallest
            "move" -> if (floating) { prefs.floatX = if (prefs.floatX < 0.5f) 1f else 0f } else prefs.bottomLiftDp = if (prefs.bottomLiftDp >= maxLiftDp) 0f else prefs.bottomLiftDp + 16f
            "grab$PULL_LEFT", "grab$PULL_RIGHT" -> when {
                floating -> prefs.floatWidthDp = if (prefs.floatWidthDp >= KeyoraPrefs.MAX_FLOAT_DP || width >= (frame?.maxWidth ?: 0)) KeyoraPrefs.MIN_FLOAT_DP else width / density + 40f
                prefs.oneHand != 0 -> prefs.layoutMode = KeyoraPrefs.FULL
                else -> prefs.layoutMode = if (step == "grab$PULL_LEFT") KeyoraPrefs.RIGHT else KeyoraPrefs.LEFT
            }
            "grab$PULL_GAP_LEFT", "grab$PULL_GAP_RIGHT" -> prefs.splitGap = if (prefs.splitGap >= KeyoraPrefs.MAX_SPLIT_GAP) 0f else prefs.splitGap + 0.05f
            "reset" -> prefs.resetSize()
            "done" -> adjusting = false
            else -> prefs.keyHeightDp = if (keyHeightDp >= minOf(tallestKeyDp, KeyoraPrefs.MAX_KEY_HEIGHT_DP)) KeyoraPrefs.MIN_KEY_HEIGHT_DP else keyHeightDp + 4f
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
        state.strip = next
        state.wordsFrom = 0
        // A hidden toolbar makes room for a message, search or the microphone, and closes up again
        if (stripH != oldH) requestLayout()
        if (keysChange || keys.isEmpty() || stripH != oldH) rebuild() else {
            layout.buildStrip()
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

    /** Drops large bitmaps while the keyboard is hidden; the background reloads when the keyboard shows again. */
    fun releaseMemory() {
        painter.releaseMemory()
        memoryReleased = true
        invalidate()
    }

    fun restoreAfterMemoryTrim() {
        if (!memoryReleased) return
        memoryReleased = false
        painter.restyle()
        invalidate()
    }

    // ===== Layout =====

    private fun rebuild() {
        layout.build()
        // Pulling the keyboard's side or a handle must not go back
        if (!preview && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            fun whole(rect: RectF) = Rect().also(rect::roundOut)
            systemGestureExclusionRects = if (adjusting) listOf(Rect(0, 0, width, height))
                // A drag that starts on backspace is at the screen's edge, where it would count as the back gesture
                else keys.filter { it.action == KeyAction.BACKSPACE }.map { k -> whole(k.rect).also { it.right = width } } + floatKeys.map { whole(it.rect) }
        }
        a11y.invalidateRoot()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val keyH = dp(keyHeightDp)
        val numH = if (prefs.showNumberRow) dp(keyHeightDp - 8f) + rowGap else 0f
        val total = stripH + numH + 4 * keyH + 3 * rowGap + dp(12f) + bottomClearPx
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), total.toInt())
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) barPeek = false
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        state.width = w
        state.height = h
        painter.restyle()
        rebuild()
    }

    override fun onDraw(canvas: Canvas) {
        if (painter.draw(canvas, touches.values)) postInvalidateOnAnimation()
    }

    // ===== Touch =====

    /** The letter next to [cell] when the tap was so close to its side that the text decides better than the finger. */
    private fun meantKey(cell: KeyCell, x: Float): KeyCell {
        if (symPage != 0 || cell.action != KeyAction.CHAR || cell.value.singleOrNull()?.isLetter() != true) return cell
        val r = cell.rect
        val edge = r.width() * 0.16f
        val nearX = if (x < r.left + edge) r.left - r.width() / 2 else if (x > r.right - edge) r.right + r.width() / 2 else return cell
        val near = keys.firstOrNull { it.action == KeyAction.CHAR && it.value.singleOrNull()?.isLetter() == true && it.rect.contains(nearX, r.centerY()) } ?: return cell
        return if (listener.onBorderTap(cell.value, near.value)) near else cell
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
                val cell = layout.keyAt(event.getX(index), event.getY(index))
                boxDrag?.let { drag ->
                    // A second finger in: the distance between the two sets the key height
                    if (adjusting && drag.edges == 0 && event.pointerCount == 2) drag.pinch = pinch(event)
                    return true
                }
                val edges = cell?.takeIf { it in adjustKeys || it in floatKeys }?.let { if (it.value == "move") 0 else layout.grabbed(it) }
                // Anywhere else in the frame moves the keyboard; the buttons beside a one-handed one still tap
                if (edges != null || (adjusting && (cell == null || cell.action != KeyAction.ADJUST))) {
                    startBox(edges ?: 0, rawX(event, index), rawY(event, index))
                    return true
                }
                if (cell == null) return true
                val touch = Touch(meantKey(cell, event.getX(index)), event.getX(index))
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
                boxDrag?.let {
                    dragBox(it, event)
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
                boxDrag?.let { drag ->
                    val lifting = event.actionMasked == MotionEvent.ACTION_POINTER_UP
                    // The first finger is the one being followed; after a pinch, neither
                    if (!lifting || index == 0 || drag.pinch > 0f) endBox()
                    return true
                }
                // A quick flick can end before its last movement was reported
                touches[event.getPointerId(index)]?.let { if (it.cell.action == KeyAction.SPACE && !it.done) move(it, event.getX(index)) }
                touches.remove(event.getPointerId(index))?.let(::finish)
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
            }
            MotionEvent.ACTION_CANCEL -> cancelTouches()
        }
        invalidate()
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun pinch(event: MotionEvent) = kotlin.math.hypot(rawX(event, 0) - rawX(event, 1), rawY(event, 0) - rawY(event, 1))

    private fun startBox(edges: Int, x: Float, y: Float) {
        val hand = prefs.oneHand
        boxDrag = BoxDrag(
            edges, x, y, frame?.place() ?: RectF(),
            if (hand == 2) 1f - prefs.handWidth else 0f, if (hand == 1) prefs.handWidth else 1f,
            keyHeightDp, minOf(prefs.bottomLiftDp, maxLiftDp), prefs.splitGap, prefs.layoutMode
        )
        listener.onHaptic()
        invalidate()
    }

    private fun dragBox(drag: BoxDrag, event: MotionEvent) {
        if (drag.pinch > 0f) {
            if (event.pointerCount >= 2) pullKeyHeight(drag.keyHeight * pinch(event) / drag.pinch)
            return
        }
        val dx = rawX(event, 0) - drag.x
        val dy = rawY(event, 0) - drag.y
        fun pulls(edge: Int) = drag.edges and edge != 0
        when {
            floating && drag.edges == 0 -> {
                val f = frame ?: return
                val top = drag.place.top + dy
                f.hold(drag.place.left + dx, top)
                val docking = top > f.lowestTop + dp(48f)
                if (docking != drag.docking) {
                    drag.docking = docking
                    listener.onHaptic()
                    invalidate()
                }
            }
            floating -> {
                val f = frame ?: return
                val at = drag.place
                if (pulls(PULL_LEFT) || pulls(PULL_RIGHT)) prefs.floatWidthDp = minOf(at.width() + if (pulls(PULL_LEFT)) -dx else dx, f.maxWidth.toFloat()) / density
                if (pulls(PULL_TOP) || pulls(PULL_BOTTOM)) pullKeyHeight(drag.keyHeight + (if (pulls(PULL_TOP)) -dy else dy) / density / keyRows)
                // The opposite corner stays where it is
                f.hold(if (pulls(PULL_LEFT)) at.right else at.left, if (pulls(PULL_TOP)) at.bottom else at.top, pulls(PULL_LEFT), pulls(PULL_TOP))
                requestLayout()
            }
            // The gap grows on both sides of the middle, so its edge stays under the finger at twice the share
            pulls(PULL_GAP_LEFT) || pulls(PULL_GAP_RIGHT) -> {
                prefs.splitGap = drag.gap + (if (pulls(PULL_GAP_LEFT)) -dx else dx) * 2 / width
                rebuild()
            }
            drag.edges == 0 -> {
                // Up and down the keyboard follows the finger; side to side it docks to a hand
                pullLift(drag.lift - dy / density)
                dockTo(if (drag.mode == KeyoraPrefs.SPLIT || abs(dx) < width * 0.15f) drag.mode else if (dx > 0) KeyoraPrefs.RIGHT else KeyoraPrefs.LEFT)
            }
            else -> {
                if (!splitNow && (pulls(PULL_LEFT) || pulls(PULL_RIGHT))) {
                    val (mode, share) = dockedLayout(
                        (drag.left + if (pulls(PULL_LEFT)) dx / width else 0f).coerceIn(0f, 1f),
                        (drag.right + if (pulls(PULL_RIGHT)) dx / width else 0f).coerceIn(0f, 1f), prefs.minHandWidth
                    )
                    dockTo(mode)
                    if (mode != KeyoraPrefs.FULL) prefs.handWidth = share
                    rebuild()
                }
                if (pulls(PULL_TOP)) pullKeyHeight(drag.keyHeight - dy / density / keyRows)
                if (pulls(PULL_BOTTOM)) {
                    // The top edge stays, so lifting the bottom one takes from the keys
                    val room = (drag.keyHeight - KeyoraPrefs.MIN_KEY_HEIGHT_DP).coerceAtLeast(0f) * keyRows
                    val lift = (drag.lift - dy / density).coerceIn(0f, minOf(maxLiftDp, drag.lift + room))
                    pullLift(lift)
                    pullKeyHeight(drag.keyHeight - (lift - drag.lift) / keyRows)
                }
            }
        }
        invalidate()
    }

    private fun endBox() {
        val drag = boxDrag ?: return
        boxDrag = null
        frame?.release()
        if (drag.docking) prefs.layoutMode = KeyoraPrefs.FULL
        listener.onAppearanceChanged()
    }

    private fun dockTo(mode: String) {
        if (mode == prefs.layoutMode) return
        prefs.layoutMode = mode
        listener.onHaptic()
        rebuild()
    }

    /** These two set a size while a finger is still down; it arrives through [onSizeChanged]. */
    private fun pullKeyHeight(height: Float) {
        val h = height.coerceIn(KeyoraPrefs.MIN_KEY_HEIGHT_DP, maxOf(minOf(tallestKeyDp, KeyoraPrefs.MAX_KEY_HEIGHT_DP), KeyoraPrefs.MIN_KEY_HEIGHT_DP))
        if (abs(h - prefs.keyHeightDp) < 0.25f) return
        prefs.keyHeightDp = h
        requestLayout()
    }

    private fun pullLift(lift: Float) {
        val l = lift.coerceIn(0f, maxLiftDp)
        if (abs(l - prefs.bottomLiftDp) < 0.5f) return
        prefs.bottomLiftDp = l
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
                val moved = popups.holdDirection(touch.cell) * (x - touch.downX) / dp(KeyPopups.HOLD_CELL_DP)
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
        val hadHold = touches.values.any { !it.hold.isNullOrEmpty() }
        // The system took the touch away mid-drag: put the cursor back, delete nothing
        if (touches.values.any { it.dragging && !it.done && it.cell.action == KeyAction.BACKSPACE }) {
            listener.onSelectBack(0)
            listener.onSelectBackDone()
        }
        touches.clear()
        endBox()
        if (hadHold) a11y.invalidateRoot()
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
        val task = object : Runnable {
            override fun run() {
                count++
                val (words, wait) = backspaceRepeat(count, speed)
                if (words) listener.onDeleteWord() else listener.onBackspace()
                if (count % 3 == 0) listener.onHaptic()
                handler.postDelayed(this, wait)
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
        if (layout.isTool(touch.cell)) {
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
        val options = layout.holdOptions(touch.cell)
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

    private fun stopHold() {
        pendingHold?.let(handler::removeCallbacks)
        pendingHold = null
    }

    private fun commitChar(text: String) {
        shiftByHand = false
        // Drop one-shot shift first without wiping release-spring rects on Latin letters
        if (shiftState == 1) {
            shiftState = 0
            if (symPage == 0 && !state.twoLayers) dropShiftInPlace() else rebuild()
        }
        listener.onCommitText(text)
    }

    /** Updates letter labels in place so release spring animations survive the first capitalized letter. */
    private fun dropShiftInPlace() {
        for (i in keys.indices) {
            val c = keys[i]
            if (c.action == KeyAction.CHAR && c.value.any { it.isUpperCase() }) {
                val lower = Letters.lower(c.value)
                keys[i] = layout.hinted(KeyCell(c.rect, lower, c.action, lower, c.isFn, hint = c.hint, shortcut = c.shortcut, spoken = lower))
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
                    shiftByHand = true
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
            KeyAction.SHOW_BAR -> barPeek = true
            KeyAction.SMART_TOOL -> smartTool(cell.value)
            KeyAction.CALC -> listener.onInsertCalc(cell.value)
            KeyAction.SUG -> listener.onApplySuggestion(cell.value, (strip as? Strip.Suggestions)?.replaceLength ?: 0)
            KeyAction.MORE_WORDS -> {
                state.wordsFrom = cell.value.toInt()
                rebuild()
            }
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
        private val holdBounds = RectF()
        private fun cells() = layout.all
        private fun activeHold(): Pair<Touch, List<HoldOption>>? =
            touches.values.firstOrNull { !it.hold.isNullOrEmpty() }?.let { it to it.hold!! }

        override fun getVirtualViewAt(x: Float, y: Float): Int {
            activeHold()?.let { (touch, options) ->
                for (i in options.indices) {
                    popups.holdOptionRect(touch.cell, options.size, i, holdBounds)
                    if (holdBounds.contains(x, y)) return HOLD_ID_BASE + i
                }
            }
            return layout.keyAt(x, y)?.let { cells().indexOf(it) }?.takeIf { it >= 0 } ?: HOST_ID
        }

        override fun getVisibleVirtualViews(ids: MutableList<Int>) {
            ids += cells().indices
            activeHold()?.let { (_, options) ->
                for (i in options.indices) ids += HOLD_ID_BASE + i
            }
        }

        override fun onPopulateEventForVirtualView(id: Int, event: AccessibilityEvent) {
            if (id >= HOLD_ID_BASE) {
                val option = activeHold()?.second?.getOrNull(id - HOLD_ID_BASE)
                event.contentDescription = option?.let { spokenHoldOption(it.label, it.shortcut) }.orEmpty()
                return
            }
            event.contentDescription = cells().getOrNull(id)?.spoken.orEmpty()
        }

        @Suppress("DEPRECATION") // ExploreByTouchHelper still needs parent bounds
        override fun onPopulateNodeForVirtualView(id: Int, node: AccessibilityNodeInfoCompat) {
            if (id >= HOLD_ID_BASE) {
                val active = activeHold()
                val index = id - HOLD_ID_BASE
                val option = active?.second?.getOrNull(index)
                node.contentDescription = option?.let { spokenHoldOption(it.label, it.shortcut) } ?: "Option"
                node.className = "android.widget.Button"
                node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
                if (active != null && option != null) {
                    popups.holdOptionRect(active.first.cell, active.second.size, index, holdBounds)
                    node.setBoundsInParent(Rect().also { holdBounds.roundOut(it) })
                } else {
                    node.setBoundsInParent(Rect(0, 0, 1, 1))
                }
                return
            }
            val cell = cells().getOrNull(id)
            node.contentDescription = cell?.spoken?.ifEmpty { "Key" } ?: "Key"
            node.className = "android.widget.Button"
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
            if (cell != null && (layout.isTool(cell) || cell.action == KeyAction.MODE_SWITCH || layout.holdOptions(cell).isNotEmpty())) {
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
            if (id >= HOLD_ID_BASE) {
                if (action != AccessibilityNodeInfoCompat.ACTION_CLICK) return false
                val option = activeHold()?.second?.getOrNull(id - HOLD_ID_BASE) ?: return false
                touches.clear()
                invalidateRoot()
                if (option.shortcut != null) listener.onShortcut(option.shortcut) else option.text?.let(::commitChar)
                ctrlActive = false
                listener.onHaptic()
                invalidate()
                return true
            }
            val cell = cells().getOrNull(id) ?: return false
            return when (action) {
                AccessibilityNodeInfoCompat.ACTION_CLICK -> {
                    tap(cell)
                    true
                }
                AccessibilityNodeInfoCompat.ACTION_LONG_CLICK -> {
                    if (layout.isTool(cell)) {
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
                        val options = layout.holdOptions(cell)
                        if (options.isEmpty()) return false
                        val touch = Touch(cell, cell.rect.centerX()).apply {
                            hold = options
                            holdAt = SystemClock.uptimeMillis()
                        }
                        touches[0] = touch
                        listener.onHaptic()
                        invalidateRoot()
                        sendEventForVirtualView(HOLD_ID_BASE, AccessibilityEvent.TYPE_VIEW_FOCUSED)
                        invalidate()
                        true
                    }
                }
                else -> false
            }
        }
    }

    private companion object {
        const val HOLD_ID_BASE = 10_000
        /** Fast start, long soft landing. */
        val EMPHASIZED = PathInterpolator(0.2f, 0f, 0f, 1f)
        const val CURSOR_START_DP = 20f
        /** Finger travel from one language to the next. */
        const val RAIL_STEP_DP = 48f
        /** Holding the space bar or a toolbar icon; long enough that a slow tap still counts as one. */
        const val HOLD_MS = 450L

    }
}

/** Whether delete, held for [count] steps, takes whole words by now, and the wait before its next step. */
internal fun backspaceRepeat(count: Int, speed: Int): Pair<Boolean, Long> =
    // Whole words once it is clear the user wants a lot gone
    if (count > intArrayOf(30, 22, 14)[speed]) true to longArrayOf(220L, 140L, 90L)[speed] else false to longArrayOf(90L, 55L, 32L)[speed]

/** Accessible name for an option inside a long-press popup menu. */
internal fun spokenHoldOption(label: String, shortcut: String?): String = when (shortcut) {
    "cut" -> "Cut"
    "copy" -> "Copy"
    "paste" -> "Paste"
    "undo" -> "Undo"
    "selectall" -> "Select all"
    null -> label
    else -> KeyTables.TOOL_NAMES[shortcut] ?: label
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
