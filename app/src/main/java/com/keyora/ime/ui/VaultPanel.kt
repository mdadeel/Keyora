package com.keyora.ime.ui

import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.ScrollView
import com.keyora.ime.data.ClipItem
import com.keyora.ime.data.ClipboardVaultDb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The visual clipboard: photos, links and text as cards in two columns. Tap to paste, hold for pin and delete. */
class VaultPanel(
    private val kit: PanelKit,
    private val vault: ClipboardVaultDb,
    private val scope: CoroutineScope,
    private val query: String,
    private val actions: DrawerActions
) : LinearLayout(kit.context) {

    private var filter = "all"
    private val chips = LinearLayout(context)
    private val body = FrameLayout(context)
    private fun dp(v: Int) = kit.dp(v)

    init {
        orientation = VERTICAL
        addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        }, LayoutParams(LayoutParams.MATCH_PARENT, dp(34)).apply { bottomMargin = dp(8) })
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        render()
    }

    private fun render() {
        chips.removeAllViews()
        FILTERS.forEach { (id, label) ->
            chips.addView(kit.button(label, 13f, active = id == filter) {
                filter = id
                render()
            }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT).apply { rightMargin = dp(6) })
        }
        body.removeAllViews()
        val activeFilter = filter
        // Capture current query + filter so a fast chip tap discards stale IO results
        scope.launch {
            val clips = withContext(Dispatchers.IO) {
                vault.list(query, limit = 80, filter = activeFilter)
            }
            if (activeFilter != filter) return@launch
            body.removeAllViews()
            body.addView(if (clips.isEmpty()) emptyState() else cards(clips))
        }
    }

    private fun emptyState(): View {
        val message = when {
            query.isNotBlank() -> "Nothing matches “$query”."
            filter == "image" -> "Copy a photo in any app and it shows up here."
            filter == "pinned" -> "Hold a card and tap Pin to keep it at the top."
            else -> "Copy text, a link or a photo and it stays here until you delete it."
        }
        return kit.text(message, 14f, kit.theme.keySub).apply {
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.25f)
            setPadding(dp(32), 0, dp(32), 0)
            layoutParams = FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
    }

    private fun cards(clips: List<ClipItem>): View {
        val columns = List(2) { LinearLayout(context).apply { orientation = VERTICAL } }
        val heights = IntArray(2)
        clips.forEach { clip ->
            val i = if (heights[0] <= heights[1]) 0 else 1
            heights[i] += if (clip.isImage) 112 else 36 + 17 * (clip.text.length / 22).coerceAtMost(3)
            columns[i].addView(card(clip), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        }
        return ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(LinearLayout(context).apply {
                columns.forEachIndexed { i, c -> addView(c, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { if (i == 0) rightMargin = dp(8) }) }
            })
        }
    }

    private fun card(clip: ClipItem): View {
        val holder = FrameLayout(context)
        val content: View = if (clip.isImage) {
            ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                scope.launch {
                    val bitmap = withContext(Dispatchers.IO) { vault.images.thumbnail(clip.file!!) }
                    if (bitmap != null) setImageBitmap(bitmap)
                }
            }
        } else {
            kit.text(clip.text.take(300), 13.5f, if (clip.type == "link") kit.theme.accentText else kit.theme.keyText).apply {
                maxLines = 4
                ellipsize = TextUtils.TruncateAt.END
                setLineSpacing(0f, 1.15f)
                setPadding(dp(11), dp(10), dp(if (clip.pinned) 24 else 11), dp(10))
            }
        }
        content.background = kit.pressable(kit.theme.keyBg, 12)
        content.contentDescription = "Paste ${clip.label}${if (clip.pinned) ", pinned" else ""}"
        content.setOnClickListener {
            actions.onPasteClip(clip)
            actions.onClose()
        }
        content.setOnLongClickListener {
            // The card hides while its actions show: see-through themes would otherwise show its text behind the buttons
            content.visibility = View.INVISIBLE
            holder.addView(options(clip, holder, content), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            true
        }
        holder.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, if (clip.isImage) dp(104) else ViewGroup.LayoutParams.WRAP_CONTENT))
        holder.minimumHeight = dp(44)
        if (clip.pinned) {
            holder.addView(View(context).apply { background = kit.shape(kit.theme.accent, 99, kit.theme.keyBg) },
                FrameLayout.LayoutParams(dp(13), dp(13), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(6), dp(6), 0) })
        }
        return holder
    }

    /** Covers the card with its actions. */
    private fun options(clip: ClipItem, holder: FrameLayout, content: View): View = LinearLayout(context).apply {
        gravity = Gravity.CENTER
        background = kit.shape(kit.theme.keyFnBg, 12)
        isClickable = true
        setOnClickListener {
            holder.removeView(this)
            content.visibility = View.VISIBLE
        }
        fun add(icon: String, spoken: String, active: Boolean, run: () -> Unit) = addView(
            kit.icon(icon, spoken, active) {
                run()
                render()
            },
            LayoutParams(0, dp(38), 1f).apply { setMargins(dp(4), 0, dp(4), 0) }
        )
        add(if (clip.pinned) "unpin" else "pin", if (clip.pinned) "Unpin" else "Pin", true) { vault.togglePin(clip.id, !clip.pinned) }
        add("trash", "Delete", false) { vault.delete(clip.id) }
    }

    private companion object {
        val FILTERS = listOf("all" to "All", "image" to "Photos", "link" to "Links", "text" to "Text", "pinned" to "Pinned")
    }
}
