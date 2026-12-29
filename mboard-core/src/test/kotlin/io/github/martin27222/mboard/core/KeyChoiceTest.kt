// WHAT: Tastenwahl nach Wahrscheinlichkeit: getroffene Taste ohne Daten, gelernter Versatz verschiebt die Grenze, breite Tasten ohne Vorteil.
package io.github.martin27222.mboard.core

import kotlin.math.exp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Tastenwahl nach Wahrscheinlichkeit: Kern, Bayes mit Normierung, Häufigkeit halb gleichverteilt, Shift als Taste davor, Zähler. */
class KeyChoiceTest {
    private val config = TEST_CONFIG

    /** v und b nebeneinander (untere Reihe), g darüber. */
    private val keys: Map<Char, KeyPoint> = mapOf('v' to KeyPoint(0.0, 0.0), 'b' to KeyPoint(1.0, 0.0), 'g' to KeyPoint(0.5, -1.0))

    private val plain = TapModel(OffsetEstimate.NONE, KeySpread(0.3, 0.3), KeySpread(0.3, 0.3))

    private fun input(x: Double, y: Double, hit: Char): KeyChoiceInput = KeyChoiceInput(KeyPoint(x, y), hit, null, keys)

    @Test fun coreKeepsHitKeyWhateverTheData() {
        val result: KeyChoiceResult = KeyChoice.choose(input(0.15, 0.1, 'v'), { plain }, { if (it == 'b') 0.99 else 0.005 }, config)
        assertEquals(KeyChoiceReason.CORE, result.reason)
        assertEquals('v', result.chosen)
    }

    // b wird meist 0,4 Tasten zu weit links getippt (Mitte 0,6): Punkt 0,35 (Rechteck v) liegt näher an b
    @Test fun learnedOffsetMovesTheBorder() {
        val shifted = TapModel(OffsetEstimate(-0.4, 0.0, emptyList(), capped = false), KeySpread(0.3, 0.3), KeySpread(0.3, 0.3))
        val result: KeyChoiceResult = KeyChoice.choose(input(0.35, 0.0, 'v'), { if (it == 'b') shifted else plain }, { 1.0 / 3 }, config)
        assertEquals(KeyChoiceReason.PROBABILITY, result.reason)
        assertEquals('b', result.chosen)
        assertTrue(result.changed)
        assertEquals(1.0, result.posteriors.values.sum(), 1e-9)
    }

    // Beispiel aus dem Chat (eine Achse genügt, y gleich): Punkt 0,3 neben v (σ 0,2), 0,7 neben b (σ 0,5) -> v, nur dank 1/σ
    @Test fun normalizedDensityDoesNotFavourWideKeys() {
        val narrow = TapModel(OffsetEstimate.NONE, KeySpread(0.2, 0.3), KeySpread(0.3, 0.3))
        val wide = TapModel(OffsetEstimate.NONE, KeySpread(0.5, 0.3), KeySpread(0.3, 0.3))
        val result: KeyChoiceResult = KeyChoice.choose(input(0.3, 0.0, 'v'), { if (it == 'b') wide else narrow }, { 1.0 / 3 }, config)
        assertEquals('v', result.chosen)
        val v: Double = exp(-0.5 * (0.3 / 0.2) * (0.3 / 0.2)) / 0.2
        val b: Double = exp(-0.5 * (0.7 / 0.5) * (0.7 / 0.5)) / 0.5
        val g: Double = exp(-0.5 * (0.2 / 0.2) * (0.2 / 0.2) - 0.5 * (1.0 / 0.3) * (1.0 / 0.3)) / 0.2
        assertEquals(v / (v + b + g), result.posteriors.getValue('v'), 1e-9)
    }

    @Test fun priorDecidesAtTheBorder() {
        val result: KeyChoiceResult = KeyChoice.choose(input(0.5, 0.0, 'v'), { plain }, { if (it == 'b') 0.6 else 0.2 }, config)
        assertEquals('b', result.chosen)
    }

    @Test fun tieKeepsHitKey() {
        val result: KeyChoiceResult = KeyChoice.choose(input(0.5, 0.0, 'b'), { plain }, { 1.0 / 3 }, config)
        assertEquals('b', result.chosen)
        assertTrue(!result.changed)
    }

