package com.keyora.ime.data

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import android.util.LruCache
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Private on-device copies of copied images. File names are content hashes, so the same picture is stored once. */
class ClipImages(private val context: Context) {
    private val dir = File(context.filesDir, "clips")

    data class Imported(val file: File, val mime: String)

    /** Copies the image behind [uri] into the vault, or returns null when it is unreadable, too large or not an image. */
    fun import(uri: Uri, mimeHint: String?): Imported? {
        dir.mkdirs()
        val temp = File.createTempFile("clip", null, context.cacheDir)
        try {
            val hash = MessageDigest.getInstance("SHA-256")
            // Android checks that the app which copied a content link may share it. It can't for a file path, which could be one of ours
            if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { source ->
                temp.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = source.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > MAX_BYTES) return null
                        hash.update(buffer, 0, n)
                        out.write(buffer, 0, n)
                    }
                }
            }
            val info = bounds(temp)
            if (info.outWidth <= 0) return null
            val realMime = info.outMimeType?.takeIf { it.startsWith("image/") }
                ?: mimeHint?.takeIf { it.startsWith("image/") && it != "image/*" }
                ?: return null
            val name = hash.digest().joinToString("") { "%02x".format(it) }
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(realMime) ?: "img"
            val target = File(dir, "$name.$ext")
            if (!target.exists()) temp.copyTo(target)
            return Imported(target, realMime)
        } catch (e: IOException) {
            Log.w(TAG, "Could not save copied image", e)
            return null
        } catch (e: RuntimeException) {
            // Another app's provider can throw anything (expired permission, its own bugs); never take the keyboard down
            Log.w(TAG, "Copied image could not be read", e)
            return null
        } finally {
            temp.delete()
        }
    }

    fun file(name: String) = File(dir, name)

    fun shareUri(file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.clips", file)

    /** PNG copy for apps that take PNG but not the original format. */
    fun asPng(name: String): File? {
        val bitmap = decode(file(name), 2048) ?: return null
        val out = pngFile(name)
        out.parentFile?.mkdirs()
        return try {
            out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            out
        } catch (e: IOException) {
            Log.w(TAG, "Could not convert image", e)
            null
        } finally {
            bitmap.recycle()
        }
    }

    /** Decodes on the calling thread; call from a background thread unless cached. */
    fun thumbnail(name: String): Bitmap? =
        cache[name] ?: decode(file(name), THUMB_PX)?.also { cache.put(name, it) }

    /** An already-decoded thumbnail, safe to read on the main thread without touching disk. */
    fun cachedThumbnail(name: String): Bitmap? = cache[name]

    fun delete(name: String) {
        cache.remove(name)
        file(name).delete()
        pngFile(name).delete()
    }

    fun deleteAll() {
        cache.evictAll()
        dir.listFiles()?.forEach { it.delete() }
        pngDir().listFiles()?.forEach { it.delete() }
    }

    /** Deletes stored images and converted PNGs whose names are no longer referenced by the vault. */
    fun deleteOrphans(referenced: Set<String>) {
        val names = dir.listFiles()?.filter { it.isFile }?.map { it.name }.orEmpty()
        orphaned(names, referenced).forEach {
            cache.remove(it)
            File(dir, it).delete()
        }
        val pngNames = referenced.map { "${it.substringBefore('.')}.png" }.toSet()
        pngDir().listFiles()?.filter { it.isFile }?.forEach {
            if (it.name !in pngNames) it.delete()
        }
    }

    private fun pngDir() = File(context.cacheDir, "clips")

    private fun pngFile(name: String) = File(pngDir(), "${name.substringBefore('.')}.png")

    private fun bounds(file: File) = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
        BitmapFactory.decodeFile(file.path, this)
    }

    private fun decode(file: File, maxPx: Int): Bitmap? {
        val size = bounds(file)
        var sample = 1
        while (maxOf(size.outWidth, size.outHeight) / (sample * 2) >= maxPx) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    companion object {
        private const val TAG = "Keyora"
        private const val MAX_BYTES = 25L * 1024 * 1024
        private const val THUMB_PX = 320
        private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount
        }

        /** Drops cached thumbnails when the system asks for memory; they decode again on demand. */
        fun trimMemory() = cache.evictAll()

        internal fun orphaned(files: Collection<String>, referenced: Set<String>): List<String> =
            files.filterNot { it in referenced }
    }
}
