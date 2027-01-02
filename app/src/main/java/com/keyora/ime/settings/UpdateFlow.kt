package com.keyora.ime.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.keyora.ime.theme.KeyoraThemes
import com.keyora.ime.updates.AutoUpdate
import com.keyora.ime.updates.UpdateCheck
import com.keyora.ime.updates.UpdateChecker
import com.keyora.ime.updates.UpdateInfo
import com.keyora.ime.updates.UpdateInstaller
import com.keyora.ime.updates.UpdateNotifier
import com.keyora.ime.updates.UpdateScheduler
import com.keyora.ime.updates.UpdateVerificationException
import com.keyora.ime.updates.notificationsAllowed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Notification taps open About with this extra and start the update right away. */
internal fun KeyoraSettingsActivity.maybeHandleUpdateIntent() {
    val currentIntent = intent ?: return
    if (!currentIntent.getBooleanExtra(KeyoraSettingsActivity.EXTRA_INSTALL_UPDATE, false)) return
    currentIntent.removeExtra(KeyoraSettingsActivity.EXTRA_INSTALL_UPDATE)
    lifecycleScope.launch {
        val result = withContext(Dispatchers.IO) { UpdateChecker.check(currentVersion()) }
        if (isFinishing || isDestroyed) return@launch
        when (result) {
            is UpdateCheck.Available -> beginUpdateInstall(result.info)
            UpdateCheck.UpToDate ->
                Toast.makeText(this@maybeHandleUpdateIntent, "Keyora is up to date", Toast.LENGTH_SHORT).show()
            UpdateCheck.Failed ->
                Toast.makeText(this@maybeHandleUpdateIntent, "Couldn't check for updates", Toast.LENGTH_LONG).show()
        }
    }
}

/** The sheet for [info]; the one already open stays, so a download and its result share it. */
internal fun KeyoraSettingsActivity.updateSheet(info: UpdateInfo): UpdateSheet =
    updateSheet?.takeIf { it.isShowing && it.info == info } ?: UpdateSheet(
        this, info, currentVersion(), if (isDark) KeyoraThemes.NIGHT else KeyoraThemes.DAY, cardBg, secondaryBg, textMuted,
        onUpdate = { beginUpdateInstall(info) },
        onCancelDownload = { updateDownload?.cancel() },
        onOpenRelease = { openRelease(info.releaseUrl) }
    ).also {
        updateSheet?.dismiss()
        updateSheet = it
    }

internal fun KeyoraSettingsActivity.beginUpdateInstall(info: UpdateInfo) {
    pendingUpdate = info
    if (UpdateInstaller.canInstall(this)) {
        downloadUpdate(info)
    } else {
        Toast.makeText(this, "Allow installs from Keyora, then come back", Toast.LENGTH_LONG).show()
        runCatching { installPermission.launch(UpdateInstaller.installPermissionIntent(this)) }
            .onFailure {
                pendingUpdate = null
                openRelease(info.releaseUrl)
            }
    }
}

internal fun KeyoraSettingsActivity.downloadUpdate(info: UpdateInfo) {
    if (updateDownload?.isActive == true) return
    pendingUpdate = null
    val sheet = updateSheet(info)
    sheet.showProgress(0, 0)
    val cancelled = updateDownload
    updateDownload = lifecycleScope.launch {
        cancelled?.join() // it may still be clearing the file this one writes
        val result = withContext(Dispatchers.IO) {
            var shown = -1L
            UpdateInstaller.download(this@downloadUpdate, info) { done, total ->
                ensureActive()
                // One screen update per percent, or per quarter megabyte when the size is unknown
                val step = if (total > 0) done * 100 / total else done / 262_144
                if (step != shown) {
                    shown = step
                    launch(Dispatchers.Main) { sheet.showProgress(done, total) }
                }
            }
        }
        updateDownload = null
        result.onSuccess { apk ->
            val install = {
                runCatching { UpdateInstaller.install(this@downloadUpdate, apk) }.onFailure {
                    sheet.showFailed("Couldn't open the installer", "You can install the update from the release page.", retry = false)
                }
                Unit
            }
            sheet.showReady(install)
            install()
        }.onFailure { error ->
            if (error is UpdateVerificationException) {
                sheet.showFailed("Couldn't verify the update", "This download can't be installed over the current app. You can install it by hand from the release page.", retry = false)
            } else {
                sheet.showFailed("Couldn't download the update", "Check your connection and try again.", retry = true)
            }
        }
    }
}

internal fun KeyoraSettingsActivity.toggleUpdateAlerts(enabled: Boolean) {
    if (!enabled) {
        setUpdateAlerts(false)
        return
    }
    if (Build.VERSION.SDK_INT >= 33 &&
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
        requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else {
        setUpdateAlerts(true)
    }
}

/** Keeps WorkManager and the saved setting in line with notification permission. */
internal fun KeyoraSettingsActivity.syncUpdateAlerts() {
    val enabled = prefs.updateAlerts && notificationsAllowed(this)
    if (prefs.updateAlerts && !enabled) {
        prefs.updateAlerts = false
        prefs.lastNotifiedUpdate = ""
    }
    UpdateScheduler.sync(this, enabled)
    if (!enabled) UpdateNotifier.cancel(this)
}

internal fun KeyoraSettingsActivity.setUpdateAlerts(enabled: Boolean) {
    prefs.updateAlerts = enabled
    if (enabled) {
        UpdateScheduler.sync(this, true)
        UpdateScheduler.checkNow(this)
    } else {
        prefs.lastNotifiedUpdate = ""
        UpdateScheduler.sync(this, false)
        UpdateNotifier.cancel(this)
    }
}

internal fun KeyoraSettingsActivity.toggleAutoUpdate(enabled: Boolean) {
    if (!enabled || UpdateInstaller.canInstall(this)) return setAutoUpdate(enabled)
    pendingUpdate = null
    Toast.makeText(this, "Allow installs from Keyora, then come back", Toast.LENGTH_LONG).show()
    runCatching { installPermission.launch(UpdateInstaller.installPermissionIntent(this)) }
}

internal fun KeyoraSettingsActivity.setAutoUpdate(enabled: Boolean) {
    prefs.autoUpdate = enabled
    prefs.autoUpdateRefused = ""
    AutoUpdate.sync(this, enabled)
}

/** Turns the switch off when installs from Keyora are no longer allowed. */
internal fun KeyoraSettingsActivity.syncAutoUpdate() {
    if (prefs.autoUpdate && !(AutoUpdate.supported && UpdateInstaller.canInstall(this))) prefs.autoUpdate = false
    AutoUpdate.sync(this, prefs.autoUpdate)
}

internal fun KeyoraSettingsActivity.openRelease(url: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        .onFailure { Toast.makeText(this, "Couldn't open the release page", Toast.LENGTH_SHORT).show() }
}
