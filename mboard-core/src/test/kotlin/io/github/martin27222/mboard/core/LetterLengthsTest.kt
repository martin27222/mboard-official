// WHAT: Länge neuer Wörter im Buchstaben-Modell: Vorwärtsrechnung P_Modell(Länge) (LetterLengths) und Längen-Faktor (LetterModel.probability).
// WHY: eigene Datei: die Vorwärtsrechnung ist ein eigenes Verfahren; nur ein Vergleich mit dem Aufzählen aller Folgen belegt sie.
package io.github.martin27222.mboard.core

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LetterLengthsTest {
    private val prior: Double = 5.0
    private val flat: Double = 0.05

    /** Kleines Modell: Wörterbuch aus a/b, eigene Wörter mit c; A = 30 → 26 übrige Zeichen (eine Klasse in der Vorwärtsrechnung). */
    private val base: LetterModel = LetterModel.of(listOf("ab", "ba", "abba", "aab"), prior, flat)
    private val own: List<String> = listOf("abc", "cab")
    private val known: String = "abc"
    private val others: String = "defghijklmnopqrstuvwxyzäöü"

    /** Alle Folgen der Länge [length] aus [chars]. */
    private fun all(chars: String, length: Int): List<String> =
        (0 until length).fold(listOf("")) { acc, _ -> acc.flatMap { w -> chars.map { w + it } } }

    @Test fun forwardEqualsSumOverAllSequences() {
        assertEquals(30 - known.length - 1, others.length)
        listOf(LetterModel.of(own, prior, flat, base), LetterModel.of(own, prior, flat), base).forEach { model ->
            val lengths: LetterLengths = LetterLengths.of(model)
            listOf(3, 0, 2, 1).forEach { length ->
                val sum: Double = all(known + others, length).sumOf { model.sequenceProbability(it) }
                assertEquals(sum, lengths.mass(length), 1e-12, "Länge $length")
            }
            assertEquals(1.0, (0..LetterLengths.LONG).sumOf { lengths.mass(it) }, 1e-9, "alle Längen zusammen")
            assertEquals(lengths.mass(LetterLengths.LONG), lengths.mass(LetterLengths.LONG + 7), 0.0, "ab LONG eine Klasse")
        }
    }

    /**
     * Wie im Betrieb: Wörterbuch mit mehr als 30 Zeichen (A = 32, keine Klasse übriger Zeichen), eigene Wörter mit einem Zeichen nur dort ("1").
     * Erwartung = Summe über alle Folgen aus den bekannten Zeichen; die Summe aller Längen liegt dann geringfügig über 1 (Modell selbst).
     */
    @Test fun forwardEqualsSumWithLargeAlphabet() {
        val letters = "abcdefghijklmnopqrstuvwxyzäöüßé"
        val big: LetterModel = LetterModel.of(letters.map { "$it$it" } + listOf("abc", "über"), prior, flat)
        val model: LetterModel = LetterModel.of(listOf("a1", "1b"), prior, flat, big)
        val lengths: LetterLengths = LetterLengths.of(model)
        (0..2).forEach { length ->
            val sum: Double = all(letters + "1", length).sumOf { model.sequenceProbability(it) }
            assertEquals(sum, lengths.mass(length), 1e-12, "Länge $length")
        }
    }

    /** Mit Längen: Summe je Länge = P(Länge | neu) = (n + K × P_Modell) ÷ (N + K); Summe über alle Längen bleibt 1. */
    @Test fun lengthFactorGivesRareLengths() {
        val rare: Map<Int, Double> = mapOf(2 to 3.0, 3 to 5.0, 40 to 2.0)
        val plain: LetterModel = LetterModel.of(own, prior, flat, base)
        val model: LetterModel = LetterModel.of(own, prior, flat, base, rare)
        val lengths: LetterLengths = LetterLengths.of(plain)
        val total: Double = rare.values.sum()
        (1..3).forEach { length ->
            val sum: Double = all(known + others, length).sumOf { model.probability(it) }
            assertEquals(((rare[length] ?: 0.0) + prior * lengths.mass(length)) / (total + prior), sum, 1e-12, "Länge $length")
        }
        val long = "ab".repeat(20)
        assertEquals(plain.probability(long) * (2.0 + prior * lengths.mass(40)) / (total + prior) / lengths.mass(40),
            model.probability(long), 1e-30)
    }

    /** Ohne Längen-Tabelle unverändert (Sprache ohne Tabelle, nur eigene Wörter). */
    @Test fun withoutRareLengthsNothingChanges() {
        val model: LetterModel = LetterModel.of(own, prior, flat, base)
        listOf("abc", "cabbage", "x").forEach { assertEquals(model.sequenceProbability(it), model.probability(it), 0.0, it) }
    }

    /** Ausgeliefertes EN: kurze Folgen als neues Wort viel seltener, lange häufiger als nach dem Modell allein. */
    @Test fun shippedEnglishShortRareLongCommon() {
        val table: LetterTable = SHIPPED_LETTERS.getValue("en")
        val plain: LetterModel = LetterModel.of(emptyList(), prior, flat, LetterModel.of(table.counts, prior, flat))
        val model: LetterModel = LetterModel.of(emptyList(), prior, flat, LetterModel.of(table.counts, prior, flat), table.rareLengths)
        assertTrue(model.probability("se") < plain.probability("se") / 100, "se")
        assertTrue(model.probability("telepathies") > plain.probability("telepathies"), "telepathies")
    }
}
