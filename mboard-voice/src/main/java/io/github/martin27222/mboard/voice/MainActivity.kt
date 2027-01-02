// WHAT: Die einzige Seite des Systems für diese App: Übersicht mit Stand der Einrichtung, dazu der Weg zu Anbietern, Prompts, lokalen Modellen, Lizenzen.
// WHY: eigener kleiner Seiten-Stapel statt Navigations-Bibliothek: acht Seiten, keine Adressen von außen.
package io.github.martin27222.mboard.voice

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.martin27222.mboard.voice.core.LocalModel
import io.github.martin27222.mboard.voice.core.Prompt
import io.github.martin27222.mboard.voice.core.ProviderEntry
import io.github.martin27222.mboard.voice.core.ProviderStep
import io.github.martin27222.mboard.voice.core.firstUsable
import io.github.martin27222.mboard.voice.core.statesOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface Page {
    data object Home : Page
    data class Providers(val step: ProviderStep) : Page
    class OneProvider(val step: ProviderStep, val entry: ProviderEntry.Remote?, val keyed: Boolean) : Page
    class OneLocal(val step: ProviderStep, val entry: ProviderEntry.Local, val known: Boolean) : Page
    data object Models : Page
    data object AddModel : Page
    data object Prompts : Page
    class OnePrompt(val prompt: Prompt?, val removable: Boolean) : Page
    data object Licences : Page
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { VoiceTheme { Pages(application as VoiceApp) } }
    }
}

@Composable
private fun Pages(app: VoiceApp) {
    val stack = remember { mutableStateListOf<Page>(Page.Home) }
    val back: () -> Unit = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    when (val page = stack.last()) {
        Page.Home -> HomePage(app) { stack += it }
        is Page.Providers -> ProvidersPage(app, page.step, back) { stack += pageOf(page.step, it) }
        is Page.OneProvider -> ProviderPage(app, page.step, page.entry, page.keyed, back)
        is Page.OneLocal -> LocalEntryPage(app, page.step, page.entry, page.known, back) { stack += Page.Models }
        Page.Models -> ModelsPage(app, back) { stack += Page.AddModel }
        Page.AddModel -> AddModelPage(app, back)
        Page.Prompts -> PromptsPage(app, back) { prompt, removable -> stack += Page.OnePrompt(prompt, removable) }
        is Page.OnePrompt -> PromptPage(app, page.prompt, page.removable, back)
        Page.Licences -> LicencesPage(back)
    }
}

private fun pageOf(step: ProviderStep, row: ProviderRow?): Page = when (val entry = row?.entry) {
    null -> Page.OneProvider(step, null, keyed = false)
    is ProviderEntry.Remote -> Page.OneProvider(step, entry, keyed = row.ready)
    is ProviderEntry.Local -> Page.OneLocal(step, entry, row.known)
}

/** Zeile der Übersicht mit dem Stand dahinter, z.B. Name des ersten nutzbaren Anbieters oder was fehlt. */
private class Status(val title: Int, val page: Page, val hint: String?)

/**
 * Ohne Modell für „Speech to text“ steht der Weg dorthin oben.  WHY: lokal ist der einfachste Weg, ohne Schlüssel und ohne Netz beim Diktat (Nutzer 2026-12-31).
 * Blockiert (liest Dateien).
 */
private fun statusOf(app: VoiceApp): List<Status> {
    val ready: List<LocalModel> = app.local.usable().filter { app.local.isUsable(it) }
    val steps: List<Status> = ProviderStep.entries.map { stepStatus(app, it) } + Status(R.string.home_prompts, Page.Prompts, app.store.prompts().joinToString(" · ") { it.name })
    return if (ready.none { it.step == ProviderStep.SPEECH }) listOf(Status(R.string.home_get_model, Page.Models, app.getString(R.string.home_get_model_hint))) + steps
    else steps + Status(R.string.home_models, Page.Models, ready.joinToString(" · ") { it.title })
}

/** z.B. „Ready · Parakeet“, sonst was den Einträgen fehlt (wie in der Leiste der Tastatur). */
private fun stepStatus(app: VoiceApp, step: ProviderStep): Status {
    val first: String? = app.store.firstUsable(step, app.local)?.name
    val hint: String = first?.let { app.getString(R.string.home_ready, it) }
        ?: gapsOf(app, app.store.statesOf(step, app.local)) ?: app.getString(R.string.home_missing_provider)
    return Status(titleOf(step), Page.Providers(step), hint)
}

// Liste nicht gelesen: ohne Stand; die Seite dahinter sagt, was hilft
private val plainRows: List<Status> = ProviderStep.entries.map { Status(titleOf(it), Page.Providers(it), null) } +
    Status(R.string.home_prompts, Page.Prompts, null) + Status(R.string.home_models, Page.Models, null)

@Composable
private fun HomePage(app: VoiceApp, open: (Page) -> Unit) {
    val loaded: Loaded<List<Status>> by rememberLoaded(app.loads.completed) { statusOf(app) }
    PageFrame(stringResource(R.string.app_name), onBack = null) { modifier ->
        Column(modifier.verticalScroll(rememberScrollState())) {
            HintText(stringResource(R.string.home_intro), Modifier.padding(pagePadding))
            val rows: List<Status> = when (val now = loaded) {
                Loaded.Loading -> emptyList()
                Loaded.Unreadable, Loaded.Failed -> plainRows
                is Loaded.Ready -> now.value
            }
            rows.forEach { row -> PageRow(stringResource(row.title), row.hint) { open(row.page) } }
            HorizontalDivider()
            HintText(stringResource(R.string.home_privacy), Modifier.padding(pagePadding))
            PageRow(stringResource(R.string.home_licences), null) { open(Page.Licences) }
        }
    }
}

@Composable
private fun LicencesPage(onBack: () -> Unit) {
    val resources = LocalContext.current.resources
    val lines: List<String> by produceState(emptyList()) {
        value = withContext(Dispatchers.IO) {
            listOf(R.raw.apache_2_0, R.raw.mit_onnxruntime).flatMap { raw -> resources.openRawResource(raw).bufferedReader().use { it.readLines() } + "" }
        }
    }
    PageFrame(stringResource(R.string.home_licences), onBack) { modifier ->
        LazyColumn(modifier.padding(pagePadding)) {
            item { Text(stringResource(R.string.licences_text)) }
            items(lines) { HintText(it) }
        }
    }
}
