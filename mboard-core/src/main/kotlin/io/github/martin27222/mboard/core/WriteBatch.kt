// WHAT: Sammelt Schreibvorgänge, solange ein Block läuft, und gibt sie danach als einen Auftrag weiter (App: eine Transaktion je Lernschritt).
// WHY: eigene Datei ohne Android: Reihenfolge, Verschachtelung und Ausnahmen sind so als reine JVM-Tests prüfbar (WriteBatchTest).
package io.github.martin27222.mboard.core

/**
 * Reiht Schreibvorgänge [W] in Aufträge für [submit]: außerhalb eines Blocks jeder Vorgang einzeln, innerhalb offener Blöcke ([batch], auch aus
 *     mehreren Threads) alle zusammen, sobald der letzte offene Block endet, auch wenn er wirft.
 * Die Reihenfolge der Aufträge ist die der Aufrufe.  WHY auch Vorgänge anderer Threads in den Auftrag: sonst überholte ein einzelner Vorgang
 *     (z.B. Löschen aus den Einstellungen) ältere des Blocks, und die Ablage wiche vom Speicherstand ab.
 * [submit] läuft unter der Sperre (WHY: hält die Reihenfolge) und darf daher nur einreihen, nicht warten.
 */
class WriteBatch<W>(private val submit: (List<W>) -> Unit) {
    private val lock = Any()

    /** Unter [lock]: offene Blöcke. */
    private var depth: Int = 0

    /** Unter [lock]: gesammelte Vorgänge der offenen Blöcke. */
    private val pending: MutableList<W> = ArrayList()

    fun write(write: W) {
        synchronized(lock) {
            if (depth == 0) submit(listOf(write)) else pending.add(write)
        }
    }

    fun <T> batch(block: () -> T): T {
        synchronized(lock) { depth++ }
        try {
            return block()
        } finally {
            synchronized(lock) {
                depth--
                if (depth == 0 && pending.isNotEmpty()) {
                    val all: List<W> = pending.toList()
                    pending.clear()
                    submit(all)
                }
            }
        }
    }
}
