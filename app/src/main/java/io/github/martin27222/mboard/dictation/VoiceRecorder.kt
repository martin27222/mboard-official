// WHAT: Nimmt Ton auf und verwaltet die eine Aufnahme-Datei: beginnen, behalten, löschen, nach einem Absturz wiederfinden, zum Senden öffnen.
// WHY: alles auf einem eigenen Thread: Datei- und Mikrofon-Zugriffe dauern, und die Aufträge laufen so immer in der Reihenfolge der Gesten.
package io.github.martin27222.mboard.dictation

import android.content.Context
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import helium314.keyboard.latin.utils.Log
import io.github.martin27222.mboard.core.Saved
import java.io.File
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/** [worker]: ein einziger Thread.  [pack]: macht aus der laufenden Datei eine M4A-Datei (im Test ersetzt, Robolectric hat keine Medien-Dienste).  Rückmeldungen im Haupt-Thread. */
class VoiceRecorder(
    private val context: Context,
    private val pack: (File, File) -> Unit = VoicePacker::toM4a,
    private val worker: Executor = Executors.newSingleThreadExecutor(),
    private val listener: Listener,
) {
    interface Listener {
        fun onAudioFound(found: Boolean)
        fun onSaved(recording: Int, saved: Saved)

        /** Das Mikrofon liefert nichts mehr (Anruf, andere App). */
        fun onMicrophoneLost()
    }

    private val main = Handler(Looper.getMainLooper())

    // WHY noBackup: der Ordner fehlt in der Sicherung von Android und in der eigenen; Gesprochenes verlässt das Gerät nur an den Anbieter
    private val folder by lazy { File(context.noBackupFilesDir, "voice") }
    private val live: File by lazy { File(folder, "live.aac") }
    private val part: File by lazy { File(folder, "audio.part") }
    private val audio: File by lazy { File(folder, "audio.m4a") }

    /** Nur auf [worker]. */
    private var recorder: MediaRecorder? = null

    /** Befund der laufenden Aufnahme, nur für die Meldung bei einem Fehler; nur auf [worker] (Fehler-Listener: [mediaError] volatile). */
    private var startedMs = 0L
    private var peak = 0
    private var othersAtStart = -1

    @Volatile
    private var silenced = false

    @Volatile
    private var mediaError = "-"

    /** Lautstärke von 0 bis 1, Stand der letzten [sampleLevel]. */
    @Volatile
    var level: Float = 0f
        private set

    fun find() = worker.execute {
        val found: Boolean = saveLive() == Saved.OK || audio.exists()
        main.post { listener.onAudioFound(found) }
    }

    fun start(recording: Int) = worker.execute {
        folder.mkdirs()
        deleteFiles()
        try {
            recorder = newRecorder().also { begin(it) }
        } catch (e: Exception) {
            report("Aufnahme beginnt nicht", e)
            close()
            main.post { listener.onSaved(recording, Saved.MICROPHONE) }
        }
    }

    fun save(recording: Int) = worker.execute {
        close()
        val saved: Saved = saveLive()
        main.post { listener.onSaved(recording, saved) }
    }

    fun drop() = worker.execute {
        close()
        deleteFiles()
    }

    /** WHY echte Datei mit frischem Deskriptor: der Dienst liest ab dem Lesezeiger, und der soll am Anfang stehen.  null = Datei fehlt. */
    fun open(use: (ParcelFileDescriptor?) -> Unit) = worker.execute {
        val file: ParcelFileDescriptor? = try {
            ParcelFileDescriptor.open(audio, ParcelFileDescriptor.MODE_READ_ONLY)
        } catch (e: IOException) {
            report("Aufnahme nicht lesbar", e)
            null
        }
        main.post { use(file) }
    }

    fun sampleLevel() = worker.execute {
        level = try {
            val amplitude: Int = recorder?.maxAmplitude ?: 0
            peak = maxOf(peak, amplitude)
            amplitude / MAX_AMPLITUDE
        } catch (_: RuntimeException) {
            0f // Medien-Dienst abgestürzt; das meldet der Fehler-Listener
        }
    }

    private fun begin(recorder: MediaRecorder) = with(recorder) {
        setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
        setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS)
        setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        setAudioChannels(1)
        setAudioSamplingRate(SAMPLE_RATE)
        setAudioEncodingBitRate(BIT_RATE)
        setOutputFile(live.path)
        setOnErrorListener { _, what, extra ->
            mediaError = "$what/$extra"
            listener.onMicrophoneLost()
        }
        resetDiagnosis()
        prepare()
        start()
        startedMs = SystemClock.elapsedRealtime()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) watchSilence(this)
    }

    /** WHY: bei einem Anruf läuft die Aufnahme weiter, bekommt aber nur Stille. */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun watchSilence(watched: MediaRecorder) =
        watched.registerAudioRecordingCallback(worker, object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
                if (recorder !== watched || configs.none { it.isClientSilenced }) return
                silenced = true
                main.post { listener.onMicrophoneLost() }
            }
        })

    @Suppress("DEPRECATION") // Konstruktor mit Context erst ab Android 12
    private fun newRecorder(): MediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()

    private fun close() {
        val open: MediaRecorder = recorder ?: return
        recorder = null
        level = 0f
        val capture: String = captureState(open)
        try {
            open.stop()
        } catch (e: RuntimeException) {
            // was schon in der Datei steht, bleibt brauchbar
            report("Aufnahme endet mit Fehler (${diagnosis(capture)})", e)
        }
        open.release()
    }

    private fun resetDiagnosis() {
        peak = 0
        silenced = false
        mediaError = "-"
        othersAtStart = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) otherRecordings() else -1
    }

    /** WHY nur Zahlen und Zustände: ohne Inhalt, Pfad oder Gerätenamen; zeigt, ob das Mikrofon überhaupt lieferte (Stop vor dem ersten Ton = -1007). */
    private fun diagnosis(capture: String): String =
        "nach ${SystemClock.elapsedRealtime() - startedMs} ms, Datei ${live.length()} B, Pegel max $peak, " +
            "stumm $silenced, Aufnahme $capture, andere Aufnahmen $othersAtStart, Medienfehler $mediaError"

    @RequiresApi(Build.VERSION_CODES.N)
    private fun otherRecordings(): Int =
        ContextCompat.getSystemService(context, AudioManager::class.java)?.activeRecordingConfigurations?.size ?: -1

    /** Stand der Aufnahme beim System: fehlt = das System nimmt für diese App gar nicht auf.  WHY try: nur Befund, darf das Beenden nie stören (Robolectric wirft hier). */
    private fun captureState(open: MediaRecorder): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "unbekannt"
        val config: AudioRecordingConfiguration = try {
            open.activeRecordingConfiguration
        } catch (_: RuntimeException) {
            return "unbekannt"
        } ?: return "fehlt"
        return if (config.isClientSilenced) "stumm" else "läuft"
    }

    /** WHY erst [part], dann umbenennen: ein Abbruch dazwischen lässt [live] liegen, der nächste Start packt neu. */
    private fun saveLive(): Saved {
        if (!live.exists() || live.length() == 0L) return Saved.NO_SOUND // WHY: Stop vor dem ersten Ton hinterlässt eine leere Datei
        return try {
            pack(live, part)
            if (part.renameTo(audio) && live.delete()) Saved.OK else Saved.UNREADABLE
        } catch (_: NoSoundException) {
            Saved.NO_SOUND
        } catch (e: Exception) {
            report("Aufnahme nicht lesbar", e)
            Saved.UNREADABLE
        }
    }

    private fun deleteFiles() {
        for (file in listOf(live, part, audio)) file.delete()
    }

    /** WHY nur die Art: Meldungen von Medien-Klassen können Pfade tragen. */
    private fun report(what: String, e: Exception) = Log.w(TAG, "$what: ${e.javaClass.simpleName}")

    private companion object {
        const val TAG = "VoiceRecorder"
        const val SAMPLE_RATE = 16_000
        const val BIT_RATE = 32_000
        const val MAX_AMPLITUDE = 32_767f
    }
}
