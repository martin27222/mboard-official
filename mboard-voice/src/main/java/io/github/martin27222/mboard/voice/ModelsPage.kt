// WHAT: Seite „Lokale Modelle“: je Modell Stand, Laden mit Fortschritt, Abbrechen, Fortsetzen, Löschen, eigene entfernen; Weg zu „hinzufügen“; Schalter „Wenn lokal scheitert: Cloud nutzen“.
// WHY: Rückfrage in der Zeile statt Dialog (UX D4): Löschen kostet neues Laden, mobile Daten kosten Geld; beides lässt sich nicht zurücknehmen.
package io.github.martin27222.mboard.voice

import android.content.Context
import android.net.ConnectivityManager
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.martin27222.mboard.voice.core.DownloadFailure
import io.github.martin27222.mboard.voice.core.ListFormException
import io.github.martin27222.mboard.voice.core.LocalModel
import io.github.martin27222.mboard.voice.core.VoiceRules
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MB = 1_000_000L

private fun mb(bytes: Long): Int = ((bytes + MB - 1) / MB).toInt()

/** Stand auf der Platte; [broken]: Laden beendete einmal die App. */
private class OnDisk(val ready: Boolean, val bytesHere: Long, val broken: Boolean)

/** Welche Rückfrage die Zeile gerade zeigt. */
private enum class Asking { NONE, DELETE, REMOVE, METERED }

@Composable
fun ModelsPage(app: VoiceApp, onBack: () -> Unit, onAdd: () -> Unit) {
    val list: KeptList<List<LocalModel>> = rememberKeptList { app.local.catalog() }
    PageFrame(stringResource(R.string.home_models), onBack) { modifier ->
        when (val now = list.loaded) {
            Loaded.Loading -> Unit
            Loaded.Unreadable -> UnreadableList(modifier) { list.change { app.store.resetModels() } }
            Loaded.Failed -> HintText(stringResource(R.string.list_failed), modifier.padding(pagePadding))
            is Loaded.Ready -> Column(modifier.verticalScroll(rememberScrollState())) {
                HintText(stringResource(R.string.models_hint), Modifier.padding(pagePadding))
                now.value.forEach { model ->
                    // WHY key: nach dem Entfernen behielte sonst das nächste Modell Rückfrage und Stand des entfernten
                    key(model.id) { ModelBlock(app, model) { list.change {} } }
                    HorizontalDivider()
                }
                OutlinedButton(onClick = onAdd, modifier = Modifier.padding(pagePadding)) { Text(stringResource(R.string.model_add)) }
                HorizontalDivider()
                CloudSwitch(app)
            }
        }
    }
}

/** [reload]: liest die Liste neu, z.B. nach dem Entfernen. */
@Composable
private fun ModelBlock(app: VoiceApp, model: LocalModel, reload: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state: LoadState? = app.loads.states[model.id]
    var deleted: Int by remember { mutableIntStateOf(0) }
    var asking: Asking by remember { mutableStateOf(Asking.NONE) }
    // WHY Fortschritt ausgenommen: er kommt aus dem Stand des Downloads; die Platte wird nur beim Wechsel gelesen
    val phase: LoadState? = if (state is LoadState.Running) LoadState.Waiting else state
    val disk: OnDisk? by produceState<OnDisk?>(null, phase, deleted) {
        value = withContext(Dispatchers.IO) { OnDisk(app.local.files.isReady(model), app.local.files.bytesHere(model), app.local.files.isBroken(model)) }
    }
    val running: Boolean = app.loads.isRunning(model)

    Column(Modifier.padding(pagePadding), Arrangement.spacedBy(4.dp)) {
        Text(model.title, style = MaterialTheme.typography.bodyLarge)
        HintText(stringResource(R.string.model_info, stringResource(titleOf(model.step)), mb(model.bytes), model.licence ?: stringResource(R.string.licence_unknown)))
        disk?.let { Text(statusOf(context, model, state, it)) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val now: OnDisk = disk ?: return@FlowRow
            if (asking == Asking.NONE) {
                Buttons(app, model, now, running, { scope.unmark(app, model) { deleted++ } }) { asking = it }
                return@FlowRow
            }
            val asked: Asking = asking
            Question(questionOf(context, asked, model, now), yesOf(asked)) { yes ->
                asking = Asking.NONE
                if (yes) scope.act(asked, context, app, model) {
                    deleted++
                    reload()
                }
            }
        }
    }
}

/** Knöpfe ohne offene Rückfrage; [ask] öffnet eine. */
@Composable
private fun Buttons(app: VoiceApp, model: LocalModel, now: OnDisk, running: Boolean, retry: () -> Unit, ask: (Asking) -> Unit) {
    val context = LocalContext.current
    when {
        running -> OutlinedButton(onClick = { app.loads.cancel(model) }) { Text(stringResource(R.string.cancel)) }
        now.broken -> OutlinedButton(onClick = { retry() }) { Text(stringResource(R.string.model_retry)) }
        now.ready -> TextButton(onClick = { ask(Asking.DELETE) }) { Text(stringResource(R.string.model_delete)) }
        else -> OutlinedButton(onClick = { if (isMetered(context)) ask(Asking.METERED) else app.loads.start(model) }) {
            Text(stringResource(if (now.bytesHere > 0) R.string.model_resume else R.string.model_load))
        }
    }
    if (!running && !app.local.isBuiltIn(model)) TextButton(onClick = { ask(Asking.REMOVE) }) { Text(stringResource(R.string.remove)) }
}

