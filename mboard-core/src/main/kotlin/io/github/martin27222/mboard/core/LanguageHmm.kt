// WHAT: Sprache je Wort als Hidden-Markov-Modell (README_MBOARD_MODELL_HAEUFIGKEIT.md "Sprache"): Vorhersage mit Bleibe-Quote b je Sprache, dann Bayes mit P(Wort | Sprache).
// WHY: ersetzt Fenster, Gewicht je Wort und Mindestanteil DE/EN (Gewichtung von Hand) durch eine hergeleitete Rechnung (Entscheidung Nutzer 2026-12-15).
// WHY: Zustand = nur Wahrscheinlichkeiten je Sprache: kein Text im Arbeitsspeicher; gelernte Werte als Zähler je Sprache.
package io.github.martin27222.mboard.core

/**
 * Gelernte Werte über die geladenen Sprachen: [stay] b_S = P(nächstes Wort ohne neues Würfeln in derselben Sprache),
 * [shares] π_S = Verteilung beim neuen Würfeln (auch der Start ohne Wort).  Summe [shares] = 1.
 */
data class LanguageModel(val stay: Map<String, Double>, val shares: Map<String, Double>)

/**
 * Ergebnis eines Worts: [posterior] P(S | dieses Wort und die davor); [counts] Zähler-Zuwachs fürs Lernen (Schlüssel [LanguageHmm.shareKey] usw.),
 * leer ohne Hinweis (Wort in keinem Wörterbuch).
 */
class LanguageStep(val posterior: Map<String, Double>, val counts: Map<String, Double>)

object LanguageHmm {
    /** Neu gewürfelt und dabei S getroffen (Zähler für π_S); erstes Wort: P(S | Wort). */
    fun shareKey(language: String): String = "m:L:$language"

    /** Gelegenheiten für b_S: P(voriges Wort war S). */
    fun chanceKey(language: String): String = "m:Lo:$language"

    /** Neu gewürfelt nach S (Gegenstück zu b_S). */
    fun redrawKey(language: String): String = "m:Lr:$language"

    /**
     * Vorhersage für das nächste Wort: P(c) = b_c × P(c jetzt) + R × π_c, R = Σ_a P(a jetzt) × (1 − b_a) (Anteil "neu gewürfelt").
     * Ohne Zustand (noch kein Wort): π.
     */
    fun predict(posterior: Map<String, Double>, model: LanguageModel): Map<String, Double> {
        val current: Map<String, Double> = restricted(posterior, model.shares.keys)
        if (current.isEmpty()) return model.shares
        val redraw: Double = current.entries.sumOf { (language, p) -> p * (1.0 - stayOf(model, language)) }
        return model.shares.mapValues { (language, share) -> stayOf(model, language) * (current[language] ?: 0.0) + redraw * share }
    }