    @Test fun keyOutOfReachIsIgnored() {
        val far: Map<Char, KeyPoint> = mapOf('v' to KeyPoint(0.0, 0.0), 'p' to KeyPoint(5.0, 0.0))
        val result: KeyChoiceResult = KeyChoice.choose(KeyChoiceInput(KeyPoint(0.4, 0.4), 'v', null, far), { plain }, { 0.5 }, config)
        assertEquals(KeyChoiceReason.ONLY_KEY, result.reason)
    }

    // ohne Daten: Gleichverteilung; mit Daten: halb gemessen, halb gleich
    @Test fun priorIsHalfwayToUniform() {
        val letters: Set<Char> = setOf('a', 'b', 'c', 'd')
        val empty: Map<Char, Double> = KeyPrior.of(letters, 'x', { 0.0 }, config)
        letters.forEach { assertEquals(0.25, empty.getValue(it), 1e-12) }
        val counts: Map<String, Double> = mapOf(MeantCounts.contextKey('a', 'x') to 1_000_000.0)
        val prior: Map<Char, Double> = KeyPrior.of(letters, 'x', { counts[it] ?: 0.0 }, config)
        assertEquals(0.5 + 0.125, prior.getValue('a'), 1e-3)
        assertEquals(0.125, prior.getValue('b'), 1e-3)
        assertEquals(1.0, prior.values.sum(), 1e-9)
    }

    @Test fun shiftAndWordStartUseWordStartCounts() {
        val counts: Map<String, Double> = mapOf(MeantCounts.contextKey('a', Typos.START) to 1_000.0)
        val letters: Set<Char> = setOf('a', 'b')
        val afterShift: Map<Char, Double> = KeyPrior.of(letters, FingerOffsets.SHIFT, { counts[it] ?: 0.0 }, config)
        assertEquals(KeyPrior.of(letters, FingerOffsets.WORD_START, { counts[it] ?: 0.0 }, config), afterShift)
        assertTrue(afterShift.getValue('a') > 0.7)
    }

    @Test fun prevKeyUsesShiftFlagFromTap() {
        assertEquals(FingerOffsets.SHIFT, FingerOffsets.prevKey("Haus", 0, shifted = true))
        assertEquals(FingerOffsets.WORD_START, FingerOffsets.prevKey("Haus", 0, shifted = false)) // Umschalt-Automatik
        assertEquals('h', FingerOffsets.prevKey("Haus", 1, shifted = false))
        assertEquals(FingerOffsets.SHIFT, FingerOffsets.prevKey("eBay", 1, shifted = true))
    }

    @Test fun unknownPrevUsesLetterFrequencyAlone() {
        val letters: Set<Char> = setOf('a', 'b')
        val counts: Map<String, Double> = mapOf(MeantCounts.letterKey('a') to 98.0, MeantCounts.contextKey('b', Typos.START) to 1_000.0)
        val prior: Map<Char, Double> = KeyPrior.of(letters, null, { counts[it] ?: 0.0 }, config)
        assertEquals(0.5 * 99.0 / 100.0 + 0.25, prior.getValue('a'), 1e-9)
    }

    @Test fun prevKeyAtTapFollowsSameRule() {
        assertEquals(FingerOffsets.SHIFT, FingerOffsets.prevKeyAtTap("", manualShift = true))
        assertEquals(FingerOffsets.WORD_START, FingerOffsets.prevKeyAtTap("", manualShift = false))
        assertEquals('h', FingerOffsets.prevKeyAtTap("H", manualShift = false))
        assertEquals(null, FingerOffsets.prevKeyAtTap(null, manualShift = false))
    }

    @Test fun samplesAfterShiftAreLearnedUnderShift() {
        val touch = TouchInput(listOf(KeyPoint(0.1, 0.0), KeyPoint(1.1, 0.0)), keys, listOf(OffsetEstimate.NONE, OffsetEstimate.NONE),
            shifted = listOf(true, false))
        val samples: List<TapSample> = FingerOffsets.samples("Vb", "Vb", touch)
        assertEquals(FingerOffsets.SHIFT, samples[0].key.prev)
        assertEquals('v', samples[1].key.prev)
    }

