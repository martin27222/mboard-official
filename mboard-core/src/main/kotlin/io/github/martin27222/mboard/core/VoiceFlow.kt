// WHAT: Ablauf einer Aufnahme als Zustandsmaschine: Geste, Aufnahme, Auftrag an die Zusatz-App, Einfügen, Störfälle.
// WHY: eine Stelle entscheidet, ohne Android und damit testbar; die App meldet Ereignisse und führt die VoiceEffects aus.
package io.github.martin27222.mboard.core

import io.github.martin27222.mboard.core.VoiceContract.Outcome

/** Nur auf einem Thread benutzen.  Jede Meldung liefert, was danach auszuführen ist. */
class VoiceFlow(private val limits: VoiceLimits = VoiceLimits()) {
    private enum class Audio { NONE, RECORDING, SAVING, SAVED }

    var state: VoiceState = VoiceState.Checking
        private set

    /** Stile der Leiste in Reihenfolge; leer = keine Knöpfe „Style:“ (kein Anbieter fürs Formen) oder noch keine Antwort. */
    var prompts: List<VoicePrompt> = emptyList()
        private set

    /** Die Zusatz-App hat auf dieser Verbindung „bereit“ gemeldet.  WHY eigener Wert: leere [prompts] heißen auch „bereit, nur ohne Stile“. */
    private var isAnswered = false

    /** Der Zustand ändert sich auch durch Zeit: [onTick] aufrufen. */
    val needsTick: Boolean
        get() = when (val now = state) {
            is VoiceState.Holding, is VoiceState.Pinned, is VoiceState.Inserted -> true
            is VoiceState.Converting -> !now.sent
            else -> false
        }

    /** Eine neue Aufnahme kann beginnen.  WHY auch nach einem Fehler ohne Ton und Rohtext: dort geht nichts verloren (z.B. nach „nicht eingerichtet“ das Modell geladen). */
    val canRecord: Boolean
        get() = when (val now = state) {
            VoiceState.Idle, is VoiceState.Inserted -> true
            is VoiceState.Failed -> !now.hasAudio && now.rawText == null
            else -> false
        }

    val isRecording: Boolean get() = audio == Audio.RECORDING

    private val effects = mutableListOf<VoiceEffect>()
    private var audio = Audio.NONE

    // WHY Nummern: eine späte Meldung zu einer verworfenen Aufnahme oder einem abgebrochenen Auftrag darf die nächste nicht treffen
    private var recording = 0
    private var job = 0
    private var field = 0
    private var isShown = false

    /** Start der App: [found] = Ton von vorher liegt noch (Absturz, Neustart). */
    fun onAudioFound(found: Boolean): List<VoiceEffect> = step {
        if (state != VoiceState.Checking) return@step
        if (found) audio = Audio.SAVED
        moveTo(if (found) VoiceState.Waiting else VoiceState.Idle)
    }

    // ---------------------------------------------------------------- Geste

    fun onHold(nowMs: Long): List<VoiceEffect> = step {
        if (!canRecord) return@step
        audio = Audio.RECORDING
        effects += VoiceEffect.StartRecording(++recording)
        moveTo(VoiceState.Holding(nowMs, discards = false))
    }

    /** Weg des Fingers seit dem Halten, gemessen in der Strecke, die für eine Geste nötig ist. */
    fun onMove(right: Float, up: Float): List<VoiceEffect> = step {
        val now: VoiceState.Holding = state as? VoiceState.Holding ?: return@step
        moveTo(if (up >= 1f && up >= -right) VoiceState.Pinned(now.sinceMs, endedMs = null) else now.copy(discards = right <= -1f))
    }

    fun onRelease(nowMs: Long): List<VoiceEffect> = step {
        val now: VoiceState.Holding = state as? VoiceState.Holding ?: return@step
        if (now.discards || isTooShort(now, nowMs)) drop() else convert(null, nowMs)
    }

    /** Geste gestört (zweiter Finger, Berührung vom System beendet); eine fixierte Aufnahme läuft weiter. */
    fun onHoldLost(nowMs: Long): List<VoiceEffect> = step { if (state is VoiceState.Holding) interrupt(nowMs) }

    /** Aufnahme kann nicht weitergehen (Drehen, Anruf, Feld ohne Sprechen). */
    fun onInterrupted(nowMs: Long): List<VoiceEffect> = step { interrupt(nowMs) }

    // ---------------------------------------------------------------- Tastatur

    /**
     * [isNewField] false = vermutlich dasselbe Feld.
     * WHY jede Meldung zählt fürs Einfügen als neues Feld: Browser melden auch ein anderes Feld der Seite als dasselbe; im Zweifel fragt „Text bereit“.
     */
    fun onShown(isNewField: Boolean): List<VoiceEffect> = step {
        isShown = true
        field++
        if (isNewField && state is VoiceState.Inserted) moveTo(VoiceState.Idle) // WHY: „Rückgängig“ gilt nur im alten Feld
    }

