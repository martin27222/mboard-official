// WHAT: Wortpaar-Tabelle: Einlesen, Nachschlagen und Wirkung auf den Wörterbuch-Anteil nach dem Wort davor ([FrequencyModel]).
package io.github.martin27222.mboard.core

import java.io.File
import kotlin.math.pow
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

class WordPairTableTest {
    private val header: String = "# ${WordPairTable.FORMAT} de"

    private fun table(vararg lines: String): WordPairTable = WordPairTable.parse(sequenceOf(header) + lines.asSequence())

    private fun p(q: Int): Double = WordPairTable.STEP.pow(-q)

    @Test fun readsSharesAsStepPowerOfMinusQ() {
        // WHY Zeilen und Folgewörter unsortiert: die Tabelle sortiert selbst (binäre Suche)
        val t: WordPairTable = table("sie\tAngst\t100\tist\t30", "das\tist\t20\tBuch\t40\tAuto\t0")
        assertEquals("de", t.language)
        assertEquals(5, t.size)
        assertEquals(p(40), t.shareAfter("das", "Buch"))
        assertEquals(1.0, t.shareAfter("das", "Auto"))
        assertEquals(p(30), t.shareAfter("sie", "ist"))
        assertNull(t.shareAfter("das", "Haus"), "Paar fehlt")
        assertNull(t.shareAfter("der", "Buch"), "Wort davor fehlt")
        assertNull(t.shareAfter("das", "buch"), "Folgewort genau so geschrieben")
    }

    @Test fun wordBeforeAsTypedIfListedElseLowercase() {
        val t: WordPairTable = table("Sie\tAngst\t20", "sie\tAngst\t100\tist\t30", "das\tBuch\t40")
        assertEquals(p(20), t.shareAfter("Sie", "Angst"), "eigene Zeile der großen Form")
        assertNull(t.shareAfter("Sie", "ist"), "große Form steht als Wort davor: keine Mischung mit der kleinen")
        assertEquals(p(40), t.shareAfter("Das", "Buch"), "Satzanfang: kleine Form")
        assertEquals(p(40), t.shareAfter("DAS", "Buch"))
    }

    @Test fun brokenFileFails() {
        assertFailsWith<IllegalStateException> { WordPairTable.parse(emptySequence()) }
        assertFailsWith<IllegalArgumentException> { WordPairTable.parse(sequenceOf("# mboard-common-words 1 de", "das\tBuch\t40")) }
        assertFailsWith<IllegalArgumentException> { WordPairTable.parse(sequenceOf("# ${WordPairTable.FORMAT} ")) }
        listOf("das", "das\tBuch", "das\tBuch\t40\tAuto", "das\tBuch\tx", "das\tBuch\t-1", "das\tBuch\t256", "das\t\t40", "das\tdas Buch\t40",
            "das\tBuch\t40\tBuch\t30").forEach { line ->
            assertFailsWith<IllegalArgumentException>(line) { table(line) }
        }
        assertFailsWith<IllegalArgumentException> { table("das\tBuch\t40", "das\tAuto\t30") }
    }

    @Test fun assetOfTheAppParses() {
        val t: WordPairTable = WordPairTable.parse(File("../app/src/main/assets/mboard/word_pairs_de.tsv").readLines().asSequence())
        assertEquals("de", t.language)
        assertEquals(200_000, t.size)
        assertTrue(checkNotNull(t.shareAfter("das", "ist")) > 0.01)
    }

    // --- Wirkung auf den Wörterbuch-Anteil

    /** Anteil allein laut mitgelieferter DE-Skala (Anker "der" f 216).  WHY nicht als Zahl: die Skala wird aus dem Wörterbuch nachgerechnet. */
    private fun alone(f: Int): Double = SHIPPED_SCALES.getValue("de").share(f, 216)

    private val dicts: LanguageSource = frequencies(
        "de" to mapOf("der" to 216, "Buch" to 160, "Haus" to 175, "Auto" to 150, "ist" to 200),
        ngrams = mapOf("de" to mapOf("das Haus" to 200, "das Auto" to 220)),
    )

    private val pairs: WordPairTable = table("das\tBuch\t40\tHaus\t120\tAuto\t70\tist\t30\tBuchx\t10")

    private fun frequency(candidate: String, prev: String, typed: String = "buhc", tables: Map<String, WordPairTable> = mapOf("de" to pairs)): Frequency {
        val core: MBoardCore = newCore(wordPairs = tables)
        val language = LanguageContext(LanguageShares(mapOf("de" to 1.0)), dicts)
        return FrequencyModel(input(typed, prev = prev), core.scoringData(language), TEST_CONFIG).ofCandidate(candidate)
    }

    @Test fun tableShareCountsAfterTheWordBefore() {
        val f: Frequency = frequency("Buch", "das")
        assertEquals(p(40), f.dictionary, 1e-12)
        assertTrue(f.dictionaryAfterPrev)
        assertEquals(alone(160), frequency("Buch", "das", tables = emptyMap()).dictionary, 1e-12, "ohne Tabelle wie bisher")
        assertFalse(frequency("Buch", "das", tables = emptyMap()).dictionaryAfterPrev)
    }

    @Test fun tableWinsOverDictionaryPairWhenAboveTheWordAlone() {
        // "das Auto": Tabelle 0,9 %, Wörterbuch-Paar 3,9 %: die Tabelle ist genauer (16 Stufen im Wörterbuch)
        assertEquals(p(70), frequency("Auto", "das").dictionary, 1e-12)
    }

    @Test fun tableShareBelowTheWordAloneFallsBackToDictionaryPair() {
        // "das Haus": Tabelle 0,03 % < allein 0,14 % → Wörterbuch-Paar f 200
        val f: Frequency = frequency("Haus", "das")
        assertEquals(alone(200), f.dictionary, 1e-12)
        assertTrue(f.dictionaryAfterPrev)
    }

    @Test fun pairOfWordMissingInDictionaryDoesNotCount() {
        assertEquals(0.0, frequency("Buchx", "das").dictionary)
    }

    @Test fun lowerFormOfTheWordCountsWhenTypedUppercase() {
        // groß Getipptes: auch "ist" zählt für "Ist" (wie f allein, [FrequencyModel] lowerFormCounts)
        assertEquals(p(30), frequency("Ist", "das", typed = "Ist").dictionary, 1e-12)
    }

    @Test fun wordBeforeAtSentenceStartIsLookedUpLowercase() {
        assertNotNull(pairs.shareAfter("Das", "Buch"))
        assertEquals(p(40), frequency("Buch", "Das").dictionary, 1e-12)
    }
}
