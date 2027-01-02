// WHAT: Fehlerphase: gleitende Fehlerquote der letzten Wörter als Faktor auf die gelernten Fehlerquoten ([ErrorModel]), z.B. in Eile oder beim Gehen.
// WHY: Tippfehler kommen in Phasen (Nutzer 2027-01-01); nur im Arbeitsspeicher, nach einer Pause verworfen (README_MBOARD_MODELL_VERTIPPEN.md).
package io.github.martin27222.mboard.core

/**
 * Faktor = Anteil Basis + (1 − Anteil Basis) × (a + E) ÷ (a + lange Quote × L), a = [ProbabilityConfig.phasePriorErrors].  E, L: Fehler und
 *     Buchstaben der letzten Wörter, je Wort gleitend abgezählt: E ← (1 − α) × E + Fehler, α = 2 ÷ (N + 1), N = [ProbabilityConfig.phaseWords].
 * WHY so: Schätzung des Quoten-Verhältnisses mit Vorwissen "wie immer" (Gamma-Poisson, a erwartete Fehler); ein einzelner Vertipper hebt es
 *     höchstens auf (a + 1) ÷ a, eine echte Phase (viele Fehler) zählt wie kurze ÷ lange Quote.  Vorher kurze ÷ lange Quote ohne Vorwissen:
 *     1 Fehler nach 240 sauberen Wörtern ergab Faktor 15 und kippte richtige Wörter (Gegenprüfung PR 265/266, Fund 2).
 * Lange Quote gleitend je Wort: q ← (1 − α) × q + α × Fehler ÷ Buchstaben, N = [ProbabilityConfig.phaseBaseWords].
 * Lange Quote beginnt bei der Startquote je Buchstabe mit dem Gewicht von k = [ProbabilityConfig.phaseStartWeightWords] Wörtern: α = max(2 ÷ (N + 1),
 *     1 ÷ (n + k)) für das n-te Wort seit dem Start, also bis dahin (k × Startquote + Summe der Fehler-Anteile) ÷ (k + n).
 *     WHY: sonst zieht die Startquote (alle Fehler, auch unbemerkte) die lange Quote rund 500 Wörter nach oben, der Faktor läge unter 1 (Gegenprüfung PR 264, Fund 4).
 * E und L beginnen (auch nach einer Pause) bei 0: Faktor 1.
 * WHY lange Quote als Basis statt Startquote: gezählt werden nur bemerkte Fehler (wie bei den gelernten Quoten); gegen die Startquote läge der
 *     Faktor bei gleichmäßigem Tippen dauerhaft unter 1.  So ist er im Mittel 1 und zeigt nur die Abweichung der letzten Wörter.
 * Verworfen: Wörter speichern, weil je Wort nur Fehlerzahl und Länge gebraucht werden (Datenschutz).
 */
class TypingPhase {
    /** Fehler und Buchstaben der letzten Wörter (E, L); null = kein Wort seit der letzten Pause. */
    private var recent: Recent? = null
    private var longTerm: Double? = null
    private var lastMs: Long = 0L
    private var words: Int = 0
    private var undo: Undo? = null

    /** Stand vor dem letzten Wort, für [onReverted]; [typedKey]: Prüfsumme des Getippten.  WHY Prüfsumme: kein Wort im Speicher (Datenschutz). */
    private class Undo(val recent: Recent, val longTerm: Double, val letters: Int, val words: Int, val typedKey: Int?)

    private class Recent(val errors: Double, val letters: Double)

    /** Faktor zum Zeitpunkt [nowMs]; 1 ohne Wort seit der letzten Pause. */
    @Synchronized
    fun factor(nowMs: Long, p: ProbabilityConfig): Double {
        val r: Recent = current(nowMs, p) ?: return 1.0
        val base: Double = longTerm ?: p.startRatePerLetter
        val a: Double = p.phasePriorErrors
        return p.phaseBaseShare + (1.0 - p.phaseBaseShare) * (a + r.errors) / (a + base * r.letters)
    }

    /** Übernommenes Wort: Fehler = Schritte [typed] → [committed] ohne Groß/klein ([errorsOf]). */
    @Synchronized
    fun onCommitted(typed: String, committed: String, nowMs: Long, p: ProbabilityConfig) {
        onWord(errorsOf(typed, committed), committed.length, nowMs, p, typed.hashCode())
    }

    /** Übernommenes Wort mit [errors] Tippfehlern in [letters] Buchstaben; [typedKey] für [onReverted], null = nicht zurücknehmbar. */
    @Synchronized
    fun onWord(errors: Int, letters: Int, nowMs: Long, p: ProbabilityConfig, typedKey: Int? = null) {
        if (letters <= 0) return
        val base: Double = longTerm ?: p.startRatePerLetter
        val before = Undo(current(nowMs, p) ?: Recent(0.0, 0.0), base, letters, words, typedKey)
        undo = before
        apply(before, errors, p)
        lastMs = nowMs
    }

    /**
     * Autokorrektur von [typed] zurückgenommen: war es das letzte Wort, zählt es ohne Fehler.
     * WHY nur beim letzten Wort: eine ältere Korrektur (bis 15 Wörter zurück) löschte sonst den Fehler des letzten (Gegenprüfung PR 264, Fund 2).
     */
    @Synchronized
    fun onReverted(typed: String, p: ProbabilityConfig) {
        val before: Undo = undo?.takeIf { it.typedKey == typed.hashCode() } ?: return
        apply(before, 0, p)
        undo = null
    }

    private fun apply(before: Undo, errors: Int, p: ProbabilityConfig) {
        val observed: Double = errors.toDouble() / before.letters
        val keep: Double = 1.0 - 2.0 / (p.phaseWords + 1)
        words = before.words + 1
        recent = Recent(keep * before.recent.errors + errors, keep * before.recent.letters + before.letters)
        longTerm = step(before.longTerm, observed, maxOf(2.0 / (p.phaseBaseWords + 1), 1.0 / (words + p.phaseStartWeightWords)))
    }

    /** WHY Pause verwirft nur die kurze Quote: eine Phase (Eile, Gehen) endet meist mit dem Absetzen ([ProbabilityConfig.phaseResetMs], Nutzer 2027-01-01). */
    private fun current(nowMs: Long, p: ProbabilityConfig): Recent? {
        if (recent != null && nowMs - lastMs > p.phaseResetMs) {
            recent = null
            undo = null // WHY: die kurze Quote davor ist verworfen, das Zurücknehmen stellte sie wieder her
        }
        return recent
    }

    private fun step(before: Double, observed: Double, alpha: Double): Double = (1.0 - alpha) * before + alpha * observed

    /**
     * Tippfehler in [typed] für [committed]: Schritte der Zerlegung ([Typos.align]) ohne Umschreibung („ue“ für „ü“) und vergessenes
     *     Zusatzzeichen („u“ für „ü“).  WHY: Gewohnheit statt Phase, „fuer“ → „für“ hob den Faktor sonst auf 3,7 (Gegenprüfung PR 264, Fund 3).
     *     Bei Gleichstand gewinnt die Gewohnheit (Kosten 0,5).
     */
    private fun errorsOf(typed: String, committed: String): Int =
        Typos.align(typed, committed) { if (isHabit(it.edit)) HABIT_COST else 1.0 }.edits.count { !isHabit(it) }

    private fun isHabit(edit: Edit): Boolean = edit is Edit.Transcribed || (edit is Edit.Replaced && Accents.isForgotten(edit.typed, edit.meant))

    private companion object {
        const val HABIT_COST: Double = 0.5
    }
}
