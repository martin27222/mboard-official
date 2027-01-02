// WHAT: Seiten der Anbieter: Liste eines Schritts nach Rang (im Netz und lokal), ein Anbieter mit Name, Adresse, Modell, Schlüssel und „Testen“, ein lokaler Eintrag.
// WHY: je Schritt eine Seite: zwei kurze Listen statt einer langen.
package io.github.martin27222.mboard.voice

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.martin27222.mboard.voice.core.EntryFault
import io.github.martin27222.mboard.voice.core.Failure
import io.github.martin27222.mboard.voice.core.LocalModel
import io.github.martin27222.mboard.voice.core.Provider
import io.github.martin27222.mboard.voice.core.ProviderEntry
import io.github.martin27222.mboard.voice.core.ProviderStep
import io.github.martin27222.mboard.voice.core.SpeechException
import io.github.martin27222.mboard.voice.core.VoiceRules
import io.github.martin27222.mboard.voice.core.baseOf
import io.github.martin27222.mboard.voice.core.entryFault
import io.github.martin27222.mboard.voice.core.freshId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/** Ein Eintrag und ob er rechnen kann: im Netz mit passendem Schlüssel, lokal mit geladenem Modell.  [known]: lokal, Modell bekannt. */
class ProviderRow(val entry: ProviderEntry, val ready: Boolean, val known: Boolean)

/** Einträge eines Schritts und die Modelle, die dort noch als „Lokal“ hinzukommen können. */
private class StepView(val rows: List<ProviderRow>, val addable: List<LocalModel>)

private fun rowOf(app: VoiceApp, step: ProviderStep, entry: ProviderEntry): ProviderRow = when (entry) {
    is ProviderEntry.Remote -> ProviderRow(entry, app.store.keyOf(entry) != null, known = true)
    is ProviderEntry.Local -> app.local.modelOf(entry, step).let { ProviderRow(entry, it != null && app.local.isUsable(it), known = it != null) }
}

private fun stepViewOf(app: VoiceApp, step: ProviderStep): StepView {
    val rows: List<ProviderRow> = app.store.providers().of(step).map { rowOf(app, step, it) }
    val taken: Set<String> = rows.mapNotNull { (it.entry as? ProviderEntry.Local)?.model }.toSet()
    return StepView(rows, app.local.usable().filter { it.step == step && it.id !in taken })
}

@Composable
fun ProvidersPage(app: VoiceApp, step: ProviderStep, onBack: () -> Unit, onOpen: (ProviderRow?) -> Unit) {
    val list: KeptList<StepView> = rememberKeptList(app.loads.completed) { stepViewOf(app, step) }
    PageFrame(stringResource(titleOf(step)), onBack) { modifier ->
        when (val now = list.loaded) {
            Loaded.Loading -> Unit
            Loaded.Unreadable -> UnreadableList(modifier) { list.change { app.store.resetProviders() } }
            Loaded.Failed -> HintText(stringResource(R.string.list_failed), modifier.padding(pagePadding))
            // WHY key: nach einer gescheiterten Änderung zeigt die Liste wieder, was gespeichert ist
            is Loaded.Ready -> key(list.failures) {
                RankedList(
                    modifier = modifier,
                    entries = remember(now) { now.value.rows.map { it.entry } },
                    hint = stringResource(if (step == ProviderStep.SPEECH) R.string.step_speech_hint else R.string.step_form_hint),
                    add = stringResource(R.string.add_provider),
                    rowText = { _, entry -> rowTextOf(entry, now.value.rows.any { it.entry == entry && it.ready }) },
                    mark = { entry -> if (entry is ProviderEntry.Remote) TestedMark(app.tested[testedKey(entry)]) },
                    more = {
                        now.value.addable.forEach { model ->
                            OutlinedButton(
                                onClick = { list.change { app.store.addLocal(step, ProviderEntry.Local(freshId(), model.title, model.id)) } },
                                modifier = Modifier.padding(pagePadding),
                            ) { Text(stringResource(R.string.add_local, model.title)) }
                        }
                    },
                    onOrder = { ids -> list.change { app.store.orderProviders(step, ids) } },
                    onOpen = { entry -> onOpen(now.value.rows.firstOrNull { it.entry == entry }) },
                )
            }
        }
    }
}

@Composable
private fun rowTextOf(entry: ProviderEntry, ready: Boolean): RowText = when (entry) {
    is ProviderEntry.Remote -> RowText(entry.name, if (ready) entry.model else "${entry.model} · ${stringResource(R.string.key_missing)}")
    is ProviderEntry.Local -> RowText(entry.name, stringResource(if (ready) R.string.local_row else R.string.local_row_missing))
}

/** Ein lokaler Eintrag: nur Entfernen; das Modell lädt die Seite „Lokale Modelle“. */
@Composable
fun LocalEntryPage(app: VoiceApp, step: ProviderStep, entry: ProviderEntry.Local, known: Boolean, close: () -> Unit, openModels: () -> Unit) {
    val actions = FormActions(
        isNew = false,
        changed = false,
        fault = { null },
        save = {},
        remove = { app.store.removeProvider(step, entry.id) },
        close = close,
    )
    FormPage(entry.name, entry.name, actions) {
        HintText(stringResource(if (known) R.string.local_entry_hint else R.string.local_entry_unknown))
        if (known) OutlinedButton(onClick = openModels) { Text(stringResource(R.string.home_models)) }
    }
}

