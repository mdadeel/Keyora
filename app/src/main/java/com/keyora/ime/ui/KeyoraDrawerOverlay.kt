package com.keyora.ime.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.keyora.ime.ai.ByokAiClient
import com.keyora.ime.data.ClipItem
import com.keyora.ime.data.ClipboardVaultDb
import com.keyora.ime.features.EmojiData
import com.keyora.ime.theme.KeyoraPrefs
import com.keyora.ime.theme.KeyoraTheme
import com.keyora.ime.theme.KeyoraThemes
import com.keyora.ime.theme.KeyoraType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren

enum class DrawerType { TOOLS, VAULT, EMOJI, EDIT_PAD, AI }

/** Why this panel can't open now, or null when it can: a locked phone may be in anyone's hands, and a password goes to no AI. */
internal fun panelBlock(type: DrawerType, locked: Boolean, password: Boolean): String? = when {
    locked && (type == DrawerType.VAULT || type == DrawerType.AI) -> "Unlock your phone first"
    password && type == DrawerType.AI -> "Quiet AI is off in password boxes"
    else -> null
}

interface DrawerActions {
    fun onCommitText(text: String)
    fun onPickEmoji(emoji: String)
    fun onPasteClip(clip: ClipItem)
    /** False, after saying why, for a panel that has to stay closed here. */
    fun mayOpen(type: DrawerType): Boolean
    fun onStartSearch(type: DrawerType)
    fun onBackspace()
    fun onDeleteWord()
    /** One step in the Edit panel: left, right, up, down, home, end, word_left or word_right. */
    fun onEditMove(way: String)
    /** Select was turned on or off there: while on, steps extend the selection. */
    fun onSelecting(on: Boolean)
    fun onShortcut(shortcut: String)
    fun onOpenSettings(route: String? = null)
    fun onAppearanceChanged()
    fun getTargetText(): String
    fun replaceTargetText(newText: String)
    fun onCopyText(text: String)
    fun onActivateCtrl()
    fun onAdjust()
    fun onClose()
    fun onVoiceInput()
    fun onSwitchLanguage(step: Int)
    fun onSwitchKeyboard()
    fun hasSelection(): Boolean
    fun onHaptic()
}

