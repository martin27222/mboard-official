// WHAT: Eintrag „Diktieren (Sprache zu Text)“ auf der obersten Einstellungs-Seite: öffnet die Zusatz-App; fehlt sie, ein Fenster mit Obtainium und APK direkt; fehlt das Mikrofon-Recht, die Abfrage.
// WHY: Anbieter, Schlüssel und Prompts stehen in der Zusatz-App, weil nur sie Internet hat; hier gibt es deshalb keine eigene Seite.
package io.github.martin27222.mboard.settings

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.NextScreenIcon
import helium314.keyboard.settings.dialogs.ThreeButtonAlertDialog
import helium314.keyboard.settings.preferences.Preference
import io.github.martin27222.mboard.MBoardVoice
import io.github.martin27222.mboard.dictation.VoiceAccess

private enum class VoiceSetup(@StringRes val summary: Int) {
    COMPANION_MISSING(R.string.mboard_voice_summary_missing),
    MICROPHONE_MISSING(R.string.mboard_voice_summary_microphone),
    READY(R.string.mboard_voice_summary),
}

private fun setupOf(context: Context): VoiceSetup = when {
    !VoiceAccess.hasCompanion(context) -> VoiceSetup.COMPANION_MISSING
    !VoiceAccess.hasMicrophone(context) -> VoiceSetup.MICROPHONE_MISSING
    else -> VoiceSetup.READY
}

@Composable
fun VoiceEntry() {
    val context: Context = LocalContext.current
    if (!MBoardVoice.isEnabled(context)) return
    var setup: VoiceSetup by remember { mutableStateOf(setupOf(context)) }
    var installShown: Boolean by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) { // WHY: nach dem Installieren oder Erteilen kommt der Nutzer hierher zurück
        setup = setupOf(context)
        onPauseOrDispose { }
    }
    Preference(
        name = stringResource(R.string.mboard_voice_title),
        description = stringResource(setup.summary),
        onClick = {
            when (setup) {
                VoiceSetup.COMPANION_MISSING -> installShown = true
                VoiceSetup.MICROPHONE_MISSING -> VoiceAccess.askMicrophone(context)
                VoiceSetup.READY -> VoiceAccess.openCompanion(context)
            }
        },
        icon = R.drawable.sym_keyboard_voice_rounded,
    ) { NextScreenIcon() }
    if (installShown) InstallDialog(context) { installShown = false }
}

/** Zwei Wege zur Zusatz-App, dazu der Grund für die zweite App.  WHY Grund im Text: sonst wirkt die zweite App wie Umständlichkeit. */
@Composable
private fun InstallDialog(context: Context, onDismiss: () -> Unit) {
    ThreeButtonAlertDialog(
        onDismissRequest = onDismiss,
        onConfirmed = {
            if (!VoiceAccess.addToObtainium(context)) {
                Toast.makeText(context, R.string.mboard_voice_obtainium_missing, Toast.LENGTH_LONG).show()
            }
        },
        title = { Text(stringResource(R.string.mboard_voice_install_title)) },
        content = { Text(stringResource(R.string.mboard_voice_install_text)) },
        confirmButtonText = stringResource(R.string.mboard_voice_install_obtainium),
        neutralButtonText = stringResource(R.string.mboard_voice_install_apk),
        onNeutral = {
            VoiceAccess.downloadApk(context)
            onDismiss()
        },
    )
}
