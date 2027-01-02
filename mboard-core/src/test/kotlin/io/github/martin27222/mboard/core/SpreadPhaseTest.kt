// WHAT: Tests der Streuungsphase (SpreadPhase): Schätzung von s, Pause, Zurücknehmen, Anbindung im Kern und Wirkung auf die Glockenkurve.
package io.github.martin27222.mboard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp
import kotlin.math.sqrt

class SpreadPhaseTest {
    private val p: ProbabilityConfig = ProbabilityConfig()
    private val layout: Map<Char, KeyPoint> = mapOf('a' to KeyPoint(0.5, 0.5), 'b' to KeyPoint(1.5, 0.5), 'c' to KeyPoint(2.5, 0.5))
    private val spreads = KeySpreads(emptyMap(), KeySpread(0.3, 0.3))

    @Test fun offByDefault() {
        assertFalse(CoreConfig().spreadPhaseEnabled)
    }

    /** "abc" mit jedem Punkt [dx] rechts der Tastenmitte. */
    private fun touch(dx: Double, word: String = "abc"): TouchInput =
        TouchInput(word.map { layout.getValue(it).let { c -> KeyPoint(c.x + dx, c.y) } }, layout)

    private fun expected(squares: Double, values: Double): Double = sqrt((p.spreadPriorValues + squares) / (p.spreadPriorValues + values))

    @Test fun `ohne Wort ist s gleich 1`() {
        assertEquals(1.0, SpreadPhase().scale(0L, p), 0.0)
    }

    @Test fun `ein breit gestreutes Wort hebt s nach der Formel`() {
        val phase = SpreadPhase()
        phase.onCommitted("abc", "abc", touch(0.45), spreads, 0L, p)
        // je Buchstabe z² = (0,45 ÷ 0,3)² = 2,25 waagerecht, 0 senkrecht; 3 Buchstaben = 6 Werte
        assertEquals(expected(3 * 2.25, 6.0), phase.scale(1L, p), 1e-12)
        assertTrue(phase.scale(1L, p) > 1.0)
    }

    @Test fun `ruhige Tipps senken s unter 1`() {
        val phase = SpreadPhase()
        phase.onCommitted("abc", "abc", touch(0.0), spreads, 0L, p)
        assertEquals(expected(0.0, 6.0), phase.scale(1L, p), 1e-12)
        assertTrue(phase.scale(1L, p) < 1.0)
    }

    @Test fun `viele Woerter gleiten gegen das gleitende Mittel`() {
        val phase = SpreadPhase()
        repeat(300) { phase.onCommitted("abc", "abc", touch(0.45), spreads, it.toLong(), p) }
        val words: Double = (p.phaseWords + 1) / 2.0 // WHY Summe der Gewichte (1 − α)^k = 1 ÷ α
        assertEquals(expected(6.75 * words, 6.0 * words), phase.scale(300L, p), 1e-9)
    }

    @Test fun `Fehltipp zur Nachbartaste zaehlt zur gemeinten Taste`() {
        val phase = SpreadPhase()
        // "b" statt "a" getippt, Punkt 0,6 rechts der Mitte von a: z² = 4 für a, die anderen beiden 0
        val points = listOf(KeyPoint(1.1, 0.5), KeyPoint(1.5, 0.5), KeyPoint(2.5, 0.5))
        phase.onCommitted("bbc", "abc", TouchInput(points, layout), spreads, 0L, p)
        assertEquals(expected(4.0, 6.0), phase.scale(1L, p), 1e-12)
    }

    // Gegenprüfung PR 273, Fund 1: vertauschte Nachbartasten trafen genau, zählten aber als 2 Tipps 1 Taste daneben
    @Test fun `vertauschtes Paar zaehlt nicht, der Rest wie getroffen`() {
        val swapped = SpreadPhase()
        swapped.onCommitted("acb", "abc", TouchInput(listOf(layout.getValue('a'), layout.getValue('c'), layout.getValue('b')), layout), spreads, 0L, p)
        assertEquals(expected(0.0, 2.0), swapped.scale(1L, p), 1e-12)
    }

    @Test fun `andere Laenge, Punkte ueber 1,5 Tasten und fehlende Punkte zaehlen nicht`() {
        val phase = SpreadPhase()
        phase.onCommitted("ab", "abc", touch(0.45, "ab"), spreads, 0L, p)
        phase.onCommitted("abc", "abc", touch(1.6), spreads, 1L, p)
        phase.onCommitted("abc", "abc", TouchInput(listOf(null, null, null), layout), spreads, 2L, p)
        assertEquals(1.0, phase.scale(3L, p), 0.0)
        phase.onCommitted("abc", "abc", TouchInput(listOf(KeyPoint(0.95, 0.5), null, null), layout), spreads, 4L, p)
        assertEquals(expected(2.25, 2.0), phase.scale(5L, p), 1e-12)
    }

