// WHAT: Vergessenes Zusatzzeichen je Schreibweise (Vorgabe Nutzer 2026-12-23): klein, groß mit Umschalttaste, groß am Satzanfang lernen eigene Quoten.
package io.github.martin27222.mboard.core

import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

class AccentCaseTest {
    private val config: CoreConfig = TEST_CONFIG
    private val p: ProbabilityConfig = config.probability
    private val halfLife: Double = config.halfLifeDays

    private fun MBoardCore.factor(typed: String, candidate: String, atSentenceStart: Boolean = false): Double =
        ErrorModel(typos, meant, corrections, spreads = null, nowMs = 0L, phaseFactor = 1.0, config = config, languagesOf = { emptyMap() }) { 0.0 }
            .weigh(typed, candidate, touch = null, atSentenceStart = atSentenceStart).weight.factor

    private fun observation(uses: List<AccentUse>): MeantObservation = MeantObservation.PLAIN.copy(accents = uses)

    private fun MBoardCore.observe(letter: Char, case: LetterCase, uses: Int, forgotten: Int) {
        val all: List<AccentUse> = List(uses) { AccentUse(letter, case, forgotten = it < forgotten) }
        meant.add("x", 1.0, observation(all), 0L, halfLife)
    }

    private fun points(core: MBoardCore, key: String): Double = core.meant.pointsOf(key, 0L, halfLife)

    @Test fun caseOfEachLetter() {
        assertEquals(listOf(LetterCase.SHIFTED, LetterCase.LOWER, LetterCase.LOWER, LetterCase.LOWER), LetterCase.of("Übel", atSentenceStart = false))
        assertEquals(LetterCase.SENTENCE_START, LetterCase.of("über", atSentenceStart = true).first())
        assertEquals(LetterCase.SENTENCE_START, LetterCase.of("Über", atSentenceStart = true).first())
        assertEquals(listOf(LetterCase.SENTENCE_START, LetterCase.SHIFTED, LetterCase.SHIFTED), LetterCase.of("aÖÄ", atSentenceStart = true))
        // "İ" wird klein zu 2 Zeichen: die Stellen bleiben die des klein geschriebenen Worts
        val dotted: String = "İä"
        assertEquals(dotted.lowercase(Locale.ROOT).length, LetterCase.of(dotted, atSentenceStart = false).size)
        assertEquals(LetterCase.LOWER, LetterCase.of(dotted, atSentenceStart = false).last())
    }

    @Test fun withoutOwnCountsEveryCaseHasTheLetterRate() {
        val core: MBoardCore = newCore(config = config)
        assertEquals(p.accentForgotten, core.factor("uber", "über"), 1e-12)
        assertEquals(p.accentForgotten, core.factor("Uber", "Über"), 1e-12)
        assertEquals(p.accentForgotten, core.factor("Uber", "Über", atSentenceStart = true), 1e-12)
    }

    @Test fun caseFactorIsLearnedOverAllLettersAndTheLetterOnTop() {
        val core: MBoardCore = newCore(config = config)
        core.observe('ü', LetterCase.SHIFTED, uses = 20, forgotten = 10)
        core.observe('ü', LetterCase.LOWER, uses = 80, forgotten = 0)
        val k: Double = p.accentPriorLetters
        val q: Double = p.accentForgotten
        // beobachtet ÷ erwartet; erwartet = Gelegenheiten × 10 ÷ 100
        val allCases: Double = (10.0 + k * q) / (100.0 + k)
        val shifted: Double = (10.0 + k * allCases) / (20.0 * 0.1 + k * allCases)
        // "ü" groß: eigene Zählung über dem Vorab-Wert q(ü) × Faktor groß
        assertEquals((10.0 + k * q * shifted) / (20.0 + k), core.factor("Uber", "Über"), 1e-12)
        // "ö" groß ohne eigene Zählung: Faktor groß aus "ü"
        assertEquals(q * shifted, core.factor("Ol", "Öl"), 1e-12)
        // klein nie vergessen: Faktor < 1, Untergrenze 1 × Startquote
        assertTrue((0.0 + k * allCases) / (80.0 * 0.1 + k * allCases) * q < p.learnedRateFloor * q)
        assertEquals(p.learnedRateFloor * q, core.factor("ol", "öl"), 1e-12)
        // Satzanfang ohne Zählung: Faktor 1
        assertEquals(q, core.factor("Ol", "Öl", atSentenceStart = true), 1e-12)
    }

    @Test fun oneObservationCountsOnceAndNeedsNoCaseDifference() {
        // Gegenprüfung 2026-12-23: Quote ÷ Quote gab Faktor 1,3 nur für groß, und die Beobachtung zählte auf Stufe Buchstabe und Schreibweise
        val core: MBoardCore = newCore(config = config)
        core.commit("Ubel", "Übel")
        val k: Double = p.accentPriorLetters
        val pooled: Double = (1.0 + k * p.accentForgotten) / (1.0 + k)
        val once: Double = (1.0 + k * pooled) / (1.0 + k)
        assertEquals(once, core.factor("Ubel", "Übel"), 1e-12)
        assertEquals(once, core.factor("ubel", "übel"), 1e-12)
        assertEquals(once, core.factor("Ubel", "Übel", atSentenceStart = true), 1e-12)
    }

