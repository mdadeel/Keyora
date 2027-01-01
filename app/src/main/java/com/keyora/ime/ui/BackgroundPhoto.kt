package com.keyora.ime.ui

import android.graphics.Bitmap
import com.keyora.ime.theme.KeyoraPrefs

/** The user's own photo behind the keys. */
internal class BackgroundPhoto(private val state: KeyboardState) {
    private val prefs get() = state.prefs
    private val sample get() = state.sample
    private val context get() = state.context
    private val width get() = state.width
    private val height get() = state.height

    var bitmap: Bitmap? = null
        private set
    private var stamp = 0L

    /** Your photo, decoded once at about the keyboard's size; reloaded only when the file changes. */
    fun load() {
        val file = java.io.File(context.filesDir, KeyoraPrefs.PHOTO_FILE)
        if (sample != null || !prefs.bgPhoto || !file.exists()) { clear(); return }
        if (bitmap != null && stamp == file.lastModified()) return
        stamp = file.lastModified()
        bitmap?.recycle()
        bitmap = runCatching { decode(file) }.getOrNull()
    }

    /** Decodes the saved photo with a power-of-two sample so it is no larger than the keyboard needs. */
    private fun decode(file: java.io.File): Bitmap? {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val metrics = context.resources.displayMetrics
        val target = maxOf(
            width.takeIf { it > 0 } ?: metrics.widthPixels,
            height.takeIf { it > 0 } ?: (metrics.heightPixels / 2)
        ).coerceAtLeast(1)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= target) sample *= 2
        return android.graphics.BitmapFactory.decodeFile(
            file.path,
            android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        )
    }

    fun clear() {
        bitmap?.recycle()
        bitmap = null
        stamp = 0L
    }
}
