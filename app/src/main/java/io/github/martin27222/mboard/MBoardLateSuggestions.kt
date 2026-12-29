// WHAT: Hält die neueste Vorschlags-Rechnung, auf die die Tastatur nicht (mehr) wartet: zeigt ihr Ergebnis, sobald es fertig ist, oder übergibt sie
//     beim Übernehmen des Worts an die nachträgliche Korrektur.
// WHY: das Original wartet je Tastendruck bis 200 ms (Constants.GET_SUGGESTED_WORDS_TIMEOUT) und wirft ein späteres Ergebnis weg; in der Zeit
//     reagiert die Tastatur nicht (Gerät 2026-12-25: 549 ms für eine Taste in „fernsehenefenrbedienung“).  Beim Tippen wartet sie deshalb nicht mehr.
package io.github.martin27222.mboard

import android.os.Handler
import android.os.Looper
import helium314.keyboard.latin.WordComposer
import helium314.keyboard.latin.suggestions.SuggestedWords
import helium314.keyboard.latin.utils.AsyncResultHolder
import java.util.function.Consumer

/** WHY ohne Sperre: alle Aufrufe außer [onComputed] kommen vom UI-Thread; [AsyncResultHolder] selbst ist threadsicher. */
object MBoardLateSuggestions {
    /** [show]: zeigt das Ergebnis in der Vorschlagsleiste (InputLogic), [requestId]: [MBoardSuggestQueue.lastId] der Anfrage. */
    class Open(val typedWord: String, val holder: AsyncResultHolder<SuggestedWords>, val requestId: Long, val show: Consumer<SuggestedWords>)

    private var open: Open? = null
    private val main: Handler = Handler(Looper.getMainLooper())

    /**
     * InputLogic.performUpdateSuggestionStripSync, nach dem Warten: [result] null = noch nicht fertig, die Rechnung für [typedWord] läuft weiter
     *     und wird gezeigt, sobald sie fertig ist ([onComputed]).
     */
    @JvmStatic
    fun onWaited(typedWord: String, holder: AsyncResultHolder<SuggestedWords>, result: SuggestedWords?, show: Consumer<SuggestedWords>) {
        open = if (result == null) Open(typedWord, holder, MBoardSuggestQueue.lastId(), show) else null
    }

    /** Hintergrund-Thread, nach `holder.set`: Ergebnis auf dem UI-Thread zeigen oder der nachträglichen Korrektur geben. */
    @JvmStatic
    fun onComputed(holder: AsyncResultHolder<SuggestedWords>) {
        main.post { onReady(holder) }
    }

    private fun onReady(holder: AsyncResultHolder<SuggestedWords>) {
        MBoardLateCorrection.onReady(holder)
        // WHY nur die neueste: eine ältere Rechnung gehört zu einem Wortanfang, den die Leiste nicht mehr zeigen soll
        val ready: Open = open?.takeIf { it.holder === holder } ?: return
        open = null
        holder.get(null, 0L)?.takeIf { belongsTo(it, ready.typedWord) }?.let { ready.show.accept(it) }
    }

    /**
     * Rechnung [result] gilt für [typedWord].  WHY als Sicherheitsnetz: die Anfrage rechnet mit einer Kopie des Worts von ihrem Absenden
     *     (InputLogic); stimmt das Getippte trotzdem nicht, gehört das Ergebnis zu einem anderen Wort und darf nichts zeigen oder ersetzen.
     *     Leeres Ergebnis (ohne getipptes Wort, z.B. Emoji-Ansicht) gehört zu jedem Wort: es zeigt nichts und ersetzt nichts.
     */
    fun belongsTo(result: SuggestedWords, typedWord: String): Boolean = result.typedWordInfo?.let { it.word == typedWord } ?: result.isEmpty()

    /** WHY auch bei wieder aufgenommenem Wort: MBoard korrigiert es wie jedes andere (MBoardBridge.decideAutoCorrection). */
    private fun matches(late: Open, composer: WordComposer): Boolean = late.typedWord == composer.typedWord

    /**
     * InputLogic.commitCurrentAutoCorrection: Ergebnis der offenen Rechnung für genau das Wort in [composer], sonst null.  Wartet höchstens
     *     [timeoutMs]; ist sie dann nicht fertig, bleibt sie offen ([pendingFor], nachträgliche Korrektur).
     */
    @JvmStatic
    fun take(composer: WordComposer, timeoutMs: Int): SuggestedWords? {
        val late: Open = open?.takeIf { matches(it, composer) } ?: run {
            open = null
            return null
        }
        val result: SuggestedWords = late.holder.get(null, timeoutMs.toLong()) ?: return null
        open = null
        return result.takeIf { belongsTo(it, late.typedWord) }
    }

    /**
     * Offene Rechnung für das Wort in [composer] (MBoardBridge.onWordCommitted), sonst null; danach ist keine mehr offen.
     * WHY auch eine eben fertig gewordene: ihr Ergebnis kommt über [onComputed] noch an und korrigiert dann nachträglich.
     */
    fun pendingFor(composer: WordComposer): Open? {
        val pending: Open? = open?.takeIf { matches(it, composer) }
        open = null
        return pending
    }

    /** Feldwechsel: die Rechnung gehört zum alten Feld. */
    fun clear() {
        open = null
    }
}
