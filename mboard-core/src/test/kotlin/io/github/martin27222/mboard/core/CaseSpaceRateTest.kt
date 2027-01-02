// WHAT: Groß/klein und "Leerzeichen fehlt" aus Korrekturen gelernt (Plan F7, P6; README_MBOARD_MODELL_VERTIPPEN.md).
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import org.junit.Test

class CaseSpaceRateTest {
    private val config: CoreConfig = TEST_CONFIG
    private val p: ProbabilityConfig = config.probability
    private val pt: Double = config.pointsTyped

    private fun MBoardCore.factor(typed: String, candidate: String): Double =
        ErrorModel(typos, meant, corrections, spreads = null, nowMs = 0L, phaseFactor = 1.0, config = config, languagesOf = { emptyMap() }) { 0.0 }
            .weigh(typed, candidate, touch = null, atSentenceStart = false).weight.factor

    private fun expected(hits: Double, words: Double, start: Double): Double {
        val k: Double = p.wordRatePriorWords
        return (hits + k * start) / (words + k)
    }

    @Test fun caseStartsAtStartValue() {
        assertEquals(p.caseChanged, newCore(config = config).factor("haus", "Haus"), 1e-12)
    }

    @Test fun caseRisesWithCaseCorrections() {
        val core: MBoardCore = newCore(config = config)
        (1..100).forEach { _ -> core.type("Haus") }
        (1..30).forEach { _ -> core.commit("haus", "Haus") }
        assertEquals(expected(30 * pt, 130 * pt, p.caseChanged), core.factor("haus", "Haus"), 1e-12)
    }

    @Test fun caseFallsToFloorWithoutCorrections() {
        val core: MBoardCore = newCore(config = config)
        (1..5000).forEach { _ -> core.type("Haus") }
        assertEquals(p.learnedRateFloor * p.caseChanged, core.factor("haus", "Haus"), 1e-12)
    }

    @Test fun spaceRisesWithInsertedSpaces() {
        val core: MBoardCore = newCore(config = config)
        (1..80).forEach { _ -> core.type("Haus") }
        // WHY 80 Wörter als Gelegenheiten: der Mehrwort-Vorschlag ist kein lernbares Wort und zählt keine Wortgrenze (README "Offen")
        (1..20).forEach { _ -> core.commit("aufdem", "auf dem") }
        assertEquals(expected(20 * pt, 80 * pt, p.spaceMissing), core.factor("aufdem", "auf dem"), 1e-12)
    }

    @Test fun revertedSpaceIsTakenBack() {
        val core: MBoardCore = newCore(config = config)
        core.commit("aufdem", "auf dem")
        core.onReverted("aufdem", { false }, context())
        assertEquals(p.spaceMissing, core.factor("aufdem", "auf dem"), 1e-12)
    }

    @Test fun deletedSpaceIsTakenBackOnce() {
        val core: MBoardCore = newCore(config = config)
        core.commit("aufdem", "auf dem")
        core.onUnlearned("auf dem", 0L)
        core.onReverted("aufdem", { false }, context())
        assertEquals(p.spaceMissing, core.factor("aufdem", "auf dem"), 1e-12)
    }
}
