// WHAT: Fehlerphase (Vorgabe Nutzer 2027-01-01): 40 % Basis, 60 % letzte 10 Wörter ÷ lange Quote, Pause 1 Minute, nur Fehlerzahl und Länge;
//     Funde der Gegenprüfung PR 264 (angetippt, Zurücknehmen, Gewohnheit, Start der langen Quote, Rechnung über decide) und PR 265/266 (Vorwissen, Fingerpunkt).
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class TypingPhaseTest {
    private val config: CoreConfig = TEST_CONFIG.copy(phaseEnabled = true)
    private val p: ProbabilityConfig = config.probability
    private val q0: Double = p.startRatePerLetter

    @Test fun offByDefault() {
        assertFalse(CoreConfig().phaseEnabled)
    }
    private val keep: Double = 1.0 - 2.0 / (p.phaseWords + 1)
    private val a: Double = p.phasePriorErrors
    private val k: Int = p.phaseStartWeightWords

    /** Lange Quote nach dem ersten Wort mit Fehler-Anteil [observed] (Startquote mit Gewicht [k] Wörtern). */
    private fun firstLong(observed: Double): Double = (k * q0 + observed) / (k + 1)

    /** Faktor aus gleitend gezählten Fehlern [errors] und Buchstaben [letters] der letzten Wörter und der langen Quote [longTerm]. */
    private fun expected(errors: Double, letters: Double, longTerm: Double): Double =
        p.phaseBaseShare + (1.0 - p.phaseBaseShare) * (a + errors) / (a + longTerm * letters)

    @Test
    fun `ohne Wort gilt die Basis`() {
        assertEquals(1.0, TypingPhase().factor(0L, p))
    }

    @Test
    fun `Wort mit Fehlern hebt den Faktor nach der Formel`() {
        val phase = TypingPhase()
        phase.onWord(errors = 1, letters = 5, nowMs = 0L, p = p)
        assertEquals(expected(1.0, 5.0, firstLong(0.2)), phase.factor(1_000L, p), 1e-12)
        assertTrue(phase.factor(1_000L, p) > 1.2)
    }

    @Test
    fun `Woerter ohne Fehler senken den Faktor unter 1`() {
        // WHY nicht bis zur Basis (geändert 2027-01-01, Fund 2 PR 265/266): wenige saubere Wörter bei kleiner Quote sind kaum ein Beleg für eine ruhige Phase
        val phase = TypingPhase()
        repeat(100) { phase.onWord(errors = 0, letters = 5, nowMs = it * 1_000L, p = p) }
        val letters: Double = 5.0 * (1.0 - Math.pow(keep, 100.0)) / (1.0 - keep)
        val longTerm: Double = (k * q0) / (k + 100) // WHY: α der langen Quote bleibt in den ersten 100 Wörtern 1 ÷ (n + k)
        assertEquals(expected(0.0, letters, longTerm), phase.factor(100_000L, p), 1e-9)
        assertTrue(phase.factor(100_000L, p) < 1.0)
    }

    @Test
    fun `ein Vertipper nach vielen sauberen Woertern hebt den Faktor hoechstens auf das Vorwissen`() {
        // Fund 2 (PR 265/266): 1 Fehler nach 240 sauberen Wörtern ergab Faktor 15
        val phase = TypingPhase()
        repeat(240) { phase.onWord(errors = 0, letters = 5, nowMs = it * 1_000L, p = p) }
        phase.onWord(errors = 1, letters = 4, nowMs = 240_000L, p = p)
        val limit: Double = p.phaseBaseShare + (1.0 - p.phaseBaseShare) * (a + 1.0) / a
        assertTrue(phase.factor(240_001L, p) in 1.0..limit, phase.factor(240_001L, p).toString())
    }

    @Test
    fun `nach einer Pause gilt wieder die Basis`() {
        val phase = TypingPhase()
        phase.onWord(errors = 2, letters = 4, nowMs = 0L, p = p)
        assertTrue(phase.factor(p.phaseResetMs, p) > 1.0)
        assertEquals(1.0, phase.factor(p.phaseResetMs + 1, p))
        phase.onWord(errors = 0, letters = 4, nowMs = p.phaseResetMs + 2, p = p)
        // WHY Fehler und Buchstaben ab 0: nach der Pause zählen nur die neuen Wörter
        val longTerm: Double = firstLong(0.5) * (k + 1) / (k + 2)
        assertEquals(expected(0.0, 4.0, longTerm), phase.factor(p.phaseResetMs + 3, p), 1e-12)
    }

    @Test
    fun `Zuruecknehmen zaehlt das letzte Wort ohne Fehler`() {
        val phase = TypingPhase()
        phase.onWord(errors = 2, letters = 4, nowMs = 0L, p = p, typedKey = "hsus".hashCode())
        val before: Double = phase.factor(1L, p)
        phase.onReverted("andrs", p) // WHY: ältere Korrektur, nicht das letzte Wort (Fund 2)
        assertEquals(before, phase.factor(1L, p))
        phase.onReverted("hsus", p)
        assertEquals(expected(0.0, 4.0, firstLong(0.0)), phase.factor(1L, p), 1e-12)
    }

    @Test
    fun `Faktor wirkt auf gelernte Quoten, nicht auf das Dichte-Verhaeltnis`() {
        val core: MBoardCore = newCore()
        fun factor(typed: String, touch: TouchInput?, phase: Double): Double = ErrorModel(core.typos, core.meant, core.corrections,
            spreads = touch?.let { KeySpreads(emptyMap(), KeySpread(0.3, 0.3)) }, nowMs = 0L,
            phaseFactor = phase, config = config, languagesOf = { emptyMap() }) { 0.0 }.weigh(typed, "haus", touch, atSentenceStart = false).weight.factor
        assertEquals(2.0 * factor("hasu", null, 1.0), factor("hasu", null, 2.0), 1e-12)
        // Fund 3 (PR 265/266): mit Fingerpunkt wiegt "s statt a" das Dichte-Verhältnis, der Faktor ändert es nicht
        val layout: Map<Char, KeyPoint> = mapOf('h' to KeyPoint(5.5, 1.5), 'a' to KeyPoint(0.5, 1.5), 's' to KeyPoint(1.5, 1.5), 'u' to KeyPoint(6.5, 0.5))
        val touch = TouchInput(listOf(KeyPoint(5.5, 1.5), KeyPoint(1.1, 1.5), KeyPoint(6.5, 0.5), KeyPoint(1.5, 1.5)), layout)
        assertEquals(factor("hsus", touch, 1.0), factor("hsus", touch, 2.0), 1e-12)
        assertTrue(factor("hsus", touch, 1.0) != factor("hsus", null, 1.0)) // WHY: belegt, dass der Fingerpunkt gerechnet wurde
    }

    @Test
    fun `Core zaehlt uebernommene Woerter, aber nicht in Feldern ohne Lernen und nicht ausgeschaltet`() {
        val core: MBoardCore = newCore(config = config)
        core.onCommitted("hsus", "haus", CommitKind.DECIDED, false, null, { it == "haus" }, NO_LANGUAGES, context(nowMs = 0L, fieldBlocksLearning = true))
        assertEquals(1.0, core.learner.phase(1L, config).factor)
        core.onCommitted("hsus", "haus", CommitKind.DECIDED, false, null, { it == "haus" }, NO_LANGUAGES, context(nowMs = 0L))
        assertEquals(expected(1.0, 4.0, firstLong(0.25)), core.learner.phase(1L, config).factor, 1e-12)
        assertEquals(1.0, core.learner.phase(1L, config.copy(phaseEnabled = false)).factor)
    }

    @Test
    fun `angetippte Vorschlaege zaehlen nicht`() {
        // Fund 1: Vorhersage ("" -> "haus") und Vervollständigung ("Ent" -> "Entscheidung") sind keine Tippfehler
        val core: MBoardCore = newCore(config = config)
        core.onCommitted("", "haus", CommitKind.PICKED, false, null, { true }, NO_LANGUAGES, context(nowMs = 0L))
        core.onCommitted("Ent", "Entscheidung", CommitKind.PICKED, false, null, { true }, NO_LANGUAGES, context(nowMs = 1L))
        assertEquals(1.0, core.learner.phase(2L, config).factor)
    }

    @Test
    fun `Umschreibung und vergessenes Zusatzzeichen zaehlen nicht`() {
        // Fund 3: Gewohnheit statt Phase
        fun factorAfter(typed: String, committed: String): Double = TypingPhase().apply { onCommitted(typed, committed, 0L, p) }.factor(1L, p)
        fun errorFree(letters: Int): Double = TypingPhase().apply { onWord(errors = 0, letters = letters, nowMs = 0L, p = p) }.factor(1L, p)
        assertEquals(errorFree(3), factorAfter("fuer", "für"), 1e-12)
        assertEquals(errorFree(6), factorAfter("musste", "müsste"), 1e-12)
        assertTrue(factorAfter("hsus", "haus") > 1.2)
    }

    @Test
    fun `Zuruecknehmen in Feldern ohne Lernen aendert nichts`() {
        // Fund 2: INVARIANT kein Lernen in Inkognito-Feldern, auch keine Fehlerphase
        val core: MBoardCore = newCore(config = config)
        core.onCommitted("hsus", "haus", CommitKind.DECIDED, false, null, { it == "haus" }, NO_LANGUAGES, context(nowMs = 0L))
        val before: Double = core.learner.phase(1L, config).factor
        core.onReverted("hsus", { false }, context(nowMs = 1L, fieldBlocksLearning = true))
        assertEquals(before, core.learner.phase(2L, config).factor)
    }

    @Test
    fun `gleichmaessiges Tippen liegt schon zu Beginn im Mittel bei 1`() {
        // Fund 4: vorher 0,72 bei 5 % Wörtern mit 1 Fehler in 5 Buchstaben (lange Quote begann bei der Startquote)
        val phase = TypingPhase()
        val factors: List<Double> = (0 until 200).map {
            phase.onWord(errors = if (it % 20 == 19) 1 else 0, letters = 5, nowMs = it * 1_000L, p = p)
            phase.factor(it * 1_000L + 1, p)
        }
        assertEquals(1.0, factors.average(), 0.15)
    }

    @Test
    fun `Fehlerphase wirkt auf die Entscheidung`() {
        // Fund 5: über decide mit Phase an; nach Wörtern mit Fehlern wiegt der Kandidat eines Tippfehlers mehr
        fun weightOfHaus(core: MBoardCore, nowMs: Long): Double {
            core.decide(input("hasu", original = "haus", nowMs = nowMs)) { originalView("haus", hasCorrection = true) }
            core.commit("hasu", "haus", context = context(nowMs = nowMs))
            return checkNotNull(core.decisionLog.decided().last().report.details).candidates.first { it.word == "haus" }.weight
        }
        val logged: CoreConfig = config.copy(decisionLogEnabled = true)
        val calm: Double = weightOfHaus(newCore(config = logged), 0L)
        val hurried: MBoardCore = newCore(config = logged)
        listOf("hsus" to "haus", "dsd" to "das", "ubd" to "und").forEachIndexed { i, (typed, meant) ->
            hurried.onCommitted(typed, meant, CommitKind.DECIDED, false, null, { it == meant }, NO_LANGUAGES, context(nowMs = i * 1_000L))
        }
        assertTrue(weightOfHaus(hurried, 3_000L) > calm)
    }
}
