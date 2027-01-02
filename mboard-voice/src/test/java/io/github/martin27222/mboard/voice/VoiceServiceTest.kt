// WHAT: Dienst für die Tastatur: fremde Apps bekommen nichts, Prompts, ein Auftrag zur Zeit, Abbruch, jede Anfrage bekommt eine Antwort.
package io.github.martin27222.mboard.voice

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.Process
import androidx.core.os.bundleOf
import androidx.test.core.app.ApplicationProvider
import io.github.martin27222.mboard.core.VoiceContract
import io.github.martin27222.mboard.core.VoiceContract.Outcome
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowApplicationPackageManager
import org.robolectric.shadows.ShadowBinder

private const val OTHER_UID = 10_777

/** WHY: Robolectric meldet für zwei Kennungen immer „gleiche Signatur“. */
@Implements(className = "android.app.ApplicationPackageManager")
class SignerShadow : ShadowApplicationPackageManager() {
    @Implementation
    override fun checkSignatures(uid1: Int, uid2: Int): Int =
        if (uid1 == uid2) PackageManager.SIGNATURE_MATCH else PackageManager.SIGNATURE_NO_MATCH
}

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [SignerShadow::class])
class VoiceServiceTest {
    private val app: VoiceApp = ApplicationProvider.getApplicationContext()
    private val controller = Robolectric.buildService(VoiceService::class.java).create()
    private val service = Messenger(controller.get().onBind(Intent()))
    private val answers = mutableListOf<Pair<Int, Bundle>>()
    private val replyTo = Messenger(Handler(Looper.getMainLooper()) { answers += it.what to it.data; true })

    @AfterTest
    fun reset() = ShadowBinder.reset()

