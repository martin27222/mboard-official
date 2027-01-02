// WHAT: Verbindung der Tastatur zum Dienst der Zusatz-App „MBoard Voice“ (VoiceContract): verbinden, Prompts holen, Ton senden, Antwort empfangen.
// WHY: die Tastatur hat kein Internet; der Ton geht nur an die App mit derselben Signatur, sonst nirgendhin.
package io.github.martin27222.mboard.dictation

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import androidx.core.os.bundleOf
import helium314.keyboard.latin.BuildConfig
import io.github.martin27222.mboard.core.VoiceContract
import io.github.martin27222.mboard.core.VoiceContract.Outcome
import io.github.martin27222.mboard.core.VoicePrompt

/** Nur im Haupt-Thread. */
class VoiceConnection(private val context: Context, private val listener: Listener) {
    interface Listener {
        fun onServiceAnswer(version: Int, isReady: Boolean, prompts: List<VoicePrompt>, reason: String)
        fun onServiceLost()
        fun onServiceUnavailable()
        fun onPermissionMissing()
        fun onResult(job: Int, outcome: Outcome, text: String, reason: String)
    }

    /** WHY je Verbindung ein eigenes Objekt: Meldungen einer getrennten Verbindung kommen verspätet an und gelten nicht mehr. */
    private var link: Link? = null

    fun connect() {
        disconnect()
        if (!VoiceAccess.hasCompanion(context)) return listener.onServiceUnavailable()
        val next = Link()
        link = next
        val bound: Bound = bind(next)
        if (bound == Bound.YES) return
        disconnect()
        when (bound) {
            Bound.NO -> listener.onServiceUnavailable()
            Bound.NO_PERMISSION -> listener.onPermissionMissing()
            Bound.YES -> Unit
        }
    }

    private enum class Bound { YES, NO, NO_PERMISSION }

    fun disconnect() {
        val old: Link = link ?: return
        link = null
        context.unbindService(old) // WHY auch nach gescheitertem bindService: Android verlangt es dort ebenso
    }

    /** Schließt [audio]; [promptId] null = Rohtext. */
    fun send(job: Int, audio: ParcelFileDescriptor, promptId: String?) {
        val data: Bundle = bundleOf(
            VoiceContract.KEY_JOB to job, VoiceContract.KEY_AUDIO to audio, VoiceContract.KEY_PROMPT_ID to promptId,
        )
        audio.use { link?.send(VoiceContract.SEND, data) }
    }

    private fun bind(next: Link): Bound {
        val intent = Intent().setComponent(ComponentName(BuildConfig.MBOARD_VOICE_PACKAGE, VoiceContract.SERVICE))
        return try {
            if (context.bindService(intent, next, BIND_FLAGS)) Bound.YES else Bound.NO
        } catch (_: SecurityException) {
            Bound.NO_PERMISSION // WHY: die Signatur passt (hasCompanion), also fehlt das Recht; vermutlich Tastatur vor der Zusatz-App installiert
        }
    }

    private inner class Link : ServiceConnection, Handler.Callback {
        private val answers = Messenger(Handler(Looper.getMainLooper(), this))
        private var service: Messenger? = null

        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            if (link !== this) return
            service = Messenger(binder)
            send(VoiceContract.ASK_PROMPTS, Bundle())
        }

        override fun onServiceDisconnected(name: ComponentName) = lost()

        // WHY neu verbinden: nach einem Update der Zusatz-App kommt diese Verbindung nie wieder
        override fun onBindingDied(name: ComponentName) {
            if (link !== this) return
            lost()
            if (link === this) connect()
        }

        override fun onNullBinding(name: ComponentName) {
            if (link === this) listener.onServiceUnavailable()
        }

        fun send(what: Int, data: Bundle) {
            val to: Messenger = service ?: return lost()
            try {
                to.send(Message.obtain(null, what).also { it.data = data; it.replyTo = answers })
            } catch (_: RemoteException) {
                lost()
            }
        }

        private fun lost() {
            service = null
            if (link === this) listener.onServiceLost()
        }

        override fun handleMessage(message: Message): Boolean {
            if (link !== this) return true
            when (message.what) {
                VoiceContract.PROMPTS -> onPrompts(message.data)
                VoiceContract.RESULT -> onResult(message.data)
            }
            return true
        }
    }

    private fun onPrompts(data: Bundle) {
        val ids: Array<out String> = data.getStringArray(VoiceContract.KEY_PROMPT_IDS).orEmpty()
        val names: Array<out String> = data.getStringArray(VoiceContract.KEY_PROMPT_NAMES).orEmpty()
        listener.onServiceAnswer(
            data.getInt(VoiceContract.KEY_VERSION), data.getBoolean(VoiceContract.KEY_READY), ids.zip(names) { id, name -> VoicePrompt(id, name) },
            data.getString(VoiceContract.KEY_REASON).orEmpty(),
        )
    }

    private fun onResult(data: Bundle) {
        val name: String? = data.getString(VoiceContract.KEY_OUTCOME)
        val outcome: Outcome = Outcome.entries.firstOrNull { it.name == name } ?: Outcome.FAILED
        listener.onResult(
            data.getInt(VoiceContract.KEY_JOB), outcome,
            data.getString(VoiceContract.KEY_TEXT).orEmpty(), data.getString(VoiceContract.KEY_REASON).orEmpty(),
        )
    }

    private companion object {
        // WHY IMPORTANT und INCLUDE_CAPABILITIES: der Dienst erbt den Rang der sichtbaren Tastatur, sonst sperrten Datensparmodus und Akkusparen sein Netz
        val BIND_FLAGS: Int = Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Context.BIND_INCLUDE_CAPABILITIES else 0)
    }
}
