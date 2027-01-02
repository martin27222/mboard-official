// WHAT: Streuungsphase: wie weit die Fingerpunkte der letzten Wörter um ihre gemeinte Taste streuen, als Faktor s auf die gelernte Streuung.
// WHY: in Eile oder beim Gehen streut der Finger breiter; nur so wirkt eine Phase auf "Taste statt Taste" mit Fingerpunkt (README_MBOARD_MODELL_VERTIPPEN.md).
package io.github.martin27222.mboard.core

import kotlin.math.hypot
import kotlin.math.sqrt

/** Werte der Phasen, einmal zum Entscheidungszeitpunkt gelesen: [factor] auf die Quoten ([TypingPhase]), [spreadScale] auf die Streuung ([SpreadPhase]). */
data class PhaseReading(val factor: Double, val spreadScale: Double) {
    companion object {
        val NONE: PhaseReading = PhaseReading(1.0, 1.0)
    }
}

/**
 * Modell: Fingerpunkt = Tastenmitte + Versatz + s × Glockenkurve(σ der Taste); Versatz und σ gelernt ([FingerOffsets]), nur s wandert.
 * Je übernommenem Wort: z = Abstand ÷ σ je Achse, Q = Σ z², N = Anzahl Werte; gleitend wie [TypingPhase] (α = 2 ÷ (N + 1), N = [ProbabilityConfig.phaseWords]).
 * s² = (a + Q) ÷ (a + N), a = [ProbabilityConfig.spreadPriorValues] Werte mit z² = 1.
 * WHY so: Schätzung einer unbekannten Streuung mit Vorwissen "wie immer" (Normalverteilung, Inverse-Gamma); σ ist aus allen Tipps gelernt
 *     (auch hektischen), s misst gegen genau dieses σ, also ist σ × s die Streuung jetzt; das Lernen braucht s daher nicht.
 * Verworfen: Anteil Basis wie [TypingPhase] (0,4), weil a schon das Vorwissen ist; doppelt gedämpft schätzte s 1,5 dauerhaft als 1,28 (Gegenprüfung PR 273, Fund 2).
 * Nur im Arbeitsspeicher, nie Buchstaben; Pause > [ProbabilityConfig.phaseResetMs] verwirft Q und N.
 */
class SpreadPhase {
    private var recent: Sums? = null
    private var lastMs: Long = 0L
    private var undo: Undo? = null

    private class Sums(val squares: Double, val values: Double)

    /** [typedKey]: Prüfsumme des Getippten.  WHY Prüfsumme: kein Wort im Speicher (Datenschutz). */
    private class Undo(val before: Sums?, val typedKey: Int)

    /** Faktor s auf die Streuung zum Zeitpunkt [nowMs]; 1 ohne Wort seit der letzten Pause. */
    @Synchronized
    fun scale(nowMs: Long, p: ProbabilityConfig): Double {
        val r: Sums = current(nowMs, p) ?: return 1.0
        val a: Double = p.spreadPriorValues
        return sqrt((a + r.squares) / (a + r.values))
    }

    /** Übernommenes Wort [committed] zu [typed] mit Fingerpunkten [touch] und gelernter Streuung [spreads]. */
    @Synchronized
    fun onCommitted(typed: String, committed: String, touch: TouchInput, spreads: KeySpreads, nowMs: Long, p: ProbabilityConfig) {
        val (squares, values) = squaredGaps(typed, committed, touch, spreads)
        if (values <= 0) return
        val before: Sums? = current(nowMs, p)
        undo = Undo(before, typed.hashCode())
        val keep: Double = 1.0 - 2.0 / (p.phaseWords + 1)
        recent = Sums(keep * (before?.squares ?: 0.0) + squares, keep * (before?.values ?: 0.0) + values)
        lastMs = nowMs
    }

    /**
     * Autokorrektur von [typed] zurückgenommen: war es das letzte Wort, zählt es nicht.
     * WHY nicht neu zum Getippten gemessen: die Fingerpunkte liegen hier nicht mehr vor; ein Wort weniger verschiebt s kaum.
     */
    @Synchronized
    fun onReverted(typed: String) {
        val last: Undo = undo?.takeIf { it.typedKey == typed.hashCode() } ?: return
        recent = last.before
        undo = null
    }

    private fun current(nowMs: Long, p: ProbabilityConfig): Sums? {
        if (recent != null && nowMs - lastMs > p.phaseResetMs) {
            recent = null
            undo = null // WHY: Q und N davor sind verworfen, das Zurücknehmen stellte sie wieder her
        }
        return recent
    }

    companion object {
        /**
         * Σ z² und Anzahl Werte (x und y je Buchstabe) zur Taste des übernommenen Buchstabens; nur an [Typos.letterForLetter]
         *     (wie [FingerOffsets.samples]), nur Buchstaben mit Taste und Fingerpunkt.  Punkte sind schon um den Versatz zurückgeschoben ([TouchInput.points]).
         * WHY ohne Abstände über [FingerOffsets.PLAUSIBLE_TAP]: dort war vermutlich eine andere Taste gemeint als zugeordnet (wie beim Lernen).
         */
        fun squaredGaps(typed: String, committed: String, touch: TouchInput, spreads: KeySpreads): Pair<Double, Int> {
            if (touch.points.size != typed.length) return 0.0 to 0
            val z2: List<Double> = Typos.letterForLetter(typed, committed).mapNotNull { index -> squaredGap(committed[index].lowercaseChar(), touch.points[index], touch, spreads) }
            return z2.sum() to 2 * z2.size
        }

        private fun squaredGap(meant: Char, point: KeyPoint?, touch: TouchInput, spreads: KeySpreads): Double? {
            if (point == null || meant !in touch.keys) return null
            val gap: KeyPoint = touch.gapTo(point, meant) ?: return null
            if (hypot(gap.x, gap.y) > FingerOffsets.PLAUSIBLE_TAP) return null
            val spread: KeySpread = spreads.of(meant)
            return (gap.x / spread.sdX) * (gap.x / spread.sdX) + (gap.y / spread.sdY) * (gap.y / spread.sdY)
        }
    }
}