    @Test fun `Pause verwirft die Phase`() {
        val phase = SpreadPhase()
        phase.onCommitted("abc", "abc", touch(0.45), spreads, 0L, p)
        assertEquals(1.0, phase.scale(p.phaseResetMs + 1L, p), 0.0)
    }

    @Test fun `Zuruecknehmen nimmt nur das letzte Wort heraus`() {
        val phase = SpreadPhase()
        phase.onCommitted("abc", "abc", touch(0.0), spreads, 0L, p)
        val calm: Double = phase.scale(1L, p)
        phase.onCommitted("bbc", "abc", touch(0.45), spreads, 1L, p)
        phase.onReverted("abc") // nicht das letzte Getippte: ohne Wirkung
        assertTrue(phase.scale(2L, p) > calm)
        phase.onReverted("bbc")
        assertEquals(calm, phase.scale(2L, p), 1e-12)
    }

    @Test fun `Kern misst nach dem Uebernehmen, nicht ausgeschaltet, nicht ohne Lernen, nicht bei angetipptem Vorschlag`() {
        val config: CoreConfig = TEST_CONFIG.copy(spreadPhaseEnabled = true)
        val core: MBoardCore = newCore(config = config)
        core.onCommitted("abc", "abc", CommitKind.PICKED, false, null, { true }, NO_LANGUAGES, context(nowMs = 0L), touch(0.45))
        core.onCommitted("abc", "abc", CommitKind.DECIDED, false, null, { true }, NO_LANGUAGES, context(nowMs = 0L, fieldBlocksLearning = true), touch(0.45))
        assertEquals(1.0, core.learner.phase(1L, config).spreadScale, 0.0)
        core.onCommitted("abc", "abc", CommitKind.DECIDED, false, null, { true }, NO_LANGUAGES, context(nowMs = 0L), touch(0.45))
        val sd: Double = config.probability.defaultSpread
        assertEquals(expected(3 * (0.45 / sd) * (0.45 / sd), 6.0), core.learner.phase(1L, config).spreadScale, 1e-9)
        assertEquals(1.0, core.learner.phase(1L, config.copy(spreadPhaseEnabled = false)).spreadScale, 0.0)
        assertEquals(1.0, core.learner.phase(1L, config).factor, 0.0) // Fehlerphase bleibt davon unberührt (aus)
    }

    @Test fun `s streckt die Glockenkurve im Fehler-Modell`() {
        val core: MBoardCore = newCore(config = TEST_CONFIG)
        val language = LanguageContext(LanguageShares(mapOf("de" to 1.0)), NO_LANGUAGES)
        val point = KeyPoint(1.1, 0.5) // 0,6 von a, 0,4 von b
        val tap = TouchInput(listOf(point, layout.getValue('b'), layout.getValue('c')), layout)
        fun ratio(scale: Double): Double? {
            val data: ScoringData = core.scoringData(language, spreadScale = scale)
            val frequencies = FrequencyModel(input("bbc", touch = tap), data, TEST_CONFIG)
            return ProbabilityModel.errorModel(input("bbc", touch = tap), data, TEST_CONFIG, frequencies).keyRatio(tap, 0, 'b', 'a')
        }
        val sd: Double = TEST_CONFIG.probability.defaultSpread * 1.5
        assertEquals(exp(-(0.36 - 0.16) / (2 * sd * sd)), ratio(1.5) ?: error("kein Verhältnis"), 1e-12)
        assertTrue((ratio(1.5) ?: 0.0) > (ratio(1.0) ?: 1.0))
    }

    @Test fun `Tastenwahl streckt Streuung und Grundstreuung, Versatz nur mit Baustein`() {
        val tap = TapModel(OffsetEstimate(0.1, 0.0, emptyList(), capped = false), KeySpread(0.2, 0.3), KeySpread(0.3, 0.3))
        val scaled: TapModel = tap.forKeyChoice(TEST_CONFIG.copy(fingerOffsetEnabled = true), 1.5)
        assertEquals(KeySpread(0.2 * 1.5, 0.3 * 1.5), scaled.spread)
        assertEquals(KeySpread(0.3 * 1.5, 0.3 * 1.5), scaled.base)
        assertEquals(0.1, scaled.offset.x, 0.0)
        assertEquals(OffsetEstimate.NONE, tap.forKeyChoice(TEST_CONFIG.copy(fingerOffsetEnabled = false), 1.0).offset)
    }
}
