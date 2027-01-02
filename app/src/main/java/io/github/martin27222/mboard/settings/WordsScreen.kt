// WHAT: Seite "Gelernte Wörter" (Baustein B): Wörter mit aktuellem Score; einzeln oder alle löschen,
// Gelerntes der letzten Stunde / von heute zurücknehmen; Ansicht "nur vermutliche Tippfehler" (füllt sich nach und nach).
// WHY: Score wird beim Anzeigen berechnet: gespeichert ist (Score, Zeitpunkt); der aktuelle Wert ergibt sich aus der Halbwertszeit.
package io.github.martin27222.mboard.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.settings.SearchScreen
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import io.github.martin27222.mboard.MBoardBridge
import io.github.martin27222.mboard.core.CoreConfig
import io.github.martin27222.mboard.core.Decay
import io.github.martin27222.mboard.core.LanguageSource
import io.github.martin27222.mboard.core.LikelyTypo
import io.github.martin27222.mboard.core.MBoardCore
import io.github.martin27222.mboard.core.WordEntry
import io.github.martin27222.mboard.core.WordReview
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Ein gelerntes Wort mit Score zum Anzeigezeitpunkt; [typo]: Ergebnis der Durchsicht ([WordReview]), null in der Ansicht "alle". */
private data class ScoredWord(val word: String, val score: Double, val typo: LikelyTypo? = null)

/** WHY in Teilen: die Durchsicht rechnet je Wort eine Entscheidung (PC ≈ 15 ms); so füllt sich die Liste nach und nach und bricht beim Verlassen ab. */
private const val REVIEW_CHUNK: Int = 50

private fun scored(entry: WordEntry, nowMs: Long, config: CoreConfig, typo: LikelyTypo? = null): ScoredWord =
    ScoredWord(entry.word, Decay.scoreAt(entry, nowMs, config.halfLifeDays), typo)

/**
 * Liste der Seite, im Hintergrund gerechnet, an [show]: alle Wörter nach Score; mit [languages] nur vermutliche Tippfehler ([WordReview]),
 *     in Teilen, wahrscheinlichste zuerst.
 */
private suspend fun loadWords(core: MBoardCore, languages: LanguageSource?, show: (List<ScoredWord>) -> Unit) {
    val nowMs: Long = System.currentTimeMillis()
    val config: CoreConfig = core.config
    val all: List<WordEntry> = withContext(Dispatchers.Default) { core.words.snapshot() }
    if (languages == null) {
        show(withContext(Dispatchers.Default) { all.map { scored(it, nowMs, config) }.sortedByDescending { it.score } })
        return
    }
    var shown: List<ScoredWord> = emptyList()
    show(shown)
    all.chunked(REVIEW_CHUNK).forEach { chunk ->
        val before: List<ScoredWord> = shown
        shown = withContext(Dispatchers.Default) {
            (before + WordReview.likelyTypos(core, all, chunk, languages, nowMs).map { scored(it.entry, nowMs, config, it) }).sortedBy { it.typo?.typedShare }
        }
        show(shown)
    }
}

/** Zeitraum, dessen Gelerntes zurückgenommen wird; [sinceMs] liefert den Beginn zum Zeitpunkt des Bestätigens. */
private enum class UndoRange(val menuId: Int, val confirmId: Int, val sinceMs: (nowMs: Long) -> Long) {
    LAST_HOUR(R.string.mboard_words_undo_hour, R.string.mboard_words_undo_hour_confirm, { nowMs -> nowMs - 3_600_000L }),
    TODAY(R.string.mboard_words_undo_today, R.string.mboard_words_undo_today_confirm, { nowMs -> startOfDay(nowMs) }),
}

