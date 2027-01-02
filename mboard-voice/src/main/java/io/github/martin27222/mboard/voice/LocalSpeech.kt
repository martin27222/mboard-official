// WHAT: Erkennt Sprache auf dem Gerät mit sherpa-onnx (Parakeet, Cohere); hält höchstens ein geladenes Modell und belegt dessen Dateien so lange.
// WHY: ein Modell zur Zeit und Freigabe nach dem Auftrag: es belegt rund 1 GB Arbeitsspeicher (Messung Pixel 9a).
package io.github.martin27222.mboard.voice

import com.k2fsa.sherpa.onnx.OfflineCohereTranscribeModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import io.github.martin27222.mboard.voice.core.Failure
import io.github.martin27222.mboard.voice.core.LocalModel
import io.github.martin27222.mboard.voice.core.ModelFiles
import io.github.martin27222.mboard.voice.core.ModelKind
import io.github.martin27222.mboard.voice.core.SpeechException
import io.github.martin27222.mboard.voice.core.VoiceRules
import io.github.martin27222.mboard.voice.core.transcribeInChunks

/** Alle Aufrufe blockieren und gehören nie auf den UI-Thread.  WHY synchronized: ein beendeter und ein neuer Dienst können sich überlappen. */
class LocalSpeech(private val files: ModelFiles) {
    private class Held(val model: LocalModel, val recognizer: OfflineRecognizer)

    private var held: Held? = null

    /** Lädt [model], falls nicht schon geladen.  Wirft [Failure.MODEL], wenn es fehlt, gerade lädt oder sich nicht laden lässt. */
    @Synchronized
    fun prepare(model: LocalModel) {
        if (held?.model == model) return
        release()
        // INVARIANT: belegt, solange geladen; Löschen wartet (ModelFiles.delete)
        if (!files.use(model)) throw SpeechException(Failure.MODEL)
        var loaded = false
        try {
            held = Held(model, files.loadGuarded(model) { OfflineRecognizer(null, configOf(model)) })
            loaded = true
        } catch (_: Exception) {
            throw SpeechException(Failure.MODEL) // WHY ohne Ursache: der Text nennt Pfade
        } catch (_: LinkageError) {
            throw SpeechException(Failure.MODEL) // WHY: native Bibliothek fehlt oder passt nicht zum Gerät
        } finally {
            if (!loaded) files.release(model) // WHY auch bei Error: sonst bliebe das Modell bis zum Ende des Prozesses belegt
        }
    }

    /** Text aus [audio] (M4A), Stück für Stück; Abbruch und Frist zwischen den Stücken. */
    @Synchronized
    fun transcribe(model: LocalModel, audio: ByteArray): String {
        prepare(model)
        val recognizer: OfflineRecognizer = held?.recognizer ?: error("prepared")
        val pcm: Pcm = decodeM4a(audio)
        return transcribeInChunks(pcm.samples, pcm.rate, VoiceRules.LOCAL_TIMEOUT_MS, { piece -> decode(recognizer, piece, pcm.rate) })
    }

    /** Gibt Arbeitsspeicher und Dateien frei. */
    @Synchronized
    fun release() {
        val now: Held = held ?: return
        held = null
        now.recognizer.release()
        files.release(now.model)
    }

    /** WHY RuntimeException zu MODEL: die native Seite meldet Fehler so; ohne feste Art käme der nächste Eintrag nie dran. */
    private fun decode(recognizer: OfflineRecognizer, samples: FloatArray, rate: Int): String = try {
        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(samples, rate)
            recognizer.decode(stream)
            recognizer.getResult(stream).text
        } finally {
            stream.release()
        }
    } catch (_: RuntimeException) {
        throw SpeechException(Failure.MODEL)
    }

    /** Ein Zweig je Art.  WHY `when` ohne `else`: eine neue Art bricht hier den Bau, bis sie ihre Konfiguration hat. */
    private fun configOf(model: LocalModel): OfflineRecognizerConfig = when (model.kind) {
        ModelKind.PARAKEET -> parakeetOf(model)
        ModelKind.COHERE -> cohereOf(model)
    }

    /** Dateien in der Reihenfolge der Rollen von [ModelKind.PARAKEET]: encoder, decoder, joiner, tokens. */
    private fun parakeetOf(model: LocalModel): OfflineRecognizerConfig {
        fun path(role: Int): String = files.fileOf(model, model.fileOf(role)).path
        return OfflineRecognizerConfig(
            modelConfig = OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(path(0), path(1), path(2)),
                tokens = path(3),
                numThreads = VoiceDefaults.LOCAL_THREADS,
                provider = "cpu",
                modelType = "nemo_transducer",
            ),
            decodingMethod = "greedy_search",
        )
    }

    /** Dateien in der Reihenfolge der Rollen von [ModelKind.COHERE]: encoder, decoder, tokens.  WHY „auto“: kein Sprachfeld (mehrsprachig, Nutzer 2026-12-29). */
    private fun cohereOf(model: LocalModel): OfflineRecognizerConfig {
        fun path(role: Int): String = files.fileOf(model, model.fileOf(role)).path
        return OfflineRecognizerConfig(
            modelConfig = OfflineModelConfig(
                cohereTranscribe = OfflineCohereTranscribeModelConfig(encoder = path(0), decoder = path(1), language = "auto"),
                tokens = path(2),
                numThreads = VoiceDefaults.LOCAL_THREADS,
                provider = "cpu",
            ),
            decodingMethod = "greedy_search",
        )
    }
}
