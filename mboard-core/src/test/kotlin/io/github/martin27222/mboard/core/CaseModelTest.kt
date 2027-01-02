// WHAT: Groß/klein (Brainstorm 2026-12-22, D): Umschalttaste vergessen als eigener Fehler, Schreibweise nach eigenen Belegen, Satzanfang (Protokolle Nutzer 2026-12-21).
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class CaseModelTest {
    private val config: CoreConfig = TEST_CONFIG
    private val p: ProbabilityConfig = config.probability
    private val halfLife: Double = config.halfLifeDays

    /** f so, dass 3 % × 1,07^(f − 216) den Anteil im Protokoll trifft. */
    private val dicts: LanguageSource = frequencies(
        "de" to mapOf("der" to 216, "vor" to 181, "Ordner" to 97, "oder" to 183, "und" to 212, "Uns" to 100, "uns" to 180, "wäre" to 164, "haus" to 20, "Haus" to 160, "dann" to 185),
    )
    private val language = LanguageContext(LanguageShares(mapOf("de" to 1.0)), dicts)

    private fun MBoardCore.factor(typed: String, candidate: String, atSentenceStart: Boolean = false): Double =
        ErrorModel(typos, meant, corrections, spreads = null, nowMs = 0L, phaseFactor = 1.0, config = config, languagesOf = { emptyMap() }) { 0.0 }
            .weigh(typed, candidate, touch = null, atSentenceStart = atSentenceStart).weight.factor

    private fun coreWith(own: Map<String, Double>): MBoardCore {
        val core: MBoardCore = newCore(config = config)
        val vocabulary: Double = core.addOwnVocabulary(own.keys.map { it.lowercase() }.toSet(), halfLife)
        core.words.add("qqqqqqqq", 16_000.0 - own.values.sum() - vocabulary, 0L, halfLife, emptyMap())
        own.forEach { (word, points) -> core.words.add(word, points, 0L, halfLife, emptyMap()) }
        return core
    }

    private fun MBoardCore.model(typed: String): FrequencyModel = FrequencyModel(input(typed), scoringData(language), config)

    @Test fun capitalCostsAlsoWhenFirstLetterIsWrong() {
        val core: MBoardCore = newCore(config = config)
        assertEquals(p.caseChanged * core.factor("doer", "oder"), core.factor("doer", "Oder"), 1e-15)
        // am Satzanfang bestimmt die Satzanfang-Regel die Schreibweise
        assertEquals(core.factor("doer", "oder", atSentenceStart = true), core.factor("doer", "Oder", atSentenceStart = true), 1e-15)
        // eine Ziffer hat keine Schreibweise
        assertEquals(core.factor("3iner", "einer"), core.factor("3iner", "Einer"), 1e-15)
    }

    @Test fun nounLosesAgainstTwoWordsWithOneTypo() {
        // "vornder": gemeint "vor der" (n statt Leertaste, Finger 0,0216 %), vorgeschlagen wurde "Ordner" (2 Fehler, Großschreibung kostenlos)
        val core: MBoardCore = coreWith(mapOf("Ordner" to 22.04, "vor" to 9.93, "der" to 97.81))
        val m: FrequencyModel = core.model("vornder")
        val twoWords: Double = 2.16e-4 * m.ofCandidate("vor der").value
        val noun: Double = 1.20e-5 * m.ofCandidate("Ordner").value
        assertTrue(noun > twoWords) // ohne Großschreibung, wie im Protokoll
        assertTrue(p.caseChanged * noun < twoWords / 2.0)
    }

    @Test fun nounInSecondWordCostsOneShift() {
        val core: MBoardCore = newCore(config = config)
        assertEquals(p.caseChanged * core.factor("beiordner", "bei ordner"), core.factor("beiordner", "bei Ordner"), 1e-15)
        assertEquals(core.factor("beiordner", "bei ordner"), core.factor("beiOrdner", "bei Ordner"), 1e-15)
    }

    @Test fun shiftRateCountsOnlyWordsMeantUppercase() {
        val core: MBoardCore = newCore(config = config)
        (1..60).forEach { _ -> core.type("Haus") }
        (1..40).forEach { _ -> core.commit("haus", "Haus") }
        val rate: Double = core.factor("baum", "Baum")
        assertEquals((40.0 + 100.0 * p.caseChanged) / (100.0 + 100.0), rate, 1e-9)
        // klein gemeinte Wörter ändern nichts: dort kann die Umschalttaste nicht vergessen werden
        (1..500).forEach { _ -> core.type("und") }
        assertEquals(rate, core.factor("baum", "Baum"), 1e-9)
        // Satzanfang ebenso
        (1..100).forEach { _ -> core.type("Haus", atSentenceStart = true) }
        assertEquals(rate, core.factor("baum", "Baum"), 1e-9)
    }

    @Test fun uppercaseFormIsNotAsFrequentAsLowercaseWord() {
        // "wäre" -> "Wäre": im Wörterbuch steht nur "wäre"; groß zählen nur die 2,4 eigenen Punkte
        val m: FrequencyModel = coreWith(mapOf("wäre" to 55.9, "Wäre" to 2.4)).model("wäre")
        assertTrue(m.ofCandidate("Wäre").value < m.ofTyped(0.0, 0.0).value / 20.0)
    }

    @Test fun uppercaseTypedWordCountsLowercaseFormForItselfAndCandidates() {
        // "Und" absichtlich groß (z.B. nach Doppelpunkt): bleibt, obwohl "Uns" als eigener Eintrag im Wörterbuch steht
        val core: MBoardCore = coreWith(mapOf("und" to 430.0))
        assertEquals(Decision.KeepTyped, core.decide(input("Und", suggestions = listOf("Uns")), dicts))
        val m: FrequencyModel = core.model("Und")
        assertEquals(core.model("und").ofTyped(0.0, 0.0).own, m.ofTyped(0.0, 0.0).own, 1e-9)
    }

    @Test fun capitalizesOnlyAfterSingleDotFieldStartOrNewLine() {
        fun at(text: String, complete: Boolean = true): Boolean = SentenceStart.capitalizesAt(text, complete)
        listOf("Das war gut. dann", "dann", "Hallo\ndann", "Er sagte „Ja.“ dann", "Ende. „dann").forEach { assertTrue(at(it), it) }
        listOf(
            "Das war gut. (dann", "(dann", "Hallo\n(dann", "Wirklich? dann", "Super! dann", "naja.. dann", "naja… dann", "das ist dann", "z. B. dann",
        ).forEach { assertFalse(at(it), it) }
        assertFalse(at("dann", complete = false))
        // für das Modell bleibt die Schreibweise nach "!", "?" und "(" offen
        listOf("Das war gut. (dann", "(dann", "Wirklich? dann", "Super! dann").forEach { assertTrue(SentenceStart.isAt(it, complete = true), it) }
    }

    @Test fun openCaseLeavesLowercaseWordAndStillFindsNoun() {
        val core: MBoardCore = coreWith(mapOf("dann" to 40.0, "Haus" to 20.0))
        assertEquals(Decision.KeepTyped, core.decide(input("dann", atSentenceStart = true, capitalizeStart = false), dicts))
        assertEquals(Decision.Correct("Dann"), core.decide(input("dann", atSentenceStart = true), dicts))
        assertEquals(Decision.Correct("Haus"), core.decide(input("haus", atSentenceStart = true, capitalizeStart = false, suggestions = listOf("Haus")), dicts))
    }
}
