// WHAT: Verbindung zur Zusatz-App: fremde Signatur bekommt nichts, Prompts, Auftrag und Antwort, Recht verweigert, Dienst stirbt, späte Antworten.
package io.github.martin27222.mboard.dictation

import android.app.Application
import android.content.ComponentName
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import androidx.core.os.bundleOf
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.BuildConfig
import io.github.martin27222.mboard.core.VoiceContract
import io.github.martin27222.mboard.core.VoiceContract.Outcome
import io.github.martin27222.mboard.core.VoicePrompt
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowApplicationPackageManager

/** WHY: Robolectric kennt keine Signaturen zweier Pakete. */
@Implements(className = "android.app.ApplicationPackageManager")
class CompanionShadow : ShadowApplicationPackageManager() {
    @Implementation
    override fun checkSignatures(packageName1: String, packageName2: String): Int = answer

    companion object {
        var answer: Int = PackageManager.SIGNATURE_MATCH
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [CompanionShadow::class])
class VoiceConnectionTest : VoiceConnection.Listener {
    /** Dienst der Zusatz-App: merkt sich, was ankommt. */
    private val requests = mutableListOf<Message>()
    private val service = Messenger(Handler(Looper.getMainLooper()) { requests += Message.obtain(it); true })
    private var bound: ServiceConnection? = null
    private var target: Intent? = null
    private var refuses = false

    private val context = object : ContextWrapper(ApplicationProvider.getApplicationContext<Application>()) {
        override fun bindService(intent: Intent, connection: ServiceConnection, flags: Int): Boolean {
            target = intent
            bound = connection
            if (refuses) throw SecurityException()
            return true
        }

        override fun unbindService(connection: ServiceConnection) {
            assertEquals(bound, connection)
            bound = null
        }
    }
    private val events = mutableListOf<String>()
    private val connection = VoiceConnection(context, this)

    override fun onServiceAnswer(version: Int, isReady: Boolean, prompts: List<VoicePrompt>, reason: String) {
        events += "$version $isReady ${prompts.joinToString { "${it.id}=${it.name}" }} '$reason'"
    }

    override fun onServiceLost() = Unit.also { events += "lost" }

    override fun onServiceUnavailable() = Unit.also { events += "unavailable" }

    override fun onPermissionMissing() = Unit.also { events += "permission" }

    override fun onResult(job: Int, outcome: Outcome, text: String, reason: String) = Unit.also { events += "$job $outcome '$text' '$reason'" }

    private val name = ComponentName(BuildConfig.MBOARD_VOICE_PACKAGE, VoiceContract.SERVICE)

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun connected(): ServiceConnection {
        CompanionShadow.answer = PackageManager.SIGNATURE_MATCH
        connection.connect()
        return checkNotNull(bound).also { it.onServiceConnected(name, service.binder); idle() }
    }

    private fun answer(what: Int, data: Bundle) {
        requests.last().replyTo.send(Message.obtain(null, what).also { it.data = data })
        idle()
    }

    @Test
    fun `missing or foreign app is never bound`() {
        for (answer in listOf(PackageManager.SIGNATURE_UNKNOWN_PACKAGE, PackageManager.SIGNATURE_NO_MATCH)) {
            CompanionShadow.answer = answer
            connection.connect()
        }
        assertEquals(listOf("unavailable", "unavailable"), events)
        assertNull(target)
    }

    @Test
    fun `refused permission is reported and released`() {
        CompanionShadow.answer = PackageManager.SIGNATURE_MATCH
        refuses = true
        connection.connect()
        assertEquals(listOf("permission"), events)
        assertNull(bound)
    }

    @Test
    fun `asks for prompts, sends the job, reports the result`() {
        connected()
        assertEquals(name, target?.component)
        assertEquals(VoiceContract.ASK_PROMPTS, requests.single().what)
        answer(VoiceContract.PROMPTS, bundleOf(
            VoiceContract.KEY_VERSION to 1, VoiceContract.KEY_READY to true,
            VoiceContract.KEY_PROMPT_IDS to arrayOf("a", "b"), VoiceContract.KEY_PROMPT_NAMES to arrayOf("A", "B"), VoiceContract.KEY_REASON to "x",
        ))
        val file = File.createTempFile("ton", ".m4a").apply { deleteOnExit() }
        val audio: ParcelFileDescriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        connection.send(7, audio, "b")
        idle()
        assertEquals(false, audio.fileDescriptor.valid())
        val sent: Bundle = requests.last().data
        assertEquals(setOf(VoiceContract.KEY_JOB, VoiceContract.KEY_AUDIO, VoiceContract.KEY_PROMPT_ID), sent.keySet()) // sonst nichts
        assertEquals(7 to "b", sent.getInt(VoiceContract.KEY_JOB) to sent.getString(VoiceContract.KEY_PROMPT_ID))
        answer(VoiceContract.RESULT, bundleOf(VoiceContract.KEY_JOB to 7, VoiceContract.KEY_OUTCOME to "RAW_ONLY", VoiceContract.KEY_TEXT to "t", VoiceContract.KEY_REASON to "r"))
        answer(VoiceContract.RESULT, bundleOf(VoiceContract.KEY_JOB to 8, VoiceContract.KEY_OUTCOME to "UNBEKANNT"))
        assertEquals(listOf("1 true a=A, b=B 'x'", "7 RAW_ONLY 't' 'r'", "8 FAILED '' ''"), events)
    }

    @Test
    fun `answers after disconnecting do not count`() {
        val old: ServiceConnection = connected()
        connection.disconnect()
        assertNull(bound)
        answer(VoiceContract.RESULT, bundleOf(VoiceContract.KEY_JOB to 1, VoiceContract.KEY_OUTCOME to "TEXT"))
        old.onServiceDisconnected(name)
        old.onServiceConnected(name, service.binder)
        idle()
        assertEquals(emptyList(), events)
        assertEquals(1, requests.size)
    }

    @Test
    fun `service that died asks again when it is back`() {
        val link: ServiceConnection = connected()
        link.onServiceDisconnected(name)
        assertEquals(listOf("lost"), events)
        link.onServiceConnected(name, service.binder)
        idle()
        assertEquals(2, requests.size)
        link.onBindingDied(name) // Update der Zusatz-App: neue Verbindung
        assertEquals(listOf("lost", "lost"), events)
        assertEquals(false, bound === link)
    }
}
