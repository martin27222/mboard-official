// WHAT: Dienst für die Tastatur: nennt die Prompts, nimmt einen Ton an und schickt den fertigen Text zurück (VoiceContract).
// WHY: die Tastatur sieht jede Taste und hat deshalb kein Internet; nur dieser Dienst sendet, und nur, was die Tastatur ihm je Aufnahme gibt.
package io.github.martin27222.mboard.voice

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.RemoteException
import androidx.core.os.BundleCompat
import androidx.core.os.bundleOf
import io.github.martin27222.mboard.core.VoiceContract
import io.github.martin27222.mboard.core.VoiceContract.Outcome
import io.github.martin27222.mboard.voice.core.EntryState
import io.github.martin27222.mboard.voice.core.Prompt
import io.github.martin27222.mboard.voice.core.ProviderStep
import io.github.martin27222.mboard.voice.core.VoiceJob
import io.github.martin27222.mboard.voice.core.VoiceOutcome
import io.github.martin27222.mboard.voice.core.offeredPrompts
import io.github.martin27222.mboard.voice.core.statesOf
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future

class VoiceService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val messenger = Messenger(Handler(Looper.getMainLooper(), ::handle))

    // WHY zwei: die Liste der Prompts kommt auch, während ein Auftrag läuft
    private val jobs: ExecutorService = Executors.newSingleThreadExecutor()
    private val lists: ExecutorService = Executors.newSingleThreadExecutor()

    /** Nur im Haupt-Thread gelesen und geschrieben; höchstens ein Auftrag zur Zeit. */
    private var running: Running? = null

    /** WHY: der Kanal der Tastatur überlebt das Ende des Dienstes; eine späte Nachricht träfe beendete Threads und beendete die App. */
    private var destroyed = false

    private class Running(val id: Int, val audio: ParcelFileDescriptor, val replyTo: Messenger) {
        lateinit var work: Future<*>
    }

    override fun onBind(intent: Intent): IBinder = messenger.binder

    /** WHY Abbruch: ohne die Tastatur nimmt niemand den Text an. */
    override fun onUnbind(intent: Intent): Boolean {
        cancel()
        jobs.execute(::releaseModel) // WHY: auch ein verworfenes Diktat gibt das vorgeladene Modell frei
        return false
    }

    /** WHY shutdown statt shutdownNow für Aufträge: die Freigabe des Modells steht noch in der Schlange. */
    override fun onDestroy() {
        destroyed = true
        cancel()
        jobs.execute(::releaseModel)
        jobs.shutdown()
        lists.shutdownNow()
    }

    private val app: VoiceApp get() = application as VoiceApp

    private fun preload() {
        try {
            app.local.preload(app.store.providers())
        } catch (_: Throwable) {
            // WHY still und auch Error: unlesbare Liste oder voller Speicher meldet der Auftrag selbst; ein Absturz hier träfe jede Aufnahme
        }
    }

    private fun releaseModel() = app.local.speech.release()

    private fun handle(message: Message): Boolean {
        val replyTo: Messenger? = message.replyTo
        if (destroyed || !isSameSigner(message.sendingUid) || replyTo == null) return true
        when (message.what) {
            VoiceContract.ASK_PROMPTS -> {
                lists.execute { sendPrompts(replyTo) }
                // WHY hier: die Tastatur fragt bei jeder Verbindung, also zu Beginn der Aufnahme; die Ladezeit fällt in die Sprechzeit
                jobs.execute(::preload)
            }
            VoiceContract.SEND -> start(message.data, replyTo)
            VoiceContract.CANCEL -> if (running?.id == message.data.getInt(VoiceContract.KEY_JOB)) cancel()
        }
        return true
    }

    // WHY zusätzlich zum Recht im Manifest: eine fremde App, die ein Recht gleichen Namens zuerst anlegt, bestimmte dessen Schutzstufe
    private fun isSameSigner(uid: Int): Boolean = packageManager.checkSignatures(Process.myUid(), uid) == PackageManager.SIGNATURE_MATCH

    private fun sendPrompts(replyTo: Messenger) {
        val store = app.store
        val (prompts: List<Prompt>, reason: String?) = try {
            val speech: List<EntryState> = store.statesOf(ProviderStep.SPEECH, app.local)
            val isReady: Boolean = speech.any { it.gap == null }
            store.offeredPrompts(app.local) to (if (isReady) null else setupReasonOf(this, speech, ProviderStep.SPEECH))
        } catch (_: Exception) {
            emptyList<Prompt>() to getString(R.string.list_failed) // WHY: unlesbare Liste = nicht eingerichtet; die Seite der App zeigt mehr
        }
        val data = bundleOf(
            VoiceContract.KEY_VERSION to VoiceContract.VERSION,
            VoiceContract.KEY_PROMPT_IDS to prompts.map { it.id }.toTypedArray(),
            VoiceContract.KEY_PROMPT_NAMES to prompts.map { it.name }.toTypedArray(),
            VoiceContract.KEY_READY to (reason == null),
            VoiceContract.KEY_REASON to reason.orEmpty(),
        )
        send(replyTo, VoiceContract.PROMPTS, data)
    }

    private fun start(data: Bundle, replyTo: Messenger) {
        val id: Int = data.getInt(VoiceContract.KEY_JOB)
        val audio: ParcelFileDescriptor? = BundleCompat.getParcelable(data, VoiceContract.KEY_AUDIO, ParcelFileDescriptor::class.java)
        val promptId: String? = data.getString(VoiceContract.KEY_PROMPT_ID) // null = Rohtext
        if (audio == null || running != null) {
            audio?.close()
            val answer: Answer = if (running != null) Answer(Outcome.BUSY) else failed(R.string.reason_no_audio)
            return send(replyTo, VoiceContract.RESULT, answer.bundle(id))
        }
        val job = Running(id, audio, replyTo)
        running = job
        job.work = jobs.submit {
            val answer: Answer? = try {
                work(audio, promptId)
            } finally {
                releaseModel() // WHY gleich danach: rund 1 GB Arbeitsspeicher; das nächste Diktat lädt beim Verbinden neu
            }
            if (answer != null) main.post { finish(job, answer) }
        }
    }

    /** null = abgebrochen. */
    private fun work(audio: ParcelFileDescriptor, promptId: String?): Answer? = try {
        val sound: ByteArray? = audio.use(::readSound)
        if (sound == null) failed(R.string.reason_no_audio) else answerOf(VoiceJob(app.store, app.client, app.local).run(sound, promptId))
    } catch (_: InterruptedException) {
        null
    } catch (e: Throwable) {
        // WHY nur der Name der Art: der Text kann Inhalte tragen.  WHY auch Error (Speicher voll): ohne Antwort wartet die Tastatur für
        // immer, und jeder weitere Auftrag gälte als „läuft noch“
        Answer(Outcome.FAILED, reason = getString(R.string.reason_internal, e.javaClass.simpleName))
    }

    private fun finish(job: Running, answer: Answer) {
        if (running !== job) return // inzwischen abgebrochen
        running = null
        send(job.replyTo, VoiceContract.RESULT, answer.bundle(job.id))
    }

    private fun cancel() {
        val job: Running = running ?: return
        running = null
        job.work.cancel(true)
        job.audio.close() // WHY: war der Auftrag noch nicht begonnen, schließt ihn sonst niemand
    }

    /** null: leer oder größer als vereinbart. */
    private fun readSound(audio: ParcelFileDescriptor): ByteArray? {
        val out = ByteArrayOutputStream()
        ParcelFileDescriptor.AutoCloseInputStream(audio).use { input ->
            val chunk = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count: Int = input.read(chunk)
                if (count < 0) break
                if (out.size() + count > VoiceContract.MAX_AUDIO_BYTES) return null
                out.write(chunk, 0, count)
            }
        }
        return out.toByteArray().takeIf { it.isNotEmpty() }
    }

    private fun answerOf(outcome: VoiceOutcome): Answer = when (outcome) {
        is VoiceOutcome.Done -> textAnswer(Outcome.TEXT, outcome.text, "")
        is VoiceOutcome.RawOnly -> textAnswer(Outcome.RAW_ONLY, outcome.raw, reasonOf(this, outcome.failed, ProviderStep.FORM))
        is VoiceOutcome.Failed -> Answer(Outcome.FAILED, reason = reasonOf(this, outcome.failed, ProviderStep.SPEECH))
        VoiceOutcome.Silence -> Answer(Outcome.SILENCE)
        VoiceOutcome.PromptGone -> Answer(Outcome.PROMPT_GONE, reason = getString(R.string.reason_prompt_gone))
    }

    private fun textAnswer(outcome: Outcome, text: String, reason: String): Answer =
        if (text.length > VoiceContract.MAX_TEXT_CHARS) failed(R.string.reason_too_long) else Answer(outcome, text, reason)

    private fun failed(reason: Int) = Answer(Outcome.FAILED, reason = getString(reason))

    private class Answer(val outcome: Outcome, val text: String = "", val reason: String = "") {
        fun bundle(job: Int): Bundle = bundleOf(
            VoiceContract.KEY_JOB to job,
            VoiceContract.KEY_OUTCOME to outcome.name,
            VoiceContract.KEY_TEXT to text,
            VoiceContract.KEY_REASON to reason,
        )
    }

    private fun send(to: Messenger, what: Int, data: Bundle) {
        try {
            to.send(Message.obtain(null, what).apply { this.data = data })
        } catch (_: RemoteException) {
            // Tastatur beendet: sie behält den Ton und bietet ihn beim nächsten Öffnen an
        }
    }
}
