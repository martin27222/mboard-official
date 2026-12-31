// WHAT: Seiten der Prompts: Liste (Reihenfolge = Knöpfe „Style:“ der Tastatur) und ein Prompt mit Name und Text.
// WHY: Ziehen bestimmt die Reihenfolge der Knöpfe ohne eigene Einstellung; ohne Stil sendet die Tastatur Rohtext.
package io.github.martin27222.mboard.voice

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.martin27222.mboard.voice.core.Prompt
import io.github.martin27222.mboard.voice.core.PromptFault
import io.github.martin27222.mboard.voice.core.VoiceRules
import io.github.martin27222.mboard.voice.core.freshId
import io.github.martin27222.mboard.voice.core.promptFault

private const val TEXT_LINES = 6

@Composable
fun PromptsPage(app: VoiceApp, onBack: () -> Unit, onOpen: (prompt: Prompt?, removable: Boolean) -> Unit) {
    val list: KeptList<List<Prompt>> = rememberKeptList { app.store.prompts() }
    PageFrame(stringResource(R.string.home_prompts), onBack) { modifier ->
        when (val now = list.loaded) {
            Loaded.Loading -> Unit
            Loaded.Unreadable -> UnreadableList(modifier) { list.change { app.store.resetPrompts() } }
            Loaded.Failed -> HintText(stringResource(R.string.list_failed), modifier.padding(pagePadding))
            // WHY key: nach einer gescheiterten Änderung zeigt die Liste wieder, was gespeichert ist
            is Loaded.Ready -> key(list.failures) {
                RankedList(
                    modifier = modifier,
                    entries = now.value,
                    hint = stringResource(R.string.prompts_hint),
                    add = stringResource(R.string.add_prompt),
                    rowText = { _, prompt ->
                        RowText(prompt.name, prompt.text.ifBlank { stringResource(R.string.prompt_literal) }.lineSequence().first())
                    },
                    onOrder = { ids -> list.change { app.store.orderPrompts(ids) } },
                    onOpen = { prompt -> onOpen(prompt, now.value.size > 1) },
                )
            }
        }
    }
}

/** [kept] null: neuer Prompt.  [removable] falsch: der letzte bleibt. */
@Composable
fun PromptPage(app: VoiceApp, kept: Prompt?, removable: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    val before: Prompt = remember { kept ?: Prompt(freshId(), "", "") }
    var name: String by remember { mutableStateOf(before.name) }
    var text: String by remember { mutableStateOf(before.text) }
    val prompt = Prompt(before.id, name.trim(), text.trim())
    val actions = FormActions(
        isNew = kept == null,
        changed = prompt != before,
        fault = {
            when (promptFault(prompt)) {
                PromptFault.NAME -> context.getString(R.string.fault_name, VoiceRules.MAX_PROMPT_NAME)
                PromptFault.TEXT -> context.getString(R.string.fault_text, VoiceRules.MAX_PROMPT_TEXT)
                null -> null
            }
        },
        save = { app.store.savePrompt(prompt) },
        remove = if (kept != null && removable) ({ app.store.removePrompt(kept.id) }) else null,
        close = close,
    )
    FormPage(if (kept == null) stringResource(R.string.new_prompt) else before.name, before.name, actions) {
        FormField(R.string.field_name, name, { name = it })
        FormField(R.string.field_text, text, { text = it }, stringResource(R.string.field_text_hint), lines = TEXT_LINES)
    }
}
