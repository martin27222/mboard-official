// WHAT: Ein Diktat vom Ton zum fertigen Text: Sprache zu Text, dann Formen mit dem Prompt; je Schritt der erste Eintrag (Netz oder lokal), der antwortet.
// WHY: was nach einem Fehler folgt, wird nur hier entschieden; Dienst und Tastatur führen das Ergebnis nur aus.
package io.github.martin27222.mboard.voice.core

/** Ein gescheiterter Aufruf, für die Meldung: nur Name und Art. */
data class Attempt(val provider: String, val failure: Failure)

sealed interface VoiceOutcome {
    data class Done(val text: String) : VoiceOutcome

    /** Sprache zu Text ging, Formen nicht; [failed] leer = kein Eintrag, der rechnen kann. */
    data class RawOnly(val raw: String, val failed: List<Attempt>) : VoiceOutcome

    /** Der Anbieter hat nichts verstanden. */
    data object Silence : VoiceOutcome

    /** Sprache zu Text scheiterte; [failed] leer = kein Eintrag, der rechnen kann. */
    data class Failed(val failed: List<Attempt>) : VoiceOutcome

    /** Der gewählte Prompt wurde inzwischen gelöscht; nichts gesendet. */
    data object PromptGone : VoiceOutcome
}

class VoiceJob(private val store: VoiceStore, private val client: SpeechClient, private val local: LocalEngines) {

    /** [promptId] null = Rohtext, ohne „Text formen“.  Blockiert bis zum Ergebnis.  Abbruch: Thread unterbrechen, dann [InterruptedException]. */
    fun run(audio: ByteArray, promptId: String?): VoiceOutcome {
        val prompt: Prompt? = promptId?.let { id -> store.prompts().firstOrNull { it.id == id } ?: return VoiceOutcome.PromptGone }
        val lists: ProviderLists = store.providers() // WHY einmal: Rang und Schalter gelten für den ganzen Auftrag
        val failed = mutableListOf<Attempt>()
        val raw: String = inTurn(lists, ProviderStep.SPEECH, failed) { it.transcribe(audio) }?.trim() ?: return VoiceOutcome.Failed(failed)
        if (raw.isEmpty()) return VoiceOutcome.Silence
        if (prompt == null || prompt.text.isBlank()) return VoiceOutcome.Done(raw)
        failed.clear()
        return inTurn(lists, ProviderStep.FORM, failed) { it.complete(prompt.text, raw) }
            ?.let { VoiceOutcome.Done(it.trim()) } ?: VoiceOutcome.RawOnly(raw, failed)
    }

    private fun inTurn(lists: ProviderLists, step: ProviderStep, failed: MutableList<Attempt>, call: (Engine) -> String): String? {
        var localFailed = false
        for (engine in store.engines(lists, step, client, local)) {
            if (isCloudBlocked(lists, localFailed, engine.isLocal)) {
                failed += Attempt(engine.name, Failure.SKIPPED)
                continue
            }
            try {
                return call(engine)
            } catch (e: SpeechException) {
                failed += Attempt(engine.name, e.failure)
                localFailed = localFailed || engine.isLocal
            }
        }
        return null
    }
}
