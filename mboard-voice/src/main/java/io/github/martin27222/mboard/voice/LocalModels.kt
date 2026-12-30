// WHAT: Die lokale Hälfte für den Kern: Einträge „Lokal“ zu eingebauten und eigenen Modellen, ob sie vorliegen, Erkennung und Vorladen.
// WHY: Vorladen nur für den obersten Eintrag: steht ein Anbieter im Netz oben, kosteten 3,5 s Laden und 1 GB Speicher je Diktat ohne Nutzen.
package io.github.martin27222.mboard.voice

import io.github.martin27222.mboard.voice.core.Engine
import io.github.martin27222.mboard.voice.core.Failure
import io.github.martin27222.mboard.voice.core.ListFormException
import io.github.martin27222.mboard.voice.core.LocalEngines
import io.github.martin27222.mboard.voice.core.LocalModel
import io.github.martin27222.mboard.voice.core.ModelFiles
import io.github.martin27222.mboard.voice.core.ProviderEntry
import io.github.martin27222.mboard.voice.core.ProviderLists
import io.github.martin27222.mboard.voice.core.ProviderStep
import io.github.martin27222.mboard.voice.core.SpeechException
import java.io.IOException

/** [builtIn]: Modelle der App; [added]: eigene (liest eine Datei, wirft [ListFormException] bei falscher Form). */
class LocalModels(private val builtIn: List<LocalModel>, private val added: () -> List<LocalModel>, val files: ModelFiles) : LocalEngines {
    val speech = LocalSpeech(files)

    fun isBuiltIn(model: LocalModel): Boolean = builtIn.any { it.id == model.id }

    /** Eingebaute, dann eigene.  Liest eine Datei: nie auf dem UI-Thread. */
    fun catalog(): List<LocalModel> = builtIn + added()

    /**
     * Wie [catalog], bei unlesbarer eigener Liste nur die eingebauten.  WHY: ein Eintrag zu einem eigenen Modell scheitert dann als MODEL
     * und der nächste der Liste kommt dran; die Seite „Lokale Modelle“ zeigt die unlesbare Liste und bietet die Vorgabe an.
     */
    fun usable(): List<LocalModel> = builtIn + try {
        added()
    } catch (_: ListFormException) {
        emptyList()
    } catch (_: IOException) {
        emptyList()
    }

    /** null: Kennung unbekannt (z.B. entfernt oder aus einer älteren Version) oder für einen anderen Schritt. */
    fun modelOf(entry: ProviderEntry.Local, step: ProviderStep): LocalModel? = usable().firstOrNull { it.id == entry.model && it.step == step }

    /** Vollständig geladen und nie beim Laden abgestürzt. */
    fun isUsable(model: LocalModel): Boolean = files.isReady(model) && !files.isBroken(model)

    override fun isReady(entry: ProviderEntry.Local, step: ProviderStep): Boolean = modelOf(entry, step)?.let(::isUsable) == true

    override fun of(entry: ProviderEntry.Local, step: ProviderStep): Engine = LocalEngine(entry.name, modelOf(entry, step), speech)

    /** Lädt das Modell, wenn „Lokal“ oben in „Sprache zu Text“ steht; ein Fehler zeigt sich erst beim Auftrag.  Blockiert. */
    fun preload(lists: ProviderLists) {
        val first = lists.speech.firstOrNull() as? ProviderEntry.Local ?: return
        val model: LocalModel = modelOf(first, ProviderStep.SPEECH) ?: return
        try {
            speech.prepare(model)
        } catch (_: SpeechException) {
            // WHY still: der Auftrag versucht es erneut und meldet den Fehler mit Namen
        }
    }
}

private class LocalEngine(override val name: String, private val model: LocalModel?, private val speech: LocalSpeech) : Engine {
    override val isLocal: Boolean get() = true

    override fun transcribe(audio: ByteArray): String = speech.transcribe(model ?: throw SpeechException(Failure.MODEL), audio)

    // WHY: lokales Formen folgt in P2; der Katalog hat dafür noch kein Modell, ein solcher Eintrag scheitert wie ein fehlendes Modell
    override fun complete(system: String, user: String): String = throw SpeechException(Failure.MODEL)
}
