package com.keyora.ime.updates

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Downloads the release APK from GitHub and hands it to Android's installer.
 * Android still asks the user to allow installs from Keyora and to confirm the install.
 */
internal class UpdateVerificationException(message: String) : IllegalStateException(message)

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

    /** [onProgress] gets the bytes so far and in all (0 or less when unknown) and may throw to stop the download. */
    fun download(context: Context, info: UpdateInfo, onProgress: (Long, Long) -> Unit = { _, _ -> }): Result<File> =
        resultOrCancel { downloadOrThrow(context, info, onProgress) }

    /** Like runCatching, but cancellation is not a failure that should turn into an error dialog. */
    internal inline fun <T> resultOrCancel(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }

    /** Null when the downloaded APK is a newer build signed with the same certificate as the installed app. */
    internal fun updateProblem(
        installedVersionCode: Long,
        installedSigners: Set<String>,
        archiveVersionCode: Long,
        archiveSigners: Set<String>
    ): String? = when {
        archiveVersionCode <= installedVersionCode -> "Update is not newer than the installed app"
        installedSigners.isEmpty() || archiveSigners != installedSigners -> "Update is signed by a different key"
        else -> null
    }

    internal fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun verifyUpdate(context: Context, archive: PackageInfo) {
        val pm = context.packageManager
        val installed = pm.getPackageInfo(context.packageName, signatureFlags())
        val problem = updateProblem(
            PackageInfoCompat.getLongVersionCode(installed),
            signers(installed),
            PackageInfoCompat.getLongVersionCode(archive),
            signers(archive)
        )
        if (problem != null) throw UpdateVerificationException(problem)
    }

    private fun signatureFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES
        else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            info.signatures
        }
        return signerDigests(signatures)
    }

    internal fun signerDigests(signatures: Array<Signature>?): Set<String> =
        signatures?.mapTo(HashSet()) { sha256Hex(it.toByteArray()) }.orEmpty()

    private fun downloadOrThrow(context: Context, info: UpdateInfo, onProgress: (Long, Long) -> Unit): File {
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
                        onProgress(done, total)
                    }
                    if (total > 0 && done != total) error("Download stopped early")
                }
            }
            if (temp.length() < 10_000L) error("Download was too small")
            val archive = context.packageManager.getPackageArchiveInfo(temp.absolutePath, signatureFlags())
                ?: throw UpdateVerificationException("Downloaded file isn't an app")
            if (archive.packageName != context.packageName) throw UpdateVerificationException("Update is for a different app")
            verifyUpdate(context, archive)
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) temp.copyTo(target, overwrite = true)
            return target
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
