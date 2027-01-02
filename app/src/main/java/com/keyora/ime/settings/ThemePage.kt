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
    val look = with(prefs) { "$width $showNumberRow $keyHeightDp $themeCharms $language $languages ${effectiveFontScale(this@fillThumbs)}" }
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
    val pinned = pinnedPreview(preview)

    // Two tiles a row, inside the page's and the tiles' own margins
    val thumbW = (resources.displayMetrics.run { minOf(widthPixels, heightPixels) } - dp(72)) / 2
    val thumbViews = mutableListOf<Pair<KeyoraTheme, ImageView>>()
    var followRow: View? = null
    val swatchCards = mutableListOf<Pair<String, LinearLayout>>()

    fun refreshSelection() {
        swatchCards.forEach { (id, v) ->
            val selected = id == prefs.themeId
            v.background = ripple(
                cardBg,
                14f,
                if (selected) accentInk else cardStroke,
                if (selected) 2.5f else 1f
            )
            val check = v.findViewWithTag<View>("check")
            check?.visibility = if (selected) View.VISIBLE else View.INVISIBLE
            v.isSelected = selected
            val sound = KeyoraThemes.byId(id).sound
            v.findViewWithTag<TextView>("sound")?.visibility =
                if (selected && !(prefs.keySound && prefs.keySoundName == sound)) View.VISIBLE else View.GONE
        }
        preview.refreshAppearance()
    }

    root.addView(card(14, 4).apply {
        addView(makeToggleRow("Follow my phone", "Keyora Day in light mode, Keyora Night in dark mode", prefs.themeId == KeyoraThemes.AUTO) { on ->
            prefs.themeId = if (on) KeyoraThemes.AUTO else prefs.theme.id
            refreshSelection()
        }.also { followRow = it })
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
        if (prefs.themeId == KeyoraThemes.AUTO) followRow?.performClick()
        prefs.themeId = theme.id
        refreshSelection()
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
                theme.sound?.let { sound ->
                    addView(TextView(context).apply {
                        tag = "sound"
                        text = "Use ${KeyFeedback.SOUNDS.getValue(sound)} sound"
                        textSize = 12f
                        typeface = KeyoraType.of(context, 600)
                        setTextColor(accentInk)
                        gravity = Gravity.CENTER_VERTICAL
                        minHeight = dp(38)
                        setOnClickListener {
                            prefs.keySound = true
                            prefs.keySoundName = sound
                            feedback.preview()
                            refreshSelection()
                        }
                    })
                }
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
        root.addView(foldCard(title, "${items.size}", themePeek(items)) { themeGrid(this, items) })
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
    val mine = prefs.themeId == KeyoraThemes.CUSTOM
    root.addView(foldCard("Make your own", if (mine) "in use" else null, null) {
        fun pick(change: () -> Unit) {
            if (prefs.themeId == KeyoraThemes.AUTO) followRow?.performClick()
            change()
            prefs.themeId = KeyoraThemes.CUSTOM
            renderRoute()
        }
        fun swatchRow(count: Int, selected: Int, draw: (Int) -> GradientDrawable, spoken: (Int) -> String, onPick: (Int) -> Unit) =
            HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(LinearLayout(context).apply {
                    setPadding(dp(2), dp(4), dp(2), dp(10))
                    repeat(count) { i ->
                        addView(View(context).apply {
                            val circle = draw(i).apply {
                                shape = GradientDrawable.OVAL
                                val on = mine && i == selected
                                setStroke(dp(if (on) 3 else 1), if (on) accentInk else cardStroke)
                            }
                            background = InsetDrawable(circle, dp(5))
                            contentDescription = spoken(i)
                            isClickable = true
                            isFocusable = true
                            isSelected = mine && i == selected
                            setOnClickListener { pick { onPick(i) } }
                        }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { rightMargin = dp(2) })
                    }
                })
            }
        addView(TextView(context).apply { text = "Background"; textSize = 12.5f; setTextColor(textMuted); setPadding(dp(4), 0, 0, 0) })
        addView(swatchRow(KeyoraThemes.BACKDROPS.size, prefs.customBackdrop, { i ->
            val (t, m, b) = KeyoraThemes.BACKDROPS[i]
            GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(t, m, b))
        }, { "Background ${it + 1}" }) { prefs.customBackdrop = it })
        addView(TextView(context).apply { text = "Accent"; textSize = 12.5f; setTextColor(textMuted); setPadding(dp(4), 0, 0, 0) })
        addView(swatchRow(KeyoraThemes.ACCENTS.size, KeyoraThemes.ACCENTS.indexOf(prefs.customAccent), { i ->
            GradientDrawable().apply { setColor(KeyoraThemes.ACCENTS[i]) }
        }, { "Accent ${it + 1}" }) { prefs.customAccent = KeyoraThemes.ACCENTS[it] })
        addView(TextView(context).apply { text = "Keys"; textSize = 12.5f; setTextColor(textMuted); setPadding(dp(4), 0, 0, dp(6)) })
        addView(choiceRow(KeyoraThemes.KEY_STYLES, { if (mine) prefs.customKeyStyle else -1 }) { i -> pick { prefs.customKeyStyle = i } }.first)
    })

    refreshSelection()
    root.post { fillThumbs(thumbViews, thumbW) }
    return pinned
}
