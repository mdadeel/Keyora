package com.keyora.ime.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.keyora.ime.data.ScreenshotWatcher
import com.keyora.ime.theme.KeyoraPrefs
import com.keyora.ime.theme.KeyoraType
import com.keyora.ime.ui.KeyoraIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun KeyoraSettingsActivity.buildVaultRoute(root: LinearLayout) {
    val generation = routeGeneration
    val settingsNoteRef = arrayOfNulls<TextView>(1)
    val settingsFold = foldCard("Clipboard settings", if (prefs.incognito) "Paused" else null, null) {
        addView(makeToggleRow(
            "Skip codes and passwords",
            "One-time codes and text that mentions a password",
            prefs.skipOtp
        ) { prefs.skipOtp = it })
        addView(fullDivider())
        addView(makeToggleRow("Offer what I just copied", "Show it above the keys for one-tap pasting", prefs.clipOnStrip) { prefs.clipOnStrip = it })
        addView(fullDivider())
        addView(makeToggleRow(
            "Paste new screenshots",
            "Copies each new screenshot, ready to paste. Needs access to photos",
            prefs.screenshotOnStrip && ScreenshotWatcher.hasPermission(this@buildVaultRoute)
        ) { on ->
            prefs.screenshotOnStrip = on
            if (on && !ScreenshotWatcher.hasPermission(this@buildVaultRoute)) askPhotos.launch(ScreenshotWatcher.PERMISSION)
        })
        addView(fullDivider())
        addView(makeToggleRow(
            "Pause clipboard",
            "Saves nothing you copy until you turn this off",
            prefs.incognito
        ) {
            prefs.incognito = it
            settingsNoteRef[0]?.text = if (it) "Paused" else ""
        })
        addView(fullDivider())
        val retentionLabel = when (prefs.clipRetentionHours) {
            1 -> "Auto-clear unpinned: 1 hour"
            24 -> "Auto-clear unpinned: 24 hours"
            168 -> "Auto-clear unpinned: 7 days"
            else -> "Auto-clear unpinned: Never"
        }
        addView(actionRow(retentionLabel, true) {
            val options = KeyoraPrefs.RETENTION_OPTIONS
            val labels = arrayOf("Never", "After 1 hour", "After 24 hours", "After 7 days")
            AlertDialog.Builder(this@buildVaultRoute)
                .setTitle("Auto-clear unpinned clips")
                .setSingleChoiceItems(labels, options.indexOf(prefs.clipRetentionHours).coerceAtLeast(0)) { d, i ->
                    prefs.clipRetentionHours = options[i]
                    val hours = options[i]
                    d.dismiss()
                    lifecycleScope.launch {
                        if (hours > 0) {
                            val cutoff = System.currentTimeMillis() - hours * 3_600_000L
                            withContext(Dispatchers.IO) { vault.pruneOlderThan(cutoff) }
                        }
                        renderRoute()
                    }
                }
                .show()
        })
        addView(fullDivider())
        addView(cardNote("In password boxes Keyora offers no words, learns nothing and saves nothing you copy. Your clipboard never leaves this phone unless you put it in a backup."))
    }
    settingsNoteRef[0] = settingsFold.findViewWithTag("note")

    val clipsCard = card()
    val listHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val countLabel = sectionLabel("Saved clips")

    val headerRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(countLabel.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val clearBtn = TextView(context).apply {
            text = "Clear all"
            textSize = 12.5f
            typeface = KeyoraType.of(context, 600)
            setTextColor(danger)
            setPadding(dp(8), dp(4), dp(4), dp(8))
            setOnClickListener {
                lifecycleScope.launch {
                    val count = withContext(Dispatchers.IO) { vault.count() }
                    if (count == 0) return@launch
                    AlertDialog.Builder(this@buildVaultRoute)
                        .setTitle("Clear clipboard?")
                        .setMessage("This permanently deletes every saved clip and photo, including pinned ones.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Clear all") { _, _ ->
                            lifecycleScope.launch {
                                withContext(Dispatchers.IO) { vault.clearAll() }
                                renderRoute()
                            }
                        }
                        .show()
                }
            }
        }
        addView(clearBtn)
    }
    clipsCard.addView(headerRow)

    val searchBox = makeInput("Search saved clips…", "")
    val undoBar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        background = rounded(secondaryBg, 10f)
        setPadding(dp(12), dp(6), dp(8), dp(6))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
    }
    val undoText = TextView(this).apply {
        text = "Clip deleted"
        textSize = 13f
        setTextColor(textMain)
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    }
    val undoBtn = TextView(this).apply {
        text = "Undo"
        textSize = 13.5f
        typeface = KeyoraType.of(context, 700)
        setTextColor(accentInk)
        background = rowRipple(8f)
        setPadding(dp(10), dp(6), dp(10), dp(6))
    }
    undoBar.addView(undoText)
    undoBar.addView(undoBtn)
    val owner = this
    var populateJob: Job? = null
    var pendingDeleteId: Long? = null
    var pendingDeleteJob: Job? = null
    fun populate(query: String, debounceMs: Long = 0) {
        populateJob?.cancel()
        populateJob = lifecycleScope.launch {
            if (debounceMs > 0) delay(debounceMs)
            val (items, total) = withContext(Dispatchers.IO) {
                vault.list(query = query, limit = 100) to vault.count()
            }
            if (!isActive || generation != routeGeneration) return@launch
            val visible = items.filter { it.id != pendingDeleteId }
            listHost.removeAllViews()
            countLabel.text = "Saved clips (${if (pendingDeleteId != null) (total - 1).coerceAtLeast(0) else total})"
            if (visible.isEmpty()) {
                listHost.addView(TextView(owner).apply {
                    text = if (query.isBlank()) "No saved clips yet.\nCopy text or a photo anywhere and it stays here until you delete it."
                    else "No clips match \"$query\"."
                    textSize = 13f
                    gravity = Gravity.CENTER
                    setTextColor(textMuted)
                    setPadding(dp(12), dp(22), dp(12), dp(18))
                })
                return@launch
            }
            visible.forEachIndexed { idx, clip ->
                if (idx > 0) listHost.addView(fullDivider())
                val row = LinearLayout(owner).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = rowRipple()
                    isClickable = true
                    isFocusable = true
                    setPadding(dp(2), dp(10), dp(2), dp(10))
                    setOnClickListener {
                        if (clip.file == null) {
                            (getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager)
                                .setPrimaryClip(ClipData.newPlainText("Keyora clip", clip.label))
                            Toast.makeText(owner, "Copied", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                clip.file?.let { name ->
                    row.addView(ImageView(owner).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        background = rounded(secondaryBg, 10f)
                        clipToOutline = true
                        layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply { rightMargin = dp(12) }
                        lifecycleScope.launch {
                            withContext(Dispatchers.IO) { vault.images.thumbnail(name) }?.let(::setImageBitmap)
                        }
                    })
                }
                row.addView(LinearLayout(owner).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(TextView(context).apply {
                        text = clip.label
                        textSize = 13.5f
                        maxLines = 3
                        ellipsize = TextUtils.TruncateAt.END
                        setTextColor(textMain)
                    })
                    addView(TextView(context).apply {
                        text = if (clip.pinned) "Pinned · ${clip.type}" else clip.type
                        textSize = 11f
                        setTextColor(if (clip.pinned) accentInk else textMuted)
                        setPadding(0, dp(2), 0, 0)
                    })
                })
                row.addView(KeyoraIcons.ToolIconView(owner, if (clip.pinned) "unpin" else "pin", if (clip.pinned) accentInk else textMuted).apply {
                    contentDescription = if (clip.pinned) "Unpin clip" else "Pin clip"
                    background = rowRipple(99f)
                    setOnClickListener {
                        owner.lifecycleScope.launch {
                            withContext(Dispatchers.IO) { vault.togglePin(clip.id, !clip.pinned) }
                            populate(searchBox.text.toString())
                        }
                    }
                }, LinearLayout.LayoutParams(dp(48), dp(48)))
                row.addView(KeyoraIcons.ToolIconView(owner, "trash", textMuted).apply {
                    contentDescription = "Delete clip"
                    background = rowRipple(99f)
                    setOnClickListener {
                        // Commit any previously pending delete before staging a new one
                        val prev = pendingDeleteId
                        pendingDeleteJob?.cancel()
                        if (prev != null) {
                            owner.lifecycleScope.launch(Dispatchers.IO) { vault.delete(prev) }
                        }
                        pendingDeleteId = clip.id
                        undoBar.visibility = View.VISIBLE
                        undoBtn.setOnClickListener {
                            pendingDeleteJob?.cancel()
                            pendingDeleteId = null
                            undoBar.visibility = View.GONE
                            populate(searchBox.text.toString())
                        }
                        pendingDeleteJob = owner.lifecycleScope.launch {
                            delay(4_000L)
                            val idToDelete = pendingDeleteId
                            pendingDeleteId = null
                            undoBar.visibility = View.GONE
                            if (idToDelete != null) withContext(Dispatchers.IO) { vault.delete(idToDelete) }
                            populate(searchBox.text.toString())
                        }
                        populate(searchBox.text.toString())
                    }
                }, LinearLayout.LayoutParams(dp(48), dp(48)))
                listHost.addView(row)
            }
            applyFont(listHost)
        }
    }

    searchBox.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            populate(s?.toString().orEmpty(), 180)
        }
        override fun afterTextChanged(s: Editable?) = Unit
    })

    clipsCard.addView(undoBar)
    clipsCard.addView(searchBox)
    clipsCard.addView(listHost)
    populate("")
    root.addView(clipsCard)
    root.addView(settingsFold)
}
