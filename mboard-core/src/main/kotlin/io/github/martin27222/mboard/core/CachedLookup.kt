// WHAT: Zwischenspeicher für Wörterbuch-Abfragen über mehrere Tastendrücke (zuletzt benutzte zuerst behalten).
// WHY: Komposita und Tasten-Varianten fragen je Tastendruck Hunderte Teile ab, meist dieselben wie beim Tastendruck davor (Rechenzeit).
package io.github.martin27222.mboard.core

/** Merkt sich bis zu [capacity] Ergebnisse von [query], auch null; das am längsten nicht benutzte fällt zuerst heraus. */
class CachedLookup<K : Any, V>(private val capacity: Int, private val query: (K) -> V) {
    init {
        require(capacity >= 1) { "capacity must be >= 1, was $capacity" }
    }

    /** WHY Hülle: so ist ein gemerktes null ("steht nicht drin") von "nicht gemerkt" zu unterscheiden. */
    private class Found<V>(val value: V)

    // WHY accessOrder = true: jede Abfrage schiebt den Eintrag ans Ende, removeEldestEntry entfernt den ältesten
    private val entries: LinkedHashMap<K, Found<V>> = object : LinkedHashMap<K, Found<V>>(capacity, LOAD_FACTOR, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, Found<V>>?): Boolean = size > capacity
    }

    @Synchronized
    fun get(key: K): V = (entries[key] ?: Found(query(key)).also { entries[key] = it }).value

    private companion object {
        const val LOAD_FACTOR: Float = 0.75f
    }
}