    private fun ask(what: Int, data: Bundle = Bundle(), uid: Int = Process.myUid()) {
        ShadowBinder.setCallingUid(uid)
        service.send(Message.obtain(null, what).also { it.data = data; it.replyTo = replyTo; it.sendingUid = uid })
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun await(count: Int) {
        val end: Long = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (answers.size < count && System.nanoTime() < end) {
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertEquals(count, answers.size)
    }

    private fun sendData(job: Int, audio: ParcelFileDescriptor?, prompt: String? = "sauber") = bundleOf(
        VoiceContract.KEY_JOB to job, VoiceContract.KEY_AUDIO to audio, VoiceContract.KEY_PROMPT_ID to prompt,
    )

    private fun file(bytes: ByteArray): ParcelFileDescriptor {
        val file = File.createTempFile("ton", ".m4a").apply { writeBytes(bytes); deleteOnExit() }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun outcomeOf(answer: Pair<Int, Bundle>): Outcome {
        assertEquals(VoiceContract.RESULT, answer.first)
        return Outcome.valueOf(answer.second.getString(VoiceContract.KEY_OUTCOME).orEmpty())
    }

    @Test
    fun `app with another signature gets no answer`() {
        ask(VoiceContract.ASK_PROMPTS, uid = OTHER_UID)
        ask(VoiceContract.SEND, sendData(1, file(byteArrayOf(1))), uid = OTHER_UID)
        ask(VoiceContract.ASK_PROMPTS)
        await(1) // nur die eigene Anfrage
        assertEquals(VoiceContract.PROMPTS, answers.single().first)
    }

    @Test
    fun `no prompts and not ready without a key`() {
        // WHY geändert (Nutzer 2026-12-31): ohne Anbieter fürs Formen keine Knöpfe „Style:“; Reihenfolge mit Schlüssel prüft VoiceStoreTest
        ask(VoiceContract.ASK_PROMPTS)
        await(1)
        val data: Bundle = answers.single().second
        assertEquals(VoiceContract.VERSION, data.getInt(VoiceContract.KEY_VERSION))
        assertContentEquals(emptyArray(), data.getStringArray(VoiceContract.KEY_PROMPT_IDS))
        assertContentEquals(emptyArray(), data.getStringArray(VoiceContract.KEY_PROMPT_NAMES))
        assertEquals(false, data.getBoolean(VoiceContract.KEY_READY))
        val reason: String = data.getString(VoiceContract.KEY_REASON).orEmpty()
        assertTrue(reason.startsWith("Speech to text: ") && reason.endsWith(": no key"), reason)
    }

    @Test
    fun `every unusable request is answered`() {
        ask(VoiceContract.SEND, sendData(1, null))
        ask(VoiceContract.SEND, sendData(2, file(ByteArray(0))))
        await(2)
        ask(VoiceContract.SEND, sendData(3, file(ByteArray(VoiceContract.MAX_AUDIO_BYTES + 1))))
        await(3)
        ask(VoiceContract.SEND, sendData(4, file(byteArrayOf(1)), prompt = "weg"))
        await(4)
        ask(VoiceContract.SEND, sendData(5, file(byteArrayOf(1))))
        await(5)
        File(app.filesDir, "prompts.json").writeText("kaputt")
        ask(VoiceContract.SEND, sendData(6, file(byteArrayOf(1))))
        await(6)
        // WHY so tief: das Lesen endet mit einem Error statt einer Exception
        File(app.filesDir, "prompts.json").writeText("[".repeat(100_000))
        ask(VoiceContract.SEND, sendData(7, file(byteArrayOf(1))))
        await(7)
        // ohne Prompt = Rohtext: liest keine Prompts und kommt bis zum Anbieter
        ask(VoiceContract.SEND, sendData(8, file(byteArrayOf(1)), prompt = null))
        await(8)
        assertEquals((1..8).toList(), answers.map { it.second.getInt(VoiceContract.KEY_JOB) })
        assertEquals(Outcome.PROMPT_GONE, outcomeOf(answers[3]))
        assertTrue((answers - answers[3]).all { outcomeOf(it) == Outcome.FAILED })
        assertTrue(answers.all { !it.second.getString(VoiceContract.KEY_REASON).isNullOrEmpty() })
        assertEquals("No provider with a key for “Speech to text”", answers[4].second.getString(VoiceContract.KEY_REASON))
        assertEquals(answers[4].second.getString(VoiceContract.KEY_REASON), answers[7].second.getString(VoiceContract.KEY_REASON))
    }

    @Test
    fun `message after the end of the service is ignored`() {
        controller.destroy()
        ask(VoiceContract.ASK_PROMPTS)
        ask(VoiceContract.SEND, sendData(1, file(byteArrayOf(1))))
        assertTrue(answers.isEmpty())
    }

    @Test
    fun `one job at a time, cancel frees the place and stays silent`() {
        // WHY FIFO, zum Lesen und Schreiben offen: der Dienst wartet beim Lesen, der Auftrag läuft also sicher noch
        val fifo = File(app.cacheDir, "fifo")
        check(ProcessBuilder("mkfifo", fifo.path).start().waitFor() == 0)
        ask(VoiceContract.SEND, sendData(1, ParcelFileDescriptor.open(fifo, ParcelFileDescriptor.MODE_READ_WRITE)))
        ask(VoiceContract.SEND, sendData(2, file(byteArrayOf(1))))
        assertEquals(Outcome.BUSY, outcomeOf(answers.single()))
        ask(VoiceContract.CANCEL, bundleOf(VoiceContract.KEY_JOB to 2))
        ask(VoiceContract.SEND, sendData(3, file(byteArrayOf(1))))
        assertEquals(listOf(Outcome.BUSY, Outcome.BUSY), answers.map(::outcomeOf))
        ask(VoiceContract.CANCEL, bundleOf(VoiceContract.KEY_JOB to 1))
        fifo.writeBytes(byteArrayOf(1)) // löst das Lesen, wie es auf dem Gerät eine echte Datei täte
        ask(VoiceContract.SEND, sendData(4, file(byteArrayOf(1))))
        await(3)
        assertEquals(4, answers.last().second.getInt(VoiceContract.KEY_JOB))
    }
}
