// WHAT: Vertrag zwischen der Tastatur und der Zusatz-App „MBoard Voice“: Dienst, Nachrichten, Schlüssel der Felder, Grenzen.
// WHY: hier statt in der Zusatz-App: beide Seiten übersetzen gegen dieselbe Datei, und die Tastatur baut auch ohne die Zusatz-App.
package io.github.martin27222.mboard.core

object VoiceContract {
    /** Klasse des Dienstes; das Paket hängt an der Bau-Art (MBOARD_VOICE_PACKAGE in app/build.gradle.kts).  WHY fest: der Namespace der Zusatz-App ist in beta und release gleich. */
    const val SERVICE = "io.github.martin27222.mboard.voice.VoiceService"

    /** Bei jeder unverträglichen Änderung erhöhen.  WHY: beide Apps werden einzeln aktualisiert. */
    const val VERSION = 2

    // Anfragen der Tastatur (Message.what); Antwort an Message.replyTo
    const val ASK_PROMPTS = 1
    const val SEND = 2
    const val CANCEL = 3

    // Antworten
    const val PROMPTS = 11
    const val RESULT = 12

    /** PROMPTS: Kennungen und Namen gleicher Länge, Reihenfolge der Knöpfe (leer = kein Anbieter fürs Formen); READY: ein Anbieter für Sprache zu Text kann rechnen; REASON (wie bei RESULT): was fehlt, wenn nicht READY. */
    const val KEY_VERSION = "version"
    const val KEY_PROMPT_IDS = "prompt_ids"
    const val KEY_PROMPT_NAMES = "prompt_names"
    const val KEY_READY = "ready"

    /** SEND: Auftrag (Zahl der Tastatur), Ton (ParcelFileDescriptor, M4A), Kennung des Prompts (fehlt = Rohtext, nicht formen; seit VERSION 2).  CANCEL: Auftrag. */
    const val KEY_JOB = "job"
    const val KEY_AUDIO = "audio"
    const val KEY_PROMPT_ID = "prompt_id"

    /** RESULT: Auftrag, [Outcome] als Name, Text (TEXT, RAW_ONLY), Grund in Klartext (RAW_ONLY, FAILED, PROMPT_GONE). */
    const val KEY_OUTCOME = "outcome"
    const val KEY_TEXT = "text"
    const val KEY_REASON = "reason"

    enum class Outcome {
        TEXT,

        /** Sprache erkannt, Formen gescheitert: Rohtext und Grund. */
        RAW_ONLY,

        /** Nichts gesprochen oder nichts verstanden. */
        SILENCE,
        FAILED,

        /** Den gewählten Prompt gibt es nicht mehr; nichts gesendet.  WHY eigene Art: „Erneut“ mit derselben Kennung scheiterte wieder. */
        PROMPT_GONE,

        /** Ein anderer Auftrag läuft noch. */
        BUSY,
    }

    /** 10 Minuten zu 32 kbit/s sind 2,4 MB. */
    const val MAX_AUDIO_BYTES = 8 * 1024 * 1024

    /** WHY: eine Nachricht zwischen Apps fasst höchstens rund 1 MB; mehr beendet die sendende App. */
    const val MAX_TEXT_CHARS = 100_000
}
