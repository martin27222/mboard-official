// WHAT: Folgefehler F aus korrigierten Wörtern gelernt (Plan F7, P4; README_MBOARD_MODELL_VERTIPPEN.md).
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import org.junit.Test

class FollowUpTest {
    private val config: CoreConfig = TEST_CONFIG
    private val p: ProbabilityConfig = config.probability

    private fun MBoardCore.followUp(): Double =
        ErrorModel(typos, meant, corrections, spreads = null, nowMs = 0L, phaseFactor = 1.0, config = config, languagesOf = { emptyMap() }) { 0.0 }.followUp

    @Test fun startsAtStartValue() {
        assertEquals(p.followUpFactor, newCore(config = config).followUp(), 1e-9)
    }

    @Test fun risesWithCorrectedWordsWithSeveralErrors() {
        val core: MBoardCore = newCore(config = config)
        // 50 Korrekturen mit je 2 Fehlern in 14 Buchstaben: 50 weitere Fehler bei 50 × 13 Gelegenheiten
        (1..50).forEach { _ -> core.commit("wshrscheinlixh", "wahrscheinlich") }
        val q: Double = p.startRatePerLetter
        val k: Double = p.priorErrors / (p.followUpFactor * q)
        assertEquals((50.0 + k * p.followUpFactor * q) / (650.0 + k) / q, core.followUp(), 1e-9)
    }

    @Test fun singleErrorsKeepFloor() {
        val core: MBoardCore = newCore(config = config)
        (1..50).forEach { _ -> core.commit("wshrscheinlich", "wahrscheinlich") }
        // nur Gelegenheiten, keine weiteren Fehler: Quote fiele unter F₀ × q -> Untergrenze (Start)
        assertEquals(p.followUpFactor, core.followUp(), 1e-9)
    }

    @Test fun deletedCorrectionIsTakenBack() {
        val core: MBoardCore = newCore(config = config)
        core.commit("wshrscheinlixh", "wahrscheinlich")
        core.onUnlearned("wahrscheinlich", 0L)
        assertEquals(p.followUpFactor, core.followUp(), 1e-9)
    }
}
