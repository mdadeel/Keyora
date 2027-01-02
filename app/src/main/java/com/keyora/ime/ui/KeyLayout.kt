package com.keyora.ime.ui

import android.graphics.RectF
import android.text.TextUtils
import com.keyora.ime.features.Languages
import com.keyora.ime.features.Letters
import com.keyora.ime.theme.KeyoraPrefs
import com.keyora.ime.ui.KeyTables.BANGLA_NUMBERS
import com.keyora.ime.ui.KeyTables.HOLD_CHARS
import com.keyora.ime.ui.KeyTables.LAYOUT_NAMES
import com.keyora.ime.ui.KeyTables.LETTERS
import com.keyora.ime.ui.KeyTables.NUMBERS
import com.keyora.ime.ui.KeyTables.SHORTCUTS
import com.keyora.ime.ui.KeyTables.SYMBOLS_1
import com.keyora.ime.ui.KeyTables.SYMBOLS_2
import com.keyora.ime.ui.KeyTables.TOOL_NAMES
import com.keyora.ime.ui.KeyTables.layout
import com.keyora.ime.ui.KeyboardState.Companion.FLOAT_BAR_DP
import com.keyora.ime.ui.KeyboardState.Companion.NUMPAD
import com.keyora.ime.ui.KeyboardState.Companion.SPLIT_MIN_DP
import kotlin.math.max
import kotlin.math.roundToInt

/** The sides of the resize frame a handle pulls, added together at a corner. */
internal const val PULL_LEFT = 1
internal const val PULL_TOP = 2
internal const val PULL_RIGHT = 4
internal const val PULL_BOTTOM = 8
internal const val PULL_GAP_LEFT = 16
internal const val PULL_GAP_RIGHT = 32

private val ARABIC_MARKS = mapOf("?" to "؟", "," to "،", ";" to "؛")

/** Where every key and button is, for the [state] the keyboard is in. */
internal class KeyLayout(private val state: KeyboardState, brush: Brush) {
    private val shiftState get() = state.shiftState
    private val symPage get() = state.symPage
    private val strip get() = state.strip
    private val adjusting get() = state.adjusting
    private val enterLabel get() = state.enterLabel
    private val commaKey get() = state.commaKey
    private val numeric get() = state.numeric
    private val prefs get() = state.prefs
    private val sample get() = state.sample
    private val context get() = state.context
    private val width get() = state.width
    private val height get() = state.height
    private val floating get() = state.floating
    private val bottomClearPx get() = state.bottomClearPx
    private val stripShown get() = state.stripShown
    private val stripH get() = state.stripH
    private val rowGap get() = state.rowGap
    private val keyHeightDp get() = state.keyHeightDp
    private val keyGap get() = state.keyGap
    private val padX get() = state.padX
    private val banglaKeys get() = state.banglaKeys
    private val avroKeys get() = state.avroKeys
    private val digits get() = state.digits
    private val language get() = state.language
    private val script get() = state.script
    private val languageName get() = state.languageName
    private val splitNow get() = state.splitNow
    private fun dp(v: Float) = state.dp(v)
    private val textPaint = brush.textPaint
    private val labelFont = brush.labelFont

    val keys = mutableListOf<KeyCell>()
    val stripKeys = mutableListOf<KeyCell>()
    /** The buttons and handles over the keys while adjusting. */
    val adjustKeys = mutableListOf<KeyCell>()
    /** The bar under a floating keyboard: dock, adjust, drag and resize. */
    val floatKeys = mutableListOf<KeyCell>()
    val keyRects = ArrayList<RectF>()
    /** Per letter key: the top corner left for a sticker, 1 right, -1 left, 0 neither. */
    val freeCorners = ArrayList<Int>()
    /** The plate some themes set their keys in. */
    val board = RectF()
    /** The letter rows on screen now, plain or shifted. */
    var letterRows: List<List<String>> = LETTERS

    /** Everything on the screen, in the order a screen reader meets it. */
    val all get() = stripKeys + adjustKeys + keys + floatKeys

    /** Lays out the whole keyboard. */
    fun build() {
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
        if (!board.isEmpty) {
            board.inset(-dp(4.5f), -dp(5.5f))
            board.left = maxOf(dp(1.5f), board.left)
            board.right = minOf(width - dp(1.5f), board.right)
            board.bottom = minOf(height - dp(1.5f), board.bottom)
        }
    }

