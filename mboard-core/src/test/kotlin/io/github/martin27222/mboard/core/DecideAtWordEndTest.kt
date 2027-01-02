// WHAT: Rechnen nur am Wortende: je Taste keine Rechnung und kein Protokoll, Punkte-Buchhaltung läuft weiter, Ergebnis je Wort wie je Taste.
package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DecideAtWordEndTest {
    private val typed = "peinzipiell"
    private val whole: DecisionInput = input(typed, original = "prinzipiell", suggestions = listOf("prinzipiell", "peinlich"))

    private fun core(config: CoreConfig): MBoardCore =
        newCore(config = config).apply { words.add("prinzipiell", 5.0, 0L, TEST_CONFIG.halfLifeDays, emptyMap()) }

    @Test fun standardDecidesOnlyAtWordEnd() {
        assertFalse(CoreConfig().decideWhileTyping)
        val core: MBoardCore = core(TEST_CONFIG.copy(decideWhileTyping = false, decisionLogEnabled = true))
        assertEquals(Decision.KeepTyped, core.decide(whole.copy(atWordEnd = false)) { originalView("prinzipiell", hasCorrection = true) })
        core.commit(typed, typed)
        assertTrue(core.decisionLog.decided().isEmpty()) // WHY: ohne Rechnung auch kein Protokoll-Eintrag
        assertEquals(Decision.Correct("prinzipiell"), core.decide(whole))
    }

    @Test fun decidesOnEveryKeyWhenSwitchedOn() {
        val core: MBoardCore = core(TEST_CONFIG.copy(decideWhileTyping = true))
        assertEquals(Decision.Correct("prinzipiell"), core.decide(whole.copy(atWordEnd = false)))
    }

    @Test fun fieldWithoutAutocorrectStillLearnsWithoutDecisionAtWordEnd() {
        // Fund 1 (Gegenprüfung PR 265/266): dort übernimmt das Feld ohne Rechnung am Wortende; vorher 0 statt 20 Punkte für 20-mal "Kaffeeklatsch"
        val core: MBoardCore = newCore(config = TEST_CONFIG.copy(decideWhileTyping = false))
        repeat(20) { i ->
            core.decide(input("Kaffeeklatsch", nowMs = i * 1_000L, correctionAllowed = false).copy(atWordEnd = false))
            core.commit("Kaffeeklatsch", "Kaffeeklatsch", context = context(nowMs = i * 1_000L))
        }
        assertTrue(core.words.scoreAt("Kaffeeklatsch", 20_000L, TEST_CONFIG.halfLifeDays) > 10.0)
    }

    @Test fun keyWithoutDecisionStillWithdrawsPointsOfEditedRevertedWord() {
        // WHY: je Taste läuft ohne Rechnung die Buchhaltung weiter; das bearbeitete zurückgeholte Wort verliert seinen Punkt ("Lübecknél")
        val core: MBoardCore = newCore(config = TEST_CONFIG.copy(decideWhileTyping = false))
        core.autoCorrectAndRevert("Lübecknel", "Lübeck el")
        assertTrue(core.words.scoreAt("Lübecknel", 0L, TEST_CONFIG.halfLifeDays) > 0.0)
        assertEquals(Decision.KeepTyped, core.decide(input("Lübecknél").copy(atWordEnd = false)))
        assertEquals(0.0, core.words.scoreAt("Lübecknel", 0L, TEST_CONFIG.halfLifeDays))
    }

    @Test fun wholeWordDecisionIsSameWithoutDecisionsForItsBeginnings() {
        // WHY: Beleg, dass die Fallliste ihr Ergebnis je Wort behält; übernommen wurde immer nur die Entscheidung fürs ganze Wort
        val perKey: MBoardCore = core(TEST_CONFIG.copy(decideWhileTyping = true))
        (1 until typed.length).forEach { perKey.decide(input(typed.take(it)).copy(atWordEnd = false)) }
        assertEquals(core(TEST_CONFIG).decide(whole), perKey.decide(whole))
    }
}
