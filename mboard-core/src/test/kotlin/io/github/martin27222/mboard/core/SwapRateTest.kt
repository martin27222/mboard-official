// WHAT: Verdreher ("ne" gemeint, "en" getippt): Quote = Verdreher ÷ gemeinte Buchstabenpaare (Gerät 2026-12-21, "eien" für "eine").
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

class SwapRateTest {
    private val config: CoreConfig = TEST_CONFIG
    private val halfLife: Double = config.halfLifeDays

    /** Vertippen "eien" -> "eine" ohne Fingerpunkte: genau der Schritt "ne vertauscht". */
    private fun MBoardCore.swapRate(): Double {
        val report: DecisionReport = Scoring.explain(input("eien", suggestions = listOf("eine")), scoringData(LanguageContext.NONE), config)
        return checkNotNull(report.details).candidates.first { it.word == "eine" }.typo.factor
    }

    @Test fun rateIsSwapsPerMeantLetterPair() {
        val core: MBoardCore = newCore(config = config)
        assertEquals(config.probability.swapped, core.swapRate(), 1e-12)
        // 300-mal "ne" gemeint, 1.700 weitere "n" (nach denen kein "e" kommt), davon 4-mal "en" statt "ne"
        core.meant.add("ne", 300.0, MeantObservation.PLAIN, 0L, halfLife)
        core.meant.add("nu", 1_700.0, MeantObservation.PLAIN, 0L, halfLife)
        core.typos.add(listOf(Edit.Swapped('n', 'e', 'i')), 4.0, 0L, halfLife)
        // K = 1 ÷ 0,2 % = 500: (4 + 1) ÷ (300 + 500) = 0,625 %; geteilt durch alle "n" wären es nur 0,2 %
        assertEquals(5.0 / 800.0, core.swapRate(), 1e-9)
    }

    @Test fun learnedSwapsDecideBetweenEineAndEinen() {
        // Zahlen aus dem Protokoll: H(eine) 5,85e-3, H(einen) 3,09e-3, "n fehlt" 1,16 % -> "eine" gewinnt ab 0,61 %
        val core: MBoardCore = newCore(config = config)
        val eine: () -> Double = { core.swapRate() * 5.85e-3 }
        val einen: Double = 1.16e-2 * 3.09e-3
        assertTrue(eine() < einen)
        core.meant.add("ne", 300.0, MeantObservation.PLAIN, 0L, halfLife)
        core.typos.add(listOf(Edit.Swapped('n', 'e', 'i')), 4.0, 0L, halfLife)
        assertTrue(eine() > einen)
    }
}