/** Panels that open over the keyboard: tools, clipboard, emoji, text editing and Quiet AI. */
class KeyoraDrawerOverlay(
    context: Context,
    private val prefs: KeyoraPrefs,
    private val vault: ClipboardVaultDb,
    ai: () -> ByokAiClient,
    private val emoji: () -> EmojiData?,
    private val actions: DrawerActions
) : LinearLayout(context) {

    private val aiClient by lazy(ai)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val density get() = resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).toInt()
    private fun dpF(v: Float): Float = v * density

    private val theme: KeyoraTheme get() = prefs.theme
    private var kit = PanelKit(context, prefs.theme)

    private fun rounded(fill: Int, radiusDp: Float, stroke: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dpF(radiusDp)
            if (stroke != 0) setStroke(dp(1).coerceAtLeast(1), stroke)
        }

    private val symbolGroups = linkedMapOf(
        "Arrows" to listOf("→", "←", "↑", "↓", "↔", "⇄", "↳", "↗"),
        "Math" to listOf("±", "×", "÷", "≠", "≈", "≤", "≥", "∞", "√", "π", "%", "°"),
        "Currency" to listOf("$", "€", "£", "¥", "৳", "₹", "₿", "¢"),
        "Typography" to listOf("—", "–", "•", "·", "©", "®", "™", "§", "¶", "…", "«", "»"),
        "Checks" to listOf("✓", "✗", "✔", "☐", "☑", "▪", "▸", "★", "☆", "◆", "○", "●"),
        "Powers" to listOf("¹", "²", "³", "⁴", "½", "¼", "¾", "ⁿ")
    )

    private val kaomoji = listOf(
        "¯\\_(ツ)_/¯", "(•‿•)", "(づ｡◕‿‿◕｡)づ", "(╯°□°)╯︵ ┻━┻",
        "ಠ_ಠ", "(っ◔◡◔)っ", "(¬‿¬)", "(´• ω •`)",
        "(*^‿^*)", "(T_T)", "(ง •̀_•́)ง", "♥‿♥"
    )

    private var currentMediaTab = "emoji"
    private var currentDrawer: DrawerType? = null
    private var bottomClearPx = 0
    private var query = ""
    private var tools: ToolsPanel? = null
    /** Tells the Edit panel's buttons whether anything is selected. */
    private var onSelection: (Boolean) -> Unit = {}

    init {
        orientation = VERTICAL
        isClickable = true
        isFocusable = true
    }

    // The parent first asks for a preferred size, then sets the keyboard's height exactly.
    // Preferring none keeps a panel the same height as the keys, so the app above never moves.
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val exact = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY
        super.onMeasure(widthMeasureSpec, if (exact) heightMeasureSpec else MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY))
    }

    fun show(type: DrawerType, bottomPx: Int = bottomClearPx, query: String = "", editBar: Boolean = false) {
        if (!actions.mayOpen(type)) return hide()
        val opening = visibility != View.VISIBLE
        currentDrawer = type
        bottomClearPx = bottomPx
        this.query = query
        if (query.isNotEmpty() && type == DrawerType.EMOJI) currentMediaTab = "emoji"
        kit = PanelKit(context, prefs.theme)
        removeAllViews()
        val page = tools?.currentPage ?: 0
        tools = null
        background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, theme.bgColors)
        // Tools draws the toolbar where the keyboard has it, so it goes edge to edge
        if (type == DrawerType.TOOLS) setPadding(0, 0, 0, bottomClearPx) else setPadding(dp(10), dp(8), dp(10), bottomClearPx)
        visibility = View.VISIBLE
        requestLayout()

        when (type) {
            DrawerType.TOOLS -> buildTools(page, editBar)
            DrawerType.VAULT -> buildVault()
            DrawerType.EMOJI -> buildEmoji()
            DrawerType.EDIT_PAD -> buildEditPad()
            DrawerType.AI -> buildAi()
        }
        if (opening) {
            alpha = 0f
            // The toolbar stays put while the tools fade in under it
            val still = type == DrawerType.TOOLS
            translationY = if (still) 0f else dpF(24f)
            scaleX = if (still) 1f else 0.985f
            scaleY = scaleX
            animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(if (type == DrawerType.TOOLS) 140 else 280).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        }
    }

    override fun onDetachedFromWindow() {
        scope.coroutineContext.cancelChildren()
        super.onDetachedFromWindow()
    }

    /** The box became a password, or the phone was locked with this panel open. */
    fun hideIfBlocked() {
        if (currentDrawer?.let(actions::mayOpen) == false) hide()
    }

    fun refreshIfVault() {
        if (visibility == View.VISIBLE && currentDrawer == DrawerType.VAULT) {
            show(DrawerType.VAULT, bottomClearPx, query)
        }
    }

    /** Opens the bar editor from the keyboard, with [id] already lifted under the finger. */
    fun editBar(bottomPx: Int, id: String?, x: Float, y: Float) {
        show(DrawerType.TOOLS, bottomPx, editBar = true)
        if (id != null) tools?.beginDrag(id, x, y)
    }

    fun dragBar(x: Float, y: Float) { tools?.dragTo(x, y) }
    fun dropBar(cancelled: Boolean) { tools?.endDrag(cancelled) }

    /** Copy answers only while something is selected, and Select all turns into Cut. */
    fun refreshEditPad(hasSelection: Boolean = actions.hasSelection()) {
        if (currentDrawer == DrawerType.EDIT_PAD) onSelection(hasSelection)
    }

    fun hide() {
        scope.coroutineContext.cancelChildren()
        currentDrawer = null
        onSelection = {}
        tools = null
        visibility = View.GONE
        removeAllViews()
    }

    // This view isn't laid out yet the first time; the keyboard under it is
    private fun parentWidth() = (parent as View).width

    private fun header(title: String, vararg trailing: View): LinearLayout =
        LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, 0, dp(2))
            addView(kit.text(title, 17f, weight = 700), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            val close = kit.icon("keyboard", "Back to keyboard") { actions.onClose() }
            val views = trailing.toList() + close
            // A floating keyboard can be too narrow for every button at full size
            val each = minOf(dp(48), ((parentWidth() - dp(24)) / views.size))
            views.forEach { v ->
                // Looks 36dp tall but answers over the full 48dp
                val side = v.paddingLeft
                v.background = InsetDrawable(v.background, dp(3), dp(6), dp(3), dp(6))
                v.setPadding(side + dp(3), 0, side + dp(3), 0)
                addView(v, LayoutParams(if (v is TextView) LayoutParams.WRAP_CONTENT else each, dp(48)))
            }
        }

    private fun cardBtn(label: String, textSizeSp: Float = 13f, onClick: () -> Unit): TextView =
        kit.button(label, textSizeSp, onClick = onClick).apply { setPadding(dp(6), dp(14), dp(6), dp(14)) }

    // ===== 1. Tools =====
    private fun buildTools(page: Int, editing: Boolean) {
        // This view isn't laid out yet the first time; the keyboard under it is
        val area = parent as View
        tools = ToolsPanel(kit, prefs, actions, area.width, area.height - bottomClearPx, page, editing, ::runTool).also {
            addView(it, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }

    private fun runTool(id: String) {
        when (id) {
            "vault" -> show(DrawerType.VAULT)
            "ctrl" -> {
                actions.onActivateCtrl()
                actions.onClose()
            }
            "ai" -> show(DrawerType.AI)
            "voice" -> {
                actions.onClose()
                actions.onVoiceInput()
            }
            "avro" -> {
                actions.onClose()
                actions.onSwitchLanguage(1)
            }
            "switch_kb" -> {
                actions.onClose()
                actions.onSwitchKeyboard()
            }
            "edit_pad" -> show(DrawerType.EDIT_PAD)
            "emoji" -> show(DrawerType.EMOJI)
            "adjust" -> {
                actions.onAdjust()
                actions.onClose()
            }
            "num_row" -> {
                prefs.showNumberRow = !prefs.showNumberRow
                actions.onAppearanceChanged()
                show(DrawerType.TOOLS)
            }
            "theme" -> {
                prefs.themeId = KeyoraThemes.next(prefs.themeId)
                actions.onAppearanceChanged()
                show(DrawerType.TOOLS)
            }
            "hints" -> {
                prefs.showShortcutHints = !prefs.showShortcutHints
                actions.onAppearanceChanged()
                show(DrawerType.TOOLS)
            }
            "undo", "one_hand", "float", "game" -> {
                actions.onShortcut(id)
                actions.onClose()
            }
            "incog" -> {
                prefs.incognito = !prefs.incognito
                actions.onAppearanceChanged()
                show(DrawerType.TOOLS)
            }
            "settings" -> {
                actions.onClose()
                actions.onOpenSettings("home")
            }
        }
    }

    // ===== 2. Clipboard =====
    private fun buildVault() {
        val find = kit.icon("search", "Search clipboard") { actions.onStartSearch(DrawerType.VAULT) }
        addView(header(if (query.isBlank()) "Clipboard" else "“$query”", find))
        addView(VaultPanel(kit, vault, scope, query, actions), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    // ===== 3. Emoji / Symbols / Kaomoji =====
    private fun buildEmoji() {
        if (currentMediaTab == "emoji") {
            val data = emoji()
            if (data == null) {
                // Only in the first moments after the phone starts
                addView(kit.text("Loading emoji…", 14f, theme.keySub).apply { gravity = Gravity.CENTER }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
                postDelayed({ if (visibility == View.VISIBLE && currentMediaTab == "emoji") show(DrawerType.EMOJI) }, 300)
            } else {
                addView(EmojiGrid(kit, prefs, data, query, actions), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
            }
            addView(emojiFooter())
            return
        }
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val body = LinearLayout(context).apply { orientation = VERTICAL }

        when (currentMediaTab) {
            "symbols" -> {
                symbolGroups.forEach { (group, chars) ->
                    body.addView(TextView(context).apply {
                        text = group.uppercase()
                        textSize = 9.5f
                        alpha = 0.6f
                        setTextColor(theme.keyText)
                        setPadding(dp(2), dp(4), 0, dp(3))
                    })
                    val g = GridLayout(context).apply { columnCount = 8 }
                    chars.forEach { ch ->
                        val lp = GridLayout.LayoutParams().apply {
                            width = 0
                            columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                            setMargins(dp(2), dp(2), dp(2), dp(2))
                        }
                        g.addView(cardBtn(ch, 15f) { actions.onCommitText(ch) }.apply {
                            setPadding(0, dp(6), 0, dp(6))
                            layoutParams = lp
                        })
                    }
                    body.addView(g)
                }
            }
            "kaomoji" -> {
                val g = GridLayout(context).apply { columnCount = 2 }
                kaomoji.forEach { k ->
                    val lp = GridLayout.LayoutParams().apply {
                        width = 0
                        columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                        setMargins(dp(3), dp(3), dp(3), dp(3))
                    }
                    g.addView(cardBtn(k, 12.5f) { actions.onCommitText(k) }.apply { layoutParams = lp })
                }
                body.addView(g)
            }
        }
        scroll.addView(body)
        addView(scroll)

        addView(emojiFooter())
    }

    private fun emojiFooter() = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(6), 0, dp(4))
        fun cell(v: View, weight: Float) = addView(v, LayoutParams(0, dp(38), weight).apply { setMargins(dp(2), 0, dp(2), 0) })
        cell(kit.button("ABC", spoken = "Letters") { actions.onClose() }, 1f)
        cell(kit.icon("search", "Search emoji") { actions.onStartSearch(DrawerType.EMOJI) }, 0.8f)
        listOf("emoji" to "Emoji", "symbols" to "Symbols", "kaomoji" to "(•‿•)").forEach { (id, label) ->
            cell(kit.button(label, 12.5f, active = currentMediaTab == id, spoken = id) {
                currentMediaTab = id
                show(DrawerType.EMOJI)
            }.apply { setPadding(0, 0, 0, 0) }, 1.2f)
        }
        cell(kit.icon("backspace", "Delete") { actions.onBackspace() }, 0.9f)
    }

    // ===== 4. Text editing =====
    private fun buildEditPad() {
        fun shortcut(id: String, label: String) = kit.icon(id, label) { actions.onShortcut(id) }
        addView(header("Edit", shortcut("undo", "Undo"), shortcut("redo", "Redo"), shortcut("delete_line", "Delete line"), kit.icon("vault", "Clipboard") { show(DrawerType.VAULT) }))

        fun face(fill: Int) = RippleDrawable(ColorStateList.valueOf(theme.keyActive), rounded(fill, 10f, theme.divider), rounded(-1, 10f))
        fun move(id: String, label: String, way: String = id) = kit.icon(id, label) { actions.onEditMove(way) }.apply {
            background = face(theme.keyBg)
            repeatWhileHeld { actions.onEditMove(way); MOVE_MS }
        }
        fun word(label: String, onTap: () -> Unit) = kit.button(label, 13.5f, onClick = onTap).apply {
            setPadding(0, 0, 0, 0)
            background = face(theme.keyFnBg)
        }

        var selecting = false
        lateinit var select: TextView
        fun setSelecting(on: Boolean) {
            selecting = on
            actions.onSelecting(on)
            select.background = face(if (on) theme.accent else theme.keyBg)
            select.setTextColor(if (on) theme.accentFg else theme.keyText)
            select.isSelected = on
        }
        select = word("Select") { setSelecting(!selecting) }.apply {
            setOnLongClickListener {
                setSelecting(true)
                actions.onShortcut("selectword")
                actions.onHaptic()
                true
            }
            ViewCompat.replaceAccessibilityAction(this, AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK, "Select word", null)
        }
        setSelecting(false)

        var selected = false
        fun act(id: String) {
            actions.onShortcut(id)
            if (id != "selectall") setSelecting(false)
        }
        val all = word("Select all") { act(if (selected) "cut" else "selectall") }
        val copy = word("Copy") { act("copy") }
        val paste = word("Paste") { act("paste") }
        val delete = kit.icon("backspace", "Delete") { actions.onBackspace(); setSelecting(false) }.apply {
            background = face(theme.keyFnBg)
            repeatWhileHeld { count ->
                val (words, wait) = backspaceRepeat(count, prefs.backspaceSpeed)
                if (words) actions.onDeleteWord() else actions.onBackspace()
                if (count == 1) setSelecting(false)
                wait
            }
        }
        onSelection = {
            selected = it
            all.text = if (it) "Cut" else "Select all"
            all.contentDescription = all.text
            copy.isEnabled = it
            copy.alpha = if (it) 1f else 0.38f
        }

        fun line(vertical: Boolean, vararg parts: Pair<View, Float>) = LinearLayout(context).apply {
            orientation = if (vertical) VERTICAL else HORIZONTAL
            for ((v, share) in parts) addView(v, LayoutParams(if (vertical) LayoutParams.MATCH_PARENT else 0, if (vertical) 0 else LayoutParams.MATCH_PARENT, share).apply {
                if (v !is LinearLayout) setMargins(dp(3), dp(3), dp(3), dp(3))
            })
        }
        val arrows = line(false,
            move("prev", "Left", "left") to 1f,
            line(true, move("up", "Up") to 1f, select to 1f, move("down", "Down") to 1f) to 1f,
            move("next", "Right", "right") to 1f)
        val jumps = line(false, move("home", "Line start") to 1f, move("word_left", "Word left") to 1f, move("word_right", "Word right") to 1f, move("end", "Line end") to 1f)
        addView(line(false, line(true, arrows to 3f, jumps to 1f) to 3f, line(true, all to 1f, copy to 1f, paste to 1f, delete to 1f) to 1f), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        refreshEditPad()
    }

    /** Runs [step] again and again while the button is held; it gets the count so far and answers how long to wait. */
    @SuppressLint("ClickableViewAccessibility")
    private fun View.repeatWhileHeld(step: (Int) -> Long) {
        var count = 0
        val again = object : Runnable {
            override fun run() {
                if (!isShown) return
                val wait = step(++count)
                if (count % 3 == 0) actions.onHaptic()
                postDelayed(this, wait)
            }
        }
        setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    count = 0
                    postDelayed(again, HOLD_MS)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(again)
                    // It was a hold, so letting go isn't a tap as well
                    if (count > 0) {
                        isPressed = false
                        return@setOnTouchListener true
                    }
                }
            }
            false
        }
    }

    // ===== 5. Quiet AI (BYOK Direct) =====
    private fun buildAi() {
        val key = kit.button("Add API key", 12f) {
            actions.onClose()
            actions.onOpenSettings("ai")
        }
        addView(header("Quiet AI", key))
        addView(AiPanel(kit, aiClient, scope, actions, key), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private companion object {
        const val HOLD_MS = 360L
        const val MOVE_MS = 70L
    }
}
