// WHAT: Zähler für die Messung "Wie oft wird eine Autokorrektur zurückgenommen?", dauerhaft über eine StatSink gespeichert.
// WHY: eigene Datei: Zählen ist unabhängig vom Lernen; hält Learning.kt unter der Längengrenze.
package io.github.martin27222.mboard.core

interface StatSink {
    fun save(name: String, value: Long)
}

/** Zähler für die Messung "Wie oft wird eine Autokorrektur zurückgenommen?" (README_MBOARD_FAHRPLAN.md). */
class Stats(initial: Map<String, Long>, private val sink: StatSink) {
    private val values: MutableMap<String, Long> = initial.toMutableMap()

    @Synchronized
    fun get(name: String): Long = values[name] ?: 0L

    @Synchronized
    fun increment(name: String) {
        val next: Long = (values[name] ?: 0L) + 1L
        values[name] = next
        sink.save(name, next)
    }

    @Synchronized
    fun reset() {
        values.keys.toList().forEach { name ->
            values[name] = 0L
            sink.save(name, 0L)
        }
    }

    companion object {
        const val AUTO_CORRECTED: String = "auto_corrected"
        const val REVERTED: String = "reverted"
    }
}
