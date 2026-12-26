package com.keyora.ime.voice

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast

/** Asks for the microphone. A keyboard can't show Android's permission question itself, so this invisible page does. */
class MicPermissionActivity : Activity() {
    private var askedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        askedAt = SystemClock.elapsedRealtime()
        if (savedInstanceState == null) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            grantedAt = SystemClock.elapsedRealtime()
            onGranted?.invoke()
        } else if (SystemClock.elapsedRealtime() - askedAt < NOT_SHOWN_MS && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            // Refused for good earlier: Android answers at once without asking, and only its settings can change that
            Toast.makeText(this, "Tap Permissions, then allow the microphone", Toast.LENGTH_LONG).show()
            startActivity(appSettings(packageName))
        }
        finish()
    }

    companion object {
        private const val NOT_SHOWN_MS = 400L
        private const val FRESH_MS = 15_000L
        private var grantedAt = 0L
        /** Set by the running keyboard. */
        var onGranted: (() -> Unit)? = null

        /** True once, right after the user allowed the microphone, so listening can start by itself. */
        fun takeGrant(): Boolean {
            val fresh = grantedAt > 0 && SystemClock.elapsedRealtime() - grantedAt < FRESH_MS
            grantedAt = 0
            return fresh
        }

        fun intent(context: Context): Intent = Intent(context, MicPermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun appSettings(packageName: String): Intent =
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
