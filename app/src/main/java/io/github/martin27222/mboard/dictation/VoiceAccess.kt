// WHAT: Voraussetzungen fürs Sprechen: Zusatz-App mit gleicher Signatur, Mikrofon-Recht, erlaubtes Textfeld; dazu die Wege dorthin.
// WHY: Geste, Leiste und Einstellungen fragen dasselbe; hier steht es einmal.
package io.github.martin27222.mboard.dictation

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.annotation.StringRes
import helium314.keyboard.compat.isDeviceLocked
import helium314.keyboard.latin.BuildConfig
import helium314.keyboard.latin.R
import helium314.keyboard.latin.permissions.PermissionsUtil
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs

object VoiceAccess {
    private const val PREF_MICROPHONE_ASKED = "mboard_voice_microphone_asked"

    /** WHY Signatur statt nur „installiert“: sonst bekäme eine fremde App mit diesem Paketnamen den Ton. */
    fun hasCompanion(context: Context): Boolean =
        context.packageManager.checkSignatures(context.packageName, BuildConfig.MBOARD_VOICE_PACKAGE) == PackageManager.SIGNATURE_MATCH

    fun hasMicrophone(context: Context): Boolean =
        PermissionsUtil.checkAllPermissionsGranted(context, Manifest.permission.RECORD_AUDIO)

    /** WHY nur Passwort und Sperre: Sprechen ist je Aufnahme eine bewusste Handlung, daher auch in Inkognito-Feldern erlaubt. */
    fun isAllowedHere(context: Context): Boolean = !Settings.getValues().mInputAttributes.mIsPasswordField && !isDeviceLocked(context)

    fun wasMicrophoneAsked(context: Context): Boolean = context.prefs().getBoolean(PREF_MICROPHONE_ASKED, false)

    fun setMicrophoneAsked(context: Context) = context.prefs().edit().putBoolean(PREF_MICROPHONE_ASKED, true).apply()

    fun askMicrophone(context: Context) {
        open(context, Intent(context, MicrophoneActivity::class.java))
    }

    fun openCompanion(context: Context) {
        context.packageManager.getLaunchIntentForPackage(BuildConfig.MBOARD_VOICE_PACKAGE)?.let { open(context, it) }
    }

    fun openDownload(context: Context) {
        openUrl(context, R.string.mboard_voice_download_url)
    }

    fun downloadApk(context: Context) {
        openUrl(context, R.string.mboard_voice_apk_url)
    }

    /** Legt „MBoard Voice“ in Obtainium an (mit Filter).  false = Obtainium fehlt.  WHY nur ein Link: installieren tut Obtainium, die Tastatur braucht dafür kein Internet. */
    fun addToObtainium(context: Context): Boolean = openUrl(context, R.string.mboard_voice_obtainium_url)

    private fun openUrl(context: Context, @StringRes url: Int): Boolean =
        open(context, Intent(Intent.ACTION_VIEW, Uri.parse(context.getString(url))))

    private fun open(context: Context, intent: Intent): Boolean =
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: ActivityNotFoundException) {
            false // kein Browser bzw. kein Obtainium: der Weg steht auch in den Einstellungen als Text
        }
}
