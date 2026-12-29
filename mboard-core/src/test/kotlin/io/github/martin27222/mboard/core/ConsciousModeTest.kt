// WHAT: Bewusste Ereignisse: fester Faktor B oder Beobachtung nach Bayes (Plan F7, P3; README_MBOARD_MODELL_HAEUFIGKEIT.md).
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import org.junit.Test

class ConsciousModeTest {
    private val bayes: CoreConfig = TEST_CONFIG
    private val fixed: CoreConfig = bayes.copy(probability = bayes.probability.copy(consciousMode = ConsciousMode.FIXED))

    private fun MBoardCore.typedFrequency(config: CoreConfig, intendedRetype: Boolean = false): Frequency =
        checkNotNull(Scoring.explain(input("Xinner"), scoringData(LanguageContext.NONE), config, intendedRetype).details).typed

    @Test fun revertIsOneObservationWithoutFactorInBayesMode() {
        val core: MBoardCore = newCore(config = bayes)
        core.autoCorrectAndRevert("Xinner", "Inner")
        val h: Frequency = core.typedFrequency(bayes)
        // wie 1-mal getippt (pointsTyped), kein B-Anteil
        assertEquals(bayes.pointsTyped, h.own, 1e-9)
        assertEquals(1.0, h.conscious, 1e-9)
        val withoutConscious: Double = core.typedFrequency(bayes.copy(probability = bayes.probability.copy(consciousFactor = 1000.0))).value
        assertEquals(h.value, withoutConscious, 1e-30)
    }

    @Test fun fixedModeKeepsFactorB() {
        val core: MBoardCore = newCore(config = fixed)
        core.autoCorrectAndRevert("Xinner", "Inner")
        val h: Frequency = core.typedFrequency(fixed)
        assertEquals(fixed.pointsReverted, h.own, 1e-9)
        val n: Double = core.words.snapshot().sumOf { it.score }
        val withoutB: Double = core.typedFrequency(fixed.copy(probability = fixed.probability.copy(consciousFactor = 0.0))).value
        assertEquals(fixed.probability.consciousFactor * 1.0 / (n + fixed.probability.alpha), h.value - withoutB, 1e-12)
    }

    @Test fun pendingRetypeCountsAsOneObservationInBayesMode() {
        val core: MBoardCore = newCore(config = bayes)
        val n: Double = core.words.snapshot().sumOf { it.score }
        val retyped: Double = core.typedFrequency(bayes, intendedRetype = true).value
        val plain: Double = core.typedFrequency(bayes).value
        assertEquals(bayes.pointsTyped / (n + bayes.probability.alpha), retyped - plain, 1e-12)
    }
}
