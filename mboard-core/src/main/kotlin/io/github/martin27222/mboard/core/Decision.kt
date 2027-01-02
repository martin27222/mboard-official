// WHAT: Bewertungsschicht: Regeln vor jeder Bewertung, dann entscheidet das Wahrscheinlichkeitsmodell ([ProbabilityModel]), zuletzt Großschreibung am Satzanfang.
// WHY: Bericht (explain) statt nur Ergebnis: das Entscheidungs-Protokoll zeigt Grund und Rechnung; decide ist dieselbe Rechnung.
// WHY: reine Funktionen: einzige Stelle, die entscheidet; das Original führt nur aus (Projektregel "Entscheiden ≠ Ausführen").
package io.github.martin27222.mboard.core

sealed interface Decision {
    /** Getipptes bleibt stehen, keine Autokorrektur. */
    data object KeepTyped : Decision

    /** Entscheidung des Originals gilt unverändert. */
    data object UseOriginal : Decision

    /** Autokorrektur auf [word]: eigenes Wort oder ein anderer Vorschlag des Originals als sein erster. */
    data class Correct(val word: String) : Decision

    /**
     * Autokorrektur über das Wort im Aufbau hinaus ([JoinedWords]): "[committedBefore] [typedLast]" im Text wird zu [word].
     */
    data class Joined(val word: String, val committedBefore: String, val typedLast: String) : Decision {
        /**
         * So steht es gerade im Text ("irge dwie"); kommt beim Zurücknehmen wieder.
         * WHY nicht das Getippte von Wort 1: war es schon richtig korrigiert ("hasu" -> "Haus"), käme sonst der alte Tippfehler zurück.
         */
        val replaced: String get() = committedBefore + FingerOffsets.SPACE + typedLast
    }
}

/** Alle Werte werden EINMAL zum Entscheidungszeitpunkt erhoben und hier eingefroren. */
data class DecisionInput(
    val typed: String,
    /** Wort steht am Satzanfang (Tastatur-Automatik oder Text davor, [SentenceStart.isAt]). */
    val atSentenceStart: Boolean,
    /** Wort soll automatisch groß beginnen ([SentenceStart.capitalizesAt]); nur am Satzanfang. */
    val capitalizeStart: Boolean,
    /** Getipptes steht in einem Wörterbuch des Originals. */
    val typedInDictionary: Boolean,
    /** Wort, auf das das Original korrigieren würde; null = keine Autokorrektur. */
    val originalCorrection: String?,
    /** Feld und Einstellung erlauben Autokorrektur, ein Wort ist im Aufbau, der Cursor steht an seinem Ende. */
    val correctionAllowed: Boolean,
    val appMode: AppMode,
    val nowMs: Long,
    /** Wort direkt davor, wie das Original es für seine Vorhersage liest; null ohne Wort davor (Feld-/Satzanfang). */
    val prevWord: String?,
    /** Vorschläge des Originals in seiner Reihenfolge (bester zuerst), ohne das Getippte. */
    val originalSuggestions: List<String>,
    /** Fingerpunkte und Tastenlage; null = nicht verfügbar (z.B. Wort wieder aufgenommen, Cursor mitten im Wort). */
    val touch: TouchInput?,
    /** Text bis zum Cursor samt Wort im Aufbau, höchstens [SentenceStart.LOOK_BEHIND_CHARS] Zeichen; leer = unbekannt.  Nur für [JoinedWords]. */
    val textToCursor: String = "",
    /** Wort wieder aufgenommen: der Cursor kam in ein schon übernommenes Wort zurück ([CoreConfig.correctResumedWords]). */
    val resumed: Boolean = false,
    /** Anfrage beim Übernehmen des Worts; false = je Tastendruck für die Leiste ([CoreConfig.decidesNow]). */
    val atWordEnd: Boolean = true,
)

/**
 * Gelerntes und Sprachlage, gegen die eine Eingabe bewertet wird: [conscious] (Zähler "bewusst" je Wort, E2), [meant] (Zähler "gemeint", E4),
 * [corrections] (Korrektur-Paare, E11), [fingers] (Streuung der Tipps für die Glockenkurve, E5), [compounds] (Kompositum-Tabelle je Sprache),
 * [commonWords] (häufige Wörter je Sprache, nur Suchraum), [endings] (Endungen je Sprache), [wordPairs] (Wortpaar-Tabelle je Sprache),
 * [letterTables] (Buchstaben-Tabelle je Sprache, Vorwissen für [letters]).
 */
