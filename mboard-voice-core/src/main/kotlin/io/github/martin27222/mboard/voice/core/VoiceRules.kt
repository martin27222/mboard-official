// WHAT: Alle festen Werte des Kerns an einer Stelle: Grenzen der Aufrufe und Eingaben, lokale Stücke, Download, Dateinamen.
// WHY: ein Wert hat genau eine Quelle; Änderungen brauchen keinen Blick in die Logik.
package io.github.martin27222.mboard.voice.core

object VoiceRules {
    private const val MIB = 1024 * 1024

    const val MAX_NAME = 100
    const val MAX_PROMPT_NAME = 30 // WHY: steht als Knopf in der Leiste der Tastatur
    const val MAX_PROMPT_TEXT = 8000 // WHY: geht bei jedem Diktat mit; ein eingefügtes Buch kostete jedes Mal

    /** WHY 120 s: Hochladen von 10 Minuten Ton (2,4 MB) im langsamen Mobilfunk; danach ist der nächste Anbieter dran. */
    val transcribeLimits = CallLimits(timeoutMs = 120_000, maxAnswerBytes = MIB)
    val formLimits = CallLimits(timeoutMs = 60_000, maxAnswerBytes = MIB)
    val testLimits = CallLimits(timeoutMs = 20_000, maxAnswerBytes = MIB)

    /** WHY wie im Netz: 10 Minuten Ton brauchen auf dem Pixel 9a etwa 30 s (RTF 0,05), ein heißes Gerät das Mehrfache. */
    const val LOCAL_TIMEOUT_MS = 120_000L

    /** Längstes Stück für das lokale Modell.  WHY 30 s: so gemessen (27 s, 1,3 GB); ganze 10 Minuten füllten den Arbeitsspeicher. */
    const val CHUNK_MAX_S = 30

    /** Geschnitten wird an der leisesten Stelle in den letzten 10 s eines Stücks, gemessen in Fenstern von 0,1 s.  WHY: dort liegt fast immer eine Sprechpause. */
    const val CHUNK_SEARCH_S = 10
    const val CHUNK_FRAMES_PER_S = 10

    /** Bleibt nach dem Download mindestens frei.  WHY: ein voller Speicher legte auch Tastatur und Fotos lahm. */
    const val MODEL_SPACE_RESERVE: Long = 200L * MIB
    const val DOWNLOAD_TIMEOUT_MS = 60_000

    /** Größtes Modell.  WHY 6 GB: Parakeet hat 0,7 GB, ein kleines LLM 2–4 GB; eine falsche Angabe der Quelle belegte sonst den Speicher. */
    const val MODEL_MAX_BYTES: Long = 6L * 1024 * MIB

    /** Fragen an die Quelle beim Hinzufügen (Dateiliste, Größe).  WHY 1 MB: die Liste eines Modell-Ordners hat wenige kB. */
    val lookupLimits = CallLimits(timeoutMs = 30_000, maxAnswerBytes = MIB)

    /** Größte Datei ohne LFS, die beim Hinzufügen zum Prüfen geladen wird.  WHY 10 MB: Hugging Face legt größere Dateien immer in LFS. */
    const val SMALL_FILE_MAX = 10 * MIB

    /** Quelle der Modelle per Kennung „owner/repo“.  WHY fest: nur dort liest die App Prüfsummen selbst (Nutzer 2026-12-30). */
    const val HUB = "https://huggingface.co"

    const val PROVIDER_FILE = "providers.json"
    const val PROMPT_FILE = "prompts.json"
    const val MODEL_FILE = "models.json"
}
