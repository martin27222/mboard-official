// WHAT: Entscheidung der Autokorrektur im Ablauf: Schutz nach Zurücknehmen, Verlängerung je Nutzung, Satzanfang.
package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertEquals

class DecisionTest {
    private val core: MBoardCore = newCore()
    private fun typeTimes(word: String, times: Int, nowMs: Long = 0L) = repeat(times) { core.type(word, nowMs) }

    // Abnahme Stufe 1: "Ausser" einmal zurückgeändert -> bleibt stehen.
    // WHY geänderte Erwartung (F8, Punkte-Modell entfernt, dem Nutzer gemeldet): die feste Schutzfrist (37 Tage bis Score 1,5) gab es nur im
    //     Punkte-Modell; das Wahrscheinlichkeitsmodell wiegt den bewussten Punkt (B × bewusst), der langsam verblasst.
    @Test fun ausserStaysAfterRevert() {
        core.autoCorrectAndRevert(typed = "Ausser", corrected = "Außer")
        assertEquals(Decision.KeepTyped, core.decide(input("Ausser", original = "Außer", nowMs = 0L)))
        assertEquals(Decision.KeepTyped, core.decide(input("Ausser", original = "Außer", nowMs = 38 * DAY_MS)))
    }

    @Test fun everyFurtherUseExtendsProtection() {
        core.autoCorrectRevertAndContinue(typed = "Ausser", corrected = "Außer", finalWord = "Ausser")
        core.type("Ausser", nowMs = 30 * DAY_MS)
        assertEquals(Decision.KeepTyped, core.decide(input("Ausser", original = "Außer", nowMs = 100 * DAY_MS)))
    }

    @Test fun sentenceStartIsProtectedByLowerForm() {
        typeTimes("ausser", 3)
        assertEquals(Decision.KeepTyped, core.decide(input("Ausser", original = "Außer", atSentenceStart = true)))
    }

    // Abnahme Stufe 1: "kowalcyk" bei Score 3 für "Kowalczyk" ergibt "Kowalczyk"
    @Test fun kowalcykBecomesKowalczyk() {
        typeTimes("Kowalczyk", 3)
        assertEquals(Decision.Correct("Kowalczyk"), core.decide(input("kowalcyk")))
        assertEquals(Decision.Correct("Kowalczyk"), core.decide(input("kowalcyk", original = "Kowalski")))
        assertEquals(Decision.Correct("Kowalczyk"), core.decide(input("kowalczyk")))
    }

    @Test fun sentenceStartCapitalizesOwnCandidate() {
        typeTimes("hallo", 3)
        assertEquals(Decision.Correct("Hallo"), core.decide(input("Hsllo", atSentenceStart = true)))
    }

    // Fehler aus dem Alltag: von Hand groß getippt (Automatik aus), klein gelernt -> wurde klein korrigiert
    @Test fun capitalTypedWordIsNeverCorrectedToLowerOwnWord() {
        typeTimes("xyzab", 3)
        assertEquals(Decision.KeepTyped, core.decide(input("Xyzab")))
        assertEquals(Decision.Correct("Xyzab"), core.decide(input("Xyzsb")))
    }

    @Test fun sentenceStartCapitalizesTypedWord() {
        assertEquals(Decision.Correct("Hallo"), core.decide(input("hallo", typedInDictionary = true, atSentenceStart = true)))
        assertEquals(Decision.KeepTyped, core.decide(input("Hallo", typedInDictionary = true, atSentenceStart = true)))
    }

    // Bewertung aus: das Original entscheidet, sein Ziel wird trotzdem großgeschrieben
    @Test fun sentenceStartCapitalizesOriginalCorrection() {
        core.config = TEST_CONFIG.copy(scoringEnabled = false)
        assertEquals(Decision.Correct("Hallo"), core.decide(input("hsllo", original = "hallo", atSentenceStart = true)))
    }

    @Test fun sentenceStartCapitalizesProtectedWord() {
        typeTimes("xyzab", 3)
        assertEquals(Decision.Correct("Xyzab"), core.decide(input("xyzab", original = "xyz", atSentenceStart = true)))
    }

