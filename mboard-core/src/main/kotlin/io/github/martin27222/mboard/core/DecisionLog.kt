// WHAT: Entscheidungs-Protokoll: die letzten übernommenen Wörter mit Entscheidung, Grund, Gewichten und Werten des Originals.
// WHY: Fehlentscheidungen ("peinzipiell" nicht korrigiert) am Gerät nachvollziehen, ohne Debug-Build.
// WHY: nur Arbeitsspeicher: enthält Getipptes -> nie auf Platte, weg beim Neustart der Tastatur oder beim Abschalten.
package io.github.martin27222.mboard.core

/** Ein Vorschlag des Originals, wie es ihn für seine Autokorrektur bewertet. */
data class OriginalSuggestion(
    val word: String,
    /** Roh-Score des Wörterbuchs. */
    val score: Int,
    /** Normierter Score (Original vergleicht ihn mit [OriginalView.threshold]). */
    val normalizedScore: Float,
    /** Quelle, z.B. "main", "history", "contacts". */
    val source: String,
)

/** Werte des Originals zum Entscheidungszeitpunkt. */
data class OriginalView(
    /** Original lässt Autokorrektur für das Getippte überhaupt zu (Vorprüfung: Wörterbuch, Score-Grenze, @ und .). */
    val allowsCorrection: Boolean,
    /** Original würde korrigieren (auf den ersten Vorschlag). */
    val hasCorrection: Boolean,
    /** Mindestwert für den normierten Score; null = Autokorrektur in diesem Feld aus. */
    val threshold: Float?,
    /** Roh-Score, ab dem ein Vorschlag als gut gilt. */
    val scoreLimit: Int,
    /** Vorschläge, bester zuerst; so viele, wie mitbewertet werden ([CoreConfig.originalSuggestionsConsidered]). */
    val suggestions: List<OriginalSuggestion>,
)

/** Eintrag des Protokolls je übernommenes Wort: mit Entscheidung ([LogEntry]) oder ohne ([MissedEntry]). */
sealed interface LogItem {
    val timeMs: Long
    val typed: String
    val committed: String
    val kind: CommitKind
}

data class LogEntry(
    override val timeMs: Long,
    override val committed: String,
    override val kind: CommitKind,
    val input: DecisionInput,
    /** Rechnung der Entscheidung. */
    val report: DecisionReport,
    /** Rechenzeit der Entscheidung zum letzten Tastendruck des Worts, in Mikrosekunden (ohne Protokoll). */
    val decideMicros: Long,
    /** Langsamste Entscheidung seit dem vorigen Wort (alle Tastendrücke dieses Worts), in Mikrosekunden. */
    val slowestMicros: Long,
    /** Sprachen, in deren Hauptwörterbuch das Getippte steht; leer = keine oder Baustein Sprache aus. */
    val typedLanguages: Set<String>,
    /** Formsperre für eigene Kandidaten ([Candidates.shapeBlock]). */
    val ownBlock: OwnCandidateBlock,
    /** Ähnliche eigene Wörter mit dem höchsten Score ([Scoring.similarOwnWords]). */
    val similarOwn: List<OwnWord>,
    val original: OriginalView,
    /** Wörterbuch-Sprachen je Vorschlag des Originals, je Wort; leer = keine (Verlauf, Kontakte) oder Baustein Sprache aus. */
    val suggestionLanguages: Map<String, WordLanguages>,
) : LogItem {
    override val typed: String get() = input.typed
}

/**
 * Wort übernommen, ohne dass eine Entscheidung für genau dieses Getippte fertig war: die Rechnung brauchte länger, als die Tastatur wartete,
 *     oder lief nicht (z. B. Apostroph am Ende).  Die Tastatur nahm dann den Stand davor (meist: Getipptes bleibt).
 * WHY eigener Eintrag: sonst fehlte das Wort still im Protokoll und eine verlorene Korrektur war nicht zu erkennen (Gerät 2026-12-24).
 * [lastDecided]: Getipptes der letzten fertigen Entscheidung (meist ein Wortanfang), null = keine seit dem vorigen Wort.
 */
data class MissedEntry(
    override val timeMs: Long,
    override val typed: String,
    override val committed: String,
    override val kind: CommitKind,
    val lastDecided: String?,
    /** Wie [LogEntry.slowestMicros]. */
    val slowestMicros: Long,
) : LogItem

class DecisionLog {
    /** Letzte Entscheidung (je Tastendruck neu); wird beim Übernehmen des Worts zum Eintrag. */
    private class Pending(
        val input: DecisionInput,
        val report: DecisionReport,
        val language: LanguageContext,
        val original: OriginalView,
        val micros: Long,
    )

    /** Je Tastendruck seit dem letzten übernommenen Wort ([OpenDecisions]).  WHY 8: nur die letzte zählt je Wort ([MBoardCore.OPEN_DECISIONS]). */
    private val pending: OpenDecisions<Pending> = OpenDecisions(8)

    /** Zeit des letzten Übernehmens.  WHY: eine davor gestartete Rechnung, die erst danach fertig wird, gehört zum alten Wort ([onDecided]). */
    private var committedAtMs: Long = Long.MIN_VALUE