private fun questionOf(context: Context, asked: Asking, model: LocalModel, now: OnDisk): String = when (asked) {
    Asking.DELETE -> context.getString(R.string.model_delete_question, model.title, mb(model.bytes))
    Asking.REMOVE -> context.getString(R.string.model_remove_question, model.title)
    Asking.METERED -> context.getString(R.string.model_metered_question, mb(model.bytes - now.bytesHere))
    Asking.NONE -> ""
}

private fun yesOf(asked: Asking): Int = when (asked) {
    Asking.DELETE -> R.string.model_delete
    Asking.REMOVE -> R.string.remove
    Asking.METERED, Asking.NONE -> R.string.model_load
}

/** Entfernt die Marke „abgestürzt“ im Hintergrund, danach [done]. */
private fun CoroutineScope.unmark(app: VoiceApp, model: LocalModel, done: () -> Unit) = launch {
    withContext(Dispatchers.IO) { app.local.files.unmark(model) }
    done()
}

/** Führt die bejahte Rückfrage aus; Löschen und Entfernen im Hintergrund, danach [done]. */
private fun CoroutineScope.act(asked: Asking, context: Context, app: VoiceApp, model: LocalModel, done: () -> Unit) {
    when (asked) {
        Asking.DELETE -> inBackground(context, done) { if (app.local.files.delete(model)) null else R.string.model_busy }
        Asking.REMOVE -> inBackground(context, done) { removeFault(app, model) }
        Asking.METERED -> app.loads.start(model)
        Asking.NONE -> Unit
    }
}

/** [work] gibt null oder den Text eines Fehlers (mit der Art des Fehlers als Wert). */
private fun CoroutineScope.inBackground(context: Context, done: () -> Unit, work: () -> Int?) = launch {
    val text: Int? = withContext(Dispatchers.IO) { work() }
    text?.let { Toast.makeText(context, context.getString(it, IOException::class.java.simpleName), Toast.LENGTH_LONG).show() }
    done()
}

/**
 * Entfernt ein eigenes Modell; null, wenn es geklappt hat, sonst der Text dazu.  Blockiert.
 * WHY Dateien zuerst und in einem Zug mit dem Eintrag: ein Eintrag ohne Dateien lädt neu, Dateien ohne Eintrag fände niemand.
 */
private fun removeFault(app: VoiceApp, model: LocalModel): Int? = try {
    if (app.local.files.remove(model) { app.store.removeModel(model.id) }) null else R.string.model_busy
} catch (_: IOException) {
    R.string.not_changed
} catch (_: ListFormException) {
    R.string.not_changed // WHY: Dateien sind weg; die Seite der Anbieter zeigt die unlesbare Liste und bietet die Vorgabe an
}

/** Frage mit Ja-Knopf [yes] und Abbrechen; [answer] bekommt true für Ja. */
@Composable
private fun Question(text: String, yes: Int, answer: (Boolean) -> Unit) {
    Text(text)
    TextButton(onClick = { answer(true) }) { Text(stringResource(yes)) }
    TextButton(onClick = { answer(false) }) { Text(stringResource(R.string.cancel)) }
}

private fun statusOf(context: Context, model: LocalModel, state: LoadState?, disk: OnDisk): String = when (state) {
    LoadState.Waiting -> context.getString(R.string.model_waiting)
    is LoadState.Running -> context.getString(R.string.model_running, mb(state.done), mb(state.total))
    is LoadState.Failed -> failureText(context, model, state.failure, disk)
    LoadState.Done, null -> when {
        disk.broken -> context.getString(R.string.model_broken)
        disk.ready -> context.getString(R.string.model_ready)
        disk.bytesHere > 0 -> context.getString(R.string.model_part, mb(disk.bytesHere), mb(model.bytes))
        else -> context.getString(R.string.model_missing)
    }
}

private fun failureText(context: Context, model: LocalModel, failure: DownloadFailure, disk: OnDisk): String =
    if (failure == DownloadFailure.SPACE) context.getString(textOf(failure), mb(model.bytes - disk.bytesHere + VoiceRules.MODEL_SPACE_RESERVE))
    else context.getString(textOf(failure))

/** WHY nachfragen: ein Modell sind Hunderte MB; im Mobilfunk kostet das Geld (Nutzer 2026-12-29: erlaubt nach Hinweis). */
private fun isMetered(context: Context): Boolean = context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered != false

@Composable
private fun CloudSwitch(app: VoiceApp) {
    val switch: KeptList<Boolean> = rememberKeptList { app.store.providers().cloudAfterLocal }
    val on: Boolean = (switch.loaded as? Loaded.Ready)?.value ?: return // WHY: eine unlesbare Liste repariert die Seite der Anbieter
    PageRow(
        title = stringResource(R.string.cloud_after_local),
        hint = stringResource(R.string.cloud_after_local_hint),
        end = { Switch(checked = on, onCheckedChange = { next -> switch.change { app.store.setCloudAfterLocal(next) } }) },
        onClick = { switch.change { app.store.setCloudAfterLocal(!on) } },
    )
}
