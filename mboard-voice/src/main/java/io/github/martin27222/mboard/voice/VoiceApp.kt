// WHAT: Einstieg der Zusatz-App; hält Speicher, Aufrufer, lokale Modelle und Downloads, die Seiten und Dienst gemeinsam nutzen.
// WHY: je eins: Speicher und Modell-Ordner lassen Zugriffe nur nacheinander zu, zwei Instanzen könnten sich überschreiben oder löschen.
package io.github.martin27222.mboard.voice

import android.app.Application
import androidx.compose.runtime.mutableStateMapOf
import io.github.martin27222.mboard.voice.core.ModelDownload
import io.github.martin27222.mboard.voice.core.ModelFiles
import io.github.martin27222.mboard.voice.core.ModelLookup
import io.github.martin27222.mboard.voice.core.SpeechClient
import io.github.martin27222.mboard.voice.core.VoiceStore
import java.io.File

class VoiceApp : Application() {
    val store: VoiceStore by lazy { VoiceStore(filesDir, KeystoreSecrets(this), VoiceDefaults.providers, VoiceDefaults.prompts) }
    /** Ergebnis des letzten „Testen“ je Adresse und Modell; nur im Arbeitsspeicher (wie KundenDB). */
    val tested: MutableMap<Pair<String, String>, Boolean> = mutableStateMapOf()
    val client: SpeechClient by lazy { SpeechClient(VoiceDefaults.USER_AGENT) }

    /** WHY noBackupFilesDir: 700 MB gehören in keine Sicherung; die Prüfsumme macht sie jederzeit neu ladbar. */
    val local: LocalModels by lazy { LocalModels(VoiceDefaults.models, store::addedModels, ModelFiles(File(noBackupFilesDir, "models"))) }
    val lookup: ModelLookup by lazy { ModelLookup(VoiceDefaults.USER_AGENT) }
    val loads: ModelLoads by lazy { ModelLoads(ModelDownload(local.files, VoiceDefaults.USER_AGENT), store::putLocalFirst) }
}