    /**
     * Rechenzeit jeder Entscheidung seit dem letzten übernommenen Wort, für die langsamste je Wort.  WHY: der Zeitbedarf zählt je Tastendruck,
     *     nicht nur beim letzten.  WHY 64: so viele Tastendrücke hat kaum ein Wort; bei mehr zählen nur die letzten 64.
     */
    private val micros: OpenDecisions<Long> = OpenDecisions(64)
    private val entries: ArrayDeque<LogItem> = ArrayDeque()

    /**
     * Je Tastendruck.  [original] wird nur bei eingeschaltetem Protokoll erhoben (kostet Rechenzeit im Original).
     * Vor dem letzten Übernehmen gestartet ([DecisionInput.nowMs]) → verworfen: die Rechnung kam nach der Leertaste fertig und gehörte
     *     sonst zum nächsten Wort (falsche „letzte fertige Rechnung“, Rechenzeit; bei gleichem Getippten die alte Entscheidung).
     * [micros]: Rechenzeit der Entscheidung.
     */
    @Synchronized
    fun onDecided(
        input: DecisionInput,
        report: DecisionReport,
        language: LanguageContext,
        original: () -> OriginalView,
        config: CoreConfig,
        micros: Long,
    ) {
        if (!config.decisionLogEnabled) {
            pending.clear()
            this.micros.clear()
            return
        }
        if (input.nowMs < committedAtMs) return
        this.micros.add(input.typed, input.nowMs, micros)
        pending.add(input.typed, input.nowMs, Pending(input, report, language, original(), micros))
    }

    /**
     * Wort übernommen: macht aus der letzten Entscheidung für genau dieses Getippte einen Eintrag; fehlt sie, einen [MissedEntry]
     *     (nicht ohne Getipptes: angetippte Vorhersage, dafür entscheidet niemand).
     * Alle bis zur Übernahme ([LearnContext.nowMs]) gestarteten Entscheidungen verfallen, später gestartete gehören zum nächsten Wort
     *     ([OpenDecisions]).  WHY: eine für einen Wortanfang gehört nie zum nächsten Wort; bei nachträglicher Korrektur kommt dieser Aufruf erst,
     *     wenn das nächste Wort schon entschieden wird.
     * WHY vor dem Lernen aufrufen: [Scoring.similarOwnWords] soll den Stand zur Entscheidung zeigen, nicht den danach.
     * WHY ähnliche Wörter erst hier: rechnen über alle gelernten Wörter -> einmal je Wort statt je Tastendruck.
     * [dataFor]: Gelerntes zur Sprachlage der Entscheidung.
     */
    @Synchronized
    fun onCommitted(
        typed: String,
        committed: String,
        kind: CommitKind,
        context: LearnContext,
        dataFor: (LanguageContext) -> ScoringData,
        config: CoreConfig,
    ) {
        val slowest: Long = micros.takeUntil(context.nowMs).maxOfOrNull { it.value } ?: 0L
        val open: List<OpenDecisions.Decided<Pending>> = pending.takeUntil(context.nowMs)
        committedAtMs = maxOf(committedAtMs, context.nowMs) // WHY maxOf: nie zurück, falls ein Wort mit älterer Übernahme-Zeit nachkommt
        if (!mayRecord(context, config)) return
        val decided: Pending? = open.lastOrNull { it.typed == typed }?.value
        if (decided == null) {
            if (typed.isNotEmpty()) add(MissedEntry(context.nowMs, typed, committed, kind, open.lastOrNull()?.typed, slowest), config)
            return
        }
        val data: ScoringData = dataFor(decided.language)
        add(LogEntry(
            timeMs = context.nowMs,
            committed = committed,
            kind = kind,
            input = decided.input,
            report = decided.report,
            decideMicros = decided.micros,
            slowestMicros = slowest,
            typedLanguages = decided.language.of(typed),
            ownBlock = Candidates.shapeBlock(decided.input.typed, config),
            similarOwn = Scoring.similarOwnWords(decided.input, data, config, SIMILAR_LIMIT),
            original = decided.original,
            suggestionLanguages = decided.original.suggestions.associate { it.word to decided.language.ofText(it.word) },
        ), config)
    }

    private fun add(item: LogItem, config: CoreConfig) {
        entries.addFirst(item)
        trim(config)
    }

    private fun trim(config: CoreConfig) {
        while (entries.size > config.decisionLogWords) entries.removeLast()
    }

    /** Feldwechsel: die offene Entscheidung gehört zum alten Feld. */
    @Synchronized
    fun onFieldChanged() {
        pending.clear()
        micros.clear()
    }

    /** Abschalten leert alles (Datenschutz); eine kleinere Länge kürzt sofort. */
    @Synchronized
    fun onConfigChanged(config: CoreConfig) {
        if (!config.decisionLogEnabled) clear() else trim(config)
    }

    @Synchronized
    fun clear() {
        pending.clear()
        micros.clear()
        entries.clear()
    }

    /** Neuester Eintrag zuerst. */
    @Synchronized
    fun snapshot(): List<LogItem> = entries.toList()

    companion object {
        const val SIMILAR_LIMIT: Int = 5

        /** INVARIANT: nicht in Inkognito-/Passwort-Feldern und nicht in Apps mit Ausnahme "nicht lernen". */
        fun mayRecord(context: LearnContext, config: CoreConfig): Boolean =
            config.decisionLogEnabled && !context.privateField && !context.appMode.blocksLearning
    }
}
