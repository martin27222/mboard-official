// WHAT: Seite "Entscheidungs-Protokoll": letzte übernommene Wörter mit Entscheidung, Grund und Gewichten; Eintrag, Auswahl oder alles kopieren, leeren.
// WHY: Text aus DecisionLogText: Liste und Zwischenablage zeigen exakt dasselbe.
package io.github.martin27222.mboard.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import helium314.keyboard.latin.R
import helium314.keyboard.settings.SearchScreen
import io.github.martin27222.mboard.core.DecisionLogText
import io.github.martin27222.mboard.core.LogItem
import io.github.martin27222.mboard.core.MBoardCore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun timeText(timeMs: Long): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(timeMs))

// WHY Konstante statt ClipDescription.EXTRA_IS_SENSITIVE: Feld erst ab API 33, Schlüssel wirkt aber schon vorher (HeliBoard liest ihn ab API 24).
private const val EXTRA_IS_SENSITIVE: String = "android.content.extra.IS_SENSITIVE"

/** Legt [text] als sensibel markiert in die Zwischenablage.  WHY sensibel: Protokoll enthält Getipptes → Android 13+ zeigt keine Vorschau, Zwischenablage-Verlauf maskiert es. */
private fun copyToClipboard(context: Context, text: String, toast: String) {
    val clipboard: ClipboardManager = ContextCompat.getSystemService(context, ClipboardManager::class.java)
        ?: error("ClipboardManager not available")
    val clip: ClipData = ClipData.newPlainText("MBoard decision log", text)
    // WHY ab N: ClipDescription.setExtras gibt es erst ab API 24
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        clip.description.extras = PersistableBundle().apply { putBoolean(EXTRA_IS_SENSITIVE, true) }
    }
    clipboard.setPrimaryClip(clip)
    Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
}

/** Gerade angezeigte Einträge (nach Suche).  WHY kein Compose-Zustand: nur „Alle auswählen“ liest ihn, er löst keine Neuzeichnung aus. */
private class Shown(var items: List<LogItem> = emptyList())

@Composable
fun DecisionLogScreen(onClickBack: () -> Unit) {
    val context: Context = LocalContext.current
    val core: MBoardCore? = rememberLoadedCore()
    var version by remember { mutableIntStateOf(0) }
    val entries: List<LogItem> = remember(core, version) { core?.decisionLog?.snapshot() ?: emptyList() }
    // WHY null = keine Auswahl: ein Wert sagt, ob ausgewählt wird und was (Single Source of Truth)
    var selection: Set<LogItem>? by remember(entries) { mutableStateOf<Set<LogItem>?>(null) }
    val shown: Shown = remember { Shown() }
    val copiedAll: String = stringResource(R.string.mboard_decision_log_copied)
    val copiedEntry: String = stringResource(R.string.mboard_decision_log_entry_copied)
    val menu: List<Pair<String, () -> Unit>> = listOf(
        Pair(stringResource(R.string.mboard_decision_log_copy)) {
            copyToClipboard(context, DecisionLogText.all(entries, ::timeText), copiedAll)
        },
        Pair(stringResource(R.string.mboard_decision_log_clear)) {
            core?.decisionLog?.clear()
            version++
        },
    )
    val emptyText: String = stringResource(R.string.mboard_decision_log_empty)
    // WHY nur bei leerer Liste: SearchScreen zeigt content statt der Liste, solange nicht gesucht wird
    val emptyContent: (@Composable ColumnScope.() -> Unit)? =
        if (entries.isEmpty()) { { Text(emptyText, Modifier.padding(16.dp)) } } else null
    SearchScreen(
        // WHY hier statt eigenem BackHandler: der von SearchScreen liegt in einer Subcomposition und gewinnt immer (Gegenprüfung 2026-12-31);
        //     so beendet Zurück (Geste und Pfeil) erst die Auswahl, eine offene Suche schließt SearchScreen vorher selbst
        onClickBack = { if (selection != null) selection = null else onClickBack() },
        title = {
            val chosen: Set<LogItem>? = selection
            if (chosen != null) Text(stringResource(R.string.mboard_decision_log_selected, chosen.size))
            else Column {
                Text(stringResource(R.string.mboard_decision_log))
                Text(stringResource(R.string.mboard_decision_log_hint), style = MaterialTheme.typography.bodySmall)
            }
        },
        filteredItems = { term ->
            entries.filter { it.typed.contains(term, true) || it.committed.contains(term, true) }.also { shown.items = it }
        },
        itemContent = { entry ->
            val chosen: Set<LogItem>? = selection
            EntryRow(
                entry = entry,
                isSelected = chosen?.contains(entry) == true,
                onClick = { if (chosen != null) selection = if (entry in chosen) chosen - entry else chosen + entry },
                onLongClick = { copyToClipboard(context, DecisionLogText.entryText(entry, timeText(entry.timeMs)), copiedEntry) },
            )
        },
        menu = menu,
        content = emptyContent,
        mboardActions = {
            SelectionActions(
                selection = selection,
                onSelection = { selection = it },
                // WHY filtern: nach „Clear“ ohne Suche ruft SearchScreen filteredItems nicht mehr auf, shown hielte gelöschte Einträge
                shown = { shown.items.filter { it in entries } },
                onCopy = { chosen ->
                    // WHY Reihenfolge der Liste: Auswahl-Reihenfolge wäre beim Lesen verwirrend
                    val ordered: List<LogItem> = entries.filter { it in chosen }
                    copyToClipboard(context, DecisionLogText.all(ordered, ::timeText),
                        context.getString(R.string.mboard_decision_log_selection_copied, ordered.size))
                    selection = null
                },
            )
        },
    )
}

/** Knöpfe oben: ohne Auswahl „Auswählen“; mit Auswahl „Alle angezeigten“, „Kopieren“ (ab 1 Eintrag) und „Beenden“. */
@Composable
private fun SelectionActions(
    selection: Set<LogItem>?,
    onSelection: (Set<LogItem>?) -> Unit,
    shown: () -> List<LogItem>,
    onCopy: (Set<LogItem>) -> Unit,
) {
    if (selection == null) {
        ActionIcon(R.drawable.ic_select, R.string.mboard_decision_log_select) { onSelection(emptySet()) }
        return
    }
    ActionIcon(R.drawable.ic_select_all, R.string.mboard_decision_log_select_all) { onSelection(selection + shown()) }
    if (selection.isNotEmpty()) ActionIcon(R.drawable.sym_keyboard_copy, R.string.mboard_decision_log_copy_selected) { onCopy(selection) }
    ActionIcon(R.drawable.ic_close, R.string.mboard_decision_log_selection_end) { onSelection(null) }
}

@Composable
private fun ActionIcon(iconId: Int, labelId: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(painterResource(iconId), stringResource(labelId)) }
}

/** Ein Eintrag: Titel und Details; ausgewählt mit neutralem Rahmen (UX_HARD C3).  Lang drücken kopiert ihn immer (Vorgabe Nutzer). */
@Composable
private fun EntryRow(entry: LogItem, isSelected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val frame: Modifier = if (isSelected) Modifier.border(2.dp, MaterialTheme.colorScheme.outline) else Modifier
    Column(
        Modifier.fillMaxWidth()
            .then(frame)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 6.dp, horizontal = 16.dp)
    ) {
        Text(DecisionLogText.title(entry, timeText(entry.timeMs)), style = MaterialTheme.typography.bodyLarge)
        Text(
            DecisionLogText.details(entry).joinToString("\n"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
