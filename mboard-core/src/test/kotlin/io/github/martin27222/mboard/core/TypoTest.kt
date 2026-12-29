// WHAT: Tippfehler-Schritte: Zerlegung in falschen, fehlenden, zusätzlichen und vertauschten Buchstaben.
package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Stufe 3: Fehler-Tabelle, Vorschläge ohne Korrektur des Originals, Ersetzen durch ein drittes Wort. */
class TypoTest {
    private val config = TEST_CONFIG
    private val core: MBoardCore = newCore()

    /** Punkte des Schritts unter seinem Schlüssel und unter dem Schlüssel mit Buchstabe davor. */
    private fun evidence(edit: Edit, core: MBoardCore = this.core): Double =
        core.typos.pointsOf(edit.key, 0L, config.halfLifeDays) + core.typos.pointsOf(edit.contextKey, 0L, config.halfLifeDays)

    private fun edits(typed: String, meant: String): List<Edit> = Typos.align(typed, meant) { 1.0 }.edits

    // ---------------------------------------------------------------- Schritte erkennen

    @Test fun wrongLettersWithLetterBefore() {
        assertEquals(listOf(Edit.Replaced('m', 'n', 'ä'), Edit.Replaced('h', 'g', 'n')), edits("wortlämhe", "Wortlänge"))
    }

    @Test fun missingExtraAndSwappedLetters() {
        assertEquals(listOf(Edit.Omitted('z', 'c')), edits("kowalcyk", "Kowalczyk"))
        assertEquals(listOf(Edit.Extra('l', 'a', 'l')), edits("halllo", "hallo"))
        assertEquals(listOf(Edit.Swapped('c', 'h', 's')), edits("shcön", "schön"))
        assertEquals(listOf(Edit.Replaced('g', 'h', Typos.START)), edits("gallo", "hallo"))
    }

    @Test fun equalWordsHaveNoEdits() = assertTrue(edits("Hallo", "hallo").isEmpty())

    @Test fun onlyPlausibleTyposAreLearnable() {
        assertEquals(1, Typos.learnable("scjön", "schön", config).size)
        assertTrue(Typos.learnable("abc", "xyz", config).isEmpty())
        assertTrue(Typos.learnable("x12", "x13", config).isEmpty())
        // WHY: Apostroph/Bindestrich innen sind Tasten wie Buchstaben (WordForms.isWordShaped), ihre Fehler werden gelernt
        assertEquals(1, Typos.learnable("dont", "don't", config).size)
        assertEquals(1, Typos.learnable("dpn't", "don't", config).size)
        assertTrue(Typos.learnable("dont'", "don't", config).isEmpty())
        assertTrue(Typos.learnable("scjön", "schön", TEST_CONFIG.copy(typosEnabled = false)).isEmpty())
    }

    // ---------------------------------------------------------------- Lernen

    private val jForH = Edit.Replaced('j', 'h', 'c')

    @Test fun autoCorrectionConfirmsItsEdits() {
        core.commit("scjön", "schön")
        // 1 Punkt unter "j statt h" + 1 Punkt unter "j statt h nach c"
        assertEquals(2.0, evidence(jForH), 1e-9)
        assertEquals(1.0, evidence(Edit.Replaced('j', 'h', 'a')), 1e-9)
    }

    @Test fun revertedAutoCorrectionConfirmsNothing() {
        core.autoCorrectAndRevert("scjön", "schön")
        assertEquals(0.0, evidence(jForH), 1e-9)
    }

    @Test fun nothingIsLearnedWhenSwitchedOff() {
        val off: MBoardCore = newCore(config = TEST_CONFIG.copy(typosEnabled = false))
        off.commit("scjön", "schön")
        assertEquals(0.0, evidence(jForH, off), 1e-9)
    }

    // Fertig-Kriterium Stufe 3: "wortlämhe" -> "Wortlänge".
    // WHY geänderte Erwartung (F8, Punkte-Modell entfernt, dem Nutzer gemeldet): das Punkte-Modell brauchte erst bestätigte Tippfehler
    //     (Mindestgewicht 0,5); das Wahrscheinlichkeitsmodell korrigiert schon mit 3 eigenen Nutzungen.
    @Test fun ownWordWinsWithFewUses() {
        repeat(3) { core.type("Wortlänge") }
        assertEquals(Decision.Correct("Wortlänge"), core.decide(input("wortlämhe")))
    }

    // ---------------------------------------------------------------- Ersetzen durch ein drittes Wort

    private val oForI = Edit.Replaced('o', 'i', 'h')

    @Test fun deletedCorrectionReplacedBySimilarWordConfirmsThatTypo() {
        core.commit("hoer", "hör")
        core.onUnlearned("hör", 0L)
        core.type("hier")
        // Punkte wie Zurücknehmen (von Hand berichtigt) unter beiden Schlüsseln
        assertEquals(2 * REVERT_POINTS, evidence(oForI), 1e-9)
        assertEquals(0.0, evidence(Edit.Omitted('e', 'o')), 1e-9)
        assertEquals(REVERT_POINTS, core.words.scoreAt("hier", 0L, config.halfLifeDays), 1e-9)
        assertEquals(1L, core.stats.get(Stats.REVERTED))
    }

    @Test fun revertedCorrectionEditedToSimilarWordConfirmsThatTypo() {
        core.autoCorrectAndRevert("hoer", "hör")
        core.type("hier")
        assertEquals(2 * REVERT_POINTS, evidence(oForI), 1e-9)
        assertEquals(1L, core.stats.get(Stats.REVERTED))
    }

    @Test fun unrelatedWordAfterDeletedCorrectionConfirmsNothing() {
        core.commit("hoer", "hör")
        core.onUnlearned("hör", 0L)
        core.type("auto")
        assertEquals(0, core.typos.size)
        assertEquals(1.0, core.words.scoreAt("auto", 0L, config.halfLifeDays), 1e-9)
        assertEquals(0L, core.stats.get(Stats.REVERTED))
    }

    @Test fun deletingTheThirdWordTakesItsTypoBack() {
        core.commit("hoer", "hör")
        core.onUnlearned("hör", 0L)
        core.type("hier")
        core.onUnlearned("hier", 0L)
        assertEquals(0.0, evidence(oForI), 1e-9)
    }

    @Test fun undoAndClearCoverTheTypoTable() {
        core.commit("scjön", "schön")
        core.undoLearningSince(0L, 0L)
        assertEquals(0, core.typos.size)
        core.commit("scjön", "schön")
        core.clearWords()
        assertEquals(0, core.typos.size)
    }
}