    @Test fun outcomeJudgesChangedLetters() {
        val changed = KeyChoiceResult('v', 'b', KeyChoiceReason.PROBABILITY, emptyMap())
        assertEquals(listOf(KeyChoiceOutcome.KEPT), KeyChoiceOutcome.judge("ab", "ab", listOf(null, changed)))
        assertEquals(listOf(KeyChoiceOutcome.UNDONE), KeyChoiceOutcome.judge("ab", "av", listOf(null, changed)))
        assertEquals(emptyList(), KeyChoiceOutcome.judge("ab", "abc", listOf(null, changed)))
        assertTrue(KeyChoiceOutcome.retypedAsHit(changed, 'V'))
        assertTrue(!KeyChoiceOutcome.retypedAsHit(changed, 'b'))
    }

    // Stufe 1 der Glockenkurve = Streuung des Fehler-Modells (eine Rechnung für beide)
    @Test fun modelSpreadMatchesErrorModelSpreadAtLevelOne() {
        val fingers = FingerOffsets(emptyList(), MemoryPersistence().fingers)
        fingers.add(List(40) { i -> TapSample(FingerKey(Posture.PORTRAIT, 'g', 'b'), if (i % 2 == 0) 0.2 else -0.2, 0.1) }, config)
        val model: TapModel = fingers.model(Posture.PORTRAIT, null, 'b', keys, config, 0.3)
        assertEquals(fingers.spreads(Posture.PORTRAIT, 0.3).of('b'), model.spread)
        val withPrev: TapModel = fingers.model(Posture.PORTRAIT, 'g', 'b', keys, config, 0.3)
        assertTrue(withPrev.spread.sdX > 0.0)
    }

    /** Untere Reihe: v b n m, darunter Leertaste (Mitte 2,5 / 1, 5 Tasten breit → Zusatz-Halbbreite 2), Punkt rechts daneben. */
    private val bottom: Map<Char, KeyPoint> = mapOf(
        'v' to KeyPoint(1.0, 0.0), 'b' to KeyPoint(2.0, 0.0), 'n' to KeyPoint(3.0, 0.0), 'm' to KeyPoint(4.0, 0.0),
        FingerOffsets.SPACE to KeyPoint(2.5, 1.0), FingerOffsets.PERIOD to KeyPoint(5.5, 1.0),
    )
    private val spans: Map<Char, Double> = mapOf(FingerOffsets.SPACE to 2.0)

    private fun bottomInput(x: Double, y: Double, hit: Char, prev: Char? = null): KeyChoiceInput =
        KeyChoiceInput(KeyPoint(x, y), hit, prev, bottom, spans)

    // überall auf der Leertaste mitten in der Höhe: Kern, auch weit links (wäre zur Mitte 2 Tasten weg)
    @Test fun wholeSpaceBarIsCore() {
        val result: KeyChoiceResult = KeyChoice.choose(bottomInput(0.6, 1.1, FingerOffsets.SPACE), { plain }, { 1.0 / 6 }, config)
        assertEquals(KeyChoiceReason.CORE, result.reason)
    }

    // Beispiel des Nutzers: Punkt an der Grenze b/Leertaste; Leertaste wird meist zu hoch getippt -> Leertaste; b meist zu tief -> b.
    // Häufigkeit wie im Alltag: Leertaste deutlich häufiger als b (sonst verliert die breite Taste wegen ihrer kleineren Dichte je Stelle)
    private val spacePrior: (Char) -> Double = { if (it == FingerOffsets.SPACE) 0.3 else 0.1 }

    @Test fun borderBetweenLetterAndSpaceFollowsLearnedOffsets() {
        val high = TapModel(OffsetEstimate(0.0, -0.3, emptyList(), capped = false), KeySpread(0.3, 0.3), KeySpread(0.3, 0.3))
        val low = TapModel(OffsetEstimate(0.0, 0.3, emptyList(), capped = false), KeySpread(0.3, 0.3), KeySpread(0.3, 0.3))
        val spaceHigh: KeyChoiceResult = KeyChoice.choose(bottomInput(2.0, 0.5, 'b'), { if (it == FingerOffsets.SPACE) high else plain }, spacePrior, config)
        assertEquals(FingerOffsets.SPACE, spaceHigh.chosen)
        val bLow: KeyChoiceResult = KeyChoice.choose(bottomInput(2.0, 0.5, FingerOffsets.SPACE), { if (it == 'b') low else plain }, spacePrior, config)
        assertEquals('b', bLow.chosen)
    }

