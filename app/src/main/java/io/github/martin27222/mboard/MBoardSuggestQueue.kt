// WHAT: Überspringt Vorschlags-Rechnungen beim Tippen, die vor ihrem Start schon von einer neueren überholt sind.
// WHY: der Hintergrund-Thread rechnet jede Anfrage nacheinander; dauert eine länger als der Abstand zweier Tasten, stauen sich veraltete
//     Wortanfänge, das Ergebnis fürs ganze Wort kam erst nach der Leertaste (Korrektur und Protokoll-Eintrag fehlten, Gerät 2026-12-24).
package io.github.martin27222.mboard

import java.util.concurrent.atomic.AtomicLong

object MBoardSuggestQueue {
    private val newest: AtomicLong = AtomicLong(0L)

    /** Anfrage, auf deren Ergebnis eine nachträgliche Korrektur wartet ([MBoardLateCorrection]); 0 = keine. */
    private val kept: AtomicLong = AtomicLong(0L)

    /**
     * InputLogic.performUpdateSuggestionStripSync: [request] läuft nur, wenn bis zu ihrem Start keine neuere Anfrage gestellt wurde oder eine
     *     nachträgliche Korrektur auf sie wartet ([keep]).
     * WHY sicher: auf eine überholte Anfrage wartet sonst niemand mehr.  [MBoardLateSuggestions] hält nur die neueste.
     */
    @JvmStatic
    fun newestOnly(request: Runnable): Runnable {
        val id: Long = newest.incrementAndGet()
        val state: MBoardBridge.RequestState = MBoardBridge.requestState()
        return Runnable {
            if (newest.get() != id && kept.get() != id) return@Runnable
            running.set(state)
            try {
                request.run()
            } finally {
                running.remove()
            }
        }
    }

    /** Stand beim Stellen der Anfrage, die dieser Thread gerade rechnet; null außerhalb einer Anfrage. */
    private val running: ThreadLocal<MBoardBridge.RequestState?> = ThreadLocal()

    /**
     * Stand beim Stellen der gerade gerechneten Anfrage (MBoardBridge.decideAutoCorrection); null außerhalb.
     * WHY: eine aufgehobene Rechnung ([keep]) läuft oft erst nach dem Übernehmen; Zeit und Text gehören dann schon zum nächsten Wort.
     */
    fun current(): MBoardBridge.RequestState? = running.get()

    /** Nummer der zuletzt gestellten Anfrage.  WHY gültig: Anfragen stellt nur der UI-Thread, direkt davor [newestOnly]. */
    fun lastId(): Long = newest.get()

    /**
     * Anfrage [id] läuft auch, wenn neuere gestellt werden.  WHY: das Wort ist schon übernommen, seine Korrektur kommt nach; ohne sie
     *     würde jeder Buchstabe des nächsten Worts sie überholen, gerade bei langsamer Rechnung (Gerät 2026-12-25, 549 ms je Taste).
     */
    fun keep(id: Long) {
        kept.set(id)
    }

    fun release(id: Long) {
        kept.compareAndSet(id, 0L)
    }
}
