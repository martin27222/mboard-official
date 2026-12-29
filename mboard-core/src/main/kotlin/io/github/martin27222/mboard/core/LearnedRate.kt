// WHAT: Gelernte Quote aus Zählern mit der Startquote als Vorab-Wissen (README_MBOARD_MODELL_VERTIPPEN.md, README_MBOARD_MODELL_NEUE_WOERTER.md "Neue Folge").
// WHY: eigene Stelle: dieselbe Formel gilt für jede gelernte Quote (Buchstaben-Fehler, Anteil neuer Wörter, ...); eine Rechnung statt Kopien.
package io.github.martin27222.mboard.core

/** Fest = Startwert; gelernt = aus den eigenen Zählern ([LearnedRate.of]).  Gespeichert als Name (Einstellungen). */
enum class RateMode { FIXED, LEARNED }

object LearnedRate {
    /**
     * (Treffer + K × Startquote) ÷ (Gelegenheiten + K), K = [priorErrors] ÷ [start]: die Startquote zählt wie [priorErrors] schon gesehene Treffer.
     * Mindestens [floorShare] × [start], höchstens 1.  WHY höchstens 1 (Gegenprüfung F7, Befund 7c): eine Quote ist eine Wahrscheinlichkeit;
     *     ohne Kappung ergaben 600 Trennungen bei wenigen gelernten Wörtern Faktor 1,2.  WHY Untergrenze: gezählt werden meist nur bemerkte Treffer, eine sinkende Quote ist kein Beleg
     *     ([ProbabilityConfig.learnedRateFloor]).
     */
    fun of(hits: Double, opportunities: Double, start: Double, priorErrors: Double, floorShare: Double): Double {
        require(start > 0.0) { "start must be > 0, was $start" }
        val k: Double = priorErrors / start
        return minOf(1.0, maxOf((hits + k * start) / (opportunities + k), floorShare * start))
    }
}
