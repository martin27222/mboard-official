// WHAT: Satzzeichen nach dem Leerzeichen (Vorgabe Nutzer 2026-12-22).
package io.github.martin27222.mboard.core

import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class PunctuationSpacingTest {
    private fun moves(text: String, mark: Char): Boolean = PunctuationSpacing.movesBeforeSpace(mark, text)

    @Test fun sentenceMarksMoveToTheWord() {
        ".,!?…".forEach { assertTrue(moves("Wort ", it), "$it") }
        assertTrue(moves("Wort. ", '.'), "zweiter Punkt von ...")
        assertTrue(moves("(Wort) ", ','))
        assertTrue(moves("„Wort“ ", '.'))
    }

    @Test fun openingMarksAndOthersStay() {
        "([{„&€$-–/@#".forEach { assertFalse(moves("Wort ", it), "$it") }
    }

    @Test fun onlyAfterExactlyOneSpaceBehindAWord() {
        listOf("", " ", "Wort", "Wort  ", "Wort\n ", "- ", "( ").forEach { assertFalse(moves(it, ','), "'$it'") }
    }

    @Test fun closingMarksOnlyWhenOneIsOpen() {
        assertTrue(moves("das (Wort ", ')'))
        assertFalse(moves("das Wort ", ')'))
        assertFalse(moves("das (Wort) und ", ')'))
        assertFalse(moves("(alter Absatz\nWort ", ')'))
        assertTrue(moves("sagte \"Wort ", '"'))
        assertFalse(moves("sagte ", '"'))
        assertFalse(moves("sagte \"Wort\" und ", '"'))
        assertTrue(moves("sagte „Wort ", '“'))
        assertFalse(moves("sagte ", '“'))
        assertTrue(moves("sagte “Wort ", '”'))
        assertTrue(moves("sagte »Wort ", '«'))
        assertFalse(moves("sagte ", '»'))
    }

    @Test fun colonMovesOnlyWithTheNextSpace() {
        ":;".forEach { assertFalse(moves("Wort ", it), "könnte ein Smiley werden") }
        assertTrue(PunctuationSpacing.movesDelayedMark("Wort :"))
        assertTrue(PunctuationSpacing.movesDelayedMark("Wort ;"))
        listOf("Hallo :)", "Hallo :D", "Wort:", "Wort", ":", " :", "").forEach { assertFalse(PunctuationSpacing.movesDelayedMark(it), "'$it'") }
    }
}