    /**
     * Bayes für ein Wort: P(c | Wort) ∝ Vorhersage(c) × [likelihood](c).  Leere [likelihood] (Wort in keinem Wörterbuch): kein Hinweis,
     * Ergebnis = Vorhersage, keine Zähler.  [previous]: Zustand vor dem Wort (leer = erstes Wort: Zustand stammt aus π, zählt als Würfeln).
     * Zähler genau für dieses Wortpaar (mit dem Wort gerechnet, ohne Blick auf spätere Wörter), Z = Σ_c Vorhersage(c) × L(c), M = Σ_c π_c × L(c):
     *     geblieben_a = P(a davor) × b_a × L(a) ÷ Z, neu gewürfelt_a = P(a davor) × (1 − b_a) × M ÷ Z, Gelegenheit_a = Summe beider;
     *     gewürfelt nach c = R × π_c × L(c) ÷ Z, R = Σ_a P(a davor) × (1 − b_a).
     * WHY Gelegenheit mit dem Wort gerechnet (Gegenprüfung HMM, Befund 1): mit P(a davor) allein lernte b bei unsicherem Wort davor zu niedrig
     *     (Nachbau: 0,87 statt 0,95).  WHY π nur aus dem Würfeln (Befund 2): π ist die Verteilung nach dem Würfeln, nicht der Gesamtanteil;
     *     bei verschiedenem b je Sprache lagen beide weit auseinander.
     */
    fun observe(previous: Map<String, Double>, model: LanguageModel, likelihood: Map<String, Double>): LanguageStep {
        val prediction: Map<String, Double> = predict(previous, model)
        val z: Double = prediction.entries.sumOf { (language, p) -> p * (likelihood[language] ?: 0.0) }
        if (likelihood.isEmpty() || z <= 0.0) return LanguageStep(prediction, emptyMap())
        val posterior: Map<String, Double> = prediction.mapValues { (language, p) -> p * (likelihood[language] ?: 0.0) / z }
        val before: Map<String, Double> = restricted(previous, model.shares.keys)
        if (before.isEmpty()) return LanguageStep(posterior, posterior.mapKeys { shareKey(it.key) })
        val m: Double = model.shares.entries.sumOf { (language, share) -> share * (likelihood[language] ?: 0.0) }
        val stayCounts: Map<String, Double> = before.entries.flatMap { (language, p) ->
            val kept: Double = p * stayOf(model, language) * (likelihood[language] ?: 0.0) / z
            val redrawn: Double = p * (1.0 - stayOf(model, language)) * m / z
            listOf(chanceKey(language) to kept + redrawn, redrawKey(language) to redrawn)
        }.toMap()
        val r: Double = before.entries.sumOf { (language, p) -> p * (1.0 - stayOf(model, language)) }
        val drawCounts: Map<String, Double> = model.shares.entries.associate { (language, share) ->
            shareKey(language) to r * share * (likelihood[language] ?: 0.0) / z
        }
        return LanguageStep(posterior, drawCounts + stayCounts)
    }

    /**
     * Gelernte Werte aus den Zählern [pointsOf] für [available]:
     *     π_S = (gewürfelt nach S + K ÷ n) ÷ (Σ gewürfelt + K); r = (Σ neu gewürfelt + K × (1 − b₀)) ÷ (Σ Gelegenheiten + K);
     *     b_S = 1 − (neu gewürfelt_S + K × r) ÷ (Gelegenheiten_S + K), K = [CoreConfig.languagePriorWords], b₀ = [CoreConfig.languageStay].
     * WHY b_S zum gemeinsamen b geglättet: selten getippte Sprachen haben wenige Wortpaare, allein geschätzt schwankte b_S stark.
     * WHY ohne Untergrenze: anders als bei Tippfehlern wird jedes Wortpaar gezählt, nicht nur bemerkte.
     */
    fun model(available: Set<String>, pointsOf: (String) -> Double, config: CoreConfig): LanguageModel {
        if (available.isEmpty()) return LanguageModel(emptyMap(), emptyMap())
        val k: Double = config.languagePriorWords
        val counts: Map<String, Double> = available.associateWith { pointsOf(shareKey(it)) }
        val total: Double = counts.values.sum()
        val shares: Map<String, Double> = counts.mapValues { (_, c) -> (c + k / available.size) / (total + k) }
        val chances: Map<String, Double> = available.associateWith { pointsOf(chanceKey(it)) }
        // WHY minOf: Verblassen und Lern-Rücknahme wirken je Schlüssel; neu gewürfelt darf die Gelegenheiten nicht übersteigen
        val redraws: Map<String, Double> = available.associateWith { minOf(pointsOf(redrawKey(it)), chances.getValue(it)) }
        val common: Double = (redraws.values.sum() + k * (1.0 - config.languageStay)) / (chances.values.sum() + k)
        val stay: Map<String, Double> = available.associateWith { 1.0 - (redraws.getValue(it) + k * common) / (chances.getValue(it) + k) }
        return LanguageModel(stay, shares)
    }

    private fun stayOf(model: LanguageModel, language: String): Double =
        model.stay[language] ?: error("no stay rate for $language")

    /** Zustand nur über [languages], auf Summe 1; leer, wenn nichts übrig bleibt (z.B. Wörterbuch entfernt). */
    private fun restricted(posterior: Map<String, Double>, languages: Set<String>): Map<String, Double> {
        val kept: Map<String, Double> = posterior.filterKeys { it in languages }
        val sum: Double = kept.values.sum()
        return if (sum <= 0.0) emptyMap() else kept.mapValues { it.value / sum }
    }
}