class ScoringData(
    val words: WordStore,
    val pairs: PairStore,
    val typos: TypoTable,
    val conscious: WordStore,
    val meant: MeantCounts,
    val corrections: CorrectionPairs,
    val fingers: FingerOffsets,
    val language: LanguageContext,
    val letters: LetterModelCache,
    val compounds: Map<String, CompoundTable>,
    val commonWords: Map<String, CommonWords>,
    val endings: Map<String, EndingTable>,
    val wordPairs: Map<String, WordPairTable>,
    val letterTables: Map<String, LetterTable>,
    val ownParts: OwnPartsCache,
    /** Eigene Wörter als Suchraum der Suche mit mehreren Tippfehlern ([OwnTypoCache]). */
    val ownTypo: OwnTypoCache,
    /** Faktor der Fehlerphase ([TypingPhase]), einmal zum Entscheidungszeitpunkt gelesen; 1 = ohne Phase. */
    val phaseFactor: Double,
    /** Faktor der Streuungsphase ([SpreadPhase]) auf die Streuung je Taste, einmal zum Entscheidungszeitpunkt gelesen; 1 = ohne Phase. */
    val spreadScale: Double,
)

/** Gelernte Punkte eines Worts samt Sprachprofil ([Scoring.personal]). */
class Personal(val score: Double, val profile: Map<String, Double>)

/** Herkunft eines Kandidaten.  Reihenfolge = Vorrang bei gleichem Gewicht (später gewinnt, [ProbabilityModel.explain]). */
enum class CandidateSource { OWN, ORIGINAL }

/** Regel, die die Entscheidung bestimmt hat (Reihenfolge = Prüfreihenfolge). */
enum class DecisionReason {
    SCORING_OFF, APP_BLOCKS_CORRECTION, CORRECTION_NOT_ALLOWED, RESUMED_WORD, INTENDED_RETYPE, JUST_REVERTED, NO_CANDIDATE,

    /** Bester Kandidat wiegt mindestens X-mal so viel wie das Getippte. */
    PROBABLE_CORRECTION,

    /** Kein Kandidat wiegt X-mal so viel wie das Getippte. */
    TYPED_PROBABLE,

    /** Ein Wort wiegt mindestens X-mal so viel wie die letzten zwei getrennt ([JoinedWords]). */
    SPACE_FOR_LETTER,
}

/**
 * [details]: Rechnung des Modells; null, wenn die Bewertung ausgeschaltet ist.
 * [languages]: Sprach-Anteile zum Entscheidungszeitpunkt (nur fürs Protokoll).
 * [capitalized]: Ergebnis wurde am Satzanfang großgeschrieben ([Scoring.capitalizedAtSentenceStart]).
 */
data class DecisionReport(
    val decision: Decision,
    val reason: DecisionReason,
    val languages: LanguageShares,
    val details: ProbabilityDetails? = null,
    val capitalized: Boolean = false,
)

/** Gelerntes Wort mit aktuellem (verblasstem) Score. */
class ScoredWord(val entry: WordEntry, val score: Double)

/** Gelerntes Wort im erlaubten Abstand zum Getippten ([Scoring.nearAmong]). */
class NearWord(val entry: WordEntry, val score: Double, val distance: Int)

/** Warum für das Getippte keine eigenen Wörter als Kandidaten gesucht werden ([Candidates.shapeBlock]). */
enum class OwnCandidateBlock { NONE, TOO_SHORT, NOT_WORD_SHAPED }

/** Eigenes Wort, das dem Getippten ähnelt (nur fürs Protokoll, [Scoring.similarOwnWords]). */
data class OwnWord(val word: String, val distance: Int, val score: Double, val profile: Map<String, Double>)

object Scoring {
    /**
     * [isIntendedRetype]: genau dieses Wort wurde eben korrigiert, die Korrektur gelöscht und es wird erneut getippt ([Learner.isIntendedRetype]).
     * [isJustReverted]: das Wort ist das eben per Löschtaste zurückgeholte, unverändert ([Learner.isJustReverted]).
     */
    fun decide(input: DecisionInput, data: ScoringData, config: CoreConfig, isIntendedRetype: Boolean = false, isJustReverted: Boolean = false): Decision =
        explain(input, data, config, isIntendedRetype, isJustReverted).decision