    /** Lays out just the strip, when nothing else changed. */
    fun buildStrip() {
        stripKeys.clear()
        layoutStrip(width.toFloat())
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
        val kx = if (hand == 2) padX + fullW - usableW else padX
        // Beside narrow keys sideways there is far more room than the buttons need
        val sideW = (fullW - usableW - keyGap).let { if (it < dp(96f)) it else dp(72f) }
        val keyH = dp(keyHeightDp)
        var y = stripH + dp(5f)
        val keysTop = y
        fun sideButtons() {
            if (hand == 0) return
            val sx = if (hand == 2) kx - keyGap - sideW else kx + usableW + keyGap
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
            1 -> listOf(digits) + SYMBOLS_1.drop(1).map { r -> if (banglaKeys || avroKeys) r.map { if (it == "$") "৳" else it } else if (script?.arabic == true) r.map { ARABIC_MARKS[it] ?: it } else r }
            2 -> SYMBOLS_2
            else -> state.layoutName.let { if (it == "qwerty") LETTERS else layout(context, it).run { if (shiftState > 0) second else first } }
        }
        if (symPage == 0) letterRows = rows
        row(rows[0], kx, usableW, keyH)
        y += keyH + rowGap
        // Only a 9-key row is inset, like the letters' middle row
        val inset = if (rows[1].size < rows[0].size) usableW * 0.05f else 0f
        row(rows[1], kx + inset, usableW - inset * 2, keyH)
        y += keyH + rowGap

        // Ten letters between shift and delete need the room
        val fnW = usableW * if (rows[2].size > 8) 0.105f else 0.132f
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
        bottom(modeW) { KeyCell(it, if (symPage == 0 || numeric) digits.take(3).joinToString("") else if (banglaKeys) "কখগ" else script?.abc ?: "ABC", KeyAction.MODE_SWITCH, isFn = true, spoken = if (symPage == 0) "Numbers and symbols" else "Letters") }
        bottom(smallW) { (if (commaKey == "," && script?.arabic == true) "،" else commaKey).let { c -> KeyCell(it, c, KeyAction.CHAR, c, isFn = true).withHints() } }
        // Email and web addresses rarely want an emoji
        bottom(smallW) { if (commaKey == ",") KeyCell(it, "", KeyAction.EMOJI, isFn = true, spoken = "Emoji") else KeyCell(it, ".com", KeyAction.CHAR, ".com", isFn = true) }
        bottom(usableW - modeW - smallW * 3 - enterW - keyGap * 5) { KeyCell(it, Languages.name(context, prefs.language), KeyAction.SPACE, " ", spoken = if (languageName == null) "Space" else "Space, ${if (prefs.probhat) "Bangla" else if (prefs.avro) "Banglish" else language?.english ?: "English"}. Hold, then slide to switch language") }
        bottom(smallW) { KeyCell(it, if (commaKey != ",") "." else if (banglaKeys) "।" else script?.fullStop ?: ".", KeyAction.CHAR, ".", isFn = true).withHints() }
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

    /** The keys themselves, without the buttons beside a one-handed keyboard. */
    private fun typingArea(): RectF? {
        val area = RectF()
        for (k in keys) if (k.action != KeyAction.ADJUST && k.action != KeyAction.SMART_TOOL) area.union(k.rect)
        return area.takeIf { !it.isEmpty }
    }

    /** What the handles pull: the keys, or a floating keyboard from its edge to the bar under it. */
    fun resizeFrame(): RectF? {
        val inset = dp(4f)
        if (floating) return RectF(inset, stripH + dp(2f), width - inset, height - dp(FLOAT_BAR_DP))
        val area = typingArea() ?: return null
        return RectF(maxOf(area.left - inset, inset), stripH + dp(2f), minOf(area.right + inset, width - inset), area.bottom + inset)
    }

    /** The buttons in the middle of the resize frame and the handles around it. */
    private fun layoutAdjustKeys() {
        adjustKeys.clear()
        if (!adjusting) return
        val f = resizeFrame() ?: return
        fun cell(x: Float, y: Float, r: Float, id: String, spoken: String) {
            adjustKeys += KeyCell(RectF(x - r, y - r, x + r, y + r), id, KeyAction.ADJUST, id, spoken = spoken)
        }
        layoutAdjustButtons(f)
        val reach = dp(26f)
        fun grab(edges: Int, x: Float, y: Float, spoken: String) = cell(x, y, reach, "grab$edges", "Drag to resize: $spoken")
        if (splitNow) {
            // The halves reach both sides of the screen; the gap between them is what changes
            val half = width * prefs.splitGap / 2f
            val y = f.bottom - f.height() * 0.2f
            grab(PULL_GAP_LEFT, width / 2f - maxOf(half, dp(14f)), y, "the gap's left side")
            grab(PULL_GAP_RIGHT, width / 2f + maxOf(half, dp(14f)), y, "the gap's right side")
        } else {
            grab(PULL_LEFT or PULL_TOP, f.left, f.top, "top left corner")
            grab(PULL_RIGHT or PULL_TOP, f.right, f.top, "top right corner")
            grab(PULL_LEFT or PULL_BOTTOM, f.left, f.bottom, "bottom left corner")
            grab(PULL_RIGHT or PULL_BOTTOM, f.right, f.bottom, "bottom right corner")
            grab(PULL_LEFT, f.left, f.centerY(), "left side")
            grab(PULL_RIGHT, f.right, f.centerY(), "right side")
        }
        grab(PULL_TOP, f.centerX(), f.top, "top")
        grab(PULL_BOTTOM, f.centerX(), f.bottom, "bottom")
    }

    /** Reset, move and Done, with the other choices under them. They come before the handles, so they win where the two meet. */
    private fun layoutAdjustButtons(f: RectF) {
        // Split, the middle belongs to the handles of the gap
        val right = if (splitNow) width * (1f - prefs.splitGap) / 2f else f.right
        val room = right - f.left
        val gap = prefs.keyGapDp.roundToInt()
        val choices = listOfNotNull(
            Triple("num_row", "Number row", "Number row, ${if (prefs.showNumberRow) "on" else "off"}") to 1.5f,
            (Triple("bar", listOf("Bar: wide", "Bar: left", "Bar: off")[prefs.barMode], "Toolbar, ${listOf("across the keyboard", "together on the left", "hidden")[prefs.barMode]}. Tap to change") to 1.2f)
                .takeIf { !floating || width >= dp(400f) },
            (Triple("alpha", "Solid ${(prefs.floatAlpha * 100).roundToInt()}%", "Solidness, ${(prefs.floatAlpha * 100).roundToInt()} percent. Tap to show more of the app") to 1.2f).takeIf { floating },
            (Triple("space", if (prefs.splitSpace) "2 spaces" else "1 space", if (prefs.splitSpace) "A space bar in each half. Tap for one" else "One space bar. Tap for one in each half") to 1.2f).takeIf { splitNow }
        )
        val spacing = listOf(
            Triple("gap_less", "", "Less space between keys") to 0.6f,
            Triple("gap", "Gap $gap", "Space between keys, $gap of ${KeyoraPrefs.MAX_KEY_GAP_DP.roundToInt()}") to 0.9f,
            Triple("gap_more", "", "More space between keys") to 0.6f
        )
        val rows = if (room >= dp(320f)) listOf(choices + spacing) else listOf(choices, spacing)
        val rowH = dp(44f)
        val x = (f.left + right) / 2f
        // The key height is written above the buttons
        var top = f.centerY() - (rowH * (rows.size + 1) - dp(18f)) / 2f
        fun cell(left: Float, w: Float, id: String, label: String, spoken: String) {
            adjustKeys += KeyCell(RectF(left, top, left + w, top + rowH), label, KeyAction.ADJUST, id, spoken = spoken)
        }
        val pill = minOf(dp(100f), (room - dp(56f) - rowH) / 2f)
        cell(x - rowH / 2f - pill, pill, "reset", "Reset", "Reset size and position")
        cell(x - rowH / 2f, rowH, "move", "", "Drag to move the keyboard")
        cell(x + rowH / 2f, pill, "done", "Done", "Done")
        for (row in rows) {
            top += rowH
            val each = minOf(room - dp(24f), dp(380f)) / row.sumOf { it.second.toDouble() }.toFloat()
            var left = x - each * row.sumOf { it.second.toDouble() }.toFloat() / 2f
            for ((what, share) in row) {
                cell(left, each * share, what.first, what.second, what.third)
                left += each * share
            }
        }
    }

    private fun layoutFloatBar() {
        floatKeys.clear()
        if (!floating || width == 0) return
        val top = height - dp(FLOAT_BAR_DP)
        val corner = dp(40f)
        val side = dp(42f)
        fun cell(left: Float, right: Float, id: String, spoken: String) { floatKeys += KeyCell(RectF(left, top, right, height.toFloat()), id, KeyAction.ADJUST, id, spoken = spoken) }
        cell(0f, corner, "grab${PULL_LEFT or PULL_BOTTOM}", "Drag to resize: bottom left corner")
        cell(corner, corner + side, "dock", "Dock the keyboard at the bottom")
        cell(corner + side, width - corner - side, "move", "Drag to move the keyboard. Double tap to send it to the other side")
        cell(width - corner - side, width - corner, "adjust", "Adjust position and size")
        cell(width - corner, width.toFloat(), "grab${PULL_RIGHT or PULL_BOTTOM}", "Drag to resize: bottom right corner")
    }

    private fun charCell(rect: RectF, ch: String): KeyCell {
        val label = if (symPage == 0 && shiftState > 0) Letters.upper(ch) else ch
        val shortcut = if (symPage == 0) SHORTCUTS[ch] else null
        return KeyCell(rect, KeyTables.label(label), KeyAction.CHAR, label, spoken = if (ch == "\u200C") "Half space" else label, hint = shortcut?.badge?.takeIf { hintsFit }, shortcut = shortcut?.id).withHints()
    }

    private val hintsFit get() = prefs.showShortcutHints && keyHeightDp >= 38f

    /** [cell] with what holding it gives in its corners. */
    fun hinted(cell: KeyCell) = cell.withHints()

    private fun KeyCell.withHints() = apply {
        if (!hintsFit) return@apply
        val held = holdOptions(this).filter { it.text != null }.map { it.label }
        topHint = held.firstOrNull()
        sideHint = if (topHint?.first()?.isDigit() == true) held.firstOrNull { !it.first().isDigit() } else null
    }

    fun holdOptions(cell: KeyCell): List<HoldOption> {
        if (cell.action != KeyAction.CHAR) return emptyList()
        val key = Letters.lower(cell.value)
        val upper = cell.value != key
        val options = mutableListOf<HoldOption>()
        SHORTCUTS[key]?.takeIf { cell.shortcut != null }?.let { options += HoldOption(it.badge, shortcut = it.id) }
        val digit = letterRows[0].indexOfFirst { Letters.lower(it) == key }.takeIf { symPage == 0 && it < NUMBERS.size } ?: -1
        if (digit >= 0 && !prefs.showNumberRow) {
            for (it in setOfNotNull(digits[digit], NUMBERS[digit], script?.zero?.plus(NUMBERS[digit].toInt())?.toString())) options += HoldOption(it, it)
        }
        BANGLA_NUMBERS.indexOf(key).takeIf { it >= 0 }?.let { options += HoldOption(NUMBERS[it], NUMBERS[it]) }
        script?.zero?.let { zero ->
            if (key.length == 1 && key[0].isDigit()) for (d in listOf(NUMBERS[(key[0].digitToInt() + 9) % 10], (zero + key[0].digitToInt()).toString())) if (d != key) options += HoldOption(d, d)
        }
        // The language's own letters first, unless they have a key
        val own = language?.letters.orEmpty().map { it.toString() }.filter { it != key && Letters.fold(it).startsWith(key) && letterRows.none { row -> it in row } }
        // Where shift gives another letter, that one comes first
        val shifted = if (state.twoLayers && symPage == 0) layout(context, state.layoutName).let { (plain, shift) ->
            plain.flatten().zip(shift.flatten()).firstNotNullOfOrNull { (a, b) -> if (a == key) b else if (b == key) a else null }
        } else null
        (listOfNotNull(shifted) + own + HOLD_CHARS[key].orEmpty().split(' ').map { if (script?.arabic == true && key == ".") ARABIC_MARKS[it] ?: it else it })
            .distinct()
            // Stray accents stay off English keys, but a language keeps its own letters (é, ñ, ą…)
            .filter { it.isNotEmpty() && it != key && it.none { c -> Letters.isAccentedLatin(c) && c !in language?.letters.orEmpty() } }
            // ü on German or ñ on Spanish has a key of its own
            .filter { letter -> letterRows.none { row -> letter in row } }
            .forEach {
                val ch = if (upper && it != "ß") Letters.upper(it) else it
                options += HoldOption(KeyTables.label(ch), ch)
            }
        return options.take(7)
    }

    private fun layoutStrip(w: Float) {
        if (!stripShown) {
            val half = dp(60f)
            stripKeys += KeyCell(RectF(w / 2 - half, 0f, w / 2 + half, stripH), "", KeyAction.SHOW_BAR, spoken = "Show toolbar")
            return
        }
        val top = dp(5f)
        val bottom = stripH - dp(3f)
        val iconW = dp(42f)
        fun tool(id: String, left: Float, width: Float) =
            KeyCell(RectF(left, top, left + width, bottom), "", if (id == "tools") KeyAction.TOOLS else KeyAction.SMART_TOOL, id, spoken = TOOL_NAMES[id] ?: id)

        if (adjusting) {
            val layouts = KeyoraPrefs.LAYOUTS.filter { it != KeyoraPrefs.SPLIT || context.resources.configuration.screenWidthDp >= SPLIT_MIN_DP }
            val each = (w - padX * 2) / layouts.size
            layouts.forEachIndexed { i, id ->
                val name = LAYOUT_NAMES.getValue(id)
                stripKeys += KeyCell(RectF(padX + i * each, top, padX + (i + 1) * each, bottom), name, KeyAction.ADJUST, id, spoken = "$name layout" + if (id == prefs.layoutMode) ", selected" else "")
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
                val all = (right - left).coerceAtLeast(1f)
                val moreW = dp(34f)
                textPaint.typeface = labelFont
                textPaint.textSize = dp(15f)
                val pad = dp(16f)
                val minW = dp(52f)
                val maxW = all * 0.62f
                val words = s.words.drop(state.wordsFrom)
                fun natural(word: String) = (textPaint.measureText(word) + pad).coerceIn(minW, maxW)
                val more = s.more && s.words.sumOf { natural(it).toDouble() } > all
                val avail = if (more) all - moreW else all
                val chosen = ArrayList<Pair<String, Float>>()
                var used = 0f
                for (word in words) {
                    val natural = natural(word)
                    if (chosen.isNotEmpty() && used + natural > avail) break
                    chosen += word to natural
                    used += natural
                }
                if (chosen.isEmpty() && words.isNotEmpty()) chosen += words.first() to avail
                val extra = ((avail - used) / max(chosen.size, 1)).coerceAtLeast(0f)
                var x = left
                chosen.forEach { (word, width) ->
                    val wSlot = width + extra
                    stripKeys += KeyCell(RectF(x, top, x + wSlot, bottom), ellipsize(word, wSlot - dp(12f)), KeyAction.SUG, word, spoken = word)
                    x += wSlot
                }
                // Round to the first phrase again after the last
                if (more) stripKeys += KeyCell(RectF(right - moreW, top, right, bottom), "›", KeyAction.MORE_WORDS,
                    ((state.wordsFrom + chosen.size) % s.words.size).toString(), spoken = "More phrases")
            }
            else -> Unit
        }
    }

    fun ellipsize(text: String, width: Float) =
        TextUtils.ellipsize(text.replace('\n', ' '), textPaint, width, TextUtils.TruncateAt.END).toString()

    /** The key under the finger, or the closest one: gaps and edges never swallow a tap. */
    fun keyAt(x: Float, y: Float): KeyCell? {
        if (y < stripH) {
            val cell = stripKeys.firstOrNull { x >= it.rect.left && x < it.rect.right }
            // Beside the handle of a hidden toolbar the top row still answers
            if (cell != null || stripShown) return cell
        }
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

    /** The edges a resize handle pulls; null for any other button. */
    fun grabbed(cell: KeyCell): Int? = if (cell.value.startsWith("grab")) cell.value.removePrefix("grab").toInt() else null

    fun isTool(cell: KeyCell) = cell.action == KeyAction.TOOLS || cell.action == KeyAction.SMART_TOOL
}