/** 0 Uhr des Tages von [nowMs] in der Zeitzone des Geräts. */
private fun startOfDay(nowMs: Long): Long = Calendar.getInstance().apply {
    timeInMillis = nowMs
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

@Composable
fun WordsScreen(onClickBack: () -> Unit) {
    val core: MBoardCore? = rememberLoadedCore()
    var version by remember { mutableIntStateOf(0) }
    var selected: ScoredWord? by remember { mutableStateOf(null) }
    var showDeleteAll by remember { mutableStateOf(false) }
    var undoRange: UndoRange? by remember { mutableStateOf(null) }
    var onlyTypos by remember { mutableStateOf(false) }
    // WHY einzeln gelöscht nur ausblenden: neu gerechnet begänne die Durchsicht (≈ 1 min bei 4.000 Wörtern) bei jedem Wort von vorn
    var deleted: Set<String> by remember(core, version, onlyTypos) { mutableStateOf(emptySet()) }
    val languages: LanguageSource? = remember(core) { MBoardBridge.reviewLanguages() }
    // einmal je Stand berechnet, nicht je Suchbuchstabe; im Hintergrund, vermutliche Tippfehler wahrscheinlichste zuerst
    val words: List<ScoredWord> by produceState(emptyList<ScoredWord>(), core, version, onlyTypos) {
        core?.let { loaded -> loadWords(loaded, languages.takeIf { onlyTypos }) { value = it } }
    }
    val undoItems: List<Pair<String, () -> Unit>> = UndoRange.entries.map { range ->
        Pair<String, () -> Unit>(stringResource(range.menuId)) { undoRange = range }
    }
    val deleteAllItem: Pair<String, () -> Unit> = Pair(stringResource(R.string.mboard_words_delete_all)) { showDeleteAll = true }
    // WHY nur mit Wörterbuch: ohne fehlt der Rechnung jede Häufigkeit, jedes seltene Wort wäre ein vermutlicher Tippfehler
    val typoItem: Pair<String, () -> Unit>? = if (languages == null) null else
        Pair(stringResource(if (onlyTypos) R.string.mboard_words_show_all else R.string.mboard_words_show_typos)) { onlyTypos = !onlyTypos }
    val menu: List<Pair<String, () -> Unit>> = listOfNotNull(typoItem) + undoItems + deleteAllItem
    SearchScreen(
        onClickBack = onClickBack,
        title = { Text(stringResource(R.string.mboard_words)) },
        filteredItems = { term -> words.filter { it.word !in deleted && it.word.contains(term, true) } },
        itemContent = { item ->
            Column(
                Modifier.fillMaxWidth().clickable { selected = item }.padding(vertical = 6.dp, horizontal = 16.dp)
            ) {
                Text(item.word, style = MaterialTheme.typography.bodyLarge)
                val typo: LikelyTypo? = item.typo
                Text(
                    if (typo == null) stringResource(R.string.mboard_word_score, formatNumber(item.score))
                    else stringResource(R.string.mboard_word_likely_typo, formatNumber(item.score), typo.meant, formatNumber(100 * typo.typedShare)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        menu = menu,
    )
    val current: ScoredWord? = selected
    if (current != null) {
        ConfirmationDialog(
            onDismissRequest = { selected = null },
            onConfirmed = {
                core?.removeWord(current.word)
                deleted = deleted + current.word
            },
            confirmButtonText = stringResource(R.string.delete),
            content = { Text(stringResource(R.string.mboard_word_delete, current.word)) },
        )
    }
    if (showDeleteAll) {
        ConfirmationDialog(
            onDismissRequest = { showDeleteAll = false },
            onConfirmed = {
                core?.clearWords()
                version++
            },
            confirmButtonText = stringResource(R.string.delete),
            content = { Text(stringResource(R.string.mboard_words_delete_all_confirm, core?.words?.size ?: 0, core?.pairs?.size ?: 0)) },
        )
    }
    val range: UndoRange? = undoRange
    if (range != null) {
        ConfirmationDialog(
            onDismissRequest = { undoRange = null },
            onConfirmed = {
                val nowMs: Long = System.currentTimeMillis()
                core?.undoLearningSince(range.sinceMs(nowMs), nowMs)
                version++
            },
            content = { Text(stringResource(range.confirmId)) },
        )
    }
}
