package com.keyora.ime.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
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

interface DrawerActions {
    fun onCommitText(text: String)
    fun onPickEmoji(emoji: String)
    fun onPasteClip(clip: ClipItem)
    fun onStartSearch(type: DrawerType)
    fun onBackspace()
    fun onDeleteWord()
    fun onMoveCursor(delta: Int)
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
    /** Edit pad buttons that do nothing without a selection. */
    private val needSelection = mutableListOf<View>()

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

    /** Cut and Copy answer only while something is selected. */
    fun refreshEditPad(hasSelection: Boolean = actions.hasSelection()) {
        if (currentDrawer != DrawerType.EDIT_PAD) return
        needSelection.forEach {
            it.isEnabled = hasSelection
            it.alpha = if (hasSelection) 1f else 0.38f
        }
    }

    fun hide() {
        scope.coroutineContext.cancelChildren()
        currentDrawer = null
        needSelection.clear()
        tools = null
        visibility = View.GONE
        removeAllViews()
    }

    private fun header(title: String, vararg trailing: View): LinearLayout =
        LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, 0, dp(2))
            addView(kit.text(title, 17f, weight = 700), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            val close = kit.icon("keyboard", "Back to keyboard") { actions.onClose() }
            (trailing.toList() + close).forEach { v ->
                // Looks 36dp tall but answers over the full 48dp
                val side = v.paddingLeft
                v.background = InsetDrawable(v.background, dp(3), dp(6), dp(3), dp(6))
                v.setPadding(side + dp(3), 0, side + dp(3), 0)
                addView(v, LayoutParams(if (v is TextView) LayoutParams.WRAP_CONTENT else dp(48), dp(48)))
            }
        }

    /** The tile every panel uses: the icon first, its name small underneath. */
    private fun iconTile(id: String, label: String, fg: Int = theme.keyText, fill: Int = theme.keyBg, stroke: Int = theme.divider, onClick: () -> Unit): FrameLayout =
        FrameLayout(context).apply {
            background = RippleDrawable(ColorStateList.valueOf(theme.keyActive), rounded(fill, 10f, stroke), rounded(-1, 10f))
            contentDescription = label
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                addView(KeyoraIcons.ToolIconView(context, id, fg), LayoutParams(dp(20), dp(20)).apply { bottomMargin = dp(3) })
                addView(kit.text(label, 10f, ColorUtils.setAlphaComponent(fg, 200)).apply {
                    maxLines = 1
                    gravity = Gravity.CENTER
                })
            }, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            setOnClickListener { onClick() }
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
        addView(header("Edit", kit.icon("vault", "Clipboard") { show(DrawerType.VAULT) }))
        fun shortcut(id: String, label: String) = iconTile(id, label) { actions.onShortcut(id) }
        needSelection.clear()
        // One group per row: selection and clipboard, moving, moving by words, undoing and deleting
        val tiles = listOf(
            shortcut("selectall", "Select all"), shortcut("cut", "Cut").also { needSelection += it }, shortcut("copy", "Copy").also { needSelection += it }, shortcut("paste", "Paste"),
            shortcut("home", "Line start"), iconTile("prev", "Left") { actions.onMoveCursor(-1) }, iconTile("next", "Right") { actions.onMoveCursor(1) }, shortcut("end", "Line end"),
            shortcut("word_left", "Word left"), shortcut("selectword", "Select word"), shortcut("delete_word", "Delete word"), shortcut("word_right", "Word right"),
            shortcut("undo", "Undo"), shortcut("redo", "Redo"), shortcut("delete_line", "Delete line"), iconTile("backspace", "Delete") { actions.onBackspace() }
        )
        // Sideways there is width to spare and no height
        tiles.chunked(if (resources.configuration.screenHeightDp < 480) 8 else 4).forEach { row ->
            addView(LinearLayout(context).apply {
                row.forEach { addView(it, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }) }
            }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        }
        refreshEditPad()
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
}
