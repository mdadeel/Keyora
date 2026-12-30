package com.keyora.ime.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.keyora.ime.features.Emoji
import com.keyora.ime.features.EmojiData
import com.keyora.ime.theme.KeyoraPrefs

/**
 * Every emoji in one continuous scroll: recents first, then each category under a small heading.
 * The icon row jumps to a category and follows along while scrolling. Hold an emoji with skin tones to pick one.
 */
class EmojiGrid(
    private val kit: PanelKit,
    private val prefs: KeyoraPrefs,
    data: EmojiData,
    query: String,
    private val actions: DrawerActions
) : LinearLayout(kit.context) {

    private sealed interface Row { val section: Int }
    private class Header(val title: String, override val section: Int) : Row
    private class Line(val emoji: List<Emoji>, override val section: Int) : Row

    private val top = LinearLayout(context)
    private val list = ListView(context)
    private val sections = ArrayList<String>()
    private val rows = ArrayList<Row>()
    private val headerRow = ArrayList<Int>()
    private var active = -1

    init {
        orientation = VERTICAL
        val found = data.search(query, 160)
        val recent = prefs.recentEmoji.take(COLUMNS * 3).map { Emoji(it, "recent emoji", emptyList()) }
        fun section(title: String, items: List<Emoji>) {
            if (items.isEmpty()) return
            val index = sections.size
            sections += title
            headerRow += rows.size
            rows += Header(title, index)
            items.chunked(COLUMNS).forEach { rows += Line(it, index) }
        }
        if (query.isNotBlank()) section(SEARCH, found) else {
            section(RECENT, recent)
            data.groups.forEach { (name, items) -> section(name, items) }
        }

        addView(top, LayoutParams(LayoutParams.MATCH_PARENT, kit.dp(34)).apply { bottomMargin = kit.dp(2) })
        addView(list.apply {
            divider = null
            dividerHeight = 0
            isVerticalScrollBarEnabled = false
            selector = android.graphics.drawable.ColorDrawable(0)
            adapter = Adapter()
            setOnScrollListener(object : AbsListView.OnScrollListener {
                override fun onScrollStateChanged(view: AbsListView, state: Int) = Unit
                override fun onScroll(view: AbsListView, first: Int, visible: Int, total: Int) {
                    rows.getOrNull(first)?.let { highlight(it.section) }
                }
            })
        }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        showTabs()
    }

    private fun showTabs() {
        top.removeAllViews()
        active = -1
        sections.forEachIndexed { i, title ->
            top.addView(CategoryIcon(context, title).apply {
                contentDescription = title
                background = kit.pressable(0, 10)
                setOnClickListener {
                    list.setSelectionFromTop(headerRow[i], 0)
                    highlight(i)
                }
            }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        }
        highlight(rows.getOrNull(list.firstVisiblePosition)?.section ?: 0)
    }

    private fun highlight(section: Int) {
        if (section == active || top.childCount != sections.size) return
        active = section
        for (i in 0 until top.childCount) (top.getChildAt(i) as? CategoryIcon)?.selected(i == section)
    }

    /** Swaps the icon row for the six tones of one emoji. */
    private fun showTones(emoji: Emoji) {
        top.removeAllViews()
        (listOf(emoji.char) + emoji.tones).forEachIndexed { tone, char ->
            top.addView(kit.button(char, 21f, spoken = "${emoji.name}, tone $tone") {
                prefs.skinTone = tone
                actions.onPickEmoji(char)
                showTabs()
                (list.adapter as BaseAdapter).notifyDataSetChanged()
            }.apply { setPadding(0, 0, 0, 0) }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { rightMargin = kit.dp(3) })
        }
    }

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(position: Int) = if (rows[position] is Header) 0 else 1
        override fun isEnabled(position: Int) = false

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View = when (val row = rows[position]) {
            is Header -> ((convertView as? TextView) ?: kit.text("", 11f, kit.theme.keySub, 600).apply {
                setPadding(kit.dp(6), kit.dp(10), 0, kit.dp(4))
                layoutParams = AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }).apply { text = row.title }
            is Line -> ((convertView as? LinearLayout) ?: LinearLayout(context).apply {
                layoutParams = AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, kit.dp(44))
                repeat(COLUMNS) { addView(cell(), LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)) }
            }).apply {
                for (i in 0 until COLUMNS) bind(getChildAt(i) as TextView, row.emoji.getOrNull(i))
            }
        }

        private fun cell() = TextView(context).apply {
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT
            textSize = 25f
            includeFontPadding = false
            setTextColor(kit.theme.keyText)
        }

        private fun bind(view: TextView, emoji: Emoji?) {
            if (emoji == null) {
                view.text = ""
                view.background = null
                view.setOnClickListener(null)
                view.setOnLongClickListener(null)
                view.isClickable = false
                return
            }
            val char = emoji.withTone(prefs.skinTone)
            view.text = char
            view.contentDescription = emoji.name
            view.background = kit.pressable(0, 11)
            view.setOnClickListener { actions.onPickEmoji(char) }
            if (emoji.tones.isEmpty()) {
                view.setOnLongClickListener(null)
                view.isLongClickable = false
            } else {
                view.setOnLongClickListener { showTones(emoji); true }
            }
        }
    }

    /** Thin line icons for the category row; the current one is drawn in the accent colour with a dot below. */
    private inner class CategoryIcon(context: Context, private val id: String) : View(context) {
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = kit.dp(1).toFloat() * 1.6f
        }
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private val path = Path()
        private var on = false

        fun selected(value: Boolean) {
            if (on == value) return
            on = value
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val color = if (on) kit.theme.accentText else kit.theme.keySub
            line.color = color
            dot.color = color
            val cx = width / 2f
            val cy = height / 2f - kit.dp(2)
            val r = kit.dp(8).toFloat()
            if (on) canvas.drawCircle(cx, height - kit.dp(3).toFloat(), kit.dp(2).toFloat(), dot)
            when (id) {
                RECENT -> {
                    canvas.drawCircle(cx, cy, r, line)
                    canvas.drawLine(cx, cy, cx, cy - r * 0.55f, line)
                    canvas.drawLine(cx, cy, cx + r * 0.45f, cy + r * 0.2f, line)
                }
                "Smileys & Emotion", SEARCH -> {
                    canvas.drawCircle(cx, cy, r, line)
                    canvas.drawCircle(cx - r * 0.35f, cy - r * 0.2f, r * 0.08f, line)
                    canvas.drawCircle(cx + r * 0.35f, cy - r * 0.2f, r * 0.08f, line)
                    rect.set(cx - r * 0.5f, cy - r * 0.2f, cx + r * 0.5f, cy + r * 0.55f)
                    canvas.drawArc(rect, 20f, 140f, false, line)
                }
                "People & Body" -> {
                    canvas.drawCircle(cx, cy - r * 0.4f, r * 0.42f, line)
                    rect.set(cx - r * 0.85f, cy + r * 0.2f, cx + r * 0.85f, cy + r * 1.6f)
                    canvas.drawArc(rect, 180f, 180f, false, line)
                }
                "Animals & Nature" -> {
                    rect.set(cx - r * 0.5f, cy, cx + r * 0.5f, cy + r * 0.85f)
                    canvas.drawOval(rect, line)
                    for (i in ANIMAL_EARS.indices step 2) {
                        canvas.drawCircle(cx + r * ANIMAL_EARS[i], cy + r * ANIMAL_EARS[i + 1], r * 0.2f, line)
                    }
                }
                "Food & Drink" -> {
                    path.reset()
                    path.moveTo(cx - r * 0.75f, cy - r * 0.45f)
                    path.lineTo(cx + r * 0.45f, cy - r * 0.45f)
                    path.lineTo(cx + r * 0.3f, cy + r * 0.8f)
                    path.lineTo(cx - r * 0.6f, cy + r * 0.8f)
                    path.close()
                    canvas.drawPath(path, line)
                    rect.set(cx + r * 0.2f, cy - r * 0.25f, cx + r * 0.95f, cy + r * 0.45f)
                    canvas.drawArc(rect, -90f, 180f, false, line)
                    canvas.drawLine(cx - r * 0.3f, cy - r * 0.75f, cx - r * 0.2f, cy - r * 1.0f, line)
                    canvas.drawLine(cx + r * 0.05f, cy - r * 0.75f, cx + r * 0.15f, cy - r * 1.0f, line)
                }
                "Travel & Places" -> {
                    canvas.drawRoundRect(cx - r, cy - r * 0.15f, cx + r, cy + r * 0.55f, r * 0.25f, r * 0.25f, line)
                    canvas.drawLine(cx - r * 0.6f, cy - r * 0.15f, cx - r * 0.35f, cy - r * 0.65f, line)
                    canvas.drawLine(cx - r * 0.35f, cy - r * 0.65f, cx + r * 0.35f, cy - r * 0.65f, line)
                    canvas.drawLine(cx + r * 0.35f, cy - r * 0.65f, cx + r * 0.6f, cy - r * 0.15f, line)
                    canvas.drawCircle(cx - r * 0.55f, cy + r * 0.75f, r * 0.18f, line)
                    canvas.drawCircle(cx + r * 0.55f, cy + r * 0.75f, r * 0.18f, line)
                }
                "Activities" -> {
                    canvas.drawCircle(cx, cy, r, line)
                    rect.set(cx - r * 1.6f, cy - r, cx + r * 0.4f, cy + r)
                    canvas.drawArc(rect, -60f, 120f, false, line)
                    rect.set(cx - r * 0.4f, cy - r, cx + r * 1.6f, cy + r)
                    canvas.drawArc(rect, 120f, 120f, false, line)
                }
                "Objects" -> {
                    rect.set(cx - r * 0.7f, cy - r, cx + r * 0.7f, cy + r * 0.4f)
                    canvas.drawArc(rect, 140f, 260f, false, line)
                    canvas.drawLine(cx - r * 0.35f, cy + r * 0.45f, cx - r * 0.35f, cy + r * 0.65f, line)
                    canvas.drawLine(cx + r * 0.35f, cy + r * 0.45f, cx + r * 0.35f, cy + r * 0.65f, line)
                    canvas.drawLine(cx - r * 0.35f, cy + r * 0.65f, cx + r * 0.35f, cy + r * 0.65f, line)
                    canvas.drawLine(cx - r * 0.2f, cy + r * 0.95f, cx + r * 0.2f, cy + r * 0.95f, line)
                }
                "Symbols" -> {
                    path.reset()
                    path.moveTo(cx, cy + r * 0.8f)
                    path.cubicTo(cx - r * 1.3f, cy - r * 0.1f, cx - r * 0.6f, cy - r * 1.1f, cx, cy - r * 0.35f)
                    path.cubicTo(cx + r * 0.6f, cy - r * 1.1f, cx + r * 1.3f, cy - r * 0.1f, cx, cy + r * 0.8f)
                    canvas.drawPath(path, line)
                }
                "Flags" -> {
                    canvas.drawLine(cx - r * 0.7f, cy - r, cx - r * 0.7f, cy + r, line)
                    path.reset()
                    path.moveTo(cx - r * 0.7f, cy - r * 0.9f)
                    path.quadTo(cx - r * 0.1f, cy - r * 1.25f, cx + r * 0.2f, cy - r * 0.9f)
                    path.quadTo(cx + r * 0.5f, cy - r * 0.6f, cx + r * 0.9f, cy - r * 0.85f)
                    path.lineTo(cx + r * 0.9f, cy + r * 0.1f)
                    path.quadTo(cx + r * 0.5f, cy + r * 0.35f, cx + r * 0.2f, cy + r * 0.05f)
                    path.quadTo(cx - r * 0.1f, cy - r * 0.3f, cx - r * 0.7f, cy + r * 0.05f)
                    canvas.drawPath(path, line)
                }
                else -> canvas.drawCircle(cx, cy, r * 0.2f, dot)
            }
        }
    }

    private companion object {
        const val COLUMNS = 8
        const val RECENT = "Recently used"
        const val SEARCH = "Search results"
        val ANIMAL_EARS = floatArrayOf(-0.75f, -0.15f, -0.3f, -0.65f, 0.3f, -0.65f, 0.75f, -0.15f)
    }
}
