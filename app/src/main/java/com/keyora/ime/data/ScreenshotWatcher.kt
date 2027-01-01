package com.keyora.ime.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.MediaStore
import android.util.Log

/** Calls [onScreenshot] with each new screenshot's content uri while registered. Needs photo read access. */
class ScreenshotWatcher(private val context: Context, private val onScreenshot: (Uri, String?) -> Unit) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var thread: HandlerThread? = null
    private var worker: Handler? = null
    private var observer: ContentObserver? = null
    private var lastId = -1L
    private var seeded = false
    @Volatile private var registered = false

    private val checkTask = Runnable { check(emit = true) }

    fun start() {
        if (registered || !hasPermission(context)) return
        val bgThread = HandlerThread("keyora-screenshots").apply { start() }
        val bgHandler = Handler(bgThread.looper)
        val obs = object : ContentObserver(bgHandler) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                if (!registered) return
                bgHandler.removeCallbacks(checkTask)
                bgHandler.postDelayed(checkTask, DEBOUNCE_MS)
            }
        }
        val ok = runCatching {
            context.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, obs)
        }.isSuccess
        if (!ok) {
            bgThread.quitSafely()
            return
        }
        thread = bgThread
        worker = bgHandler
        observer = obs
        seeded = false
        lastId = -1L
        registered = true
        // Seed the newest existing screenshot off the main thread so restarts never re-offer an old one
        bgHandler.post { check(emit = false) }
    }

    fun stop() {
        if (!registered) return
        registered = false
        worker?.removeCallbacksAndMessages(null)
        observer?.let { runCatching { context.contentResolver.unregisterContentObserver(it) } }
        observer = null
        worker = null
        thread?.quitSafely()
        thread = null
    }

    private fun check(emit: Boolean) {
        if (!registered) return
        val (where, path) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.MediaColumns.IS_PENDING} = 0 AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?" to "%Screenshot%"
        } else {
            @Suppress("DEPRECATION") "${MediaStore.MediaColumns.DATA} LIKE ?" to "%Screenshot%"
        }
        val since = System.currentTimeMillis() / 1000 - RECENT_S
        try {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.MIME_TYPE),
                "$where AND ${MediaStore.MediaColumns.DATE_ADDED} >= ?", arrayOf(path, since.toString()),
                "${MediaStore.MediaColumns.DATE_ADDED} DESC"
            )?.use { c ->
                if (!c.moveToFirst()) {
                    seeded = true
                    return
                }
                val id = c.getLong(0)
                if (!seeded || !emit) {
                    if (id > lastId) lastId = id
                    seeded = true
                    return
                }
                if (!shouldEmit(id, lastId, seeded)) return
                lastId = id
                val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                val mime = c.getString(1)
                mainHandler.post { if (registered) onScreenshot(uri, mime) }
            }
        } catch (e: Exception) {
            Log.w("Keyora", "Could not read new screenshot", e)
        }
    }

    companion object {
        private const val RECENT_S = 60L
        private const val DEBOUNCE_MS = 250L

        val PERMISSION = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_IMAGES
        else Manifest.permission.READ_EXTERNAL_STORAGE

        fun hasPermission(context: Context) = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

        internal fun shouldEmit(id: Long, lastId: Long, seeded: Boolean): Boolean =
            seeded && id > 0L && id > lastId
    }
}
