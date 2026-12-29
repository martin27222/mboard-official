// WHAT: Befunde der Gegenprüfung F7 (P0, P2, P3, P4, P6) als Fälle; README_MBOARD_MODELL_VERTIPPEN.md, README_MBOARD_MODELL_NEUE_WOERTER.md "Neue Folge".
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

class CrossCheckF7Test {
    private val config: CoreConfig = TEST_CONFIG

    private fun MBoardCore.counter(key: String): Double = meant.pointsOf(key, 0L, config.halfLifeDays)

    /** Befund 2: ein zurückgeholtes unbekanntes Wort ist ein neues Wort (ν). */
    @Test fun revertedUnknownWordCountsAsNew() {
        val core: MBoardCore = newCore(config = config)
        core.commit("Xinner", "Inner")
        core.onReverted("Xinner", { false }, context())
        core.commit("Xinner", "Xinner")
        assertTrue(core.meant.pointsIn(MeantCounts.NEW_WORDS_IN, null, 0L, config.halfLifeDays) > 0.0)
    }

    /** Befund 3: in kurzen Wörtern ist kein 2. Fehler lernbar, sie zählen nicht als Gelegenheit für F. */
    // WHY lettersPerTypo 3 fest: mit 2 (Standard) ist in "hais" ein 2. Fehler lernbar; der Fall prüft die Regel, nicht den Standard
    @Test fun shortWordsDoNotDiluteFollowUp() {
        val core: MBoardCore = newCore(config = config.copy(lettersPerTypo = 3))
        core.commit("hais", "haus")
        assertEquals(0.0, core.counter(MeantCounts.FOLLOW_UP_CHANCES))
    }

    /** Befund 4: Autokorrektur des Ersatzworts und Korrektur von Hand sind 2 Wörter mit eigener Fehlerzahl (1 und 2), nicht 1 Wort mit 3. */
    @Test fun replacedWordAndOwnTypoCountSeparately() {
        val core: MBoardCore = newCore(config = config)
        core.commit("Wohnubg", "Wohnung")
        core.onUnlearned("Wohnung", 0L)
        core.commit("Wohnubgs", "Wohnungs")
        // 2 Wörter × 7 Gelegenheiten, 1 weiterer Fehler (Wort mit 2 Fehlern)
        assertEquals(1.0 / 14.0, core.counter(MeantCounts.FOLLOW_UP_HITS) / core.counter(MeantCounts.FOLLOW_UP_CHANCES), 1e-12)
    }

    /** Befund 5: nur Groß/klein von Hand ersetzt zählt für die Quote Groß/klein. */
    @Test fun manualCaseOnlyReplacementCounts() {
        val core: MBoardCore = newCore(config = config)
        core.type("leben")
        core.onUnlearned("leben", 0L)
        core.type("Leben")
        assertTrue(core.counter(MeantCounts.SHIFT_MISSED) > 0.0)
    }

    /** Befund 7a: ein Mehrwort-Vorschlag, der nach mehr als 8 Wörtern gelöscht wird, nimmt sein Leerzeichen zurück. */
    @Test fun lateDeletedSpaceIsTakenBack() {
        val core: MBoardCore = newCore(config = config)
        core.commit("aufdem", "auf dem")
        (1..9).forEach { i -> core.commit("Wort" + "x".repeat(i), "Wort" + "x".repeat(i)) }
        core.onUnlearned("auf dem", 0L)
        assertEquals(0.0, core.counter(MeantCounts.SPACE_HITS))
    }

    /** Befund 7b: Zurücknehmen trifft nur die letzte Korrektur; die frühere bleibt löschbar. */
    @Test fun revertTakesBackOnlyTheLastOfTwoEqualCorrections() {
        val core: MBoardCore = newCore(config = config)
        core.commit("aufdem", "auf dem")
        core.commit("aufdem", "auf dem")
        core.onReverted("aufdem", { false }, context())
        core.onUnlearned("auf dem", 0L)
        assertEquals(0.0, core.counter(MeantCounts.SPACE_HITS))
    }

    /** Befund 7c: eine gelernte Quote ist höchstens 1. */
    @Test fun learnedRateIsAtMostOne() {
        assertEquals(1.0, LearnedRate.of(hits = 600.0, opportunities = 0.0, start = 0.002, priorErrors = 1.0, floorShare = 1.0))
    }
}
