// WHAT: Gemeinsame Bausteine der Seiten: Farben, Rahmen mit Zurück, Zeile, Laden von Listen, Liste zum Ziehen.
// WHY: Anbieter und Prompts verhalten sich gleich; ein Baustein hält beide im Gleichschritt.
package io.github.martin27222.mboard.voice

import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.martin27222.mboard.voice.core.ListFormException
import io.github.martin27222.mboard.voice.core.Ranked
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

val pagePadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)

/** Farben des Systems wie in der Tastatur-App. */
@Composable
fun VoiceTheme(content: @Composable () -> Unit) {
    val dark: Boolean = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors, content = content)
}

/** Seite mit Titel; [onBack] null = oberste Seite. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageFrame(title: String, onBack: (() -> Unit)?, content: @Composable (Modifier) -> Unit) {
    BackHandler(enabled = onBack != null) { onBack?.invoke() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back)) }
                    }
                },
            )
        },
    ) { inner -> content(Modifier.fillMaxSize().padding(inner).imePadding()) }
}

@Composable
fun PageRow(title: String, hint: String?, modifier: Modifier = Modifier, end: @Composable () -> Unit = {}, onClick: () -> Unit) {
    Row(
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(pagePadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (hint != null) HintText(hint, maxLines = 2)
        }
        end()
    }
}

@Composable
fun HintText(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) = Text(
    text, modifier, MaterialTheme.colorScheme.onSurfaceVariant,
    style = MaterialTheme.typography.bodyMedium, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
)

sealed interface Loaded<out T> {
    data object Loading : Loaded<Nothing>
    data class Ready<T>(val value: T) : Loaded<T>

    /** Die Datei hat eine andere Form: nur die Vorgabe hilft. */
    data object Unreadable : Loaded<Nothing>

    /** Lesen scheiterte, vielleicht nur vorübergehend.  WHY eigener Fall: „Vorgabe laden“ löschte hier gute Listen und Schlüssel. */
    data object Failed : Loaded<Nothing>
}

/** Liest im Hintergrund, erneut bei jedem neuen [version]. */
@Composable
fun <T> rememberLoaded(version: Any, read: () -> T): State<Loaded<T>> = produceState<Loaded<T>>(Loaded.Loading, version) {
    value = withContext(Dispatchers.IO) { loadedOf(read) }
}

internal fun <T> loadedOf(read: () -> T): Loaded<T> = try {
    Loaded.Ready(read())
} catch (_: ListFormException) {
    Loaded.Unreadable
} catch (_: IOException) {
    Loaded.Failed
}

/** Eine Liste und der Weg, sie zu ändern; [failures] zählt gescheiterte Änderungen. */
class KeptList<T>(val loaded: Loaded<T>, val failures: Int, val change: (() -> Unit) -> Unit)

/**
 * Liest mit [read], nach jeder Änderung erneut, ebenso bei neuem [outside] (Änderung von außerhalb der Seite).  Eine gescheiterte Änderung wird gemeldet.
 * WHY: voller Speicher beendete sonst die App.
 */
@Composable
fun <T> rememberKeptList(outside: Int = 0, read: () -> T): KeptList<T> {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var version: Int by remember { mutableIntStateOf(0) }
    var failures: Int by remember { mutableIntStateOf(0) }
    val loaded: Loaded<T> by rememberLoaded(version to outside, read)
    return KeptList(loaded, failures) { change ->
        scope.launch {
            val failure: Exception? = withContext(Dispatchers.IO) { failureOf(change) }
            version++
            if (failure != null) {
                failures++
                Toast.makeText(context, context.getString(R.string.not_changed, failure.javaClass.simpleName), Toast.LENGTH_LONG).show()
            }
        }
    }
}

private fun failureOf(change: () -> Unit): Exception? = try {
    change()
    null
} catch (e: Exception) {
    e
}

/** WHY fragen statt still ersetzen: eigene Einträge gingen unbemerkt verloren. */
@Composable
fun UnreadableList(modifier: Modifier, onLoadPreset: () -> Unit) = Column(modifier.padding(pagePadding), Arrangement.spacedBy(16.dp)) {
    Text(stringResource(R.string.list_unreadable))
    OutlinedButton(onClick = onLoadPreset) { Text(stringResource(R.string.load_preset)) }
}

/** Texte der Zeile eines Eintrags; [rank] 0 = oberster. */
class RowText(val title: String, val hint: String?)

/** Liste, deren Reihenfolge durch Ziehen am Griff (oder langes Drücken) geändert wird; [onOrder] bekommt alle Kennungen beim Loslassen; [more] unter „hinzufügen“. */
@Composable
fun <T : Ranked> RankedList(
    modifier: Modifier,
    entries: List<T>,
    hint: String,
    add: String,
    rowText: @Composable (rank: Int, entry: T) -> RowText,
    mark: @Composable (entry: T) -> Unit = {},
    more: @Composable () -> Unit = {},
    onOrder: (List<String>) -> Unit,
    onOpen: (T?) -> Unit,
) {
    var shown: List<T> by remember(entries) { mutableStateOf(entries) }
    val listState = rememberLazyListState()
    val dragState = rememberReorderableLazyListState(listState) { from, to ->
        val start: Int = shown.indexOfFirst { it.id == from.key }
        val end: Int = shown.indexOfFirst { it.id == to.key }
        if (start >= 0 && end >= 0) shown = shown.toMutableList().apply { add(end, removeAt(start)) }
    }
    val dropped: () -> Unit = { onOrder(shown.map { it.id }) }
    LazyColumn(modifier, listState) {
        item { HintText(hint, Modifier.padding(pagePadding)) }
        items(shown, key = { it.id }) { entry ->
            ReorderableItem(dragState, key = entry.id) {
                val text: RowText = rowText(shown.indexOf(entry), entry)
                PageRow(
                    title = text.title,
                    hint = text.hint,
                    modifier = Modifier.longPressDraggableHandle(onDragStopped = dropped),
                    end = {
                        mark(entry)
                        IconButton(onClick = {}, modifier = Modifier.draggableHandle(onDragStopped = dropped)) {
                            Icon(painterResource(R.drawable.ic_drag_indicator), stringResource(R.string.move))
                        }
                    },
                    onClick = { onOpen(entry) },
                )
            }
        }
        item {
            Column {
                OutlinedButton(onClick = { onOpen(null) }, modifier = Modifier.padding(pagePadding)) { Text(add) }
                more()
            }
        }
    }
}
