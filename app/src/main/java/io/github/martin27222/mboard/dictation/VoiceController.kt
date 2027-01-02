// WHAT: Führt aus, was VoiceFlow entscheidet: Aufnahme, Verbindung, Einfügen, Leiste und Anzeige; meldet Ereignisse und die Zeit zurück.
// WHY: genau eine Stelle ruft den Ablauf auf und zeigt danach den neuen Stand; so passen Zustand und Oberfläche immer zusammen.
package io.github.martin27222.mboard.dictation

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.MainKeyboardView
import helium314.keyboard.keyboard.PopupKeysPanel
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import io.github.martin27222.mboard.core.Saved
import io.github.martin27222.mboard.core.VoiceAction
import io.github.martin27222.mboard.core.VoiceContract.Outcome
import io.github.martin27222.mboard.core.VoiceEffect
import io.github.martin27222.mboard.core.VoiceFlow
import io.github.martin27222.mboard.core.VoicePrompt
import io.github.martin27222.mboard.core.VoiceState
import io.github.martin27222.mboard.core.actionsOf
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/** Lebt so lange wie der Prozess (ein Auftrag überlebt eine neue Ansicht).  Nur im Haupt-Thread. */
class VoiceController(private val context: Context, worker: Executor = Executors.newSingleThreadExecutor()) :
    VoiceRecorder.Listener, VoiceConnection.Listener, VoiceHoldPanel.Gesture, VoiceStrip.Taps {

    private val main = Handler(Looper.getMainLooper())
    private val flow = VoiceFlow()
    private val recorder = VoiceRecorder(context, worker = worker, listener = this)
    private val connection = VoiceConnection(context, this)
    private val insertion = VoiceInsertion()
    private val power = ContextCompat.getSystemService(context, PowerManager::class.java) ?: error("PowerManager fehlt")
    private val tick = Runnable(::onTick)

    private var ime: LatinIME? = null
    private var strip: VoiceStrip? = null
    private var panel: VoiceHoldPanel? = null

    private val pending = ArrayDeque<VoiceEffect>()
    private var isRunning = false

    var isStripShown = false
        private set

    // ---------------------------------------------------------------- Tastatur

    /** Neue Ansicht (Start, Drehen, Farbschema): die alte samt Geste ist weg. */
    fun attach(ime: LatinIME, stripContainer: ViewGroup) {
        this.ime = ime
        strip = VoiceStrip(stripContainer.context, this).also(stripContainer::addView)
        panel = null
        run(flow.onInterrupted(now()))
    }

    /** Die Tastatur endet; Aufnahme oder Auftrag bleiben für die nächste. */
    fun detach() {
        onHidden()
        ime = null
        strip = null
        panel = null
    }

    fun onShown(isNewField: Boolean) {
        run(flow.onShown(isNewField))
        val isAllowed: Boolean = VoiceAccess.isAllowedHere(context)
        if (!isAllowed) run(flow.onInterrupted(now()))
        // WHY erst hier: vor dem ersten Entsperren nach einem Neustart ist der Ordner nicht lesbar, eine wartende Aufnahme gälte als fehlend
        if (isAllowed && flow.state == VoiceState.Checking) recorder.find()
    }

    fun onHidden() = run(flow.onHidden(now()))

    /** true = die Taste ist verbraucht: Enter sendet die fixierte Aufnahme. */
    fun onKeyInput(isEnter: Boolean): Boolean {
        val sends: Boolean = isEnter && flow.state is VoiceState.Pinned
        run(if (sends) flow.onAction(VoiceAction.SEND, now()) else flow.onTyped())
        return sends
    }

    /** WHY nach einmal Fragen nicht mehr: ohne Mikrofon ist das Popup nützlicher; nachholen geht in den Einstellungen. */
    fun canHold(): Boolean = VoiceAccess.isAllowedHere(context) && VoiceAccess.hasCompanion(context) &&
        (VoiceAccess.hasMicrophone(context) || !VoiceAccess.wasMicrophoneAsked(context))

    /** Statt des Popups auf Enter; null = nichts zeigen, das Loslassen zählt als Tipp (fixiert: senden). */
    fun holdPanel(key: Key, view: MainKeyboardView): PopupKeysPanel? {
        if (flow.state is VoiceState.Pinned) return null
        val hint: String? = when {
            !flow.canRecord -> context.getString(R.string.mboard_voice_hint_open)
            !VoiceAccess.hasMicrophone(context) -> context.getString(R.string.mboard_voice_hint_microphone)
            else -> null
        }
        val next = VoiceHoldPanel(view, key, hint, this)
        view.onShowPopupKeysPanel(next)
        if (hint == null) {
            panel = next
            run(flow.onHold(now()))
        } else if (flow.canRecord) {
            VoiceAccess.askMicrophone(context)
        }
        return next
    }

    // ---------------------------------------------------------------- Geste und Leiste

    override fun onMove(right: Float, up: Float) = run(flow.onMove(right, up))

    override fun onRelease() = run(flow.onRelease(now()))

    override fun onLost() = run(flow.onHoldLost(now()))

    override fun onAction(action: VoiceAction) {
        run(flow.onAction(action, now()))
        if (action == VoiceAction.OPEN_APP) VoiceAccess.openCompanion(context)
        if (action == VoiceAction.GET_APP) VoiceAccess.openDownload(context)
    }

    override fun onPrompt(promptId: String) = run(flow.onPrompt(promptId, now()))

    // ---------------------------------------------------------------- Aufnahme und Zusatz-App

    override fun onAudioFound(found: Boolean) = run(flow.onAudioFound(found))

    override fun onSaved(recording: Int, saved: Saved) = run(flow.onSaved(recording, saved))

    override fun onMicrophoneLost() = run(flow.onInterrupted(now()))

    override fun onServiceAnswer(version: Int, isReady: Boolean, prompts: List<VoicePrompt>, reason: String) =
        run(flow.onServiceAnswer(version, isReady, prompts, reason))

    override fun onServiceLost() = run(flow.onServiceLost())

    override fun onServiceUnavailable() = run(flow.onServiceUnavailable())

    override fun onPermissionMissing() = run(flow.onPermissionMissing())

    override fun onResult(job: Int, outcome: Outcome, text: String, reason: String) = run(flow.onResult(job, outcome, text, reason))

    // ---------------------------------------------------------------- Ausführen

    /** WHY Schlange: ein Auftrag kann sofort ein neues Ereignis melden; dessen Folgen kommen nach den schon anstehenden. */
    private fun run(effects: List<VoiceEffect>) {
        pending += effects
        if (isRunning) return
        isRunning = true
        try {
            while (true) execute(pending.removeFirstOrNull() ?: break)
        } finally {
            isRunning = false
        }
        show()
    }

    private fun execute(effect: VoiceEffect) {
        when (effect) {
            is VoiceEffect.StartRecording -> recorder.start(effect.recording)
            is VoiceEffect.SaveRecording -> recorder.save(effect.recording)
            VoiceEffect.DropRecording -> recorder.drop()
            VoiceEffect.Connect -> connection.connect()
            VoiceEffect.Disconnect -> connection.disconnect()
            is VoiceEffect.Send -> recorder.open { send(effect, it) }
            is VoiceEffect.Insert -> run(flow.onInserted(insert(effect.text), now()))
            VoiceEffect.RemoveInserted -> removeInserted()
        }
    }

    /** WHY Feld erneut prüfen: Diktiertes gehört auch dann nicht in ein Passwortfeld, wenn das Feld unbemerkt wechselte. */
    private fun insert(text: String): Boolean = VoiceAccess.isAllowedHere(context) && ime?.let { insertion.insert(it, text) } == true

    /** WHY Zustand neu lesen: zwischen Auftrag und geöffneter Datei kann abgebrochen worden sein. */
    private fun send(effect: VoiceEffect.Send, audio: ParcelFileDescriptor?) {
        val isCurrent: Boolean = (flow.state as? VoiceState.Converting)?.job == effect.job
        when {
            audio == null -> run(flow.onAudioMissing(effect.job))
            isCurrent -> connection.send(effect.job, audio, effect.promptId)
            else -> audio.close()
        }
    }

    private fun removeInserted() {
        val done: Boolean = ime?.let(insertion::remove) == true
        if (!done) KeyboardSwitcher.getInstance().showToast(context.getString(R.string.mboard_voice_undo_impossible), true)
    }

    // ---------------------------------------------------------------- Anzeige und Zeit

    private fun show() {
        val state: VoiceState = flow.state
        panel?.show(state, now())
        // WHY nicht überall: Text und Ton von vorher gehören nicht auf den Sperrbildschirm und nicht in ein Passwort-Feld
        val isVisible: Boolean = actionsOf(state).isNotEmpty() && VoiceAccess.isAllowedHere(context)
        if (isVisible) strip?.show(state, flow.prompts, now(), recorder.level) else strip?.hide()
        strip?.keepScreenOn = flow.isRecording // WHY: ein längeres Diktat ohne Berührung endete sonst mit dem Bildschirm
        if (isVisible != isStripShown) {
            isStripShown = isVisible
            KeyboardSwitcher.getInstance().updateStripForVoice()
        }
        main.removeCallbacks(tick)
        if (flow.needsTick) main.postDelayed(tick, TICK_MS)
    }

    private fun onTick() {
        if (flow.isRecording) recorder.sampleLevel()
        // WHY: geht der Bildschirm aus, meldet Android der Tastatur nicht sicher, dass sie verschwindet; das Mikrofon bliebe an
        run(if (flow.isRecording && !power.isInteractive) flow.onInterrupted(now()) else flow.onTick(now()))
    }

    private fun now(): Long = SystemClock.elapsedRealtime()

    private companion object {
        const val TICK_MS = 100L
    }
}
