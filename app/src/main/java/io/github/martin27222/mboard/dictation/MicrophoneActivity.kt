// WHAT: Unsichtbare Seite, die nach dem Mikrofon-Recht fragt; fragt Android nicht mehr, öffnet sie die App-Einstellungen des Systems.
// WHY: eine Tastatur ist ein Dienst und darf nicht selbst nach Rechten fragen.
package io.github.martin27222.mboard.dictation

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.core.app.ActivityCompat

private const val REQUEST = 1

/** WHY Activity statt ComponentActivity: `registerForActivityResult` bricht den Bau ab (Lint, zu alte Fragment-Bibliothek des Originals). */
class MicrophoneActivity : Activity(), ActivityCompat.OnRequestPermissionsResultCallback {
    private var wasAskedBefore = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        wasAskedBefore = VoiceAccess.wasMicrophoneAsked(this)
        VoiceAccess.setMicrophoneAsked(this)
        if (savedInstanceState == null) ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST)
    }

    /** Leeres [grantResults] = Frage abgebrochen, nicht abgelehnt. */
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super<Activity>.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val denied: Boolean = grantResults.contains(PackageManager.PERMISSION_DENIED)
        if (denied && wasAskedBefore && !canAskAgain()) openSystemSettings()
        finish()
    }

    private fun canAskAgain(): Boolean = ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.RECORD_AUDIO)

    private fun openSystemSettings() =
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
}
