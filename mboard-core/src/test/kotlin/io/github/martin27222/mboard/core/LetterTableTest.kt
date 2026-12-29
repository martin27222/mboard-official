// WHAT: Buchstaben-Tabelle des Wörterbuchs als Vorwissen des Buchstaben-Modells (LetterTable, LetterModel mit base, LetterModels).
// WHY: eigene Datei: Format, Zählung und Mischung je Sprache sind ein eigenes Modul; CompoundsTest prüft das Modell der eigenen Wörter.
package io.github.martin27222.mboard.core

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class LetterTableTest {
    private val prior: Double = 5.0
    private val flat: Double = 0.05
    private val english: List<String> = listOf("the", "telepathy", "telepathic", "theories", "parties", "sympathies", "consoled", "forsaken",
        "unknown", "unhappy", "laboring", "withering", "swimming", "nation", "station", "creation", "quickly", "slowly")

    /**
     * Tabelle wie `tools/nachbau/letters_table.py`: Dreiergruppen der kleinen Formen, jede Form einmal, `^`/`$` für Anfang/Ende; Längen der
     *     Formen aus [rare] (Standard: die 6 längsten, WHY: das Format verlangt Längen).
     */
    private fun lines(language: String, words: Collection<String>, rare: Collection<String> = words.sortedBy { -it.length }.take(6)): Sequence<String> {
        val counts: Map<String, Int> = LetterCounts.forms(words).flatMap { w -> "^^$w$".let { f -> (2 until f.length).map { f.substring(it - 2, it + 1) } } }
            .groupingBy { it }.eachCount()
        val lengths: Map<Int, Int> = LetterCounts.forms(rare).groupingBy { it.length }.eachCount()
        return sequenceOf("# mboard-letters 2 $language") + counts.entries.sortedBy { it.key }.map { "tri\t${it.key}\t${it.value}" } +
            lengths.entries.sortedBy { it.key }.map { "len\t${it.key}\t${it.value}" }
    }

    private fun table(words: Collection<String>, language: String = "en"): LetterTable = LetterTable.parse(lines(language, words))

    private val probes: List<String> = listOf("telepathies", "telepathties", "xyzzy", "the", "unconsoled", "ä")

    @Test fun tableCountsEqualCountingTheWords() {
        val fromTable: LetterModel = LetterModel.of(table(english).counts, prior, flat)
        val counted: LetterModel = LetterModel.of(english, prior, flat)
        probes.forEach { assertEquals(counted.probability(it), fromTable.probability(it), 1e-18, it) }
    }

    @Test fun withoutEqualsTableBuiltWithoutTheWords() {
        val removed: List<String> = listOf("Telepathy", "forsaken")
        val rare: List<String> = listOf("telepathy", "telepathic", "forsaken", "sympathies")
        val reduced: LetterTable = LetterTable.parse(lines("en", english, rare)).without(removed, rare = listOf("Telepathy", "forsaken"))
        val built: LetterTable = LetterTable.parse(lines("en", english - setOf("telepathy", "forsaken"), rare - setOf("telepathy", "forsaken")))
        val without: LetterModel = LetterModel.of(reduced.counts, prior, flat)
        val fromBuilt: LetterModel = LetterModel.of(built.counts, prior, flat)
        probes.forEach { assertEquals(fromBuilt.probability(it), without.probability(it), 1e-18, it) }
        assertEquals(built.rareLengths, reduced.rareLengths)
        assertFailsWith<IllegalArgumentException> { table(english).without(removed, rare = listOf("quickly")) }
        assertFailsWith<IllegalArgumentException> { table(english).without(listOf("the"), rare = listOf("the")) }
    }

    /** Ohne eigene Wörter gilt genau das Wörterbuch-Modell (unterste Stufe = Wörterbuch, Bayes mit Vorwissen). */
    @Test fun withoutOwnWordsTheDictionaryModelApplies() {
        val base: LetterModel = LetterModel.of(table(english).counts, prior, flat)
        val model: LetterModel = LetterModel.of(emptyList(), prior, flat, base)
        probes.forEach { assertEquals(base.probability(it), model.probability(it), 1e-18, it) }
    }

    /** Eigene Wörter zählen weiter: ein eigenes Muster ("xyzz…") wird mit ihnen wahrscheinlicher als nach dem Wörterbuch allein. */
    @Test fun ownWordsStillShapeTheModel() {
        val base: LetterModel = LetterModel.of(table(english).counts, prior, flat)
        val model: LetterModel = LetterModel.of(listOf("xyzzyx", "xyzzya", "xyzzyb"), prior, flat, base)
        assertTrue(model.probability("xyzzyc") > 100 * base.probability("xyzzyc"))
    }

    /** Echte Wahrscheinlichkeit auch mit Vorwissen: Summe über alle Folgen der Länge 1 bis 3 höchstens 1. */
    @Test fun probabilitiesWithBaseSumToAtMostOne() {
        val letters: String = "abcdefghijklmnopqrstuvwxyz"
        val model: LetterModel = LetterModel.of(listOf("haus", "maus"), prior, flat, LetterModel.of(table(english).counts, prior, flat))
        val words: List<String> = (0..2).fold(listOf(listOf(""))) { acc, _ -> acc + listOf(acc.last().flatMap { w -> letters.map { w + it } }) }
            .flatten().filter { it.isNotEmpty() }
        val sum: Double = words.sumOf { model.probability(it) }
        assertTrue(sum < 1.0 && sum > 0.01, "Summe Länge 1 bis 3: $sum")
    }

    /** Je Satzsprache gemischt: Σ P(Sprache) × P_Sprache; Sprache ohne Tabelle und leere Satzsprache: nur eigene Wörter. */
    @Test fun modelsMixBySentenceLanguage() {
        val own: List<String> = listOf("haus", "schule")
        val tables: Map<String, LetterTable> = mapOf("en" to table(english), "de" to table(COMMON_GERMAN_WORDS, "de"))
        val models: LetterModels = LetterModelCache(SAME_THREAD).of(1L, prior, flat, tables) { own }
        val ownOnly: LetterModel = LetterModel.of(own, prior, flat)
        fun of(language: String): LetterModel = tables.getValue(language).let { t ->
            LetterModel.of(own, prior, flat, LetterModel.of(t.counts, prior, flat), t.rareLengths)
        }
        val en: LetterModel = of("en")
        val de: LetterModel = of("de")
        val word = "theories"
        assertEquals(0.7 * de.probability(word) + 0.2 * en.probability(word) + 0.1 * ownOnly.probability(word),
            models.probability(word, mapOf("de" to 0.7, "en" to 0.2, "hu" to 0.1)) { 1.0 }, 1e-20)
        // Faktor je Sprache (P(neue Folge)): wirkt je Sprache, ohne Satzsprache der für null
        val weights: Map<String, Double> = mapOf("de" to 0.6, "en" to 0.9, "hu" to 1.0)
        assertEquals(0.7 * 0.6 * de.probability(word) + 0.2 * 0.9 * en.probability(word) + 0.1 * ownOnly.probability(word),
            models.probability(word, mapOf("de" to 0.7, "en" to 0.2, "hu" to 0.1)) { weights.getValue(requireNotNull(it)) }, 1e-20)
        assertEquals(0.5 * ownOnly.probability(word), models.probability(word, emptyMap()) { if (it == null) 0.5 else error("no sentence language") }, 1e-20)
    }

    @Test fun parseRejectsBrokenTables() {
        val h = "# mboard-letters 2 en"
        val len = "len\t9\t1"
        assertFailsWith<IllegalArgumentException> { LetterTable.parse(sequenceOf("# mboard-letters 1 en", "abc\t1")) }
        assertFailsWith<IllegalArgumentException> { LetterTable.parse(sequenceOf(h)) }
        assertFailsWith<IllegalArgumentException> { LetterTable.parse(sequenceOf(h, "tri\tabc\t1")) }
        assertFailsWith<IllegalArgumentException> { LetterTable.parse(sequenceOf(h, len)) }
        assertFailsWith<IllegalArgumentException> { LetterTable.parse(sequenceOf(h, "tri\tabc\t1", "tri\tabc\t2", len)) }
        assertFailsWith<IllegalArgumentException> { LetterTable.parse(sequenceOf(h, "tri\tabcd\t1", len)) }
        assertFailsWith<IllegalArgumentException> { LetterTable.parse(sequenceOf(h, "abc\t1", len)) }
        assertFailsWith<IllegalStateException> { LetterTable.parse(sequenceOf(h, "tri\tabc\tx", len)) }
        assertFailsWith<IllegalArgumentException> { LetterTable.parse(sequenceOf(h, "tri\tabc\t0", len)) }
        assertFailsWith<IllegalStateException> { LetterTable.parse(sequenceOf(h, "tri\tabc\t1", "len\t0\t1")) }
        assertFailsWith<IllegalStateException> { LetterTable.parse(sequenceOf(h, "tri\tabc\t1", "xyz\t1\t1")) }
        assertFailsWith<IllegalArgumentException> { LetterTable.parse(sequenceOf(h, "tri\tabc\t1", len, len)) }
    }

    /** Ausgelieferte Tabellen: Sprache im Kopf = Name, mit Inhalt (wie MBoardLanguageTables in der App). */
    @Test fun shippedTablesLoad() {
        assertEquals(setOf("de", "en", "hu"), SHIPPED_LETTERS.keys)
    }
}
