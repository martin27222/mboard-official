// WHAT: Zustände einer Aufnahme (Enter halten) von der Geste bis zum eingefügten Text, die Knöpfe je Zustand, Aufträge an die App, Grenzen.
// WHY: Entscheidung und Anzeige getrennt: die Leiste der Tastatur zeigt nur, was hier steht; geändert wird der Zustand allein in VoiceFlow.
package io.github.martin27222.mboard.core

data class VoiceLimits(
    /** Kürzer gehalten = versehentlich: nichts gesendet, kein Enter. */
    val minRecordMs: Long = 500,
    /** 10 Minuten; die Größe bleibt damit unter [VoiceContract.MAX_AUDIO_BYTES]. */
    val maxRecordMs: Long = 600_000,
    /** So lange darf die Zusatz-App bis zur Liste der Prompts brauchen (Kaltstart). */
    val connectMs: Long = 10_000,
    val undoMs: Long = 5_000,
)

data class VoicePrompt(val id: String, val name: String)

sealed interface VoiceState {
    /** Start: liegt noch eine Aufnahme von vorher?  WHY eigener Zustand: eine neue Aufnahme überschriebe sie. */
    data object Checking : VoiceState

    data object Idle : VoiceState

    /** Finger liegt auf Enter; [discards]: nach links gezogen, Loslassen verwirft. */
    data class Holding(val sinceMs: Long, val discards: Boolean) : VoiceState

    /** Fixiert; [endedMs]: Höchstdauer erreicht, die Aufnahme ist angehalten. */
    data class Pinned(val sinceMs: Long, val endedMs: Long?) : VoiceState

    /** Aufnahme liegt bereit, noch nicht gesendet. */
    data object Waiting : VoiceState

    /** [promptId] null = Rohtext (nicht formen); [field]: Textfeld beim Senden; [sent]: Ton ist bei der Zusatz-App. */
    data class Converting(val job: Int, val promptId: String?, val field: Int, val sinceMs: Long, val sent: Boolean) : VoiceState

    /** [detail]: Grund der Zusatz-App in Klartext; [rawText]: erkannt, aber nicht geformt; [promptId]: für „Erneut“, null = Rohtext; [hasAudio]: Ton liegt (noch) bereit, „Erneut“ möglich. */
    data class Failed(val why: VoiceFailure, val detail: String, val rawText: String?, val promptId: String?, val hasAudio: Boolean) : VoiceState

    /** Text ist da, aber nicht eingefügt (Feld gewechselt, Tastatur zu, Feld nimmt nichts an). */
    data class Ready(val text: String) : VoiceState

    /** Eingefügt; bis [untilMs] rücknehmbar. */
    data class Inserted(val untilMs: Long) : VoiceState
}

enum class VoiceFailure {
    /** Anbieter, Netz oder Frist; Grund in [VoiceState.Failed.detail]. */
    PROVIDER,
    SILENCE,
    BUSY,
    PROMPT_GONE,
    NOT_SET_UP,
    OUTDATED,
    CONNECTION,

    /** Android verweigert die Verbindung: der Tastatur fehlt das Recht der Zusatz-App (vermutlich vor ihr installiert). */
    PERMISSION,

    // WHY drei statt „keine Aufnahme“: die Abhilfe unterscheidet sich (Mikrofon frei machen, lauter sprechen, neu aufnehmen).  Bei allen hilft „Retry“ nicht.
    /** Aufnahme beginnt nicht (Mikrofon belegt oder gesperrt). */
    MICROPHONE,

    /** Aufnahme lief, das Mikrofon lieferte aber keinen Ton. */
    NO_SOUND,

    /** Ton da, aber die Datei ist nicht lesbar oder fehlt beim Senden. */
    UNREADABLE,
}

/** Ergebnis von [VoiceEffect.SaveRecording] (oder eines gescheiterten Beginns); [failure] null = Ton liegt bereit. */
enum class Saved(val failure: VoiceFailure?) {
    OK(null),
    MICROPHONE(VoiceFailure.MICROPHONE),
    NO_SOUND(VoiceFailure.NO_SOUND),
    UNREADABLE(VoiceFailure.UNREADABLE),
}

enum class VoiceAction { SEND, DISCARD, STOP, RETRY, INSERT, INSERT_RAW, UNDO, OPEN_APP, GET_APP }

/** Knöpfe der Leiste in Reihenfolge; fixiert kommen die Prompts dazwischen.  Leer = keine Leiste. */
fun actionsOf(state: VoiceState): List<VoiceAction> = when (state) {
    VoiceState.Checking, VoiceState.Idle, is VoiceState.Holding -> emptyList()
    is VoiceState.Pinned -> listOf(VoiceAction.DISCARD, VoiceAction.SEND)
    VoiceState.Waiting -> listOf(VoiceAction.SEND, VoiceAction.DISCARD)
    is VoiceState.Converting -> listOf(VoiceAction.STOP)
    is VoiceState.Failed -> buildList {
        if (state.why == VoiceFailure.NOT_SET_UP) add(VoiceAction.OPEN_APP)
        if (state.why == VoiceFailure.OUTDATED) add(VoiceAction.GET_APP)
        if (state.rawText != null) add(VoiceAction.INSERT_RAW)
        if (state.hasAudio) add(VoiceAction.RETRY)
        add(VoiceAction.DISCARD)
    }
    is VoiceState.Ready -> listOf(VoiceAction.INSERT, VoiceAction.DISCARD)
    is VoiceState.Inserted -> listOf(VoiceAction.UNDO)
}

/** Was die App nach einem Schritt ausführt, in dieser Reihenfolge. */
sealed interface VoiceEffect {
    data class StartRecording(val recording: Int) : VoiceEffect

    /** Beenden und behalten; Antwort: [VoiceFlow.onSaved]. */
    data class SaveRecording(val recording: Int) : VoiceEffect

    /** Beenden, falls sie läuft, und den Ton löschen. */
    data object DropRecording : VoiceEffect

    /** Mit der Zusatz-App verbinden und nach Prompts fragen. */
    data object Connect : VoiceEffect

    /** Trennen; die Zusatz-App bricht einen laufenden Auftrag dabei ab. */
    data object Disconnect : VoiceEffect

    /** [promptId] null = Rohtext.  WHY Rohtext ohne Wahl eines Stils: Formen schickt den Text an einen weiteren Anbieter (Nutzer 2026-12-30). */
    data class Send(val job: Int, val promptId: String?) : VoiceEffect

    /** Antwort: [VoiceFlow.onInserted]. */
    data class Insert(val text: String) : VoiceEffect

    data object RemoveInserted : VoiceEffect
}
