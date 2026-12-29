// WHAT: Entscheidungen seit dem letzten übernommenen Wort; jede gehört zu dem Wort, vor dessen Übernahme sie gestartet wurde.
// WHY: nach Startzeit statt "letzte Entscheidung": bei nachträglicher Korrektur wird ein Wort erst übernommen (gelernt, protokolliert), wenn das
//     nächste schon entschieden wird; die letzte Entscheidung gehörte dann zum nächsten Wort (Lernen ohne Sicherheit, Protokoll "nicht fertig").
package io.github.martin27222.mboard.core

/** Nicht thread-sicher: der Aufrufer sperrt.  Hält höchstens [limit] Einträge, der älteste fällt zuerst heraus. */
class OpenDecisions<T : Any>(private val limit: Int) {
    init {
        require(limit >= 1) { "limit must be >= 1, was $limit" }
    }

    class Decided<T>(val typed: String, val value: T)

    private class Open<T>(val startMs: Long, val decided: Decided<T>)

    private val open: ArrayDeque<Open<T>> = ArrayDeque()

    /** Entscheidung für [typed], gestartet zu [startMs] ([DecisionInput.nowMs]). */
    fun add(typed: String, startMs: Long, value: T) {
        open.addLast(Open(startMs, Decided(typed, value)))
        if (open.size > limit) open.removeFirst()
    }

    /**
     * Wort übernommen, Übernahme zu [commitMs] ([LearnContext.nowMs]): entfernt und liefert alle bis dahin gestarteten, älteste zuerst.
     * Später gestartete bleiben (sie gehören zum nächsten Wort).
     */
    fun takeUntil(commitMs: Long): List<Decided<T>> {
        val (taken: List<Open<T>>, kept: List<Open<T>>) = open.partition { it.startMs <= commitMs }
        open.clear()
        open.addAll(kept)
        return taken.map { it.decided }
    }

    fun clear() {
        open.clear()
    }
}
