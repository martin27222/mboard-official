// WHAT: Die Aufnahme-Datei: behalten, wiederfinden nach Absturz, scheitern ohne Verlust, löschen; Medien-Dienste sind ersetzt.
package io.github.martin27222.mboard.dictation

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VoiceRecorderTest : VoiceRecorder.Listener {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val folder = File(context.noBackupFilesDir, "voice")
    private val live = File(folder, "live.aac")
    private val audio = File(folder, "audio.m4a")
    private val reports = mutableListOf<String>()
    private var packFails = false
    private val recorder = VoiceRecorder(context, pack = ::pack, listener = this)

    private fun pack(from: File, to: File) {
        if (packFails) throw IOException()
        to.writeBytes(from.readBytes())
    }

    override fun onAudioFound(found: Boolean) = Unit.also { reports += "found $found" }

    override fun onSaved(recording: Int, ok: Boolean) = Unit.also { reports += "saved $recording $ok" }

    override fun onMicrophoneLost() = Unit.also { reports += "lost" }

    private fun await(vararg expected: String) {
        val end: Long = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (reports.size < expected.size && System.nanoTime() < end) {
            Thread.sleep(5)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertEquals<List<String>>(expected.toList(), reports)
        reports.clear()
    }

    private fun afterCrash() {
        folder.mkdirs()
        live.writeText("ton")
    }

    @Test
    fun `nothing found on a fresh start`() {
        recorder.find()
        await("found false")
    }

    @Test
    fun `recording cut off by a crash is found and packed`() {
        afterCrash()
        recorder.find()
        await("found true")
        assertEquals("ton", audio.readText())
        assertFalse(live.exists())
    }

    @Test
    fun `unreadable rest stays until the next recording`() {
        afterCrash()
        packFails = true
        recorder.find()
        await("found false")
        assertTrue(live.exists())
    }

    @Test
    fun `saved audio is read from the start, a new recording replaces it`() {
        recorder.start(1)
        recorder.open { reports += "bereit" } // wartet, bis die Aufnahme begonnen hat
        await("bereit")
        live.writeText("ton")
        recorder.save(1)
        await("saved 1 true")
        recorder.open { file -> file?.use { reports.add(FileInputStream(it.fileDescriptor).readBytes().decodeToString()) } }
        await("ton")
        recorder.start(2)
        recorder.open { reports += "Datei ${it != null}" }
        await("Datei false")
    }

    @Test
    fun `saving without sound fails, dropping deletes everything`() {
        recorder.start(1)
        recorder.drop()
        recorder.save(1)
        await("saved 1 false")
        afterCrash()
        audio.writeText("alt")
        recorder.drop()
        recorder.find()
        await("found false")
        assertEquals(0, folder.list()?.size)
    }
}
