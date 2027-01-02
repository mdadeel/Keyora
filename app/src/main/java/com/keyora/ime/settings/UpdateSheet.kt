package com.keyora.ime.settings

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.ScaleDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.format.Formatter
import android.text.style.BulletSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.keyora.ime.R
import com.keyora.ime.theme.KeyoraTheme
import com.keyora.ime.theme.KeyoraType
import com.keyora.ime.updates.UpdateInfo

/** One update from "what's new" to "install", in a single sheet at the bottom of the screen. */
internal class UpdateSheet(
    private val activity: ComponentActivity,
    val info: UpdateInfo,
    private val currentVersion: String,
    private val look: KeyoraTheme,
    private val surface: Int,
    private val soft: Int,
    private val muted: Int,
    private val onUpdate: () -> Unit,
    private val onCancelDownload: () -> Unit,
    private val onOpenRelease: () -> Unit
) {
    private val density = activity.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private val status = label(14.5f, 600, look.keyText)
    private val amount = label(13f, 500, muted)
    private val detail = label(13f, 500, muted).apply { setLineSpacing(0f, 1.15f) }
    private val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 100
        progressDrawable = LayerDrawable(arrayOf(
            rounded(ColorUtils.setAlphaComponent(look.keyText, 0x24), 4),
            ScaleDrawable(rounded(look.accent, 4), Gravity.START, 1f, -1f)
        )).apply { setId(0, android.R.id.background); setId(1, android.R.id.progress) }
        indeterminateTintList = ColorStateList.valueOf(look.accent)
    }
    private val progressBox = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(soft, 16)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(status, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(amount)
        })
        addView(bar, wide(top = 10).apply { height = dp(8) })
        addView(detail, wide(top = 6))
    }
    private val notes = ScrollView(activity).apply {
        isVerticalFadingEdgeEnabled = true
        setFadingEdgeLength(dp(24))
        addView(label(14f, 400, look.keyText).apply {
            text = styled(info.notes.ifBlank { "A newer version is ready on GitHub." })
            setLineSpacing(0f, 1.2f)
        })
    }
    private val notesTitle = label(13f, 600, muted).apply { text = "What's new" }
    private val secondary = button(primary = false)
    private val primary = button(primary = true)

    private val dialog = ComponentDialog(activity).apply {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(content())
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(minOf(context.resources.displayMetrics.widthPixels, dp(560)), ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            setWindowAnimations(android.R.style.Animation_InputMethod)
            setDimAmount(0.5f)
        }
    }

    val isShowing get() = dialog.isShowing
    fun dismiss() = dialog.dismiss()

    fun showAvailable() {
        showNotes(true)
        buttons("Later" to { dismiss() }, "Update now" to onUpdate)
        open(closable = true)
    }

    /** [total] is 0 or less when GitHub doesn't say how big the file is. */
    fun showProgress(done: Long, total: Long) {
        val checking = total > 0 && done >= total
        showNotes(false)
        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_NONE // not every percent
        status.text = when {
            checking -> "Checking the download"
            done == 0L -> "Contacting GitHub"
            total > 0 -> "Downloading ${done * 100 / total}%"
            else -> "Downloading"
        }
        amount.text = when {
            done == 0L -> ""
            total > 0 -> "${size(done)} of ${size(total)}"
            else -> size(done)
        }
        amount.visibility = View.VISIBLE
        bar.visibility = View.VISIBLE
        bar.isIndeterminate = checking || done == 0L || total <= 0
        if (!bar.isIndeterminate) bar.progress = (done * 100 / total).toInt()
        detail.text = if (checking) "Making sure it is signed by Keyora." else "Your words, clipboard and settings stay on this phone."
        buttons("Cancel" to { onCancelDownload(); dismiss() }, null)
        open(closable = false)
    }

    fun showReady(install: () -> Unit) {
        message("Ready to install", "Downloaded and checked. Android asks you to confirm, then Keyora restarts with the new version.")
        buttons("Later" to { dismiss() }, "Install" to install)
        open(closable = true)
    }

    /** [retry] is off when trying again can't help. */
    fun showFailed(title: String, reason: String, retry: Boolean) {
        message(title, reason)
        val release: Pair<String, () -> Unit> = "Release page" to { onOpenRelease(); dismiss() }
        if (retry) buttons(release, "Try again" to onUpdate) else buttons("Close" to { dismiss() }, release)
        open(closable = true)
    }

    private fun message(title: String, text: String) {
        showNotes(false)
        amount.visibility = View.GONE
        bar.visibility = View.GONE
        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        status.text = title
        detail.text = text
    }

    /** What's new, or once the user has decided, only how the update is going. */
    private fun showNotes(show: Boolean) {
        notesTitle.visibility = if (show) View.VISIBLE else View.GONE
        notes.visibility = notesTitle.visibility
        progressBox.visibility = if (show) View.GONE else View.VISIBLE
    }

    private fun open(closable: Boolean) {
        dialog.setCancelable(closable)
        dialog.setCanceledOnTouchOutside(closable)
        if (!dialog.isShowing && !activity.isFinishing) dialog.show()
    }

    private fun buttons(left: Pair<String, () -> Unit>, right: Pair<String, () -> Unit>?) {
        secondary.text = left.first
        secondary.setOnClickListener { left.second() }
        primary.visibility = if (right == null) View.GONE else View.VISIBLE
        right?.let { (text, action) ->
            primary.text = text
            primary.setOnClickListener { action() }
        }
    }

    private fun content() = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(surface, 28)
        setPadding(dp(20), dp(20), dp(20), dp(16))
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(context).apply {
                val bg = ContextCompat.getDrawable(context, R.drawable.ic_launcher_background)!!
                val fg = ContextCompat.getDrawable(context, R.drawable.ic_launcher_foreground)!!
                setImageDrawable(LayerDrawable(arrayOf(bg, InsetDrawable(fg, -dp(52) / 4))))
                scaleType = ImageView.ScaleType.FIT_XY
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, 14f * density)
                    }
                }
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(52), dp(52)).apply { rightMargin = dp(14) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(20f, 700, look.keyText).apply { text = "Keyora ${info.version}" })
                addView(label(13f, 500, muted).apply { text = "You have $currentVersion" })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        })
        addView(notesTitle, wide(top = 18))
        // Long notes scroll inside the sheet, so the buttons are always in view
        addView(notes, wide(top = 6).apply {
            notes.measure(
                View.MeasureSpec.makeMeasureSpec(minOf(resources.displayMetrics.widthPixels, dp(560)) - dp(64), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.UNSPECIFIED
            )
            height = minOf(notes.measuredHeight, resources.displayMetrics.heightPixels * 36 / 100)
            weight = 1f // gives way first on short screens
        })
        addView(progressBox, wide(top = 14))
        addView(LinearLayout(context).apply {
            addView(secondary, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(primary, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
        }, wide(top = 16))
    }.let { sheet ->
        // Floats clear of the screen edges and the navigation bar
        LinearLayout(activity).apply {
            setPadding(dp(12), 0, dp(12), dp(12))
            addView(sheet, wide())
        }
    }

    /** Release notes as plain text: "• " lines become bullets, the other lines headings. */
    private fun styled(text: String) = SpannableStringBuilder().apply {
        text.lines().filter { it.isNotBlank() }.forEach { line ->
            val bullet = line.startsWith("• ")
            if (isNotEmpty()) append(if (bullet) "\n" else "\n\n")
            val from = length
            append(line.removePrefix("• "))
            if (bullet) {
                setSpan(BulletSpan(dp(8), if (ColorUtils.calculateContrast(look.accent, surface) >= 3.0) look.accent else look.keyText), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(muted), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            } else setSpan(StyleSpan(Typeface.BOLD), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun size(bytes: Long) = Formatter.formatShortFileSize(activity, bytes)

    private fun wide(top: Int = 0) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }

    private fun rounded(fill: Int, radius: Int) = GradientDrawable().apply { setColor(fill); cornerRadius = radius * density }

    private fun label(size: Float, weight: Int, color: Int) = TextView(activity).apply {
        textSize = size
        typeface = KeyoraType.of(context, weight)
        setTextColor(color)
    }

    private fun button(primary: Boolean) = Button(activity).apply {
        isAllCaps = false
        textSize = 15f
        typeface = KeyoraType.of(context, 600)
        setTextColor(if (primary) look.accentFg else look.keyText)
        background = rounded(if (primary) look.accent else soft, 16)
        stateListAnimator = null
        minHeight = dp(50)
    }
}