    /** Regeln, nach denen auch am Satzanfang nichts großgeschrieben wird (Korrektur verboten bzw. ausdrücklich nicht gewollt). */
    private val NO_CAPITALIZATION: Set<DecisionReason> = setOf(
        DecisionReason.APP_BLOCKS_CORRECTION, DecisionReason.CORRECTION_NOT_ALLOWED, DecisionReason.RESUMED_WORD, DecisionReason.INTENDED_RETYPE,
        DecisionReason.JUST_REVERTED,
    )

    /** Wie [decide], zusätzlich mit Grund und Rechnung. */
    fun explain(input: DecisionInput, data: ScoringData, config: CoreConfig, isIntendedRetype: Boolean = false, isJustReverted: Boolean = false): DecisionReport =
        capitalizedAtSentenceStart(explainWord(input, data, config, isIntendedRetype, isJustReverted), input, config)

    /**
     * Letzter Schritt: am Satzanfang beginnt das Ergebnis groß, egal welche Regel das Wort bestimmt hat.
     * WHY eigener Schritt statt in jeder Regel: Wortwahl und Schreibweise am Satzanfang sind getrennte Fragen.
     * WHY ohne Tastatur-Automatik: die schaltet die Umschalttaste schon vor dem Tippen um (Vorgabe Nutzer: aus).
     */
    fun capitalizedAtSentenceStart(report: DecisionReport, input: DecisionInput, config: CoreConfig): DecisionReport {
        if (!config.capitalizeSentenceStart || !input.capitalizeStart || report.reason in NO_CAPITALIZATION) return report
        val word: String = when (val decision: Decision = report.decision) {
            Decision.KeepTyped -> input.typed
            Decision.UseOriginal -> input.originalCorrection ?: input.typed
            is Decision.Correct -> decision.word
            is Decision.Joined -> return report // Schreibweise steht schon fest ([JoinedWords])
        }
        val capitalized: String = WordForms.sentenceCase(word)
        return if (capitalized == word) report else report.copy(decision = Decision.Correct(capitalized), capitalized = true)
    }

    /**
     * Regeln vor jeder Bewertung (Baustein aus, App-Ausnahme, Feld), danach rechnet [ProbabilityModel].
     * WHY Rechnung auch, wenn nicht korrigiert werden darf: der Anteil "so gemeint" ([ProbabilityDetails.certainty]) bestimmt, wie viel das
     *     stehen gelassene Wort lernt; ohne ihn lernte ein Tippfehler in einem wieder aufgenommenen Wort voll (Gerät 2026-12-21, "benuzterfeuenlich").
     */
    private fun explainWord(input: DecisionInput, data: ScoringData, config: CoreConfig, isIntendedRetype: Boolean, isJustReverted: Boolean): DecisionReport {
        fun report(decision: Decision, reason: DecisionReason): DecisionReport = DecisionReport(decision, reason, data.language.shares)
        if (!config.scoringEnabled) return report(Decision.UseOriginal, DecisionReason.SCORING_OFF)
        val scored: DecisionReport = ProbabilityModel.explain(input, data, config, isIntendedRetype)
        return when {
            input.appMode.blocksCorrection -> scored.copy(decision = Decision.KeepTyped, reason = DecisionReason.APP_BLOCKS_CORRECTION)
            // WHY feste Regel statt nur bewusster Punkt: das Zurückholen ist eine ausdrückliche Entscheidung; die Rechnung darf sie nicht
            //     beim nächsten Leerzeichen wieder umwerfen (Vorgabe Nutzer 2026-12-25).  Wird das Wort weiterbearbeitet, rechnet sie wieder.
            isJustReverted -> scored.copy(decision = Decision.KeepTyped, reason = DecisionReason.JUST_REVERTED)
            // WHY feste Regel (Vorgabe Nutzer 2026-12-29): Korrektur gelöscht und das Getippte neu oder weiter bis dahin getippt ist dieselbe
            //     ausdrückliche Entscheidung wie das Zurückholen; der bewusste Punkt allein reicht gegen sehr häufige eigene Wörter nicht.
            isIntendedRetype -> scored.copy(decision = Decision.KeepTyped, reason = DecisionReason.INTENDED_RETYPE)
            !input.correctionAllowed -> scored.copy(decision = Decision.UseOriginal, reason = DecisionReason.CORRECTION_NOT_ALLOWED)
            input.resumed && !config.correctResumedWords -> scored.copy(decision = Decision.UseOriginal, reason = DecisionReason.RESUMED_WORD)
            else -> scored
        }
    }

