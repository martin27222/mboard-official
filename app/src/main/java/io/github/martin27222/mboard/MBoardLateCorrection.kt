// WHAT: Nachträgliche Korrektur: ein Wort, dessen Rechnung beim Übernehmen nicht fertig war, steht erst wie getippt im Text und wird ersetzt,
//     sobald die Rechnung fertig ist, solange seitdem nur weitergetippt wurde.  Gelernt wird das Wort erst dann, mit dem endgültigen Text.
// WHY: die Tastatur soll nie auf die Rechnung warten (Vorgabe Nutzer 2026-12-25);
//     vorher blieb das Getippte nach 200 ms Warten unkorrigiert stehen (Gerät: 549 ms für eine Taste in „fernsehenefenrbedienung“).
package io.github.martin27222.mboard

import helium314.keyboard.latin.DictionaryFacilitator
import helium314.keyboard.latin.LastComposedWord
import helium314.keyboard.latin.NgramContext
import helium314.keyboard.latin.RichInputConnection
import helium314.keyboard.latin.WordComposer
import helium314.keyboard.latin.suggestions.SuggestedWordInfo
import helium314.keyboard.latin.suggestions.SuggestedWords
import helium314.keyboard.latin.utils.AsyncResultHolder
import io.github.martin27222.mboard.core.LateCorrection
import java.util.concurrent.TimeUnit

/** WHY ohne Sperre: alle Aufrufe kommen vom UI-Thread ([MBoardLateSuggestions.onComputed] wechselt dorthin). */
object MBoardLateCorrection {
    /**
     * Übernommenes Wort [typed], dahinter [separator]; es endete beim Übernehmen an [typedEnd].  [learn]: lernt mit dem endgültigen Text,
     *     genau einmal.  [lastComposed]: Übernahme des Originals (fürs Zurücknehmen), kommt kurz nach [begin] ([onCommitFinished]).
     */
    class Pending(
        val typed: String,
        val separator: String,
        val typedEnd: Int,
        val holder: AsyncResultHolder<SuggestedWords>,
        val requestId: Long,
        val ngramContext: NgramContext,
        val facilitator: DictionaryFacilitator,
        val learn: (String) -> Unit,
    ) {
        var lastComposed: LastComposedWord? = null
    }

    private var pending: Pending? = null

    /** MBoardBridge.onWordCommitted: [next] steht wie getippt im Text, seine Rechnung läuft noch. */
    fun begin(next: Pending) {
        settle()
        pending = next
        MBoardSuggestQueue.keep(next.requestId)
    }

    /** MBoardBridge.onCommitFinished: Übernahme des Originals zum offenen Wort. */
    fun onCommitFinished(lastComposedWord: LastComposedWord) {
        pending?.takeIf { it.lastComposed == null && it.typed == lastComposedWord.mTypedWord }?.lastComposed = lastComposedWord
    }

    /**
     * Nächstes Wort übernommen oder Feld gewechselt: das offene Wort bleibt wie getippt und lernt so.
     * WHY dann nicht mehr ersetzen: eine Änderung zwei Wörter zurück wäre überraschend (Vorgabe Nutzer 2026-12-25).
     */
    fun settle() {
        val open: Pending = finish() ?: return
        open.learn(open.typed)
    }

    /** MBoardLateSuggestions, UI-Thread: Rechnung [holder] ist fertig. */
    fun onReady(holder: AsyncResultHolder<SuggestedWords>) {
        if (pending?.holder !== holder) return
        val open: Pending = finish() ?: return
        val corrected: String? = holder.get(null, 0L)?.let { correctionOf(it, open.typed) }
        open.learn(if (corrected != null && replace(open, corrected)) corrected else open.typed)
    }

    private fun finish(): Pending? {
        val open: Pending = pending ?: return null
        pending = null
        MBoardSuggestQueue.release(open.requestId)
        return open
    }

    /**
     * Wort, zu dem das Original jetzt korrigieren würde (InputLogic.setSuggestedWords), sonst null.
     * WHY ohne Ersetzen über mehrere Wörter ("Leertaste statt Buchstabe", Ersatztext des Originals): sie ändern Text vor dem Wort.
     */
    private fun correctionOf(result: SuggestedWords, typed: String): String? {
        if (!MBoardLateSuggestions.belongsTo(result, typed)) return null
        if (!result.willAutoCorrect || result.size <= SuggestedWords.INDEX_OF_AUTO_CORRECTION) return null
        val info: SuggestedWordInfo = result.getInfo(SuggestedWords.INDEX_OF_AUTO_CORRECTION)
        if (MBoardJoinedWord.isJoined(info) || info.wordToReplace != null) return null
        return info.word.takeIf { it != typed }
    }

    /**
     * Ersetzt [open] durch [corrected], wenn seitdem nur weitergetippt wurde ([LateCorrection.fits]); das Wort im Aufbau bleibt im Aufbau.
     * Danach wie eine Autokorrektur: das Original vergisst das Getippte im Verlauf, die Löschtaste holt es zurück ([MBoardBridge.rememberCommit]).
     * WHY Löschen bis zum Cursor statt Ersetzen mitten im Text: so ändert sich der Text nur am Cursor wie beim Zurücknehmen des Originals,
     *     die Cursor-Meldungen des Felds stimmen mit den erwarteten überein (sonst setzt das Original das Wort im Aufbau zurück).
     */
    private fun replace(open: Pending, corrected: String): Boolean {
        val connection: RichInputConnection = MBoardBridge.connection() ?: return false
        val composer: WordComposer = MBoardBridge.wordComposer() ?: return false
        val composing: String = if (composer.isComposingWord) composer.typedWord else ""
        // WHY isConnected: das Ergebnis kann nach dem Schließen des Felds ankommen
        if (!connection.isConnected || composer.isBatchMode || composer.isResumed || !connection.isCursorPositionKnown) return false
        val before: CharSequence? = connection.getTextBeforeCursor(open.typed.length + open.separator.length + composing.length + 1, 0)
        if (!LateCorrection.fits(before, connection.expectedSelectionEnd, connection.hasSelection(), open.typed, open.separator, open.typedEnd, composing)) {
            return false
        }
        connection.beginBatchEdit()
        if (composing.isNotEmpty()) connection.finishComposingText()
        connection.deleteTextBeforeCursor(open.typed.length + open.separator.length + composing.length)
        connection.commitText(corrected + open.separator, 1)
        if (composing.isNotEmpty()) connection.setComposingText(composing, 1)
        connection.endBatchEdit()
        val seconds: Long = TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis())
        open.facilitator.unlearnFromUserHistory(open.typed, open.ngramContext, seconds, DictionaryFacilitator.UnlearnEvent.REVERT)
        open.lastComposed?.let { last ->
            val revertible = LastComposedWord(
                last.mEvents, last.mInputPointers, last.mTypedWord, corrected, last.mSeparatorString, last.mNgramContext, last.mCapitalizedMode,
            )
            MBoardBridge.rememberCommit(revertible, open.typedEnd - open.typed.length + corrected.length)
        }
        return true
    }
}