    @Test fun onlyOneCaseObservedGivesFactorOne() {
        val core: MBoardCore = newCore(config = config)
        core.observe('ü', LetterCase.SHIFTED, uses = 40, forgotten = 30)
        // "ö" groß ohne eigene Zählung: Faktor 1, weil kein Vergleich mit klein vorliegt
        assertEquals(p.accentForgotten, core.factor("Ol", "Öl"), 1e-12)
    }

    @Test fun caseIsReadAtTheRightPlaceAfterDottedI() {
        val core: MBoardCore = newCore(config = config)
        core.observe('ü', LetterCase.SHIFTED, uses = 20, forgotten = 20)
        core.observe('ü', LetterCase.LOWER, uses = 20, forgotten = 0)
        // "İ" wird klein zu 2 Zeichen; das "ü" ist klein gemeint, nicht groß wie das "İ" davor
        assertEquals(core.factor("zmur", "zmür"), core.factor("İzmur", "İzmür"), 1e-12)
        assertTrue(core.factor("ZMUR", "ZMÜR") > core.factor("zmur", "zmür"))
    }

    @Test fun forgottenInBothSourcesIsOneHit() {
        val steps: List<PlacedEdit> = Typos.learnableSteps("Ubel", "Übel", config)
        assertEquals(listOf(AccentUse('ü', LetterCase.SHIFTED, forgotten = true)), Accents.uses("Übel", false, Accents.forgottenAt(steps + steps)))
    }

    @Test fun revertTakesCaseCountsBack() {
        val core: MBoardCore = newCore(config = config)
        core.autoCorrectAndRevert("Ubel", "Übel")
        assertEquals(0.0, points(core, MeantCounts.accentKey('ü', LetterCase.SHIFTED)), 1e-9)
        assertEquals(0.0, points(core, MeantCounts.accentForgottenKey('ü', LetterCase.SHIFTED)), 1e-9)
    }

    @Test fun commitCountsCaseAndForgottenLetter() {
        val core: MBoardCore = newCore(config = config)
        core.commit("Ubel", "Übel")
        core.commit("schon", "schön")
        assertEquals(1.0, points(core, MeantCounts.accentKey('ü', LetterCase.SHIFTED)), 1e-9)
        assertEquals(1.0, points(core, MeantCounts.accentForgottenKey('ü', LetterCase.SHIFTED)), 1e-9)
        assertEquals(1.0, points(core, MeantCounts.accentKey('ö', LetterCase.LOWER)), 1e-9)
        assertEquals(1.0, points(core, MeantCounts.accentForgottenKey('ö', LetterCase.LOWER)), 1e-9)
        // beide Schreibweisen gleich oft vergessen (je 1 von 1): kein Unterschied
        assertEquals(core.factor("ubel", "übel"), core.factor("Ubel", "Übel"), 1e-12)
    }

    @Test fun shiftAndAccentBothForgottenCountForUppercase() {
        val core: MBoardCore = newCore(config = config)
        core.commit("ubel", "Übel")
        assertEquals(1.0, points(core, MeantCounts.accentForgottenKey('ü', LetterCase.SHIFTED)), 1e-9)
        assertEquals(0.0, points(core, MeantCounts.accentKey('ü', LetterCase.LOWER)), 1e-9)
    }

    @Test fun sentenceStartLearnsOnlyWithSetting() {
        val on: CoreConfig = config.copy(learnSentenceStart = true)
        listOf(config to 0.0, on to 1.0).forEach { (setting, expected) ->
            val core: MBoardCore = newCore(config = setting)
            core.onCommitted("Ubel", "Übel", CommitKind.DECIDED, true, null, { false }, NO_LANGUAGES, context())
            assertEquals(expected, points(core, MeantCounts.accentForgottenKey('ü', LetterCase.SENTENCE_START)), 1e-9)
            assertEquals(0.0, points(core, MeantCounts.accentKey('ü', LetterCase.SHIFTED)), 1e-9)
        }
    }

    @Test fun subtractUndoesAdd() {
        val core: MBoardCore = newCore(config = config)
        val obs: MeantObservation = observation(listOf(AccentUse('ä', LetterCase.SHIFTED, forgotten = true)))
        core.meant.add("Ärger", 1.0, obs, 0L, halfLife)
        core.meant.subtract("Ärger", 1.0, obs, 0L, halfLife, config.deleteThreshold)
        assertEquals(0.0, points(core, MeantCounts.accentKey('ä', LetterCase.SHIFTED)), 1e-9)
        assertEquals(0.0, points(core, MeantCounts.accentForgottenKey('ä', LetterCase.SHIFTED)), 1e-9)
    }

    @Test fun forgottenAccentIsStillCorrectedAtEveryCase() {
        val dicts: LanguageSource = frequencies("de" to mapOf("Übel" to 120, "für" to 195))
        val core: MBoardCore = newCore(config = config).also { it.addOwnVocabulary(setOf("Übel", "für"), halfLife) }
        assertEquals(Decision.Correct("Übel"), core.decide(input("Ubel", suggestions = listOf("Übel")), dicts))
        assertEquals(Decision.Correct("für"), core.decide(input("fur", suggestions = listOf("für")), dicts))
        assertEquals(Decision.Correct("Übel"), core.decide(input("Ubel", atSentenceStart = true, suggestions = listOf("Übel")), dicts))
    }
}
