// Persönliche Wort-Datenbank im Speicher: Wort (exakte Schreibweise) -> Score, Zeitpunkt, Sprachprofil.
// Exports: WordEntry, WordSink, WordStore.  Dependencies: Decay, Journal.
// WHY im Speicher + Sink: Bewertung läuft bei jedem Tastendruck; die Datenbank wird nur asynchron nachgeführt.
// WHY ConcurrentHashMap: Lernen (UI-Thread) und Bewerten (Vorschlags-Thread) greifen gleichzeitig zu.
package io.github.martin27222.mboard.core

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** [score] gilt zum Zeitpunkt [lastMs]; aktueller Wert -> [Decay.scoreAt]. */
/**
 * [profile]: Sprachprofil, Anteil der Punkte je Sprache ("de" -> 0,8); Summe höchstens 1, der Rest hat keine Sprache.
 * WHY Anteile statt Punkte je Sprache: verblassen und zurücknehmen ändern nur [score], das Profil bleibt gültig.
 */
data class WordEntry(val word: String, val score: Double, val lastMs: Long, val profile: Map<String, Double>)

/** Empfänger für Änderungen (Datenbank).  Wird nach jeder Änderung im Speicher aufgerufen. */
interface WordSink {
    fun upsert(entry: WordEntry)
    fun delete(word: String)
    fun deleteAll()
}

/**
 * [groupOf]: Gruppe eines Schlüssels für [inGroup] (Wortpaare: das Wort davor), null = keine.
 * WHY mitgeführt statt gesucht: je Tastendruck werden nur die Paare weniger Wörter gebraucht, nicht alle bis zu 20.000.
 */