    @Test fun sentenceStartKeepsInnerCapitalsAndNumbers() {
        assertEquals(Decision.KeepTyped, core.decide(input("iPhone", typedInDictionary = true, atSentenceStart = true)))
        assertEquals(Decision.KeepTyped, core.decide(input("3d", atSentenceStart = true)))
    }

    @Test fun sentenceStartCapitalizationRespectsSwitchAndBlocks() {
        assertEquals(Decision.KeepTyped, core.decide(input("hallo", atSentenceStart = true, appMode = AppMode.NO_CORRECT)))
        assertEquals(Decision.UseOriginal, core.decide(input("hallo", atSentenceStart = true, correctionAllowed = false)))
        core.config = TEST_CONFIG.copy(capitalizeSentenceStart = false)
        assertEquals(Decision.KeepTyped, core.decide(input("hallo", typedInDictionary = true, atSentenceStart = true)))
    }

    @Test fun shortOrNonLetterWordsGetNoOwnCandidates() {
        typeTimes("ab", 5)
        typeTimes("abcd", 5)
        assertEquals(Decision.KeepTyped, core.decide(input("ac")))
        assertEquals(Decision.KeepTyped, core.decide(input("abc1")))
        // WHY keine Sperre mehr für Großbuchstaben (Vorgabe Nutzer 2026-12-14): auch "ABCE" bekommt Kandidaten; Entscheidung → FormerRuleCasesTest
        assertEquals(OwnCandidateBlock.NONE, Candidates.shapeBlock("ABCE", core.config))
    }

    /** WHY: Apostroph/Bindestrich im Wort zählen wie Buchstaben (Messung EN 2026-12-23: 1.080 Fehler, weil "dpn't" keine Kandidaten bekam). */
    @Test fun innerApostropheOrHyphenGetsCandidates() {
        listOf("dpn't", "E-Nail").forEach { assertEquals(OwnCandidateBlock.NONE, Candidates.shapeBlock(it, core.config), it) }
        listOf("dont'", "'dont", "max@x.org").forEach { assertEquals(OwnCandidateBlock.NOT_WORD_SHAPED, Candidates.shapeBlock(it, core.config), it) }
        typeTimes("don't", 5)
        assertEquals(Decision.Correct("don't"), core.decide(input("dpn't")))
    }

    @Test fun noCorrectionInExcludedApp() {
        typeTimes("Kowalczyk", 3)
        listOf(AppMode.NO_CORRECT, AppMode.NO_LEARN_NO_CORRECT).forEach { mode ->
            assertEquals(Decision.KeepTyped, core.decide(input("kowalcyk", original = "Kowalski", appMode = mode)))
        }
        assertEquals(Decision.Correct("Kowalczyk"), core.decide(input("kowalcyk", appMode = AppMode.NO_LEARN)))
    }

    @Test fun originalDecidesWhenCorrectionNotAllowedOrScoringOff() {
        typeTimes("Kowalczyk", 3)
        assertEquals(Decision.UseOriginal, core.decide(input("kowalcyk", correctionAllowed = false)))
        core.config = TEST_CONFIG.copy(scoringEnabled = false)
        assertEquals(Decision.UseOriginal, core.decide(input("kowalcyk")))
        assertEquals(Decision.UseOriginal, core.decide(input("Kowalczyk", original = "Kowalski")))
    }

    @Test fun appRulesDefaultAndRemoval() {
        assertEquals(AppMode.NORMAL, core.appRules.modeFor("org.example.app"))
        assertEquals(AppMode.NORMAL, core.appRules.modeFor(null))
        core.appRules.set("org.example.app", AppMode.NO_LEARN)
        assertEquals(AppMode.NO_LEARN, core.appRules.modeFor("org.example.app"))
        core.appRules.set("org.example.app", AppMode.NORMAL)
        assertEquals(emptyMap(), core.appRules.snapshot())
    }

}
