// WHAT: Seite „Modell hinzufügen“: Art, Quelle (Hugging Face, sonst HTTPS-Ordner mit SHA-256 je Datei), Warnhinweis; prüft die Quelle und legt das Modell in die Liste.
// WHY: Warnhinweis oben, denn die Dateien liest nativer Code; eine präparierte Datei kann über eine Lücke darin die App übernehmen.
package io.github.martin27222.mboard.voice

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.martin27222.mboard.voice.core.ListFormException
import io.github.martin27222.mboard.voice.core.LocalModel
import io.github.martin27222.mboard.voice.core.LookupException
import io.github.martin27222.mboard.voice.core.LookupFailure
import io.github.martin27222.mboard.voice.core.ModelKind
import io.github.martin27222.mboard.voice.core.TypedFile
import io.github.martin27222.mboard.voice.core.VoiceRules
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/** WHY Hugging Face zuerst: dort liest die App Größe und SHA-256 selbst, ohne Tipparbeit (Nutzer 2026-12-30). */
private enum class Source { HUB, FOLDER }

/** Getippte Werte; je Rolle der Art ein Dateiname (vorbelegt mit dem bevorzugten) und eine SHA-256. */
private class Typed(kind: ModelKind) {
    var address: String by mutableStateOf("")
    var title: String by mutableStateOf("")
    val names: SnapshotStateList<String> = mutableStateListOf(*kind.roles.map { it.names.first() }.toTypedArray())
    val sums: SnapshotStateList<String> = mutableStateListOf(*Array(kind.roles.size) { "" })
}

@Composable
fun AddModelPage(app: VoiceApp, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var kind: ModelKind by remember { mutableStateOf(VoiceDefaults.kinds.first()) }
    var source: Source by remember { mutableStateOf(Source.HUB) }
    val typed: Typed = remember(kind) { Typed(kind) }
    var message: String? by remember { mutableStateOf(null) }
    var running: Boolean by remember { mutableStateOf(false) }

    fun add() {
        running = true
        message = null
        val lookUp: () -> LocalModel = lookUpOf(app, kind, source, typed)
        scope.launch {
            // WHY runInterruptible: Verlassen der Seite bricht die Fragen an die Quelle ab
            message = runInterruptible(Dispatchers.IO) { faultOf(context, app, lookUp) }
            running = false
            if (message == null) close()
        }
    }

    PageFrame(stringResource(R.string.model_add), close) { modifier ->
        Column(modifier.verticalScroll(rememberScrollState()).padding(pagePadding), Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.model_add_warning), color = MaterialTheme.colorScheme.error)
            Choice(stringResource(R.string.model_kind), VoiceDefaults.kinds, kind, { stringResource(titleOf(it)) }) { kind = it }
            Choice(null, Source.entries, source, { stringResource(if (it == Source.HUB) R.string.source_hub else R.string.source_folder) }) { source = it }
            Fields(source, kind, typed)
            message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = ::add, enabled = !running) { Text(stringResource(if (running) R.string.model_add_running else R.string.model_add_run)) }
                TextButton(onClick = close) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
}

@Composable
private fun Fields(source: Source, kind: ModelKind, typed: Typed) {
    val plain = KeyboardOptions(autoCorrectEnabled = false)
    val address = plain.copy(keyboardType = KeyboardType.Uri)
    when (source) {
        Source.HUB -> FormField(R.string.field_hub, typed.address, { typed.address = it }, stringResource(R.string.field_hub_hint), keyboard = address)
        Source.FOLDER -> {
            FormField(R.string.field_folder, typed.address, { typed.address = it }, stringResource(R.string.field_folder_hint), keyboard = address)
            FormField(R.string.field_name, typed.title, { typed.title = it })
            kind.roles.forEachIndexed { index, role ->
                FormField(R.string.field_file, typed.names[index], { typed.names[index] = it }, role.names.joinToString(" | "), keyboard = plain)
                FormField(R.string.field_sha256, typed.sums[index], { typed.sums[index] = it }, keyboard = plain)
            }
        }
    }
}

/** Knöpfe zum Wählen genau eines Werts. */
@Composable
private fun <T> Choice(label: String?, values: List<T>, chosen: T, title: @Composable (T) -> String, onChoose: (T) -> Unit) {
    label?.let { HintText(it) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEach { value -> FilterChip(selected = value == chosen, onClick = { onChoose(value) }, label = { Text(title(value)) }) }
    }
}

/** Die Frage an die Quelle mit den Werten von jetzt.  WHY hier gelesen: Tippen während der Prüfung ändert den Auftrag nicht. */
private fun lookUpOf(app: VoiceApp, kind: ModelKind, source: Source, typed: Typed): () -> LocalModel {
    val address: String = typed.address
    val title: String = typed.title
    val files: List<TypedFile> = typed.names.zip(typed.sums, ::TypedFile)
    return when (source) {
        Source.HUB -> ({ app.lookup.fromHub(address, kind) })
        Source.FOLDER -> ({ app.lookup.fromFolder(address, title, kind, files) })
    }
}

/** Fragt die Quelle mit [lookUp] und legt das Modell in die Liste; null, wenn es geklappt hat, sonst der Grund.  Blockiert. */
private fun faultOf(context: Context, app: VoiceApp, lookUp: () -> LocalModel): String? = try {
    app.store.addModel(lookUp())
    null
} catch (e: LookupException) {
    if (e.failure == LookupFailure.TOO_BIG) context.getString(textOf(e.failure), (VoiceRules.MODEL_MAX_BYTES / 1_000_000).toInt())
    else context.getString(textOf(e.failure))
} catch (e: IOException) {
    context.getString(R.string.not_saved, e.javaClass.simpleName)
} catch (e: ListFormException) {
    context.getString(R.string.not_saved, e.javaClass.simpleName) // WHY: die Seite „Lokale Modelle“ bietet dann die Vorgabe an
}
