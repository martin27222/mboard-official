// WHAT: Seite zum Ändern eines Eintrags: Felder, Speichern, Entfernen; Zurück speichert Änderungen, bei einem neuen Eintrag verwirft es.
// WHY: ein Ablauf für Anbieter und Prompts; ein ungültiger Wert hält nur einmal auf, danach verlässt Zurück die Seite ohne Speichern.
package io.github.martin27222.mboard.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Was eine Formular-Seite tut.  [fault]: erste Meldung zu einem ungültigen Wert, null = gültig; [save] und [remove] laufen im Hintergrund. */
class FormActions(
    val isNew: Boolean,
    val changed: Boolean,
    val fault: () -> String?,
    val save: () -> Unit,
    val remove: (() -> Unit)?,
    val close: () -> Unit,
)

@Composable
fun FormPage(title: String, name: String, actions: FormActions, fields: @Composable ColumnScope.() -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message: String? by remember { mutableStateOf(null) }
    var busy: Boolean by remember { mutableStateOf(false) }
    var asking: Boolean by remember { mutableStateOf(false) }

    fun run(step: () -> Unit) {
        busy = true // WHY: zweimal Tippen legte sonst zwei Einträge an
        scope.launch {
            try {
                withContext(Dispatchers.IO) { step() }
                actions.close()
            } catch (e: Exception) {
                message = context.getString(R.string.not_saved, e.javaClass.simpleName)
                busy = false
            }
        }
    }

    fun save() {
        message = actions.fault()
        if (message == null) run(actions.save)
    }

    fun leave() = when {
        busy -> Unit
        actions.isNew || !actions.changed || message != null -> actions.close()
        else -> save()
    }

    PageFrame(title, onBack = ::leave) { modifier ->
        Column(modifier.verticalScroll(rememberScrollState()).padding(pagePadding), Arrangement.spacedBy(12.dp)) {
            fields()
            message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = ::save, enabled = actions.changed && !busy) { Text(stringResource(R.string.save)) }
                if (actions.isNew) TextButton(onClick = actions.close, enabled = !busy) { Text(stringResource(R.string.cancel)) }
                if (actions.remove != null) TextButton(onClick = { asking = true }, enabled = !busy) { Text(stringResource(R.string.remove)) }
            }
        }
    }
    if (asking && actions.remove != null) {
        AlertDialog(
            onDismissRequest = { asking = false },
            text = { Text(stringResource(R.string.remove_question, name)) },
            confirmButton = { TextButton(onClick = { asking = false; run(actions.remove) }) { Text(stringResource(R.string.remove)) } },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
fun FormField(
    label: Int,
    value: String,
    onChange: (String) -> Unit,
    hint: String? = null,
    lines: Int = 1,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    shown: VisualTransformation = VisualTransformation.None,
) = OutlinedTextField(
    value = value,
    onValueChange = onChange,
    label = { Text(stringResource(label)) },
    supportingText = hint?.let { { Text(it) } },
    singleLine = lines == 1,
    minLines = lines,
    keyboardOptions = keyboard,
    visualTransformation = shown,
    modifier = Modifier.fillMaxWidth(),
)
