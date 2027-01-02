package com.keyora.ime.updates

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.keyora.ime.theme.KeyoraPrefs
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit

/** Installs new releases without asking, once the user has turned that on. Only Android 12 and newer allow it. */
internal object AutoUpdate {
    private const val WORK = "keyora_auto_update"
    private const val EXTRA_VERSION = "version"
    /** Leaves time to take a bad release down before phones install it by themselves. */
    private val SETTLE_MS = TimeUnit.DAYS.toMillis(1)

    val supported get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    internal fun isSettled(info: UpdateInfo, now: Long): Boolean = info.publishedAt > 0 && now - info.publishedAt >= SETTLE_MS

    /** Once a day on Wi-Fi while the phone lies unused, because installing closes the keyboard. */
    fun sync(context: Context, enabled: Boolean) {
        val work = WorkManager.getInstance(context)
        if (!enabled || !supported) {
            work.cancelUniqueWork(WORK)
            return
        }
        val idleOnWifi = Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresDeviceIdle(true).build()
        work.enqueueUniquePeriodicWork(
            WORK, ExistingPeriodicWorkPolicy.UPDATE, PeriodicWorkRequestBuilder<AutoUpdateWorker>(1, TimeUnit.DAYS).setConstraints(idleOnWifi).build()
        )
    }

    @RequiresApi(Build.VERSION_CODES.S)
    fun install(context: Context, apk: File, version: String) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("keyora.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val done = Intent(context, AutoUpdateReceiver::class.java).putExtra(EXTRA_VERSION, version)
                // Android adds the result to it, so it has to be mutable
                session.commit(PendingIntent.getBroadcast(context, id, done, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE).intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    /** What Android made of the install. When it wants to ask after all, the user gets the usual update notification instead. */
    fun onResult(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_SUCCESS) return
        val version = intent.getStringExtra(EXTRA_VERSION) ?: return
        Log.w("Keyora", "Update to $version not installed: $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            runCatching { context.packageManager.packageInstaller.abandonSession(intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)) }
        }
        val prefs = KeyoraPrefs(context)
        // Abandoning a session reports back as well
        if (prefs.autoUpdateRefused == version) return
        prefs.autoUpdateRefused = version
        // Settings also shows this one as available
        prefs.lastNotifiedUpdate = version
        UpdateNotifier.show(context, UpdateInfo("v$version", version, "", ""))
    }
}

internal class AutoUpdateWorker(appContext: Context, params: WorkerParameters) : Worker(appContext, params) {
    override fun doWork(): Result {
        val context = applicationContext
        val prefs = KeyoraPrefs(context)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !prefs.autoUpdate || !UpdateInstaller.canInstall(context)) return Result.success()
        val info = when (val check = UpdateChecker.check(context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty())) {
            is UpdateCheck.Available -> check.info
            UpdateCheck.UpToDate -> return Result.success()
            UpdateCheck.Failed -> return again()
        }
        // One that Android wouldn't install would only be downloaded again every day
        if (info.version == prefs.autoUpdateRefused || !AutoUpdate.isSettled(info, System.currentTimeMillis())) return Result.success()
        val apk = try {
            UpdateInstaller.download(context, info) { _, _ -> if (isStopped) throw CancellationException() }
        } catch (_: CancellationException) {
            return Result.success()
        }.getOrElse {
            Log.w("Keyora", "Couldn't download ${info.version}", it)
            return again()
        }
        // Someone picked the phone up meanwhile: tomorrow is soon enough
        val inUse = context.getSystemService(PowerManager::class.java).isInteractive
        if (!inUse && prefs.autoUpdate) runCatching { AutoUpdate.install(context, apk, info.version) }.onFailure { Log.w("Keyora", "Couldn't install ${info.version}", it) }
        // Android has its own copy by now
        apk.delete()
        return Result.success()
    }

    private fun again() = if (runAttemptCount < 3) Result.retry() else Result.success()
}

internal class AutoUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = AutoUpdate.onResult(context, intent)
}
