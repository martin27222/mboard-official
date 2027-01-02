// WHAT: Durchsicht gelernter Wörter: vermutliche Tippfehler = Wörter, die ohne ihre eigenen Punkte neu entschieden zu weniger als 50 % "so gemeint" sind.
// WHY: nur anzeigen, nie selbst löschen: Namen und eigene Begriffe stehen auch in keinem Wörterbuch; das entscheidet der Nutzer.
// WHY nach Wahrscheinlichkeit statt Filterregel (Vorgabe Nutzer 2027-01-01): dieselbe Rechnung wie beim Tippen, keine Sonderregel.
package io.github.martin27222.mboard.core

import java.util.concurrent.Executor

/** [meant]: wahrscheinlichste andere Lesart; [typedShare]: Anteil "so gemeint" ohne die eigenen Punkte ([ProbabilityDetails.certainty]). */
data class LikelyTypo(val entry: WordEntry, val meant: String, val typedShare: Double)

object WordReview {
    /** Unter diesem Anteil "so gemeint" vermutlich Tippfehler.  WHY 50 %: dann ist eine andere Lesart wahrscheinlicher als das Wort selbst. */
    const val MAX_TYPED_SHARE: Double = 0.5

    /** WHY ohne Fehlerphase: die Durchsicht prüft gelernte Wörter auf Dauer, nicht im Moment des Tippens. */
    private val NO_PHASE: PhaseReading = PhaseReading.NONE

    /**
     * Prüft [checked] gegen den Bestand [all], je Wort eine Entscheidung wie beim Tippen ([ProbabilityModel.explain]), ohne Fingerpunkte, Wort
     *     davor und Vorschläge des Originals; Sprache = Sprachprofil des Worts.  Rechnet lange (je Wort eine Entscheidung und ein Neubau des
     *     Buchstaben-Modells): nie auf dem UI-Thread.
     * Ohne eigene Punkte: das Wort fehlt während seiner Prüfung in einer Kopie des Bestands, mit eigenem Buchstaben-Modell und eigenen
     *     Kompositum-Teilen.  WHY eigene: das Buchstaben-Modell kennt sonst das Wort selbst und hält es für ein gewöhnliches neues Wort
     *     ("benuzterfeuenlich": neues Wort 4e-12 statt 3e-31).
     */
    fun likelyTypos(core: MBoardCore, all: List<WordEntry>, checked: List<WordEntry>, languages: LanguageSource, nowMs: Long): List<LikelyTypo> {
        val config: CoreConfig = core.config
        val copy = WordStore(all, NO_WORD_SINK, Journal(emptyList(), NO_JOURNAL_SINK))
        // WHY im selben Thread: jede Prüfung braucht das Modell ohne ihr Wort sofort, nicht das vorige ([BackgroundBuild])
        val now = Executor { it.run() }
        val letters = LetterModelCache(now)
        val ownParts = OwnPartsCache(now)
        val ownTypo = OwnTypoCache(now)
        return checked.mapNotNull { entry ->
            val data: ScoringData = core.scoringData(copy, letters, ownParts, ownTypo, LanguageContext(sharesOf(entry), languages), languages.available, NO_PHASE)
            without(copy, entry, nowMs, config) { check(entry, nowMs, config, languages.frequenciesOf(entry.word).isNotEmpty(), data) }
        }
    }

    /** Führt [block] aus, solange [entry] in [copy] fehlt; danach mit denselben Punkten und demselben Sprachprofil zurück. */
    private fun <T> without(copy: WordStore, entry: WordEntry, nowMs: Long, config: CoreConfig, block: () -> T): T {
        val points: Double = copy.scoreAt(entry.word, nowMs, config.halfLifeDays)
        copy.remove(entry.word)
        try {
            return block()
        } finally {
            copy.add(entry.word, points, nowMs, config.halfLifeDays, entry.profile)
        }
    }

    private fun check(entry: WordEntry, nowMs: Long, config: CoreConfig, inDictionary: Boolean, data: ScoringData): LikelyTypo? {
        val input = DecisionInput(
            typed = entry.word, atSentenceStart = false, capitalizeStart = false, typedInDictionary = inDictionary, originalCorrection = null,
            correctionAllowed = true, appMode = AppMode.NORMAL, nowMs = nowMs, prevWord = null, originalSuggestions = emptyList(), touch = null,
        )
        val details: ProbabilityDetails = ProbabilityModel.explain(input, data, config, isIntendedRetype = false).details ?: return null
        val best: ProbabilityCandidate = details.candidates.firstOrNull() ?: return null
        return if (details.certainty < MAX_TYPED_SHARE) LikelyTypo(entry, best.word, details.certainty) else null
    }

    /** Sprachprofil auf Summe 1 ([WordEntry.profile] hat höchstens 1, der Rest ohne Sprache); leer = ohne Sprache. */
    private fun sharesOf(entry: WordEntry): LanguageShares {
        val total: Double = entry.profile.values.sum()
        return if (total <= 0.0) LanguageShares.NONE else LanguageShares(entry.profile.mapValues { it.value / total })
    }

    private val NO_WORD_SINK = object : WordSink {
        override fun upsert(entry: WordEntry) = Unit
        override fun delete(word: String) = Unit
        override fun deleteAll() = Unit
    }

    private val NO_JOURNAL_SINK = object : JournalSink {
        override fun upsert(entry: JournalEntry) = Unit
        override fun deleteWord(word: String) = Unit
        override fun deleteFrom(bucketMs: Long) = Unit
        override fun deleteBefore(bucketMs: Long) = Unit
        override fun deleteAll() = Unit
    }
}