    fun onHidden(nowMs: Long): List<VoiceEffect> = step {
        isShown = false
        interrupt(nowMs)
        if (state is VoiceState.Inserted) moveTo(VoiceState.Idle)
    }

    /** Eine andere Taste: „Rückgängig“ weicht den Vorschlägen. */
    fun onTyped(): List<VoiceEffect> = step { if (state is VoiceState.Inserted) moveTo(VoiceState.Idle) }

    fun onTick(nowMs: Long): List<VoiceEffect> = step {
        when (val now = state) {
            is VoiceState.Holding -> endAtLimit(now.sinceMs, nowMs)
            is VoiceState.Pinned -> endAtLimit(now.sinceMs, nowMs)
            is VoiceState.Converting -> if (!now.sent && nowMs - now.sinceMs >= limits.connectMs) fail(VoiceFailure.CONNECTION)
            is VoiceState.Inserted -> if (nowMs >= now.untilMs) moveTo(VoiceState.Idle)
            else -> Unit
        }
    }

    // ---------------------------------------------------------------- Leiste

    fun onAction(action: VoiceAction, nowMs: Long): List<VoiceEffect> = step {
        if (action !in actionsOf(state)) return@step // WHY: der Tipp galt noch der alten Leiste
        when (action) {
            VoiceAction.SEND, VoiceAction.RETRY -> convert((state as? VoiceState.Failed)?.promptId, nowMs)
            VoiceAction.DISCARD -> drop()
            VoiceAction.STOP -> moveTo(VoiceState.Waiting)
            VoiceAction.INSERT -> (state as? VoiceState.Ready)?.let { effects += VoiceEffect.Insert(it.text) }
            VoiceAction.INSERT_RAW -> (state as? VoiceState.Failed)?.rawText?.let(::insert)
            VoiceAction.UNDO -> {
                effects += VoiceEffect.RemoveInserted
                moveTo(VoiceState.Idle)
            }
            VoiceAction.OPEN_APP, VoiceAction.GET_APP -> Unit // öffnet nur eine Seite
        }
    }

    /** Stil-Knopf der fixierten Aufnahme: sendet sofort mit diesem Prompt; alle anderen Wege senden Rohtext. */
    fun onPrompt(promptId: String, nowMs: Long): List<VoiceEffect> = step { if (state is VoiceState.Pinned) convert(promptId, nowMs) }

    // ---------------------------------------------------------------- Aufnahme

    /**
     * Antwort auf [VoiceEffect.SaveRecording]; [Saved.MICROPHONE] auch, wenn [recording] gar nicht erst begann.
     * WHY ein früherer Fehler bleibt stehen: er ist die Ursache (z.B. nicht eingerichtet beendet die Aufnahme nach Millisekunden, die dann leer ist).
     */
    fun onSaved(recording: Int, saved: Saved): List<VoiceEffect> = step {
        if (recording != this.recording || audio == Audio.NONE || audio == Audio.SAVED) return@step
        val failure: VoiceFailure? = saved.failure
        audio = if (failure == null) Audio.SAVED else Audio.NONE
        val now: VoiceState = state
        when {
            failure == null -> sendIfPossible()
            now is VoiceState.Failed -> moveTo(now.copy(hasAudio = false))
            else -> fail(failure)
        }
    }

    /** Der Ton zum Auftrag [job] lässt sich nicht öffnen. */
    fun onAudioMissing(job: Int): List<VoiceEffect> = step {
        if ((state as? VoiceState.Converting)?.job != job) return@step
        audio = Audio.NONE
        fail(VoiceFailure.UNREADABLE)
    }

    // ---------------------------------------------------------------- Zusatz-App

    /** [reason]: was der Zusatz-App fehlt, in Klartext (leer bei älterer Zusatz-App). */
    fun onServiceAnswer(version: Int, isReady: Boolean, prompts: List<VoicePrompt>, reason: String): List<VoiceEffect> = step {
        if (!needsService(state)) return@step
        when {
            version != VoiceContract.VERSION -> fail(VoiceFailure.OUTDATED)
            !isReady -> fail(VoiceFailure.NOT_SET_UP, detail = reason)
            else -> {
                this.prompts = prompts
                isAnswered = true
                sendIfPossible()
            }
        }
    }

    /** Dienst gestorben; Android verbindet von selbst neu.  WHY die Aufnahme läuft weiter: gebraucht wird er erst beim Senden. */
    fun onServiceLost(): List<VoiceEffect> = step {
        forgetAnswer()
        if (state is VoiceState.Converting) fail(VoiceFailure.CONNECTION)
    }

    /** Verbinden nicht möglich (fehlt, andere Signatur, Recht verweigert). */
    fun onServiceUnavailable(): List<VoiceEffect> = failIfWaitingForService(VoiceFailure.CONNECTION)

