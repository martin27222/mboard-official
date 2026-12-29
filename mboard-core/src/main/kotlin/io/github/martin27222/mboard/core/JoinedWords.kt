// WHAT: Leertaste statt eines Buchstabens getroffen: "irge dwie" -> "irgendwie".  Rechnet, ob die letzten zwei Wörter eines sein sollten.
// WHY: eigene Datei: die übrige Entscheidung betrachtet nur das Wort im Aufbau; hier gehört das schon übernommene Wort davor dazu.
package io.github.martin27222.mboard.core

/** Wahrscheinlichste Lesart eines getippten Worts: was es heißt und wie viel es wiegt (Vertippen × H). */
class Reading(val word: String, val frequency: Frequency, val weight: Double) {
    companion object {
        fun of(input: DecisionInput, details: ProbabilityDetails): Reading {
            val best: ProbabilityCandidate? = details.candidates.firstOrNull()?.takeIf { it.weight > details.typedWeight }
            return if (best == null) Reading(input.typed, details.typed, details.typedWeight) else Reading(best.word, best.frequency, best.weight)
        }
    }
}

/**
 * Zuletzt übernommenes Wort: [input] und [reading] seiner Entscheidung, [committed] = was im Text steht,
 * [space] = Tipp auf die Leertaste dahinter, Versatz schon abgezogen (wie bei [TouchInput.points]).
 */
class PreviousWord(val input: DecisionInput, val reading: Reading, val committed: String, val space: KeyPoint)

object JoinedWords {
    /**
     * Bericht mit [Decision.Joined], wenn ein Wort "[previous] + Buchstabe + Getipptes" mindestens X-mal so viel wiegt wie die zwei Wörter
     * getrennt; sonst null.  Dieselbe Rechnung wie für jede andere Taste (README_MBOARD_MODELL_KANDIDATEN.md "Leertaste statt Buchstabe"):
     *     zwei Wörter: Gewicht(Wort 1) × Gewicht(Wort 2 | Wort 1);  ein Wort: P(alle Tipps | Wort) × H(Wort | Wort vor Wort 1).
     * [report]: Entscheidung über das Wort im Aufbau allein.
     */
    fun explain(previous: PreviousWord, input: DecisionInput, report: DecisionReport, data: ScoringData, config: CoreConfig): DecisionReport? {
        val details: ProbabilityDetails = report.details ?: return null
        if (report.reason !in WEIGHED || !isDirectlyAfter(previous, input)) return null
        val typed: String = previous.input.typed + FingerOffsets.SPACE + input.typed
        val joined: DecisionInput = previous.input.copy(
            typed = typed, nowMs = input.nowMs, originalCorrection = null, originalSuggestions = emptyList(), textToCursor = input.textToCursor,
            touch = joinedTouch(previous, input) ?: return null,
        )
        // WHY zuerst nachschlagen: fast immer gibt es kein solches Wort, dann kostet der Tastendruck nichts weiter
        val words: List<String> = wordsFor(previous.input, input.typed, joined, data, config)
        if (words.isEmpty()) return null
        val frequencies = FrequencyModel(joined, data, config)
        val weighing = Weighing(joined, frequencies, ProbabilityModel.errorModel(joined, data, config, frequencies), config)
        val second: Reading = Reading.of(input, details)
        val apart: Double = previous.reading.weight * second.weight
        val candidates: List<ProbabilityCandidate> = words
            .map { weighing.weigh(Candidates.CandidateWord(it, CandidateSource.OWN, 0), apart) }
            .sortedByDescending { it.weight }
        val threshold: Double = config.probability.correctionRatio * apart
        val best: ProbabilityCandidate = candidates.first()
        if (best.weight < threshold) return null
        val parts: List<WordFrequency> = listOf(previous.reading, second).map { WordFrequency(it.word, it.frequency) }
        val capitalizes: Boolean = joined.capitalizeStart && config.capitalizeSentenceStart
        val word: String = if (capitalizes) WordForms.sentenceCase(best.word) else best.word
        return DecisionReport(
            Decision.Joined(word, previous.committed, input.typed), DecisionReason.SPACE_FOR_LETTER, data.language.shares,
            ProbabilityDetails(
                Frequency(0.0, 0.0, 0.0, 0.0, null, false, null, parts.fold(1.0) { acc, part -> acc * part.frequency.value }, parts), apart,
                frequencies.ownTotal, frequencies.prev, frequencies.pairsAfterPrev, candidates, threshold, apart / (apart + candidates.sumOf { it.weight }), frequencies.newWordShares(),
            ),
            capitalized = word != best.word,
        )
    }

    /** WHY nur gewogene Entscheidungen: App-Ausnahme, Feld ohne Autokorrektur und gewolltes Neu-Tippen gelten auch hier. */
    private val WEIGHED: Set<DecisionReason> = setOf(DecisionReason.NO_CANDIDATE, DecisionReason.PROBABLE_CORRECTION, DecisionReason.TYPED_PROBABLE)

    /**
     * Text bis zum Cursor endet mit "Wort 1, ein Leerzeichen, Getipptes", und Wort 1 klebt nicht an einem Zeichen davor.
     * WHY nur Buchstaben: Zahlen, Adressen und Kürzel sind keine Wortteile.
     */
    private fun isDirectlyAfter(previous: PreviousWord, input: DecisionInput): Boolean {
        val tail: String = previous.committed + FingerOffsets.SPACE + input.typed
        return listOf(previous.input.typed, input.typed).all { word -> word.isNotEmpty() && word.all { it.isLetter() } } &&
            input.textToCursor.endsWith(tail) && input.textToCursor.dropLast(tail.length).lastOrNull()?.isLetterOrDigit() != true
    }

    /** Fingerpunkte beider Wörter mit der Leertaste dazwischen; null ohne Punkte oder nach Wechsel Hoch-/Querformat (andere Tastenlage). */
    private fun joinedTouch(previous: PreviousWord, input: DecisionInput): TouchInput? {
        val first: TouchInput = previous.input.touch ?: return null
        val second: TouchInput = input.touch?.takeIf { it.posture == first.posture } ?: return null
        return TouchInput(first.points + previous.space + second.points, second.keys, posture = second.posture, otherKeys = second.otherKeys, halfSpans = second.halfSpans)
    }

    /** Bekannte Wörter "Wort 1 + Buchstabe + [second]", klein und groß (groß Getipptes nur groß); jeder Buchstabe mit eigener Taste. */
    private fun wordsFor(first: DecisionInput, second: String, joined: DecisionInput, data: ScoringData, config: CoreConfig): List<String> {
        val lowerFormCounts: Boolean = first.atSentenceStart || WordForms.startsUppercase(first.typed)
        return joined.touch?.keys?.keys.orEmpty()
            .flatMap { letter -> Candidates.bothCases(first.typed + letter + WordForms.lowerFirst(second), first.typed) }
            .filter { word ->
                data.language.frequencies(word, lowerFormCounts).isNotEmpty() ||
                    Scoring.personal(word, lowerFormCounts, joined.nowMs, data.words, config).score > 0.0
            }
    }
}
