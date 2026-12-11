package com.georgernstgraf.polishedrecognition.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.app.ActivityCompat

/**
 * #246: the ONE permission trampoline — a transparent activity that asks for a
 * caller-supplied permission set and finishes immediately. A service (the IME,
 * the RecognitionService) may never show a permission dialog itself, so it
 * starts this activity with `FLAG_ACTIVITY_NEW_TASK` and the user sees the
 * system dialog.
 *
 * It grew out of the microphone-only `MicrophonePermissionActivity` (the
 * RECORD_AUDIO path is unchanged — [microphone] requests exactly that one
 * permission). The local-network fallback adds `ACCESS_LOCAL_NETWORK` through
 * [intent].
 *
 * Deliberately on the legacy `ActivityCompat.requestPermissions` API: the
 * trampoline has no result to route (it always finishes), so the
 * `registerForActivityResult` contract buys nothing here. The request code is
 * a constant, the result is discarded.
 */
class PermissionTrampolineActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ActivityCompat.requestPermissions(
            this,
            intent.getStringArrayExtra(EXTRA_PERMISSIONS) ?: arrayOf(Manifest.permission.RECORD_AUDIO),
            REQUEST_PERMISSIONS
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        finish()
    }

    companion object {
        /** The permissions to request — a `String[]` extra. */
        const val EXTRA_PERMISSIONS = "com.georgernstgraf.polishedrecognition.extra.PERMISSIONS"

        private const val REQUEST_PERMISSIONS = 42

        /** A trampoline intent for the given permissions, service-ready. */
        fun intent(context: Context, vararg permissions: String): Intent =
            Intent(context, PermissionTrampolineActivity::class.java)
                .putExtra(EXTRA_PERMISSIONS, permissions)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /** The unchanged microphone path (#246 keeps it byte-identical). */
        fun microphone(context: Context): Intent =
            intent(context, Manifest.permission.RECORD_AUDIO)
    }
}
