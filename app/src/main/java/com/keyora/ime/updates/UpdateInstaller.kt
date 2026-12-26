package com.keyora.ime.updates

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Downloads the release APK from GitHub and hands it to Android's installer.
 * Android still asks the user to allow installs from Keyora and to confirm the install.
 */
internal object UpdateInstaller {
    private const val DOWNLOAD_PREFIX = "https://github.com/mdadeel/Keyora/releases/download/"
    private const val UPDATES_DIR = "updates"

    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    fun installPermissionIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())

    internal fun isTrustedUrl(url: String): Boolean {
        val parsed = runCatching { URL(url) }.getOrNull() ?: return false
        return parsed.protocol == "https" &&
            parsed.host.equals("github.com", ignoreCase = true) &&
            parsed.path.startsWith("/mdadeel/Keyora/releases/download/") &&
            parsed.path.endsWith(".apk")
    }

    /** [onProgress] gets 0..100 and may throw to stop the download. */
    fun download(context: Context, info: UpdateInfo, onProgress: (Int) -> Unit = {}): Result<File> = runCatching {
        require(isTrustedUrl(info.apkUrl)) { "Untrusted update URL" }
        val dir = File(context.cacheDir, UPDATES_DIR).apply { mkdirs() }
        val target = File(dir, "keyora-${info.version}.apk")
        val temp = File(dir, "keyora-${info.version}.apk.part")
        dir.listFiles()?.forEach { if (it != target && it != temp) it.delete() }
        val conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Keyora-Android")
            setRequestProperty("Accept", "application/octet-stream")
        }
        try {
            if (conn.responseCode !in 200..299) error("GitHub returned ${conn.responseCode}")
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buffer).takeIf { it >= 0 } ?: break
                        output.write(buffer, 0, n)
                        done += n
                        onProgress(if (total > 0) (done * 100 / total).toInt() else 0)
                    }
                    if (total > 0 && done != total) error("Download stopped early")
                }
            }
            if (temp.length() < 10_000L) error("Download was too small")
            val archive = context.packageManager.getPackageArchiveInfo(temp.absolutePath, 0)
                ?: error("Downloaded file isn't an app")
            if (archive.packageName != context.packageName) error("Update is for a different app")
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) temp.copyTo(target, overwrite = true)
            target
        } finally {
            conn.disconnect()
            if (temp.exists()) temp.delete()
        }
    }

    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.clips", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = ClipData.newRawUri("Keyora update", uri)
        context.startActivity(intent)
    }
}
