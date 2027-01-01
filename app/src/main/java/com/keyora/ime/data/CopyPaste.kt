package com.keyora.ime.data

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import com.keyora.ime.FieldKind
import com.keyora.ime.ImeHost
import com.keyora.ime.ui.Strip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Copying and pasting: keeps what is copied, offers it on the strip once, and pastes text and photos. */
internal class CopyPaste(private val host: ImeHost, private val vault: ClipboardVaultDb, private val onSaved: () -> Unit) {
    private val context get() = host.context
    private val prefs get() = host.prefs
    private val scope get() = host.scope
    private val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    private val listener = ClipboardManager.OnPrimaryClipChangedListener { onCopied() }
    /** Offers each new screenshot on the strip, like Gboard; only when the user turned it on and allowed photos. */
    private val screenshots by lazy { ScreenshotWatcher(context, ::onScreenshot) }

    private class FreshClip(val item: ClipItem, val ephemeral: Boolean = false, val screenshot: Boolean = false)

    /** The thing just copied; shown on the strip until the user types or hides the keyboard. */
    private val offer = ClipOffer<FreshClip>()
    /** Text just pasted from the strip; its Paste button stays for another go while the cursor is right after it. */
    private var pasteAgain: ClipItem? = null

    fun start() {
        watchScreenshots()
        clipboard.addPrimaryClipChangedListener(listener)
    }

    fun stop() {
        screenshots.stop()
        clipboard.removePrimaryClipChangedListener(listener)
    }

    fun watchScreenshots() = if (prefs.screenshotOnStrip) screenshots.start() else screenshots.stop()

    /** Typing: the offer has had its chance. */
    fun clearOffer() = offer.clear()

    /** The close button beside the offer. */
    fun dismiss() {
        offer.clear()
        pasteAgain = null
    }

    fun copy(text: String, label: String? = null): Boolean = runCatching { clipboard.setPrimaryClip(ClipData.newPlainText(label, text)) }.isSuccess

    /** What the strip offers to paste, with [before] the text before the cursor; null for nothing. */
    fun strip(before: String): Strip? {
        offer.take(SystemClock.elapsedRealtime(), host.showing && prefs.clipOnStrip, before)?.let { offered ->
            val it = offered.item
            val thumb = it.file?.let(vault.images::cachedThumbnail)
            val label = when {
                offered.screenshot -> "Screenshot"
                it.isImage -> "Photo copied"
                it.type == "otp" -> "Code: ${it.text}"
                else -> it.text
            }
            return Strip.Clip(label, thumb)
        }
        pasteAgain?.let {
            if (before.endsWith(it.text.takeLast(64))) return Strip.Clip(it.text, null)
            pasteAgain = null
        }
        return null
    }