/** [kept] null: neuer Anbieter; [keyed]: der gespeicherte Schlüssel passt zu seiner Adresse. */
@Composable
fun ProviderPage(app: VoiceApp, step: ProviderStep, kept: ProviderEntry.Remote?, keyed: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    val before: ProviderEntry.Remote = remember { kept ?: ProviderEntry.Remote(freshId(), "", "", "") }
    var name: String by remember { mutableStateOf(before.name) }
    var address: String by remember { mutableStateOf(before.address) }
    var model: String by remember { mutableStateOf(before.model) }
    var key: String by remember { mutableStateOf("") }

    val entry = ProviderEntry.Remote(before.id, name.trim(), address.trim(), model.trim())
    val typedKey: String? = key.trim().ifEmpty { null }
    val fault: () -> String? = {
        entryFault(entry, typedKey, keyed = before.takeIf { keyed })?.let { textOf(context, it) }
    }
    val actions = FormActions(
        isNew = kept == null,
        changed = entry != before || typedKey != null,
        fault = fault,
        save = { app.store.saveProvider(step, entry, typedKey) },
        remove = if (kept == null) null else ({ app.store.removeProvider(step, before.id) }),
        close = close,
    )
    FormPage(if (kept == null) stringResource(R.string.new_provider) else before.name, before.name, actions) {
        val plain = KeyboardOptions(autoCorrectEnabled = false)
        FormField(R.string.field_name, name, { name = it })
        FormField(R.string.field_address, address, { address = it }, stringResource(R.string.field_address_hint), keyboard = plain.copy(keyboardType = KeyboardType.Uri))
        FormField(R.string.field_model, model, { model = it }, keyboard = plain)
        FormField(
            R.string.field_key, key, { key = it },
            hint = if (keyed) stringResource(R.string.field_key_kept) else null,
            // WHY Passwort-Feld: keine Tastatur lernt oder zeigt den Schlüssel
            keyboard = plain.copy(keyboardType = KeyboardType.Password),
            shown = PasswordVisualTransformation(),
        )
        TestLine(app, entry, fault) { typedKey ?: app.store.keyOf(entry) }
    }
}

/** „Testen“ mit den getippten Werten; [keyOf] liest den Schlüssel im Hintergrund. */
@Composable
private fun TestLine(app: VoiceApp, entry: ProviderEntry.Remote, fault: () -> String?, keyOf: () -> String?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var result: String? by remember { mutableStateOf(null) }
    var running: Boolean by remember { mutableStateOf(false) }
    fun test() {
        result = fault()
        if (result != null) return
        running = true
        scope.launch {
            // WHY runInterruptible: Verlassen der Seite bricht den Aufruf ab
            result = context.getString(runInterruptible(Dispatchers.IO) { tested(app, entry, keyOf()) })
            running = false
        }
    }
    OutlinedButton(onClick = ::test, enabled = !running) { Text(stringResource(if (running) R.string.testing else R.string.test)) }
    result?.let {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!running) TestedMark(app.tested[testedKey(entry)])
            Text(it)
        }
    }
}

private fun testedKey(entry: ProviderEntry.Remote): Pair<String, String> = entry.address to entry.model

/** Grüner Haken oder rotes Kreuz nach „Testen“; [worked] null = nicht getestet. */
@Composable
private fun TestedMark(worked: Boolean?) {
    if (worked == null) return
    Icon(
        painterResource(if (worked) R.drawable.ic_check_circle else R.drawable.ic_error),
        stringResource(if (worked) R.string.tested_ok else R.string.tested_failed),
        tint = if (worked) colorResource(R.color.tested_ok) else MaterialTheme.colorScheme.error,
    )
}

/** Prüft den Zugang, merkt das Ergebnis und gibt den Text dazu; ohne Schlüssel gilt es als nicht getestet. */
private fun tested(app: VoiceApp, entry: ProviderEntry.Remote, key: String?): Int {
    val base = requireNotNull(baseOf(entry.address)) { "address" }
    if (key == null) return R.string.fault_key_needed
    val failure: Failure? = try {
        app.client.checkAccess(Provider(entry.name, base, entry.model, key), VoiceRules.testLimits)
        null
    } catch (e: SpeechException) {
        e.failure
    }
    app.tested[testedKey(entry)] = failure == null
    return failure?.let(::textOf) ?: R.string.test_ok
}

private fun textOf(context: Context, fault: EntryFault): String = when (fault) {
    EntryFault.NAME -> context.getString(R.string.fault_name, VoiceRules.MAX_NAME)
    EntryFault.ADDRESS -> context.getString(R.string.fault_address)
    EntryFault.MODEL -> context.getString(R.string.fault_model, VoiceRules.MAX_NAME)
    EntryFault.KEY -> context.getString(R.string.fault_key)
    EntryFault.KEY_HOST -> context.getString(R.string.fault_key_host)
}
