package com.keyora.ime.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import com.keyora.ime.theme.KeyoraPrefs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Where the toolbar's icons sit: the first in the left corner, the last in the right corner, and the rest together in
 * the centre, always [gap] apart however many there are (closer only if they would not fit). [together] puts them all
 * next to each other from the left, for wide screens.
 * Shared by the keyboard and the Tools panel, so an icon never jumps when one opens over the other.
 */
internal fun barCentres(count: Int, width: Float, edge: Float, gap: Float, together: Boolean = false): List<Float> {
    if (count < 2) return List(count) { edge }
    val step = minOf(gap, (width - edge * 2) / (count - 1))
    if (together) return List(count) { edge + it * minOf(edge * 2, step) }
    return List(count) {
        when (it) {
            0 -> edge
            count - 1 -> width - edge
            else -> width / 2 + (it - (count - 1) / 2f) * step
        }
    }
}

/** The slot under [x] in a row of [count] slots, [step] wide, starting at [left]. */
internal fun barSlot(x: Float, left: Float, step: Float, count: Int): Int = ((x - left) / step).toInt().coerceIn(0, count - 1)

/**
 * Every tool, under the toolbar itself. Holding any icon lifts it: drop it on the bar to add or move it, or below to
 * take it off. The finger is followed here rather than with Android's drag and drop, so the hold that opens the
 * editor and the drag are one movement, even when it starts on the keyboard.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class ToolsPanel(
    private val kit: PanelKit,
    private val prefs: KeyoraPrefs,
    private val actions: DrawerActions,
    private var w: Int,
    private var h: Int,
    private var page: Int,
    /** Opened by holding an icon on the keyboard: Done goes back there. */
    private var editing: Boolean,
    private val run: (String) -> Unit
) : FrameLayout(kit.context) {

    private class Drag(val id: String, val before: List<String>, var x: Float, var y: Float) {
        val at = android.os.SystemClock.uptimeMillis()
        /** Where it would land on the bar; null means off the bar. */
        var slot: Int? = null
    }

    private val theme = kit.theme
    private val density = resources.displayMetrics.density
    private fun dp(v: Int) = kit.dp(v)
    private fun dpF(v: Float) = v * density

    private val fromKeyboard = editing
    private var bar = prefs.smartbarPinned
    private var drag: Drag? = null
    private val chips = LinkedHashMap<String, View>()
    private val tiles = HashMap<String, View>()
    private val centres = HashMap<String, Float>()
    private var body: View? = null
    private var hint: View? = null
    private var scroller: ScrollView? = null
    val currentPage get() = page

    private var pressed: String? = null
    private var downX = 0f
    private var downY = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val lift = Runnable { pressed?.let { beginDrag(it, downX, downY) } }
    private val clearHint = Runnable { showHint() }

    /** Half the width of the outline around the bar, gliding as icons come and go. */
    private var half = 0f
    private var outlineAnimator: ValueAnimator? = null
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dpF(2f); color = theme.accentText }
    private val iconStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        setWillNotDraw(false)
        // The keyboard's own strip never mirrors, so neither does this one
        layoutDirection = LAYOUT_DIRECTION_LTR
        // Icons start where the keyboard had them
        bar.zip(barCentres(bar.size, w.toFloat(), dpF(EDGE), dpF(GAP), prefs.barMode != 0)).toMap(centres)
        render(animate = editing)
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        // Turning the number row on makes the panel taller
        if (width != w || height != h) {
            w = width
            h = height
            post { if (isAttachedToWindow) render(animate = false) }
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(lift)
        removeCallbacks(clearHint)
        outlineAnimator?.cancel()
        super.onDetachedFromWindow()
    }

    private fun name(id: String) = if (id == "tools") "Tools" else KeyoraIcons.PINNABLE_TOOLS.first { it.id == id }.label

    // ===== Building =====

    private fun render(animate: Boolean) {
        val scrolled = scroller?.scrollY ?: 0
        removeAllViews()
        scroller = null
        hint = null
        renderBar(animate)
        tiles.clear()
        body = if (editing) editGrid(scrolled) else pages()
        if (editing) showHint()
        invalidate()
    }

    private fun renderBar(animate: Boolean) {
        chips.values.forEach(::removeView)
        chips.clear()
        findViewWithTag<View>("done")?.let(::removeView)
        bar.filter { it != drag?.id }.forEach { id -> addChip(id) }
        if (editing) addView(kit.icon("done", "Done") { finishEditing() }.apply {
            tag = "done"
            background = InsetDrawable(kit.pressable(theme.keyBg, 99), dp(5), dp(6), dp(5), dp(6))
        }, LayoutParams(dp(46), dp(BAR)).apply { leftMargin = dp(3) })
        placeBar(animate)
    }

    private fun addChip(id: String) {
        val on = !editing && isOn(id)
        val chip = FrameLayout(context).apply {
            background = when {
                editing -> InsetDrawable(kit.pressable(theme.keyBg, 99), dp(3), dp(9), dp(3), dp(9))
                on -> InsetDrawable(kit.pressable(theme.accent, 11), dp(8), dp(7), dp(8), dp(5))
                else -> InsetDrawable(kit.pressable(0, 11), dp(8), dp(7), dp(8), dp(5))
            }
            setPadding(0, 0, 0, 0)
            val icon = if (id == "tools" && !editing) "close" else id
            addView(KeyoraIcons.ToolIconView(context, icon, if (on) theme.accentFg else theme.keyText), LayoutParams(dp(21), dp(21), Gravity.CENTER))
            contentDescription = when {
                editing && id == "tools" -> "Tools, always on the bar"
                editing -> "${name(id)}, tap to take off the bar"
                id == "tools" -> "Back to keyboard"
                else -> name(id)
            }
            isSelected = on
            setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) pressed = id; false }
            setOnClickListener {
                when {
                    editing && id == "tools" -> showHint("Tools always stays on the bar")
                    editing -> remove(id)
                    id == "tools" -> actions.onClose()
                    else -> run(id)
                }
            }
        }
        if (editing) {
            // The same reordering without dragging, for TalkBack
            ViewCompat.addAccessibilityAction(chip, "Move left") { _, _ -> move(id, -1) }
            ViewCompat.addAccessibilityAction(chip, "Move right") { _, _ -> move(id, 1) }
        }
        chips[id] = chip
        addView(chip, LayoutParams(chipWidth(), dp(BAR)))
        centres[id]?.let { chip.translationX = it - chipWidth() / 2f }
    }

    private fun isOn(id: String) = when (id) {
        "num_row" -> prefs.showNumberRow
        "hints" -> prefs.showShortcutHints
        "incog" -> prefs.incognito
        "avro" -> prefs.bangla
        else -> prefs.toolOn(id)
    }

    private fun step() = minOf(dpF(58f), (w - dpF(DONE_ROOM + 16f)) / (KeyoraPrefs.MAX_SMARTBAR_PINNED + 1))
    private fun chipWidth() = if (editing) step().toInt() else dp(52)
    private fun editMiddle() = (dpF(DONE_ROOM) + w - dpF(8f)) / 2f

    /** Moves every icon to its place, leaving a gap where the lifted one would land. */
    private fun placeBar(animate: Boolean) {
        val slot = drag?.slot
        val ids = chips.keys.toList()
        val count = ids.size + if (slot != null) 1 else 0
        val places = if (editing) List(count) { editMiddle() + (it - (count - 1) / 2f) * step() } else barCentres(count, w.toFloat(), dpF(EDGE), dpF(GAP), prefs.barMode != 0)
        ids.forEachIndexed { i, id ->
            val x = places[if (slot != null && i >= slot) i + 1 else i]
            centres[id] = x
            val chip = chips.getValue(id)
            val to = x - chipWidth() / 2f
            chip.animate().cancel()
            if (animate) chip.animate().translationX(to).translationY(0f).setDuration(MOVE_MS).setInterpolator(GLIDE).start() else {
                chip.translationX = to
                chip.translationY = 0f
            }
        }
        val target = if (editing) count * step() / 2f + dpF(5f) else 0f
        outlineAnimator?.cancel()
        if (!animate) {
            half = target
            invalidate()
        } else outlineAnimator = ValueAnimator.ofFloat(half, target).apply {
            duration = MOVE_MS
            interpolator = GLIDE
            addUpdateListener { half = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private fun offBar() = KeyoraIcons.PINNABLE_TOOLS.map { it.id }.filter { it !in bar }
    private fun columns() = if (w >= dp(600)) 4 else 2

    private fun tile(id: String, label: String, icon: String = id, onTap: () -> Unit): View {
        val on = !editing && isOn(id)
        val ink = if (on) theme.accentFg else theme.keyText
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = kit.pressable(if (on) theme.accent else theme.keyBg, 99)
            setPadding(dp(16), 0, dp(12), 0)
            contentDescription = if (editing && id != "reset") "$label, tap to add to the bar" else label
            isSelected = on
            addView(KeyoraIcons.ToolIconView(context, icon, ink), LinearLayout.LayoutParams(dp(22), dp(22)).apply { rightMargin = dp(12) })
            addView(kit.text(label, 13.5f, ink).apply { maxLines = 1 }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (id in OPENS) addView(KeyoraIcons.ToolIconView(context, "next", ink), LinearLayout.LayoutParams(dp(14), dp(14)))
            if (id != "reset") {
                setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) pressed = id; false }
                tiles[id] = this
            }
            setOnClickListener { onTap() }
        }
    }

    private fun rows(views: List<View>, height: Int) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        views.chunked(columns()).forEach { row ->
            addView(LinearLayout(context).apply {
                repeat(columns()) { i ->
                    addView(row.getOrNull(i) ?: View(context), LinearLayout.LayoutParams(0, height, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
                }
            })
        }
    }

    /** Swiped sideways, a page at a time, with the pencil that starts editing. */
    private fun pages(): View {
        val room = h - dp(BAR) - dp(FOOTER)
        val rows = (room / dp(50)).coerceAtLeast(1)
        val tileH = (room / rows - dp(8)).coerceAtMost(dp(46))
        val pages = offBar().map { id -> tile(id, name(id)) { run(id) } }.chunked(rows * columns())
        page = page.coerceIn(0, maxOf(0, pages.lastIndex))
        val dots = LinearLayout(context).apply { gravity = Gravity.CENTER }
        fun showDots() = repeat(dots.childCount) { dots.getChildAt(it).alpha = if (it == page) 1f else 0.35f }
        val pager = Pager(context, w, { page }) {
            page = it
            showDots()
        }.apply {
            addView(LinearLayout(context).apply {
                pages.forEach { addView(rows(it, tileH).apply { setPadding(dp(12), 0, dp(12), 0) }, LinearLayout.LayoutParams(w, room)) }
            })
        }
        addView(pager, LayoutParams(w, room).apply { topMargin = dp(BAR) })
        if (pages.size > 1) repeat(pages.size) {
            dots.addView(View(context).apply { background = kit.shape(theme.keyText, 99) }, LinearLayout.LayoutParams(dp(6), dp(6)).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        showDots()
        addView(dots, LayoutParams(LayoutParams.MATCH_PARENT, dp(FOOTER)).apply { topMargin = dp(BAR) + room })
        addView(KeyoraIcons.ToolIconView(context, "pencil", theme.keyText).apply {
            contentDescription = "Customize the bar"
            background = InsetDrawable(kit.pressable(theme.bg, 99, theme.keySub), 0, dp(7), 0, dp(7))
            setPadding(0, 0, 0, 0)
            setOnClickListener {
                editing = true
                render(animate = true)
            }
        }, LayoutParams(dp(68), dp(FOOTER)).apply { topMargin = dp(BAR) + room; leftMargin = w - dp(84) })
        return pager
    }

    /** Everything not on the bar, scrolling under the hint. */
    private fun editGrid(scrolled: Int): View {
        val views = offBar().map { id -> tile(id, name(id)) { add(id) } } + tile("reset", "Reset") { change(KeyoraPrefs.DEFAULT_SMARTBAR_PINNED, "Bar reset") }
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(dp(14), dp(8), dp(14), dp(8))
            addView(rows(views, dp(44)))
            post { scrollY = scrolled }
        }
        scroller = scroll
        addView(scroll, 0, LayoutParams(LayoutParams.MATCH_PARENT, h - gridTop()).apply { topMargin = gridTop() })
        return scroll
    }

    private fun gridTop() = dp(BAR) + dp(HINT)

    private fun showHint(message: String? = null, undo: List<String>? = null) {
        removeCallbacks(clearHint)
        hint?.let(::removeView)
        if (!editing) return
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            addView(kit.text(message ?: "Hold and drag to customize", 13f).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE })
            if (undo != null) addView(kit.button("Undo", 13f) { change(undo) }.apply {
                setTextColor(theme.accentText)
                background = kit.pressable(0, 99)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT).apply { leftMargin = dp(4) })
        }
        hint = row
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, dp(HINT)).apply { topMargin = dp(BAR) })
        if (message != null) postDelayed(clearHint, UNDO_MS)
    }

    // ===== Changing the bar =====

    /** Saves [to] and draws it. With a [message], the bar as it was is offered back for a few seconds. */
    private fun change(to: List<String>, message: String? = null) {
        val before = drag?.before ?: bar
        drag = null
        bar = to
        if (to != before) {
            prefs.smartbarPinned = to
            actions.onAppearanceChanged()
        }
        render(animate = true)
        if (message != null && to != before) showHint(message, before)
    }

    private fun add(id: String) {
        val to = KeyoraPrefs.placeSmartbar(bar, id, bar.size) ?: return showHint(FULL)
        change(to)
    }

    private fun remove(id: String) = change(bar - id, "${name(id)} removed")

    private fun move(id: String, by: Int): Boolean {
        val to = bar.indexOf(id) + by
        if (to !in bar.indices) return false
        change(KeyoraPrefs.placeSmartbar(bar, id, to) ?: return false)
        return true
    }

    private fun finishEditing() {
        if (fromKeyboard) return actions.onClose()
        editing = false
        render(animate = true)
    }

    // ===== Dragging =====

    /** Lifts [id] off the bar or out of the grid. [x] and [y] are in this panel, which starts where the keyboard does. */
    fun beginDrag(id: String, x: Float, y: Float) {
        if (drag != null) return
        if (!editing) {
            editing = true
            render(animate = true)
        }
        drag = Drag(id, bar, x, y)
        actions.onHaptic()
        chips.remove(id)?.let(::removeView)
        tiles[id]?.alpha = 0.3f
        dragTo(x, y)
        placeBar(animate = true)
    }

    fun dragTo(x: Float, y: Float) {
        val d = drag ?: return
        d.x = x
        d.y = y
        val slots = chips.size + 1
        val full = d.id != "tools" && chips.size > KeyoraPrefs.MAX_SMARTBAR_PINNED
        val slot = when {
            y < dpF(BAR + HINT / 2f) && !full -> barSlot(x, editMiddle() - slots * step() / 2f, step(), slots)
            // Tools can go anywhere on the bar but never off it
            d.id == "tools" -> d.slot ?: d.before.indexOf("tools")
            else -> null
        }
        if (slot != d.slot) {
            d.slot = slot
            if (slot != null) actions.onHaptic()
            placeBar(animate = true)
        }
        invalidate()
    }

    fun endDrag(cancelled: Boolean = false) {
        val d = drag ?: return
        val rest = d.before - d.id
        val slot = d.slot
        val overBar = d.y < dpF(BAR + HINT / 2f)
        when {
            cancelled -> change(d.before)
            slot != null -> {
                change(rest.toMutableList().apply { add(slot, d.id) })
                // It settles from the finger into its place
                chips[d.id]?.let {
                    it.animate().cancel()
                    it.translationX = d.x - chipWidth() / 2f
                    it.translationY = maxOf(0f, d.y - dpF(BAR / 2f))
                    it.animate().translationX(centres.getValue(d.id) - chipWidth() / 2f).translationY(0f).setDuration(MOVE_MS).setInterpolator(GLIDE).start()
                }
            }
            d.id in d.before -> change(rest, "${name(d.id)} removed")
            else -> {
                change(d.before)
                if (overBar) showHint(FULL)
            }
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (drag != null) {
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> dragTo(event.x, event.y)
                MotionEvent.ACTION_UP -> endDrag()
                MotionEvent.ACTION_CANCEL -> endDrag(cancelled = true)
            }
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = null
                downX = event.x
                downY = event.y
                super.dispatchTouchEvent(event)
                if (pressed != null) postDelayed(lift, HOLD_MS)
                return true
            }
            MotionEvent.ACTION_MOVE -> if (hypot(event.x - downX, event.y - downY) > slop) removeCallbacks(lift)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> removeCallbacks(lift)
        }
        return super.dispatchTouchEvent(event)
    }

    // ===== Drawing =====

    override fun onDraw(canvas: Canvas) {
        if (half <= 0f) return
        val inset = dpF(4f)
        val r = dpF(BAR / 2f) - inset
        canvas.drawRoundRect(editMiddle() - half, inset, editMiddle() + half, dpF(BAR.toFloat()) - inset, r, r, line)
        if (!editing) return
        // Open at the bottom: the list goes on below
        val top = gridTop().toFloat()
        canvas.drawRoundRect(dpF(8f), top, w - dpF(8f), h + dpF(40f), dpF(24f), dpF(24f), line)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val d = drag ?: return
        val t = ((android.os.SystemClock.uptimeMillis() - d.at) / 120f).coerceIn(0f, 1f)
        val r = dpF(20f + 8f * t)
        val x = d.x.coerceIn(r, w - r)
        val y = d.y.coerceIn(r, h - r)
        fill.color = ColorUtils.setAlphaComponent(android.graphics.Color.BLACK, 50)
        canvas.drawCircle(x, y + dpF(2f), r, fill)
        fill.color = ColorUtils.compositeColors(theme.keyActive, ColorUtils.setAlphaComponent(theme.bg, 255))
        canvas.drawCircle(x, y, r, fill)
        KeyoraIcons.drawToolIcon(canvas, d.id, x, y, dpF(9.5f), density, theme.keyText, iconStroke, fill)
        if (t < 1f) postInvalidateOnAnimation()
    }

    /** One page wide; lets go on the nearest page, or the next one after a flick. */
    private class Pager(context: android.content.Context, private val pageW: Int, private val at: () -> Int, private val onPage: (Int) -> Unit) : HorizontalScrollView(context) {
        init {
            isHorizontalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
            post { scrollTo(at() * pageW, 0) }
        }

        private fun settle(page: Int) {
            val last = (getChildAt(0).width / pageW - 1).coerceAtLeast(0)
            onPage(page.coerceIn(0, last))
            smoothScrollTo(at() * pageW, 0)
        }

        private var flung = false

        override fun fling(velocityX: Int) {
            flung = true
            settle(at() + if (velocityX > 0) 1 else -1)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            flung = false
            val handled = super.onTouchEvent(event)
            val end = event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL
            // Let go slowly: whichever page shows most
            if (end && !flung) settle((scrollX / pageW.toFloat()).roundToInt())
            return handled
        }
    }

    companion object {
        /** From the screen's edge to the middle of the first and last icon, in dp. */
        const val EDGE = 26f
        /** Between the icons in the centre, in dp. */
        const val GAP = 60f
        private const val BAR = 48
        private const val HINT = 40
        private const val FOOTER = 46
        private const val DONE_ROOM = 52f
        private const val HOLD_MS = 400L
        private const val MOVE_MS = 200L
        private const val UNDO_MS = 5000L
        private const val FULL = "The bar is full. Drag one off first"
        private val OPENS = setOf("vault", "edit_pad", "ai", "emoji", "settings")
        private val GLIDE = PathInterpolator(0.2f, 0f, 0f, 1f)
    }
}
