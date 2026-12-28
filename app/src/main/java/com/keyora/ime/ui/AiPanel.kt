package com.keyora.ime.ui

import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.ScrollView
import android.widget.TextView
import com.keyora.ime.ai.ByokAiClient
import com.keyora.ime.voice.ReadAloud
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Quiet AI: styles on top, the text in the middle, what to do with the result at the bottom. Only the text scrolls,
 * so the buttons stay in place however long it is. [keyButton] shows only when there is no key or it was refused.
 */
class AiPanel(
    private val kit: PanelKit,
    private val ai: ByokAiClient,
    private val scope: CoroutineScope,
    private val actions: DrawerActions,
    private val keyButton: TextView
) : LinearLayout(kit.context) {

    private val host = runCatching { java.net.URI(ai.baseUrl).host }.getOrNull() ?: "your provider"
    /** Exactly what a rewrite sends, on screen before anything leaves the phone. */
    private var target = actions.getTargetText()
    private var result = ""
    private var style = -1
    private fun dp(v: Int) = kit.dp(v)

    private val chips = STYLES.mapIndexed { i, s -> kit.button(s.label, 12f) { rewrite(i) }.also { kit.lead(it, s.icon) } }
    private val words = kit.text("", 13f, weight = 400).apply {
        // Bangla vowel signs need the room above and below
        includeFontPadding = true
        setPadding(dp(10), dp(7), dp(10), dp(7))
    }
    private val scroller = ScrollView(context).apply {
        background = kit.shape(kit.theme.keyBg, 10)
        addView(words)
    }
    private val status = kit.text("", 11.5f, weight = 400).apply {
        alpha = 0.78f
        maxLines = 2
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    /** Says where the text goes; there whenever a tap would send it. */
    private val note = kit.text("Sent with your own key to $host only when you tap a style", 10.5f, weight = 400).apply {
        alpha = 0.65f
        maxLines = 2
        setPadding(0, dp(3), 0, 0)
    }
    private val listen = kit.button("Listen", 12f) { toggleListen() }.also { kit.lead(it, "sound") }
    private val again = kit.button("Try again", 12f) { rewrite(style) }.also { kit.lead(it, "reset") }
    private val copy: TextView = kit.button("Copy", 12f) { copyResult() }.also { kit.lead(it, "copy") }
    private val replace = kit.button("Replace", 12f, active = true) { replaceText() }.also { kit.lead(it, "done", kit.theme.accentFg) }
    private var reader: ReadAloud? = null

    init {
        orientation = VERTICAL
        val row = LinearLayout(context)
        chips.forEach { row.addView(it, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT).apply { rightMargin = dp(6) }) }
        addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }, LayoutParams(LayoutParams.MATCH_PARENT, dp(32)))
        addView(scroller, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(8); bottomMargin = dp(8) })
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(34)
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                addView(status)
                addView(note)
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(4) })
            listOf(listen, again, copy, replace).forEach { addView(it, LayoutParams(LayoutParams.WRAP_CONTENT, dp(34)).apply { leftMargin = dp(6) }) }
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })
        keyButton.visibility = if (ai.isConfigured) View.GONE else View.VISIBLE
        showTarget(when {
            !ai.isConfigured -> "Add your own API key to use rewrites."
            target.isBlank() -> NO_TEXT
            else -> "Pick a style"
        })
    }

    private fun toggleListen() {
        val current = reader
        if (current?.speaking == true) {
            current.stop()
            return
        }
        val text = words.text.toString()
        if (text.isBlank()) return
        val r = current ?: ReadAloud(context) { speaking, error ->
            post {
                listen.text = if (speaking) "Stop" else "Listen"
                kit.lead(listen, if (speaking) "stop" else "sound")
                if (error != null) status.text = error
            }
        }.also { reader = it }
        listen.text = "Stop"
        kit.lead(listen, "stop")
        val lang = if (text.any { it in '\u0980'..'\u09FF' }) "bn-BD" else "en-US"
        r.speak(text, lang)
    }

    override fun onDetachedFromWindow() {
        reader?.release()
        reader = null
        super.onDetachedFromWindow()
    }

    private fun showTarget(message: String) {
        result = ""
        show(target, message)
    }

    private fun show(text: String, message: String) {
        words.text = text
        scroller.scrollTo(0, 0)
        status.text = message
        listen.visibility = if (text.isBlank()) View.GONE else View.VISIBLE
        val done = if (result.isEmpty()) View.GONE else View.VISIBLE
        again.visibility = done
        copy.visibility = done
        copy.text = "Copy"
        replace.visibility = done
        note.visibility = if (result.isEmpty() && ai.isConfigured && target.isNotBlank()) View.VISIBLE else View.GONE
    }

    private fun choose(index: Int) {
        style = index
        chips.forEachIndexed { i, chip ->
            val on = i == index
            chip.isSelected = on
            val ink = if (on) kit.theme.accentFg else kit.theme.keyText
            chip.setTextColor(ink)
            kit.lead(chip, STYLES[i].icon, ink)
            chip.background = kit.pressable(if (on) kit.theme.accent else kit.theme.keyBg, 11)
        }
    }

    private fun rewrite(index: Int) {
        if (!ai.isConfigured) {
            status.text = "First tap Add API key above."
            return
        }
        val current = actions.getTargetText()
        if (current != target) {
            target = current
            choose(-1)
            return showTarget(if (current.isBlank()) NO_TEXT else "Your text changed. Check it, then pick a style")
        }
        if (target.isBlank()) return showTarget(NO_TEXT)
        choose(index)
        showTarget("Rewriting…")
        chips.forEach { it.isEnabled = false }
        scope.launch {
            ai.rewrite(target, STYLES[index].prompt).onSuccess {
                result = it
                show(it, if (it.isEmpty()) "Nothing came back. Try another style." else "")
            }.onFailure {
                if (it is ByokAiClient.KeyRefused) {
                    keyButton.text = "Change API key"
                    keyButton.visibility = View.VISIBLE
                }
                choose(-1)
                show(it.message ?: "The request failed.", "Your text wasn't changed.")
            }
            chips.forEach { it.isEnabled = true }
        }
    }

    private fun copyResult() {
        actions.onCopyText(result)
        copy.text = "Copied"
    }

    private fun replaceText() {
        // Replacing works on what is there now, so never write over text this result wasn't made from
        if (actions.getTargetText() != target) {
            status.text = "Your text changed, so it wasn't replaced."
            return
        }
        actions.replaceTargetText(result)
        actions.onClose()
    }

    private class Style(val icon: String, val label: String, val prompt: String)

    private companion object {
        const val NO_TEXT = "Type or select some text first."
        val STYLES = listOf(
            Style("done", "Fix grammar", "Fix grammar, spelling, and punctuation only."),
            Style("shorten", "Shorten", "Make this concise and clear."),
            Style("expand", "Expand", "Add a little more detail without inventing facts. Keep the tone."),
            Style("work", "Professional", "Rewrite in a polite, professional tone."),
            Style("chat", "Casual", "Rewrite in a warm, casual tone."),
            Style("avro", "To Bangla", "Translate naturally to Bangla."),
            Style("list", "Bullets", "Summarize as short bullet points.")
        )
    }
}
