// WHAT: Downloads der lokalen Modelle im Hintergrund, einer nach dem anderen, mit Stand für die Seite und Abbrechen.
// WHY: in der App statt auf der Seite: Verlassen der Seite bricht den Download nicht ab.  Endet der Prozess, setzt „Laden“ an der Teildatei fort.
package io.github.martin27222.mboard.voice

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateMapOf
import io.github.martin27222.mboard.voice.core.DownloadException
import io.github.martin27222.mboard.voice.core.DownloadFailure
import io.github.martin27222.mboard.voice.core.LocalModel
import io.github.martin27222.mboard.voice.core.ModelDownload
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future

sealed interface LoadState {
    data object Waiting : LoadState
    data class Running(val done: Long, val total: Long) : LoadState
    data object Done : LoadState
    data class Failed(val failure: DownloadFailure) : LoadState
}

/** Alle Aufrufe im Haupt-Thread.  [states] fehlt für ein Modell, das in diesem Prozess nicht geladen wurde. */
class ModelLoads(private val download: ModelDownload) {
    val states: MutableMap<String, LoadState> = mutableStateMapOf()
    private val main = Handler(Looper.getMainLooper())
    private val running = mutableMapOf<String, Future<*>>()

    // WHY einer zur Zeit: zwei Downloads teilten sich die Leitung, keiner wäre früher fertig
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()

    fun isRunning(model: LocalModel): Boolean = model.id in running

    fun start(model: LocalModel) {
        if (isRunning(model)) return
        states[model.id] = LoadState.Waiting
        running[model.id] = worker.submit { fetch(model) }
    }

    /** Die Teildatei bleibt: „Laden“ setzt dort fort. */
    fun cancel(model: LocalModel) {
        running.remove(model.id)?.cancel(true)
        states.remove(model.id)
    }

    private fun fetch(model: LocalModel) {
        val end: LoadState? = try {
            download.fetch(model) { done, total -> post(model, LoadState.Running(done, total), finished = false) }
            LoadState.Done
        } catch (_: InterruptedException) {
            null
        } catch (e: DownloadException) {
            LoadState.Failed(e.failure)
        } catch (_: Exception) {
            LoadState.Failed(DownloadFailure.NETWORK) // WHY ohne Text: er kann Pfade nennen; z.B. Umbenennen gescheitert
        }
        if (end != null) post(model, end, finished = true)
    }

    private fun post(model: LocalModel, state: LoadState, finished: Boolean) = main.post {
        if (!isRunning(model)) return@post // inzwischen abgebrochen
        states[model.id] = state
        if (finished) running.remove(model.id)
    }
}