class WordStore(
    initial: Collection<WordEntry>,
    private val sink: WordSink,
    private val journal: Journal,
    private val groupOf: (String) -> String? = { null },
) {
    private val map: ConcurrentHashMap<String, WordEntry> = ConcurrentHashMap()

    /** Gruppe -> Schlüssel aus [map].  Nur [update] ändert beide. */
    private val groups: ConcurrentHashMap<String, Set<String>> = ConcurrentHashMap()

    init {
        initial.groupBy { groupOf(it.word) }.forEach { (group, entries) ->
            entries.forEach { map[it.word] = it }
            if (group != null) groups[group] = entries.map { it.word }.toSet()
        }
    }

    val size: Int get() = map.size

    private val vocabularyChanges: AtomicLong = AtomicLong()

    /**
     * Zähler der Änderungen am Wortbestand (Wort neu oder gelöscht), nicht an Punkten.
     * WHY: das Buchstaben-Modell ([LetterModelCache]) hängt nur davon ab, welche Wörter es gibt; nach Punkten neu gebaut lief es nach
     *     jedem getippten Wort (38 ms am PC bei 7.000 Wörtern, Gegenprüfung PR 40).
     */
    val vocabularyVersion: Long get() = vocabularyChanges.get()

    fun get(word: String): WordEntry? = map[word]

    fun contains(word: String): Boolean = map.containsKey(word)

    fun scoreAt(word: String, nowMs: Long, halfLifeDays: Double): Double =
        map[word]?.let { Decay.scoreAt(it, nowMs, halfLifeDays) } ?: 0.0

    /** Einträge der Gruppe [group] ([groupOf]). */
    fun inGroup(group: String): List<WordEntry> = groups[group].orEmpty().mapNotNull { map[it] }

    /**
     * Einzige Stelle, die einen Eintrag ändert: [change] bekommt den alten (null = keiner) und liefert den neuen (null = löschen).
     * WHY Gruppe im selben compute: Lernen und Bewerten laufen gleichzeitig; außerhalb könnten Bestand und Gruppe auseinanderlaufen.
     */
    private fun update(word: String, change: (WordEntry?) -> WordEntry?): WordEntry? = map.compute(word) { _, old ->
        val new: WordEntry? = change(old)
        val group: String? = if ((old == null) != (new == null)) groupOf(word) else null
        if (group != null) {
            groups.compute(group) { _, members ->
                val changed: Set<String> = if (new == null) members.orEmpty() - word else members.orEmpty() + word
                changed.ifEmpty { null }
            }
        }
        new
    }

    fun profileOf(word: String): Map<String, Double> = map[word]?.profile ?: emptyMap()

    /**
     * Wertet den bisherigen Score auf [nowMs] ab und addiert [points].
     * [parts]: Aufteilung der neuen Punkte auf Sprachen (Summe 1) oder leer = ohne Sprache; das Profil wird nach Punkten gemittelt.
     */
    fun add(word: String, points: Double, nowMs: Long, halfLifeDays: Double, parts: Map<String, Double>): WordEntry {
        var created = false
        val updated: WordEntry = update(word) { old ->
            created = old == null
            val base: Double = old?.let { Decay.scoreAt(it, nowMs, halfLifeDays) } ?: 0.0
            val oldProfile: Map<String, Double> = old?.profile ?: emptyMap()
            val total: Double = base + points
            val profile: Map<String, Double> =
                if (total <= 0.0) oldProfile
                else (oldProfile.keys + parts.keys).associateWith { (base * (oldProfile[it] ?: 0.0) + points * (parts[it] ?: 0.0)) / total }
            WordEntry(word, total, nowMs, profile)
        } ?: error("compute returned null for $word")
        if (created) vocabularyChanges.incrementAndGet()
        sink.upsert(updated)
        journal.record(word, points, nowMs, halfLifeDays)
        return updated
    }

    /** Nimmt [points] zurück (Wort wurde nachträglich geändert).  Fällt der Score unter [deleteThreshold], wird gelöscht. */
    fun subtract(word: String, points: Double, nowMs: Long, halfLifeDays: Double, deleteThreshold: Double) {
        var applied = 0.0
        val updated: WordEntry? = update(word) { old ->
            if (old == null) return@update null
            val before: Double = Decay.scoreAt(old, nowMs, halfLifeDays)
            val rest: Double = before - points
            applied = if (rest < deleteThreshold) -before else -points
            if (rest < deleteThreshold) null else WordEntry(word, rest, nowMs, old.profile)
        }
        // WHY applied != 0: nur ein vorhandenes Wort kann gelöscht werden (sonst bleibt applied 0)
        if (updated == null && applied != 0.0) vocabularyChanges.incrementAndGet()
        if (updated == null) sink.delete(word) else sink.upsert(updated)
        if (applied != 0.0) journal.record(word, applied, nowMs, halfLifeDays)
    }

    /**
     * Nimmt alle Score-Änderungen seit [sinceMs] zurück (auf [Journal.BUCKET_MS] genau, eher etwas mehr).
     * Wörter, die nur in dieser Zeit gelernt wurden, verschwinden; ältere bekommen ihren Stand von davor.
     * Liefert die Anzahl geänderter Wörter.
     */
    fun undoSince(sinceMs: Long, nowMs: Long, halfLifeDays: Double, deleteThreshold: Double): Int {
        val changes: Map<String, Double> = journal.takeFrom(sinceMs)
            .groupBy { it.word }
            .mapValues { (_, entries) -> entries.sumOf { it.delta * Decay.factor(nowMs - it.bucketMs, halfLifeDays) } }
            .filterValues { it != 0.0 }
        val vocabularyChanged: Boolean = changes.map { (word, change) ->
            var existed = false
            val updated: WordEntry? = update(word) { old ->
                existed = old != null
                val rest: Double = (old?.let { Decay.scoreAt(it, nowMs, halfLifeDays) } ?: 0.0) - change
                // WHY UNDO_EPSILON: Rundungsreste eines vollständig zurückgenommenen Worts sollen nicht als Score 0,00 stehen bleiben
                if (rest < maxOf(deleteThreshold, UNDO_EPSILON)) null else WordEntry(word, rest, nowMs, old?.profile ?: emptyMap())
            }
            if (updated == null) sink.delete(word) else sink.upsert(updated)
            existed != (updated != null)
        }.any { it }
        if (vocabularyChanged) vocabularyChanges.incrementAndGet()
        return changes.size
    }

    /** Löscht [word] samt Tagebuch (von Hand oder verblasst; nicht zurücknehmbar). */
    fun remove(word: String) {
        var existed = false
        update(word) { old ->
            existed = old != null
            null
        }
        if (existed) {
            sink.delete(word)
            vocabularyChanges.incrementAndGet()
        }
        journal.forget(word)
    }

    fun clear() {
        map.keys.forEach { word -> update(word) { null } }
        vocabularyChanges.incrementAndGet()
        sink.deleteAll()
        journal.clear()
    }

    /** Löscht alle Wörter, deren aktueller Score unter [deleteThreshold] liegt.  Liefert die Anzahl. */
    fun prune(nowMs: Long, halfLifeDays: Double, deleteThreshold: Double): Int {
        val faded: List<String> = map.values
            .filter { Decay.scoreAt(it, nowMs, halfLifeDays) < deleteThreshold }
            .map { it.word }
        faded.forEach { remove(it) }
        return faded.size
    }

    fun snapshot(): List<WordEntry> = map.values.toList()



    private companion object {
        const val UNDO_EPSILON: Double = 1e-6
    }
}
