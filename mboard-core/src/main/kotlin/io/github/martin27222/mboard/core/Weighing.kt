// WHAT: Wiegen der Kandidaten einer Entscheidung: Gewicht = Vertippen × H^λ, Vertippen je Kandidat gemerkt; untere Schranke und Prüfungen der Suchen.
// WHY: eigene Datei: ProbabilityModel.kt liegt über der Längengrenze; Wiegen ist eine eigene Zuständigkeit neben Entscheiden.
package io.github.martin27222.mboard.core

import kotlin.math.pow

/**
 * Wiegen der Kandidaten einer Entscheidung: Gewicht = Vertippen × H^λ, Vertippen je Kandidat gemerkt.
 * WHY eigene Klasse: Bezug, untere Schranke und Suche ([keys]) fragen dasselbe Vertippen je Kandidat; einmal gerechnet (≈ 4 % der Rechenzeit).
 */
class Weighing(private val input: DecisionInput, private val frequencies: FrequencyModel, private val errors: ErrorModel, private val config: CoreConfig) {
    private val lambda: Double = config.probability.frequencyExponent
    private val typos: MutableMap<String, ProbabilityTypo> = HashMap()

    private fun typo(text: String): ProbabilityTypo = typos.getOrPut(text) { errors.weigh(input.typed, text, input.touch, input.atSentenceStart) }

    /** Untere Schranke des Gewichts von [text]: Vertippen × ([FrequencyModel.lowerOf])^λ. */
    fun lower(text: String): Double = typo(text).weight.factor * frequencies.lowerOf(text).pow(lambda)

    /**
     * Gewicht von [word].  [reference]: Gewicht, an dem gemessen entschieden wird; H, ab der der Kandidat es erreicht, begrenzt den Rechenweg
     *     ([FrequencyModel.ofCandidate]).
     * WHY: eine weggelassene Schätzung ändert das Gewicht dann um höchstens ≈ λ × ε relativ oder ≈ ε × [reference]
     *     ([ProbabilityConfig.negligibleFrom]); Grenze X ≥ 1, also ändert sie keine Entscheidung außer bei Gleichstand auf 6 Stellen.
     */
    fun weigh(word: Candidates.CandidateWord, reference: Double): ProbabilityCandidate {
        val typo: ProbabilityTypo = typo(word.word)
        val frequency: Frequency = frequencies.ofCandidate(word.word, negligibleFrom(word.word, reference))
        val weight: Double = typo.weight.factor * frequency.value.pow(lambda)
        return ProbabilityCandidate(word.word, word.source, word.rank, typo.weight, typo.correctionPoints, frequency, weight)
    }

    private fun negligibleFrom(text: String, reference: Double): Double = config.probability.negligibleFrom(reference, typo(text).weight.factor)

    /**
     * Suchen, die nur bekannte Formen liefern ([Candidates.Keys]), mit den Untergrenzen des Wiegens: Kompositum bzw. Beugung zählen nur in
     *     Sprachen, deren Beitrag die Untergrenze erreichen kann.  Fällt eine Form dabei weg, gilt die genaue Prüfung, sobald sie ohne diese
     *     Wege mehr als die Untergrenze wiegt.
     * WHY: "ist bekannt?" kostete in der Sprache mit winzigem Satzanteil die meisten Wörterbuch-Abfragen je Tastendruck (Geschwister-Formen HU,
     *     README_MBOARD_RECHENZEIT.md).  Was so wegfällt, wöge höchstens wenige ε × [reference]; ohne Rückfall fiele auch ein Kandidat weg, der
     *     als neue Folge zählt, nur weil sein Kompositum winzig ist.
     */
    fun keys(reference: Double): Candidates.Keys = Candidates.Keys(
        variant = { text -> keeps(text, reference, { frequencies.isKnown(text, it) }, { frequencies.isKnown(text) }) },
        inflection = { form -> Scoring.candidateForm(form, input.typed).let { text -> keeps(text, reference, { frequencies.isEstimable(form, it) }, { frequencies.isEstimable(form) }) } },
        lower = ::lower, reference = reference,
    )

    private fun keeps(text: String, reference: Double, bounded: (Double) -> Boolean, exact: () -> Boolean): Boolean {
        val from: Double = negligibleFrom(text, reference)
        return bounded(from) || (frequencies.ofCandidate(text, from).value > from && exact())
    }
}
