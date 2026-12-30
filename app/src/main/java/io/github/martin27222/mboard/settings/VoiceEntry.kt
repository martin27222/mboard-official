// WHAT: Eintrag „Sprechen statt tippen“ auf der obersten Einstellungs-Seite: öffnet die Zusatz-App; fehlt sie oder das Mikrofon-Recht, den Weg dorthin.
// WHY: Anbieter, Schlüssel und Prompts stehen in der Zusatz-App, weil nur sie Internet hat; hier gibt es deshalb keine eigene Seite.
package io.github.martin27222.mboard.settings

import android.content.Context
import androidx.annotation.StringRes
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
import helium314.keyboard.settings.preferences.Preference
import io.github.martin27222.mboard.MBoardVoice
import io.github.martin27222.mboard.dictation.VoiceAccess

private enum class VoiceSetup(@StringRes val summary: Int, val open: (Context) -> Unit) {
    COMPANION_MISSING(R.string.mboard_voice_summary_missing, VoiceAccess::openDownload),
    MICROPHONE_MISSING(R.string.mboard_voice_summary_microphone, VoiceAccess::askMicrophone),
    READY(R.string.mboard_voice_summary, VoiceAccess::openCompanion),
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
    LifecycleResumeEffect(Unit) { // WHY: nach dem Installieren oder Erteilen kommt der Nutzer hierher zurück
        setup = setupOf(context)
        onPauseOrDispose { }
    }
    Preference(
        name = stringResource(R.string.mboard_voice_title),
        description = stringResource(setup.summary),
        onClick = { setup.open(context) },
        icon = R.drawable.sym_keyboard_voice_rounded,
    ) { NextScreenIcon() }
}
