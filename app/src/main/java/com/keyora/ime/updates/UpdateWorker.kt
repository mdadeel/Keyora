package com.keyora.ime.updates

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.keyora.ime.R
import com.keyora.ime.settings.KeyoraSettingsActivity
import com.keyora.ime.theme.KeyoraPrefs
import java.util.concurrent.TimeUnit

/** Daily GitHub release check while the user has turned on update alerts. */
internal class UpdateWorker(appContext: Context, params: WorkerParameters) : Worker(appContext, params) {
    override fun doWork(): Result {
        val context = applicationContext
        val prefs = KeyoraPrefs(context)
        if (!prefs.updateAlerts || !notificationsAllowed(context)) return Result.success()
        val version = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        }.getOrNull().orEmpty()
        when (val check = UpdateChecker.check(version)) {
            is UpdateCheck.Available -> {
                if (prefs.lastNotifiedUpdate != check.info.version) {
                    runCatching { UpdateNotifier.show(context, check.info) }
                        .onSuccess { prefs.lastNotifiedUpdate = check.info.version }
                }
            }
            UpdateCheck.UpToDate -> Unit
            // WorkManager tries again later, waiting longer each time, instead of losing a whole day
            UpdateCheck.Failed -> return if (runAttemptCount < 3) Result.retry() else Result.success()
        }
        return Result.success()
    }
}

internal object UpdateScheduler {
    private const val PERIODIC_WORK = "keyora_update_check"
    private const val CHECK_NOW_WORK = "keyora_update_check_now"

    fun sync(context: Context, enabled: Boolean) {
        val work = WorkManager.getInstance(context)
        if (!enabled) {
            work.cancelUniqueWork(PERIODIC_WORK)
            work.cancelUniqueWork(CHECK_NOW_WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<UpdateWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        work.enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun checkNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<UpdateWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(CHECK_NOW_WORK, ExistingWorkPolicy.REPLACE, request)
    }
}

internal object UpdateNotifier {
    private const val CHANNEL_ID = "keyora_updates"
    private const val NOTIFICATION_ID = 4201

    fun show(context: Context, info: UpdateInfo) {
        if (!notificationsAllowed(context)) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "App updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "New Keyora versions on GitHub"
            }
        )
        val open = KeyoraSettingsActivity.createIntent(context, "about")
            .putExtra(KeyoraSettingsActivity.EXTRA_INSTALL_UPDATE, true)
        val tap = PendingIntent.getActivity(
            context, 0, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val summary = info.notes.lineSequence().filter { it.isNotBlank() }.joinToString("\n").take(400)
            .ifBlank { "Tap to download and install the update." }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_update)
            .setContentTitle("Keyora ${info.version} is available")
            .setContentText("Tap to download and install the update.")
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    fun cancel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(NOTIFICATION_ID)
    }
}

internal fun notificationsAllowed(context: Context): Boolean =
    Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
