package com.keyora.ime.settings

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.keyora.ime.features.KeyFeedback
import com.keyora.ime.theme.KeyoraPrefs
import com.keyora.ime.theme.KeyoraTheme
import com.keyora.ime.theme.KeyoraThemes
import com.keyora.ime.theme.KeyoraType
import com.keyora.ime.ui.KeyoraIcons
import kotlinx.coroutines.launch

/** The real keyboard in [theme], drawn small at [width] pixels. */
internal fun KeyoraSettingsActivity.themeThumb(theme: KeyoraTheme, width: Int): Bitmap {
    val full = resources.displayMetrics.run { minOf(widthPixels, heightPixels) }
    val view = keyboardPreview(theme).apply {
        measure(View.MeasureSpec.makeMeasureSpec(full, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        layout(0, 0, measuredWidth, measuredHeight)
    }
    val scale = width / full.toFloat()
    return Bitmap.createBitmap(width, (view.measuredHeight * scale).toInt(), Bitmap.Config.ARGB_8888).also {
        view.draw(Canvas(it).apply { scale(scale, scale) })
    }
}

/** Fills the theme tiles one picture at a time while the page is idle, so scrolling stays smooth. */
internal fun KeyoraSettingsActivity.fillThumbs(tiles: List<Pair<KeyoraTheme, ImageView>>, width: Int) {
    val photoStamp = if (prefs.bgPhoto) java.io.File(filesDir, KeyoraPrefs.PHOTO_FILE).lastModified() else 0L
    val look = with(prefs) {
        "$width $showNumberRow $keyHeightDp $keyGapDp $keyBorders $showShortcutHints $themeCharms $photoStamp $language $languages ${effectiveFontScale(this@fillThumbs)}"
    }
    if (look != thumbLook) { thumbs.clear(); thumbLook = look }
    val left = ArrayDeque(tiles)
    android.os.Looper.myQueue().addIdleHandler {
        val (theme, image) = left.removeFirstOrNull() ?: return@addIdleHandler false
        // The page was closed or redrawn; the new one fills its own tiles
        if (!image.isAttachedToWindow) return@addIdleHandler false
        image.setImageBitmap(thumbs.getOrPut(theme.id) { themeThumb(theme, width) })
        left.isNotEmpty()
    }
}

internal fun KeyoraSettingsActivity.buildThemeRoute(root: LinearLayout): View {
    val preview = keyboardPreview()
    val soundBar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        setPadding(dp(12), dp(8), dp(8), dp(4))
    }
    val soundLabel = TextView(this).apply {
        textSize = 12.5f
        setTextColor(textMuted)
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    }
    val soundAction = TextView(this).apply {
        textSize = 12.5f
        typeface = KeyoraType.of(context, 600)
        setTextColor(accentInk)
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(36)
        background = rowRipple(8f)
        setPadding(dp(10), dp(4), dp(10), dp(4))
    }
    soundBar.addView(soundLabel)
    soundBar.addView(soundAction)
    val pinned = pinnedPreview(preview).apply { addView(soundBar) }

    // Two tiles a row, inside the page's and the tiles' own margins
    val thumbW = (resources.displayMetrics.run { minOf(widthPixels, heightPixels) } - dp(72)) / 2
    val thumbViews = mutableListOf<Pair<KeyoraTheme, ImageView>>()
    val swatchCards = mutableListOf<Pair<String, LinearLayout>>()
    val groupNotes = mutableListOf<Pair<List<String>, TextView>>()
    var setFollowChecked: ((Boolean) -> Unit)? = null

    fun refreshSelection() {
        val activeId = prefs.themeId
        swatchCards.forEach { (id, v) ->
            val selected = id == activeId
            v.background = ripple(
                cardBg,
                14f,
                if (selected) accentInk else cardStroke,
                if (selected) 2.5f else 1f
            )
            val check = v.findViewWithTag<View>("check")
            check?.visibility = if (selected) View.VISIBLE else View.INVISIBLE
            v.isSelected = selected
        }
        groupNotes.forEach { (ids, tv) ->
            val hasActive = activeId in ids
            tv.text = if (hasActive) "In use" else "${ids.size}"
            tv.setTextColor(if (hasActive) accentInk else textMuted)
            tv.typeface = KeyoraType.of(this, if (hasActive) 600 else 400)
        }
        val activeSound = if (activeId == KeyoraThemes.AUTO || activeId == KeyoraThemes.CUSTOM) null else KeyoraThemes.byId(activeId).sound
        if (activeSound != null && !(prefs.keySound && prefs.keySoundName == activeSound)) {
            val niceName = KeyFeedback.SOUNDS.getValue(activeSound)
            soundLabel.text = "Suggested sound for ${KeyoraThemes.byId(activeId).name}"
            soundAction.text = "Use $niceName"
            soundAction.setOnClickListener {
                prefs.keySound = true
                prefs.keySoundName = activeSound
                feedback.preview()
                refreshSelection()
            }
            soundBar.visibility = View.VISIBLE
        } else {
            soundBar.visibility = View.GONE
        }
        preview.refreshAppearance()
    }

    root.addView(card(14, 4).apply {
        val followRow = makeToggleRow("Follow my phone", "Keyora Day in light mode, Keyora Night in dark mode", prefs.themeId == KeyoraThemes.AUTO) { on ->
            prefs.themeId = if (on) KeyoraThemes.AUTO else prefs.theme.id
            refreshSelection()
        }
        setFollowChecked = { want ->
            if ((prefs.themeId == KeyoraThemes.AUTO) != want) followRow.performClick()
        }
        addView(followRow)
        addView(fullDivider())
        addView(makeToggleRow("Theme charms", "Stickers and faces, in themes that have them", prefs.themeCharms) { prefs.themeCharms = it; redraw(SettingsRoute.THEME) })
    })

    // Every picture has the same shape, so measure once and keep the page from jumping as they arrive
    val thumbH = keyboardPreview(KeyoraThemes.DAY).run {
        val full = resources.displayMetrics.run { minOf(widthPixels, heightPixels) }
        measure(View.MeasureSpec.makeMeasureSpec(full, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        measuredHeight * thumbW / full
    }

    fun choose(theme: KeyoraTheme) {
        val wasAuto = prefs.themeId == KeyoraThemes.AUTO
        prefs.themeId = theme.id
        if (wasAuto) setFollowChecked?.invoke(false) else refreshSelection()
    }

    /** The section's themes as a sideways row of little keyboards, each one tap away. */
    fun themePeek(items: List<KeyoraTheme>) = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        addView(LinearLayout(context).apply {
            setPadding(0, 0, 0, dp(8))
            items.forEach { theme ->
                val tile = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    isClickable = true
                    isFocusable = true
                    background = rowRipple(10f)
                    contentDescription = "${theme.name} theme"
                    setPadding(dp(5), dp(5), dp(5), dp(4))
                    addView(ImageView(context).apply {
                        background = rounded(theme.bg, 8f)
                        clipToOutline = true
                        scaleType = ImageView.ScaleType.FIT_XY
                        thumbViews += theme to this
                    }, LinearLayout.LayoutParams(dp(100), thumbH * dp(100) / thumbW))
                    addView(TextView(context).apply {
                        text = theme.name
                        textSize = 11f
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        gravity = Gravity.CENTER
                        setTextColor(textMuted)
                    }, LinearLayout.LayoutParams(dp(100), ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) })
                    setOnClickListener { choose(theme) }
                }
                swatchCards += theme.id to tile
                addView(tile, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
            }
        })
    }

    fun themeGrid(into: LinearLayout, items: List<KeyoraTheme>) {
        val shown = mutableListOf<Pair<KeyoraTheme, ImageView>>()
        val grid = GridLayout(this).apply {
            columnCount = 2
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        items.forEach { theme ->
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                isClickable = true
                isFocusable = true
                contentDescription = "${theme.name} theme"
                setPadding(dp(10), dp(10), dp(10), dp(10))
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                }
                addView(ImageView(context).apply {
                    // The theme's own colour until its picture is drawn
                    background = rounded(theme.bg, 10f)
                    clipToOutline = true
                    adjustViewBounds = true
                    shown += theme to this
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, thumbH).apply { bottomMargin = dp(6) }
                })
                // Label + checkmark row
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(TextView(context).apply {
                        text = theme.name
                        textSize = 13f
                        typeface = KeyoraType.of(context, 600)
                        setTextColor(textMain)
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    addView(KeyoraIcons.ToolIconView(context, "done", accentInk).apply {
                        tag = "check"
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
                    })
                })
                setOnClickListener { choose(theme) }
            }
            swatchCards += theme.id to tile
            grid.addView(tile)
        }
        into.addView(grid)
        refreshSelection()
        into.post { fillThumbs(shown, thumbW) }
    }

    KeyoraThemes.GROUPS.forEach { (title, ids) ->
        val items = ids.map(KeyoraThemes::byId)
        val fold = foldCard(title, "${items.size}", themePeek(items)) { themeGrid(this, items) }
        fold.findViewWithTag<TextView>("note")?.let { groupNotes += ids to it }
        root.addView(fold)
    }

    // ===== Your photo =====
    root.addView(foldCard("Your photo", if (prefs.bgPhoto) "in use" else null, null) {
        addView(TextView(context).apply {
            text = "Put a picture of your own behind the keys. It works with any theme; the theme gives the keys their colour."
            textSize = 12.5f
            setTextColor(textMuted)
            setPadding(dp(4), 0, dp(4), dp(8))
        })
        addView(actionRow(if (prefs.bgPhoto) "Choose another photo" else "Choose a photo", true, accentInk) { pickPhoto.launch("image/*") })
        if (prefs.bgPhoto) {
            addView(fullDivider())
            addView(actionRow("Remove photo", true) {
                prefs.bgPhoto = false
                java.io.File(filesDir, KeyoraPrefs.PHOTO_FILE).delete()
                renderRoute()
            })
        }
    })

    // ===== Make your own =====
    val customNoteRef = arrayOfNulls<TextView>(1)
    val customCard = foldCard("Make your own", if (prefs.themeId == KeyoraThemes.CUSTOM) "In use" else null, null) {
        val swatchRefreshers = mutableListOf<() -> Unit>()
        fun pick(change: () -> Unit) {
            val wasAuto = prefs.themeId == KeyoraThemes.AUTO
            change()
            prefs.themeId = KeyoraThemes.CUSTOM
            if (wasAuto) setFollowChecked?.invoke(false) else refreshSelection()
            swatchRefreshers.forEach { it() }
            customNoteRef[0]?.text = "In use"
        }
        fun swatchRow(count: Int, selected: () -> Int, draw: (Int) -> GradientDrawable, spoken: (Int) -> String, onPick: (Int) -> Unit) =
            HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(LinearLayout(context).apply {
                    setPadding(dp(2), dp(4), dp(2), dp(10))
                    val circles = mutableListOf<Pair<View, GradientDrawable>>()
                    fun refreshRow() {
                        val mine = prefs.themeId == KeyoraThemes.CUSTOM
                        val sel = selected()
                        circles.forEachIndexed { idx, (view, shape) ->
                            val on = mine && idx == sel
                            shape.setStroke(dp(if (on) 3 else 1), if (on) accentInk else cardStroke)
                            view.isSelected = on
                        }
                    }
                    swatchRefreshers += ::refreshRow
                    repeat(count) { i ->
                        val circle = draw(i).apply { shape = GradientDrawable.OVAL }
                        val view = View(context).apply {
                            background = InsetDrawable(circle, dp(5))
                            contentDescription = spoken(i)
                            isClickable = true
                            isFocusable = true
                            setOnClickListener { pick { onPick(i) } }
                        }
                        circles += view to circle
                        addView(view, LinearLayout.LayoutParams(dp(48), dp(48)).apply { rightMargin = dp(2) })
                    }
                    refreshRow()
                })
            }
        addView(TextView(context).apply { text = "Background"; textSize = 12.5f; setTextColor(textMuted); setPadding(dp(4), 0, 0, 0) })
        addView(swatchRow(KeyoraThemes.BACKDROPS.size, { prefs.customBackdrop }, { i ->
            val (t, m, b) = KeyoraThemes.BACKDROPS[i]
            GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(t, m, b))
        }, { "Background ${it + 1}" }) { prefs.customBackdrop = it })
        addView(TextView(context).apply { text = "Accent"; textSize = 12.5f; setTextColor(textMuted); setPadding(dp(4), 0, 0, 0) })
        addView(swatchRow(KeyoraThemes.ACCENTS.size, { KeyoraThemes.ACCENTS.indexOf(prefs.customAccent) }, { i ->
            GradientDrawable().apply { setColor(KeyoraThemes.ACCENTS[i]) }
        }, { "Accent ${it + 1}" }) { prefs.customAccent = KeyoraThemes.ACCENTS[it] })
        addView(TextView(context).apply { text = "Keys"; textSize = 12.5f; setTextColor(textMuted); setPadding(dp(4), 0, 0, dp(6)) })
        val (styleRow, refreshStyle) = choiceRow(KeyoraThemes.KEY_STYLES, { if (prefs.themeId == KeyoraThemes.CUSTOM) prefs.customKeyStyle else -1 }) { i -> pick { prefs.customKeyStyle = i } }
        swatchRefreshers += refreshStyle
        addView(styleRow)
    }
    customNoteRef[0] = customCard.findViewWithTag("note")
    root.addView(customCard)

    refreshSelection()
    root.post { fillThumbs(thumbViews, thumbW) }
    return pinned
}