    /** Android verweigert das Verbinden (SecurityException).  WHY eigener Grund: Abhilfe ist die Tastatur neu installieren, nicht die Zusatz-App. */
    fun onPermissionMissing(): List<VoiceEffect> = failIfWaitingForService(VoiceFailure.PERMISSION)

    private fun failIfWaitingForService(why: VoiceFailure): List<VoiceEffect> = step { if (needsService(state)) fail(why) }

    fun onResult(job: Int, outcome: Outcome, text: String, reason: String): List<VoiceEffect> = step {
        val now: VoiceState.Converting? = (state as? VoiceState.Converting)?.takeIf { it.job == job }
        if (now == null) return@step
        when (outcome) {
            Outcome.TEXT -> if (isShown && field == now.field) insert(text) else moveTo(VoiceState.Ready(text))
            Outcome.RAW_ONLY -> fail(VoiceFailure.PROVIDER, reason, rawText = text)
            Outcome.SILENCE -> fail(VoiceFailure.SILENCE)
            Outcome.FAILED -> fail(VoiceFailure.PROVIDER, reason)
            Outcome.PROMPT_GONE -> fail(VoiceFailure.PROMPT_GONE)
            Outcome.BUSY -> fail(VoiceFailure.BUSY)
        }
    }

    /** Antwort auf [VoiceEffect.Insert].  WHY der Ton bleibt bis hier: ohne eingefügten Text wäre das Diktat verloren. */
    fun onInserted(ok: Boolean, nowMs: Long): List<VoiceEffect> = step {
        if (!ok || state !is VoiceState.Ready) return@step
        deleteAudio()
        moveTo(VoiceState.Inserted(nowMs + limits.undoMs))
    }

    // ---------------------------------------------------------------- Helfer

    private fun step(change: () -> Unit): List<VoiceEffect> {
        change()
        return effects.toList().also { effects.clear() }
    }

    private fun needsService(of: VoiceState): Boolean = of is VoiceState.Holding || of is VoiceState.Pinned || of is VoiceState.Converting

    /** WHY die Verbindung hängt am Zustand: sie besteht genau so lange wie nötig, und jede neue holt die Prompts frisch. */
    private fun moveTo(next: VoiceState) {
        val before: Boolean = needsService(state)
        state = next
        if (before == needsService(next)) return
        forgetAnswer()
        effects += if (before) VoiceEffect.Disconnect else VoiceEffect.Connect
    }

    private fun isTooShort(holding: VoiceState.Holding, nowMs: Long): Boolean = nowMs - holding.sinceMs < limits.minRecordMs

    private fun interrupt(nowMs: Long) {
        val now: VoiceState = state
        if (now is VoiceState.Holding && isTooShort(now, nowMs)) return drop()
        if (now !is VoiceState.Holding && now !is VoiceState.Pinned) return
        saveIfRecording()
        moveTo(VoiceState.Waiting)
    }

    private fun endAtLimit(sinceMs: Long, nowMs: Long) {
        if (audio != Audio.RECORDING || nowMs - sinceMs < limits.maxRecordMs) return
        saveIfRecording()
        moveTo(VoiceState.Pinned(sinceMs, endedMs = nowMs))
    }

    private fun saveIfRecording() {
        if (audio != Audio.RECORDING) return
        audio = Audio.SAVING
        effects += VoiceEffect.SaveRecording(recording)
    }

    private fun deleteAudio() {
        audio = Audio.NONE
        effects += VoiceEffect.DropRecording
    }

    private fun drop() {
        deleteAudio()
        moveTo(VoiceState.Idle)
    }

    private fun convert(promptId: String?, nowMs: Long) {
        saveIfRecording()
        moveTo(VoiceState.Converting(++job, promptId, field, nowMs, sent = false))
        sendIfPossible()
    }

    /** Sendet, sobald Ton und Antwort der Zusatz-App da sind.  WHY ein gelöschter Prompt geht unverändert hinaus: die Zusatz-App meldet PROMPT_GONE, „Erneut“ schickt dann Rohtext. */
    private fun sendIfPossible() {
        val now: VoiceState.Converting = state as? VoiceState.Converting ?: return
        if (now.sent || audio != Audio.SAVED || !isAnswered) return
        effects += VoiceEffect.Send(now.job, now.promptId)
        moveTo(now.copy(sent = true))
    }

    private fun insert(text: String) {
        moveTo(VoiceState.Ready(text))
        effects += VoiceEffect.Insert(text)
    }

    private fun fail(why: VoiceFailure, detail: String = "", rawText: String? = null) {
        val promptId: String? = (state as? VoiceState.Converting)?.promptId?.takeIf { why != VoiceFailure.PROMPT_GONE }
        saveIfRecording()
        moveTo(VoiceState.Failed(why, detail, rawText, promptId, hasAudio = audio != Audio.NONE))
    }

    private fun forgetAnswer() {
        prompts = emptyList()
        isAnswered = false
    }
}
