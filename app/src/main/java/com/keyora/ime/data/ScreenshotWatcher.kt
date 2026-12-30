package com.keyora.ime.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log

/** Calls [onScreenshot] with each new screenshot's content uri while registered. Needs photo read access. */
class ScreenshotWatcher(private val context: Context, private val onScreenshot: (Uri, String?) -> Unit) {
    private var lastId = -1L
    private var registered = false

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) = check()
    }

    fun start() {
        if (registered || !hasPermission(context)) return
        registered = runCatching {
            context.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        }.isSuccess
    }

    fun stop() {
        if (registered) context.contentResolver.unregisterContentObserver(observer)
        registered = false
    }

    private fun check() {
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
                if (!c.moveToFirst()) return
                val id = c.getLong(0)
                // The observer fires several times per file
                if (id == lastId) return
                lastId = id
                onScreenshot(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id), c.getString(1))
            }
        } catch (e: Exception) {
            Log.w("Keyora", "Could not read new screenshot", e)
        }
    }

    companion object {
        private const val RECENT_S = 15L

        val PERMISSION = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_IMAGES
        else Manifest.permission.READ_EXTERNAL_STORAGE

        fun hasPermission(context: Context) = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED
    }
}