    // breite Taste: Dichte auf ihre Fläche normiert (je Stelle kleiner als bei einer Normaltaste gleicher Streuung)
    @Test fun wideKeyDensityIsNormalizedToItsWidth() {
        val result: KeyChoiceResult = KeyChoice.choose(bottomInput(2.0, 0.5, 'b'), { plain }, { 1.0 / 6 }, config)
        val b: Double = exp(-0.5 * (0.5 / 0.3) * (0.5 / 0.3)) / 0.3
        val space: Double = exp(-0.5 * (0.5 / 0.3) * (0.5 / 0.3)) / 0.3 * (kotlin.math.sqrt(2 * Math.PI) * 0.3) / (4.0 + kotlin.math.sqrt(2 * Math.PI) * 0.3)
        assertEquals('b', result.chosen)
        assertEquals(space / b, result.posteriors.getValue(FingerOffsets.SPACE) / result.posteriors.getValue('b'), 1e-9)
    }

    @Test fun separatorTapIsLearnedVerticalOnlyForSpace() {
        val touch = TouchInput(listOf(KeyPoint(1.0, 0.0), KeyPoint(2.0, 0.0)), bottom.filterKeys { it.isLetter() },
            listOf(OffsetEstimate.NONE, OffsetEstimate.NONE),
            separator = SeparatorTap(FingerOffsets.SPACE, KeyPoint(0.9, 0.8), bottom.getValue(FingerOffsets.SPACE), shifted = false))
        val sample: TapSample = FingerOffsets.samples("vb", "vb", touch).last()
        assertEquals(FingerKey(Posture.PORTRAIT, 'b', FingerOffsets.SPACE), sample.key)
        assertEquals(0.0, sample.dx, 1e-12)
        assertEquals(-0.2, sample.dy, 1e-9)
    }

    // Leertaste zählt nicht in die Gesamtstreuung (waagerecht nicht gemessen)
    @Test fun spaceIsExcludedFromTotalSpread() {
        val fingers = FingerOffsets(emptyList(), MemoryPersistence().fingers)
        fingers.add(List(40) { i -> TapSample(FingerKey(Posture.PORTRAIT, 'g', 'b'), if (i % 2 == 0) 0.2 else -0.2, 0.0) }, config)
        val before: KeySpread = fingers.spreads(Posture.PORTRAIT, 0.3).fallback
        fingers.add(List(400) { TapSample(FingerKey(Posture.PORTRAIT, 'b', FingerOffsets.SPACE), 0.0, 0.0) }, config)
        assertEquals(before, fingers.spreads(Posture.PORTRAIT, 0.3).fallback)
    }

    @Test fun wordEndCountsAsSpaceAfterLastLetter() {
        val counts = MeantCounts(WordStore(emptyList(), MemoryWordSink(), Journal(emptyList(), MemoryJournalSink())))
        counts.add("Haus", 1.0, MeantObservation.PLAIN, 0L, 90.0)
        assertEquals(1.0, counts.pointsOf(MeantCounts.contextKey(FingerOffsets.SPACE, 's'), 0L, 90.0), 1e-9)
        assertEquals(1.0, counts.pointsOf(MeantCounts.letterKey(FingerOffsets.SPACE), 0L, 90.0), 1e-9)
    }

    // Wortanfang (= Leerzeichen) hat keine Stufe 2, auch wenn die Leertaste wählbar ist: n nach b (Nachbar der Leertaste) wirkt nicht
    @Test fun wordStartHasNoNeighbourStageAlthoughSpaceIsAKey() {
        val core: MBoardCore = newCore(config = TEST_CONFIG.copy(fingerHalfTaps = 0.0))
        core.fingers.add(List(200) { TapSample(FingerKey(Posture.PORTRAIT, 'm', 'n'), 0.0, 0.0) }, core.config)
        core.fingers.add(List(50) { TapSample(FingerKey(Posture.PORTRAIT, 'b', 'n'), -0.45, 0.0) }, core.config)
        val result: KeyChoiceResult? = core.chooseKey(Posture.PORTRAIT, bottomInput(2.4, 0.0, 'b', FingerOffsets.WORD_START), 0L)
        assertEquals('b', result?.chosen)
    }
}
