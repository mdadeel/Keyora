package com.keyora.ime.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    fun onRefreshMeta()
    fun getTargetText(): String
    fun replaceTargetText(newText: String)
    fun onActivateCtrl()
    fun onAdjust()
    fun onClose()
    fun onVoiceInput()
    fun onToggleAvro()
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
    private var editingSmartbar = false
    private var editHintMessage: String? = null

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

    fun show(type: DrawerType, bottomPx: Int = bottomClearPx, query: String = "") {
        val opening = visibility != View.VISIBLE
        currentDrawer = type
        bottomClearPx = bottomPx
        this.query = query
        if (query.isNotEmpty() && type == DrawerType.EMOJI) currentMediaTab = "emoji"
        kit = PanelKit(context, prefs.theme)
        removeAllViews()
        background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, theme.bgColors)
        setPadding(dp(10), dp(8), dp(10), bottomClearPx)
        visibility = View.VISIBLE
        requestLayout()

        when (type) {
            DrawerType.TOOLS -> buildTools()
            DrawerType.VAULT -> buildVault()
            DrawerType.EMOJI -> buildEmoji()
            DrawerType.EDIT_PAD -> buildEditPad()
            DrawerType.AI -> buildAi()
        }
        if (opening) {
            alpha = 0f
            translationY = dpF(24f)
            scaleX = 0.985f
            scaleY = 0.985f
            animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(280).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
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

    fun hide() {
        currentDrawer = null
        editingSmartbar = false
        editHintMessage = null
        visibility = View.GONE
        removeAllViews()
    }

    private fun header(title: String, vararg trailing: View): LinearLayout =
        LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, 0, dp(8))
            addView(kit.text(title, 17f, weight = 700), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            val close = kit.icon("keyboard", "Back to keyboard") { actions.onClose() }
            (trailing.toList() + close).forEach { v ->
                addView(v, LayoutParams(if (v is TextView) LayoutParams.WRAP_CONTENT else dp(42), dp(36)).apply { leftMargin = dp(6) })
            }
        }

    private fun cardBtn(label: String, textSizeSp: Float = 13f, onClick: () -> Unit): TextView =
        kit.button(label, textSizeSp, onClick = onClick).apply { setPadding(dp(6), dp(14), dp(6), dp(14)) }

    // ===== 1. Quick Tools (compact icon + text tiles, Gboard-style Smartbar editor) =====
    private fun buildTools() {
        val pinned = prefs.smartbarPinned
        val editBtn = kit.button(if (editingSmartbar) "Done" else "Edit bar", active = editingSmartbar) {
            editingSmartbar = !editingSmartbar
            editHintMessage = null
            show(DrawerType.TOOLS)
        }
        addView(header(if (editingSmartbar) "Edit bar  ${pinned.size}/${KeyoraPrefs.MAX_SMARTBAR_PINNED}" else "Tools", editBtn))

        // Live preview strip of currently pinned Smartbar icons when editing
        if (editingSmartbar) {
            val strip = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(theme.keyFnBg, 10f, theme.divider)
                setPadding(dp(8), dp(5), dp(8), dp(5))
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6)
                }
            }
            // Locked Tools icon chip
            strip.addView(FrameLayout(context).apply {
                background = rounded(theme.keyBg, 7f, theme.divider)
                layoutParams = LayoutParams(dp(30), dp(26)).apply { rightMargin = dp(5) }
                alpha = 0.65f
                addView(KeyoraIcons.ToolIconView(context, "tools", theme.keyText).apply {
                    layoutParams = FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER)
                })
            })
            if (pinned.isEmpty()) {
                strip.addView(TextView(context).apply {
                    text = "Tap any tool below to pin it"
                    textSize = 10.5f
                    setTextColor(theme.keySub)
                    layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(4) }
                })
            } else {
                pinned.forEach { id ->
                    strip.addView(FrameLayout(context).apply {
                        background = rounded(theme.keyBg, 7f, theme.accent)
                        layoutParams = LayoutParams(dp(42), dp(28)).apply { rightMargin = dp(6) }
                        addView(KeyoraIcons.ToolIconView(context, id, theme.keyText).apply {
                            layoutParams = FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER_VERTICAL or Gravity.START).apply {
                                marginStart = dp(7)
                            }
                        })
                        addView(TextView(context).apply {
                            text = "×"
                            textSize = 9.5f
                            gravity = Gravity.CENTER
                            setTextColor(theme.accentFg)
                            background = rounded(theme.accent, 99f)
                            layoutParams = FrameLayout.LayoutParams(dp(13), dp(13), Gravity.CENTER_VERTICAL or Gravity.END).apply {
                                marginEnd = dp(4)
                            }
                        })
                        setOnClickListener {
                            prefs.toggleSmartbarItem(id)
                            editHintMessage = null
                            actions.onAppearanceChanged()
                            show(DrawerType.TOOLS)
                        }
                    })
                }
            }
            addView(strip)

            editHintMessage?.let { msg ->
                addView(TextView(context).apply {
                    text = msg
                    textSize = 10f
                    setTextColor(theme.accent)
                    setPadding(dp(2), 0, dp(2), dp(4))
                })
            }
        }

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val grid = GridLayout(context).apply {
            columnCount = 4
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }

        fun handleToolAction(id: String) {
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
                    actions.onToggleAvro()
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
                "undo" -> {
                    actions.onShortcut("undo")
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

        KeyoraIcons.PINNABLE_TOOLS.forEach { tool ->
            val isPinned = tool.id in pinned
            val isActive = !editingSmartbar && when (tool.id) {
                "num_row" -> prefs.showNumberRow
                "hints" -> prefs.showShortcutHints
                "incog" -> prefs.incognito
                "avro" -> prefs.avro
                else -> false
            }
            val fg = if (isActive) theme.accentFg else theme.keyText
            val bgFill = if (isActive) theme.accent else theme.keyBg
            val stroke = when {
                editingSmartbar && isPinned -> theme.accent
                isActive -> 0
                else -> theme.divider
            }

            val tile = FrameLayout(context).apply {
                background = rounded(bgFill, 10f, stroke)
                val lp = GridLayout.LayoutParams().apply {
                    width = 0
                    height = dp(50)
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(dp(3), dp(3), dp(3), dp(3))
                }
                layoutParams = lp

                val inner = LinearLayout(context).apply {
                    orientation = VERTICAL
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
                    addView(KeyoraIcons.ToolIconView(context, tool.id, fg).apply {
                        layoutParams = LayoutParams(dp(18), dp(18)).apply { bottomMargin = dp(2) }
                    })
                    addView(TextView(context).apply {
                        text = tool.label
                        textSize = 9.8f
                        maxLines = 1
                        gravity = Gravity.CENTER
                        typeface = KeyoraType.of(context, 600)
                        setTextColor(fg)
                    })
                }
                addView(inner)

                if (editingSmartbar) {
                    addView(TextView(context).apply {
                        text = if (isPinned) "−" else "+"
                        textSize = 10f
                        gravity = Gravity.CENTER
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(if (isPinned) theme.accentFg else theme.keyText)
                        background = rounded(if (isPinned) theme.accent else theme.keyFnBg, 99f)
                        layoutParams = FrameLayout.LayoutParams(dp(15), dp(15), Gravity.TOP or Gravity.END).apply {
                            topMargin = dp(3)
                            marginEnd = dp(3)
                        }
                    })
                } else if (isPinned) {
                    addView(View(context).apply {
                        background = rounded(if (isActive) theme.accentFg else theme.accent, 99f)
                        alpha = 0.85f
                        layoutParams = FrameLayout.LayoutParams(dp(5), dp(5), Gravity.TOP or Gravity.END).apply {
                            topMargin = dp(5)
                            marginEnd = dp(5)
                        }
                    })
                }

                setOnClickListener {
                    if (editingSmartbar) {
                        val ok = prefs.toggleSmartbarItem(tool.id)
                        editHintMessage = if (ok) null else "Max ${KeyoraPrefs.MAX_SMARTBAR_PINNED} buttons pinned — remove one first"
                        actions.onAppearanceChanged()
                        show(DrawerType.TOOLS)
                    } else {
                        handleToolAction(tool.id)
                    }
                }
                setOnLongClickListener {
                    if (!editingSmartbar) {
                        editingSmartbar = true
                        editHintMessage = null
                        show(DrawerType.TOOLS)
                        true
                    } else {
                        false
                    }
                }
            }
            grid.addView(tile)
        }

        // 12th slot: quick Reset bar button while editing
        if (editingSmartbar) {
            val resetTile = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER
                background = rounded(theme.keyFnBg, 10f, theme.divider)
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    height = dp(50)
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(dp(3), dp(3), dp(3), dp(3))
                }
                addView(TextView(context).apply {
                    text = "↺"
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setTextColor(theme.keyText)
                })
                addView(TextView(context).apply {
                    text = "Reset"
                    textSize = 9.8f
                    gravity = Gravity.CENTER
                    setTextColor(theme.keyText)
                })
                setOnClickListener {
                    prefs.resetSmartbarDefaults()
                    editHintMessage = null
                    actions.onAppearanceChanged()
                    show(DrawerType.TOOLS)
                }
            }
            grid.addView(resetTile)
        }

        scroll.addView(grid)
        addView(scroll)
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

    // ===== 4. Precision Editing Pad =====
    private fun buildEditPad() {
        addView(header("Edit"))
        val grid = GridLayout(context).apply {
            columnCount = 2
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val btns = listOf(
            "Select all" to { actions.onShortcut("selectall") },
            "Undo" to { actions.onShortcut("undo") },
            "Copy" to { actions.onShortcut("copy") },
            "Cut" to { actions.onShortcut("cut") },
            "Paste" to { actions.onShortcut("paste") },
            "Delete word" to { actions.onDeleteWord() },
            "‹ Left" to { actions.onMoveCursor(-1) },
            "Right ›" to { actions.onMoveCursor(1) }
        )
        btns.forEach { (label, fn) ->
            val lp = GridLayout.LayoutParams().apply {
                width = 0
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(4), dp(4), dp(4), dp(4))
            }
            grid.addView(cardBtn(label, 13f, onClick = fn).apply { layoutParams = lp })
        }
        addView(grid)
    }

    // ===== 5. Quiet AI (BYOK Direct) =====
    private fun buildAi() {
        addView(header("Quiet AI", kit.button("API key") {
            actions.onClose()
            actions.onOpenSettings("ai")
        }))

        // Long text and long answers scroll instead of running off the panel
        val body = LinearLayout(context).apply { orientation = VERTICAL }
        addView(ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(body)
        }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        // Exactly what a rewrite would send, on screen before anything leaves the phone
        var target = actions.getTargetText()
        val host = runCatching { java.net.URI(aiClient.baseUrl).host }.getOrNull() ?: "your provider"
        val status = TextView(context).apply {
            text = if (aiClient.isConfigured) {
                if (target.isBlank()) "Type or select some text first." else "Pick a style to send this text to $host:"
            } else {
                "To use rewrites, add your own API key first."
            }
            textSize = 13f
            typeface = KeyoraType.of(context, 400)
            alpha = 0.78f
            setTextColor(theme.keyText)
            setPadding(dp(2), 0, dp(2), dp(8))
        }
        body.addView(status)
        val source = TextView(context).apply {
            text = target
            textSize = 13f
            typeface = KeyoraType.of(context, 400)
            setTextColor(theme.keyText)
            background = rounded(theme.keyBg, 10f, theme.divider)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            visibility = if (aiClient.isConfigured && target.isNotBlank()) View.VISIBLE else View.GONE
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
        }
        body.addView(source)

        val previewBox = LinearLayout(context).apply {
            orientation = VERTICAL
            background = rounded(theme.keyBg, 10f, theme.divider)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            visibility = View.GONE
        }
        val previewText = TextView(context).apply {
            textSize = 14f
            typeface = KeyoraType.of(context, 400)
            setTextColor(theme.keyText)
        }
        var latestResult = ""
        var sentText = ""
        val replaceBtn = Button(context).apply {
            text = "Replace"
            typeface = KeyoraType.of(context, 600)
            isAllCaps = false
            setTextColor(theme.accentFg)
            background = rounded(theme.accent, 8f)
            stateListAnimator = null
            setOnClickListener {
                if (latestResult.isBlank()) return@setOnClickListener
                // Replacing works on what is there now, so never write over text this result wasn't made from
                if (actions.getTargetText() != sentText) {
                    status.text = "The text changed since this was written, so nothing was replaced. Pick a style again."
                    return@setOnClickListener
                }
                actions.replaceTargetText(latestResult)
                actions.onClose()
            }
        }
        previewBox.addView(previewText)
        previewBox.addView(replaceBtn.apply {
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, dp(34)).apply {
                gravity = Gravity.END
                topMargin = dp(6)
            }
        })

        val grid = GridLayout(context).apply { columnCount = 3 }
        val modes = listOf(
            "Fix grammar" to "Fix grammar, spelling, and punctuation only.",
            "Shorten" to "Make this concise and clear.",
            "Professional" to "Rewrite in a polite, professional tone.",
            "Casual" to "Rewrite in a warm, casual tone.",
            "To Bangla" to "Translate naturally to Bangla.",
            "Bullet points" to "Summarize as short bullet points."
        )
        modes.forEach { (label, instruction) ->
            val lp = GridLayout.LayoutParams().apply {
                width = 0
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(3), dp(3), dp(3), dp(3))
            }
            grid.addView(cardBtn(label, 11.5f) {
                if (!aiClient.isConfigured) {
                    status.text = "Add your API key first: tap API key above."
                    return@cardBtn
                }
                val current = actions.getTargetText()
                if (current != target) {
                    target = current
                    source.text = current
                    source.visibility = if (current.isBlank()) View.GONE else View.VISIBLE
                    status.text = if (current.isBlank()) "Type or select some text first." else "Your text changed. This is what goes to $host now; pick a style to send it:"
                    return@cardBtn
                }
                if (target.isBlank()) {
                    status.text = "Type or select some text first."
                    return@cardBtn
                }
                val sending = target
                status.text = "Rewriting…"
                previewBox.visibility = View.GONE
                scope.launch {
                    val res = withContext(Dispatchers.IO) { aiClient.rewrite(sending, instruction) }
                    res.onSuccess { out ->
                        latestResult = out
                        sentText = sending
                        status.text = "Here's the new version:"
                        previewText.text = out
                        previewBox.visibility = View.VISIBLE
                    }.onFailure { err ->
                        status.text = err.message ?: "Request failed."
                    }
                }
            }.apply { layoutParams = lp })
        }
        body.addView(grid)
        body.addView(previewBox.apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
        })
    }
}