    /**
     * Gelernte Punkte eines Worts samt Sprachprofil der Form, die sie liefert.  [store]: Wörter oder Zähler "bewusst" ([ScoringData.conscious]).
     * [atSentenceStart]: auch die klein beginnende Form zählt (der größere Score gewinnt).
     * WHY Satzanfang auch klein: dort wird ein klein gelerntes Wort automatisch großgeschrieben getippt.
     */
    fun personal(word: String, atSentenceStart: Boolean, nowMs: Long, store: WordStore, config: CoreConfig): Personal {
        val exact = Personal(store.scoreAt(word, nowMs, config.halfLifeDays), store.profileOf(word))
        if (!atSentenceStart) return exact
        val lowerWord: String = WordForms.lowerFirst(word)
        val lower = Personal(store.scoreAt(lowerWord, nowMs, config.halfLifeDays), store.profileOf(lowerWord))
        return if (lower.score > exact.score) lower else exact
    }

    /**
     * Sperren nach der Form des Getippten (Länge, Zeichen), ohne Blick ins Wörterbuch.
     * Verworfen: Sperre "mehrere Großbuchstaben" (Vorgabe Nutzer 2026-12-14): Sonderregel; Wörter wie "iPhone" stehen im Wörterbuch oder
     *     werden eigene Wörter, Groß/klein im Wort wiegt [ErrorModel.weigh] ("LeerEichen" blieb, "Leerzeichen" kam nie in Frage).
     */
    fun shapeBlock(typed: String, config: CoreConfig): OwnCandidateBlock = when {
        Similarity.maxDistanceFor(typed.length, config.lettersPerTypo) < 0 -> OwnCandidateBlock.TOO_SHORT
        !WordForms.isWordShaped(typed) -> OwnCandidateBlock.NOT_WORD_SHAPED
        else -> OwnCandidateBlock.NONE
    }

    /** Gelernte Wörter aus [scored] mit Abstand höchstens [maxDistance] zum Getippten (negativ = zu kurz, keine) und Score mindestens [minScore]. */
    fun nearAmong(typed: String, scored: Sequence<ScoredWord>, maxDistance: Int, minScore: Double): List<NearWord> {
        if (maxDistance < 0) return emptyList()
        return scored
            .filter { it.score >= minScore }
            .map { NearWord(it.entry, it.score, Similarity.distance(typed, it.entry.word, maxDistance)) }
            .filter { it.distance <= maxDistance }
            .toList()
    }

    /** Schreibweise eines eigenen Worts als Kandidat: groß getipptes Wort wird nie klein korrigiert (wie das Original bei seinen Vorschlägen). */
    fun candidateForm(stored: String, typed: String): String =
        if (WordForms.startsUppercase(typed)) WordForms.upperFirst(stored) else stored

    /**
     * Die [limit] eigenen Wörter mit dem höchsten Score im erlaubten Abstand zum Getippten, ohne das Getippte selbst (nur fürs Protokoll).
     * WHY nicht im Tastendruck-Pfad: rechnet den Abstand zu ALLEN gelernten Wörtern -> nur einmal je übernommenem Wort.
     */
    fun similarOwnWords(input: DecisionInput, data: ScoringData, config: CoreConfig, limit: Int): List<OwnWord> {
        val typed: String = input.typed
        val scored: Sequence<ScoredWord> = data.words.snapshot().asSequence()
            .filter { it.word != typed && candidateForm(it.word, typed) != typed }
            .map { ScoredWord(it, Decay.scoreAt(it, input.nowMs, config.halfLifeDays)) }
        return nearAmong(typed, scored, Similarity.maxDistanceFor(typed.length, config.lettersPerTypo), minScore = 0.0)
            .sortedByDescending { it.score }
            .take(limit)
            .map { OwnWord(it.entry.word, it.distance, it.score, it.entry.profile) }
    }
}