    /** Runs a clipboard-vault query off the main thread; a closed or damaged database yields null instead of crashing. */
    suspend fun <T> withVault(block: () -> T): T? = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Keyora", "Clipboard vault unavailable", e)
            null
        }
    }

    /** Picks up something copied while the keyboard wasn't running, when no listener could hear it. */
    fun catchUp() {
        val copiedAt = runCatching { clipboard.primaryClipDescription?.timestamp }.getOrNull() ?: return
        if (copiedAt > 0L && copiedAt != prefs.lastClipCopyAt) onCopied()
    }

    private fun onCopied() {
        val clip = runCatching { clipboard.primaryClip }.getOrNull() ?: return
        val description = clip.description
        val copiedAt = description.timestamp
        // Remember every change, so a restart or field change never handles the same copy again
        prefs.lastClipCopyAt = copiedAt
        val sensitive = description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true
        // Whatever the strip was offering is no longer the latest copy
        if (description.label != OWN_LABEL) offer.clear()
        // Some apps let a password that is showing be copied
        val fromPassword = host.showing && host.editor?.inputType?.let(FieldKind::isPassword) == true
        if (prefs.incognito || sensitive || fromPassword || description.label == OWN_LABEL) return host.refresh()
        val items = (0 until clip.itemCount).map { clip.getItemAt(it) }
        val uri = items.firstNotNullOfOrNull { it.uri }
        val text = if (uri == null) items.firstOrNull()?.coerceToText(context)?.toString() else items.firstOrNull()?.text?.toString()
        // Offer 4-8 digit OTP codes as a temporary strip pill without ever saving them to SQLite
        if (uri == null && text != null && prefs.skipOtp && ClipboardVaultDb.isOtpCode(text)) {
            val otp = ClipItem(-1L, text.trim(), "otp", false, System.currentTimeMillis())
            offer.offer(FreshClip(otp, ephemeral = true), SystemClock.elapsedRealtime(), OTP_MS)
            return host.refresh()
        }
        val descImageMime = (0 until description.mimeTypeCount)
            .map { description.getMimeType(it) }
            .firstOrNull { it.startsWith("image/") }
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                try {
                    if (uri != null) {
                        val resolvedMime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
                        val mimeHint = resolvedMime?.takeIf { it.startsWith("image/") && it != "image/*" }
                            ?: descImageMime
                        val maybeImage = mimeHint?.startsWith("image/") == true ||
                            (uri.scheme == "content" && text.isNullOrBlank())
                        if (maybeImage) {
                            vault.saveImageFrom(uri, mimeHint)
                        } else {
                            text?.let { vault.save(it, prefs.skipOtp) }
                        }
                    } else {
                        text?.let { vault.save(it, prefs.skipOtp) }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A closed database or a provider failure must never crash the keyboard
                    Log.w("Keyora", "Could not save copied clip", e)
                    null
                }
            }
            if (saved != null) {
                offer.offer(FreshClip(saved), SystemClock.elapsedRealtime(), FRESH_MS)
                onSaved()
            }
            host.refresh()
        }
    }

    private fun onScreenshot(uri: android.net.Uri, mime: String?) {
        val fromPassword = host.editor?.inputType?.let(FieldKind::isPassword) == true
        if (!shouldSaveScreenshot(prefs.screenshotOnStrip, prefs.incognito, host.showing, fromPassword)) return
        scope.launch {
            val saved = withVault { vault.saveImageFrom(uri, mime) } ?: return@launch
            // On the clipboard too, for apps that only paste from their own menu
            val file = saved.file?.let(vault.images::file)
            if (file != null) runCatching { clipboard.setPrimaryClip(ClipData(OWN_LABEL, arrayOf(saved.mime ?: "image/*"), ClipData.Item(vault.images.shareUri(file)))) }
                .onFailure { Log.w("Keyora", "Could not copy the screenshot", it) }
            offer.offer(FreshClip(saved, screenshot = true), SystemClock.elapsedRealtime(), FRESH_MS)
            onSaved()
            host.refresh()
        }
    }

    fun pasteLatest() {
        host.clearTypingState()
        val clip = runCatching { clipboard.primaryClip }.getOrNull()?.takeIf { it.itemCount > 0 }
        val item = clip?.getItemAt(0)
        if (item?.uri != null && item.text.isNullOrEmpty()) {
            // An image: paste our saved copy, which is the newest one unless saving was paused
            val pending = offer.pending?.item
            if (pending != null) {
                if (pending.isImage) paste(pending)
                else {
                    host.connection?.performContextMenuAction(android.R.id.paste)
                    offer.clear()
                }
                return
            }
            scope.launch {
                val latest = withVault { vault.latestImage() }
                if (latest != null) paste(latest)
                else host.connection?.performContextMenuAction(android.R.id.paste)
                offer.clear()
            }
        } else {
            val text = readClipText { item?.coerceToText(context) }
            if (!text.isNullOrEmpty()) host.connection?.commitText(text, 1)
            // Android 13+ empties the clipboard after an hour; the last copy is still in ours
            else scope.launch {
                withVault { vault.latest() }?.let(::paste) ?: host.showNotice("Nothing copied yet")
            }
            offer.clear()
        }
    }

    /** The Paste button on the strip. */
    fun pasteOffered() {
        val offered = offer.pending
        val clip = offered?.item ?: pasteAgain ?: return
        pasteAgain = clip.takeIf { !it.isImage && offered?.ephemeral != true }
        paste(clip)
    }

    fun paste(clip: ClipItem) {
        host.finishWord()
        offer.clear()
        host.clearTypingState()
        if (clip.isImage) pasteImage(clip) else host.connection?.commitText(clip.text, 1)
        host.refresh()
    }

    private fun pasteImage(clip: ClipItem) {
        val name = clip.file ?: return
        val mime = clip.mime ?: return
        val startIc = host.connection ?: return
        val info = host.editor
        val accepted = info?.let { EditorInfoCompat.getContentMimeTypes(it) }.orEmpty()
        fun takes(types: Array<out String>, type: String) = types.any { ClipDescription.compareMimeTypes(type, it) }
        scope.launch {
            val convert = !takes(accepted, mime) && takes(accepted, "image/png")
            val file = withContext(Dispatchers.IO) {
                if (convert) vault.images.asPng(name) else vault.images.file(name).takeIf { it.exists() }
            }
            if (file == null) return@launch host.showNotice("That photo is no longer available")
            val nowInfo = host.editor
            val ic = host.connection
            if (ic !== startIc || nowInfo == null) {
                return@launch host.showNotice("The text box changed. Tap the photo again to paste it.")
            }
            val uri = vault.images.shareUri(file)
            val type = if (convert) "image/png" else mime
            val sent = takes(EditorInfoCompat.getContentMimeTypes(nowInfo), type) && InputConnectionCompat.commitContent(
                ic, nowInfo,
                InputContentInfoCompat(uri, ClipDescription("Photo", arrayOf(type)), null),
                InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION,
                null
            )
            if (!sent) {
                runCatching { clipboard.setPrimaryClip(ClipData(OWN_LABEL, arrayOf(type), ClipData.Item(uri))) }
                    .onFailure { Log.w("Keyora", "Could not copy the photo", it) }
                host.showNotice("Photos can't go in this box. It's copied for elsewhere.")
            }
        }
    }

    fun pruneExpired() {
        val hours = prefs.clipRetentionHours
        if (hours <= 0) return
        val cutoff = System.currentTimeMillis() - hours * 3_600_000L
        scope.launch { withVault { vault.pruneOlderThan(cutoff) } }
    }

    companion object {
        private const val OWN_LABEL = "Keyora"
        private const val FRESH_MS = 3 * 60_000L
        private const val OTP_MS = 60_000L

        /** Skip screenshots while incognito or while a password box is visible, matching [onCopied]. */
        fun shouldSaveScreenshot(enabled: Boolean, incognito: Boolean, showing: Boolean, isPassword: Boolean): Boolean =
            enabled && !incognito && !(showing && isPassword)

        /** Reads clipboard text safely; malformed or revoked provider URIs yield null instead of crashing the IME. */
        inline fun readClipText(read: () -> CharSequence?): CharSequence? = runCatching(read).getOrNull()
    }
}

/**
 * One-time offer of a freshly copied clip. The strip shows it once while the keyboard is visible,
 * drops it on the following refresh, and never brings it back on later refreshes or restarts.
 * Refreshes while the keyboard is hidden leave it waiting so reopening the keyboard can't use it up unseen.
 */
internal class ClipOffer<T> {
    private var item: T? = null
    private var expiresAt = 0L
    private var shown = false
    private var shownAt = ""

    /** The clip still waiting for a Paste tap, until the user moves on. */
    val pending: T? get() = item

    fun offer(value: T, now: Long, lifetimeMs: Long) {
        item = value
        expiresAt = now + lifetimeMs
        shown = false
    }

    /** [before] is the text before the cursor: once it changes, the user has moved on and the offer ends. */
    fun take(now: Long, visible: Boolean, before: String): T? {
        val value = item ?: return null
        if (now >= expiresAt) {
            clear()
            return null
        }
        if (shown && (!visible || before != shownAt)) {
            clear()
            return null
        }
        if (!visible) return null
        shown = true
        shownAt = before
        return value
    }

    fun clear() {
        item = null
        shown = false
    }
}
