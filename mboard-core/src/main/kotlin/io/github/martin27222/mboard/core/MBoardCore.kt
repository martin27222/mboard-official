// WHAT: Fassade der Bewertungsschicht: hält Zustand (Wörter, Wortpaare, Sprach-Verlauf, Kürzel, App-Ausnahmen, Zähler, Konfiguration)
// und bietet genau die Funktionen, die die Anschlussstellen im Original aufrufen.
// WHY: eine Fassade: Anschlussstellen rufen je EINE Funktion; Android-Seite kennt keine Regeln.
package io.github.martin27222.mboard.core

import java.util.concurrent.Executor

/** Gespeicherter Zustand, einmal beim Start geladen. */
data class PersistedState(
    val words: List<WordEntry>,
    val shortcuts: Map<String, String>,
    val appRules: Map<String, AppMode>,
    val stats: Map<String, Long>,
    val journal: List<JournalEntry>,
    /** Wortpaare, Schlüssel "davor wort" im Feld [WordEntry.word] ([PairStore]). */
    val pairs: List<WordEntry>,
    val pairJournal: List<JournalEntry>,
    /** Fehler-Tabelle, Schlüssel eines Tippfehler-Schritts im Feld [WordEntry.word] ([TypoTable]). */
    val typos: List<WordEntry>,
    val typoJournal: List<JournalEntry>,
    /** Finger-Versatz ([FingerOffsets]). */
    val fingers: List<FingerRow>,
    /** Zähler "bewusst" je Wort ([ScoringData.conscious]). */
    val conscious: List<WordEntry>,
    val consciousJournal: List<JournalEntry>,
    /** Zähler "gemeint" je Buchstabe ([MeantCounts]). */
    val meant: List<WordEntry>,
    val meantJournal: List<JournalEntry>,
    /** Korrektur-Paare "getippt gemeint" ([CorrectionPairs]). */
    val corrections: List<WordEntry>,
    val correctionJournal: List<JournalEntry>,
)

/** Alles, was die Datenbank können muss. */
interface Persistence {
    val words: WordSink
    val shortcuts: ShortcutSink
    val appRules: AppRuleSink
    val stats: StatSink
    val journal: JournalSink
    val pairs: WordSink
    val pairJournal: JournalSink
    val typos: WordSink
    val typoJournal: JournalSink
    val fingers: FingerSink
    val conscious: WordSink
    val consciousJournal: JournalSink
    val meant: WordSink
    val meantJournal: JournalSink
    val corrections: WordSink
    val correctionJournal: JournalSink

    /**
     * Alle Schreibvorgänge während [block] (aus jedem Thread) gehen zusammen und in ihrer Reihenfolge in die Ablage (App: eine Transaktion).
     * Bricht der Prozess vorher ab, gilt nichts davon; wirft [block], wird das schon Geänderte geschrieben (der Speicherstand bleibt maßgeblich).
     * WHY: ein übernommenes Wort schreibt 50 bis 80 Zeilen; einzeln kostet jede einen Speicherzugriff, und ein Abbruch ließe einen halben Stand.
     */
    fun <T> batch(block: () -> T): T
}

/**
 * Wörterbücher des Originals: geladene Sprachen und Abfrage des Häufigkeitswerts f (0..255) je Sprache, in deren Hauptwörterbuch ein Wort steht.
 * WHY f statt nur "steht drin": eine Abfrage liefert Sprache (Sprach-Vektor) und Häufigkeit (Wahrscheinlichkeitsmodell).
 * [frequencyIn]: (Wort, Sprache) -> f nur im Wörterbuch dieser Sprache, null = steht dort nicht; gleich `frequenciesOf(Wort)[Sprache]`.
 * [ngramFrequenciesOf]: (Wort davor, Wort) -> f nach dem Wort davor je Sprache (Folgewort-Daten; ohne Paar im Wörterbuch f allein).
 * [dictionaryVersion]: Stand der Wörterbücher; gleicher Stand = gleiche Antworten.  Was der Kern aus den Antworten über Entscheidungen hinweg
 *     merkt (eigene Kompositum-Teile, [OwnPartsCache]), gilt nur für diesen Stand.  WHY: ein Wörterbuch, das beim Abfragen noch lud, gälte sonst
 *     bis zum Neustart als „steht nicht drin“.
 */
class LanguageSource(
    val available: Set<String>,
    val frequenciesOf: (String) -> Map<String, Int>,
    val frequencyIn: (String, String) -> Int?,
    val ngramFrequenciesOf: (String, String) -> Map<String, Int>,
    val dictionaryVersion: Long,
) {
    companion object {
        /** Ohne Wörterbücher.  WHY eigene Lambdas statt [LanguageContext.NO_NGRAMS]: dessen Begleitobjekt nutzt dieses, Kreis beim Laden. */
        val NONE: LanguageSource = LanguageSource(emptySet(), { emptyMap() }, { _, _ -> null }, { _, _ -> emptyMap() }, 0L)
    }
}

/**
 * Anteil "so gemeint" des Getippten (E10) aus der letzten Entscheidung, bis das Wort übernommen ist.
 * [kept]: Schreibweisen, in denen das Getippte stehen bleibt (wie getippt, am Satzanfang auch groß).
 */
private class TypedCertainty(val input: DecisionInput, val kept: Set<String>, val certainty: Double, val reading: Reading)

/**
 * [compounds]: Kompositum-Tabelle je Sprache ([CompoundTable]), einmal beim Start geladen; fehlende Sprache = keine Komposita.
 * [commonWords]: häufige Wörter je Sprache ([CommonWords]), ebenso; fehlende Sprache = Trennung mit Tippfehler nur aus eigenen Wörtern.
 * [endings]: Endungen je Sprache ([EndingTable]), ebenso; fehlende Sprache = neue Beugungsformen wiegen nur als neue Buchstabenfolge.
 * [wordPairs]: Wortpaar-Tabelle je Sprache ([WordPairTable]), ebenso; fehlende Sprache = nach dem Wort davor nur die Paare im Wörterbuch.
 * [letterTables]: Buchstaben-Tabelle je Sprache ([LetterTable]), ebenso; fehlende Sprache = neue Folge nur nach den eigenen Wörtern.
 */
class MBoardCore(
    state: PersistedState,
    /** Ablage; Lernschritte schreiben je Schritt zusammen ([Persistence.batch]). */
    private val persistence: Persistence,
    initialConfig: CoreConfig,
    val compounds: Map<String, CompoundTable>,
    val commonWords: Map<String, CommonWords>,
    val endings: Map<String, EndingTable>,
    val wordPairs: Map<String, WordPairTable>,
    val letterTables: Map<String, LetterTable>,
    /** Neubau der Modelle nach einer Änderung am Wortbestand ([BackgroundBuild]); am Gerät ein eigener Thread, in Tests derselbe. */
    background: Executor,
) {
    /** Setzen wirkt sofort; Abschalten des Protokolls leert es. */
    @Volatile
    var config: CoreConfig = initialConfig
        set(value) {
            field = value
            decisionLog.onConfigChanged(value)
        }

    private val journal: Journal = Journal(state.journal, persistence.journal)
    val words: WordStore = WordStore(state.words, persistence.words, journal)
    val shortcuts: ShortcutTable = ShortcutTable(state.shortcuts, persistence.shortcuts)
    val appRules: AppRules = AppRules(state.appRules, persistence.appRules)
    val stats: Stats = Stats(state.stats, persistence.stats)
    private val pairJournal: Journal = Journal(state.pairJournal, persistence.pairJournal)
    val pairs: PairStore = PairStore.of(state.pairs, persistence.pairs, pairJournal)
    private val typoJournal: Journal = Journal(state.typoJournal, persistence.typoJournal)
    val typos: TypoTable = TypoTable(WordStore(state.typos, persistence.typos, typoJournal))
    val fingers: FingerOffsets = FingerOffsets(state.fingers, persistence.fingers)
    private val consciousJournal: Journal = Journal(state.consciousJournal, persistence.consciousJournal)
    val conscious: WordStore = WordStore(state.conscious, persistence.conscious, consciousJournal)
    private val meantJournal: Journal = Journal(state.meantJournal, persistence.meantJournal)
    val meant: MeantCounts = MeantCounts(WordStore(state.meant, persistence.meant, meantJournal, MeantCounts::groupOf))
    private val correctionJournal: Journal = Journal(state.correctionJournal, persistence.correctionJournal)
    val corrections: CorrectionPairs = CorrectionPairs(WordStore(state.corrections, persistence.corrections, correctionJournal))
    /** Nach jeder Änderung am Wortbestand neu gebaut ([BackgroundBuild]): Buchstaben-Modell, eigene Kompositum-Teile, eigene Wörter der Suche. */
    val letters: LetterModelCache = LetterModelCache(background)
    val ownParts: OwnPartsCache = OwnPartsCache(background)
    val ownTypo: OwnTypoCache = OwnTypoCache(background)
    internal val learner: Learner = Learner(words, pairs, typos, conscious, meant, corrections, fingers, shortcuts, stats)

    /** Eingefroren für das Lernen nach Sicherheit (E10), je Entscheidung seit dem letzten übernommenen Wort ([OpenDecisions]). */
    private val certainties: OpenDecisions<TypedCertainty> = OpenDecisions(OPEN_DECISIONS)

    /** Wort direkt vor dem im Aufbau, falls die Leertaste dahinter ein Vertipper sein kann ([JoinedWords]); null = keins. */
    @Volatile
    private var previousWord: PreviousWord? = null

    /** Übernahmezeit des Worts, das im Text steht, aber noch nicht gelernt ist ([onCommitPending]); null = keins. */
    @Volatile
    private var pendingSinceMs: Long? = null
    val decisionLog: DecisionLog = DecisionLog()

    /** WHY über Feldwechsel behalten: die Sprache des letzten Texts schätzt die des nächsten besser als "alle gleich", passt sich rasch an. */
    private val languageTracker: LanguageTracker = LanguageTracker()

    /**
     * Schritt 1: Kürzel-Treffer oder null.  [separator]: das Zeichen, das das Wort gerade beendet.
     * [capitalizeStart] ([SentenceStart.capitalizesAt]): der Zieltext beginnt groß, wenn "Satzanfang groß" an ist (gleiche Regel wie [Scoring.capitalizedAtSentenceStart]).
     */
    fun expandShortcut(typed: String, capitalizeStart: Boolean, separator: String = ""): ShortcutHit? {
        val current: CoreConfig = config
        if (!current.shortcutsEnabled) return null
        val hit: ShortcutHit = shortcuts.expand(typed, capitalizeStart, separator) ?: return null
        return if (capitalizeStart && current.capitalizeSentenceStart) hit.copy(target = WordForms.sentenceCase(hit.target)) else hit
    }

    /** Schritte 3-5: Entscheidung über die Autokorrektur.  [original]: Werte des Originals fürs Protokoll, nur bei Bedarf erhoben. */
    fun decide(input: DecisionInput, languages: LanguageSource, original: () -> OriginalView): Decision {
        val startNs: Long = System.nanoTime()
        val current: CoreConfig = config
        val language: LanguageContext = languageContext(languages, current, input.nowMs)
        // WHY vor der Rechnung: ein bearbeitetes zurückgeholtes Wort zählt nicht mehr als gewollt ([Learner.onComposing])
        persistence.batch { learner.onComposing(input.typed, input.textToCursor, input.nowMs, current) }
        if (!current.decidesNow(input.atWordEnd) && input.correctionAllowed) return Decision.KeepTyped // WHY nach onComposing: Stelle eines zurückgeholten Worts; WHY correctionAllowed: ohne Autokorrektur übernimmt das Feld ohne Rechnung am Wortende (commitTyped), lernte sonst nichts
        val data: ScoringData = scoringData(words, letters, ownParts, ownTypo, language, languages.available, learner.phase(input.nowMs, current))
        val single: DecisionReport = Scoring.explain(input, data, current, learner.isIntendedRetype(input.typed), learner.isJustReverted(input.typed))
        typedCertainty(input, single)?.let { synchronized(certainties) { certainties.add(input.typed, input.nowMs, it) } }
        val joined: DecisionReport? =
            if (current.joinWordsEnabled) previousWordFor(input)?.let { JoinedWords.explain(it, input, single, data, current) } else null
        val report: DecisionReport = joined ?: single
        // WHY verbunden beide Wörter als Getipptes: so meldet die Tastatur es beim Übernehmen, der Eintrag zeigt die ganze Rechnung
        val logged: DecisionInput = (report.decision as? Decision.Joined)?.let { input.copy(typed = it.replaced, touch = null) } ?: input
        // WHY Zeit ohne Protokoll-Erhebung: gemessen wird, was jeder Tastendruck kostet (Fertig-Kriterium "Zeitbedarf je Tastendruck")
        decisionLog.onDecided(logged, report, language, original, current, (System.nanoTime() - startNs) / NANOS_PER_MICRO)
        return report.decision
    }

    /** Rechengrundlage mit Wortbestand [words] samt Zwischenspeichern ([WordReview]: eigene).  WHY Tabellen nur geladener Sprachen: sonst gälte ein englisches Kompositum auch ohne englisches Wörterbuch (Plan F6, T5). */
    fun scoringData(words: WordStore, letters: LetterModelCache, ownParts: OwnPartsCache, ownTypo: OwnTypoCache, language: LanguageContext, available: Set<String>, phase: PhaseReading): ScoringData =
        ScoringData(words, pairs, typos, conscious, meant, corrections, fingers, language, letters,
            compounds.filterKeys { it in available }, commonWords.filterKeys { it in available }, endings.filterKeys { it in available },
            wordPairs.filterKeys { it in available }, letterTables.filterKeys { it in available }, ownParts, ownTypo, phase.factor, phase.spreadScale)

    /**
     * Anteil "so gemeint" des Getippten; null bei ausgeschalteter Bewertung.
     * WHY auch bei "korrigieren": kommt die Korrektur zu spät, bleibt das Getippte stehen, obwohl es sehr wahrscheinlich ein Tippfehler ist.
     */
    private fun typedCertainty(input: DecisionInput, report: DecisionReport): TypedCertainty? {
        val details: ProbabilityDetails = report.details ?: return null
        val decision: Decision = report.decision
        val capitalized: String? =
            if (decision is Decision.Correct && report.capitalized && report.reason != DecisionReason.PROBABLE_CORRECTION) decision.word else null
        return TypedCertainty(input, setOfNotNull(input.typed, capitalized), details.certainty, Reading.of(input, details))
    }

    /**
     * Anteil "so gemeint" ([decided]) für das übernommene Wort; null = voller Punkt (Korrektur, angetippter Vorschlag, Bewertung aus).
     * Ohne Entscheidung für genau dieses Getippte (Rechnung nicht fertig, Feld ohne Vorschläge) 0 = nichts lernen.
     * WHY nicht nachrechnen: ohne die Vorschläge des Originals fehlt meist das gemeinte Wort, der Tippfehler gälte zu ≈ 80 % als gewollt
     *     (Gegenprüfung 2026-12-22, Befund 1), und die Rechnung liefe auf dem UI-Thread.  Ein Punkt weniger schadet kaum, ein gelernter Tippfehler schon.
     */
    private fun certaintyOf(decided: TypedCertainty?, typed: String, committed: String, kind: CommitKind): Double? = when {
        kind == CommitKind.PICKED || !config.scoringEnabled -> null
        decided != null -> decided.certainty.takeIf { committed in decided.kept }
        committed != typed -> null
        else -> 0.0
    }

    /**
     * Merkt das übernommene Wort für [JoinedWords]; null ohne Entscheidung, nach angetipptem Vorschlag (ausdrücklich gewählt) oder ohne
     * Tipp auf die Leertaste.  Der Versatz der Leertaste wird abgezogen wie beim Buchstaben ([fingerOffset]).
     */
    private fun previousWordOf(decided: TypedCertainty?, committed: String, kind: CommitKind, touch: TouchInput?): PreviousWord? {
        val space: SeparatorTap = touch?.separator?.takeIf { it.key == FingerOffsets.SPACE } ?: return null
        if (decided == null || kind == CommitKind.PICKED) return null
        val prev: Char = if (space.shifted) FingerOffsets.SHIFT else decided.input.typed.last().lowercaseChar()
        val offset: OffsetEstimate = fingerOffset(touch.posture, prev, FingerOffsets.SPACE, touch.keys)
        return PreviousWord(decided.input, decided.reading, committed, KeyPoint(space.point.x - offset.x, space.point.y - offset.y))
    }

    /**
     * Tastendruck: Versatz, um den der Fingerpunkt auf [key] nach [prev] zurückgeschoben wird; [OffsetEstimate.NONE] bei Baustein aus.
     * [keys]: Tastenmitten in Tasten-Einheiten ([TouchInput.keys]).
     */
    fun fingerOffset(posture: Posture, prev: Char, key: Char, keys: Map<Char, KeyPoint>): OffsetEstimate {
        val current: CoreConfig = config
        return if (current.fingerOffsetEnabled) fingers.estimate(posture, prev, key, keys, current) else OffsetEstimate.NONE
    }

    /**
     * Tastendruck: wahrscheinlichste Taste ([KeyChoice]); null bei Baustein aus (Rechteck des Originals gilt).
     * Ohne Finger-Versatz (Baustein aus) liegt die Mitte jeder Glockenkurve auf der Tastenmitte; die Streuung gilt weiter.
     */
    fun chooseKey(posture: Posture, input: KeyChoiceInput, nowMs: Long): KeyChoiceResult? {
        val current: CoreConfig = config
        if (!current.keyChoiceEnabled) return null
        // WHY lazy: im Kern der Taste (häufigster Fall) wird keine Häufigkeit gebraucht
        val priors: Map<Char, Double> by lazy { KeyPrior.of(input.keys.keys, input.prev, { meant.pointsOf(it, nowMs, current.halfLifeDays) }, current) }
        val letterKeys: Map<Char, KeyPoint> = input.keys.filterKeys { it !in FingerOffsets.SEPARATOR_KEYS }
        val scale: Double = learner.phase(nowMs, current).spreadScale // WHY einmal je Tastendruck gelesen, gilt für jede Taste gleich
        val model: (Char) -> TapModel = { key ->
            fingers.model(posture, input.prev, key, letterKeys, current, current.probability.defaultSpread).forKeyChoice(current, scale)
        }
        return KeyChoice.choose(input, model, { priors.getValue(it) }, current)
    }

    /** Tastenwahl hat einen Buchstaben anders gewählt als das Rechteck. */
    fun onKeyChoiceUsed() {
        stats.increment(KeyChoiceOutcome.CHANGED)
    }

    /** Gewählter Buchstabe gelöscht und durch den der getroffenen Taste ersetzt ([KeyChoiceOutcome.retypedAsHit]). */
    fun onKeyChoiceRetyped() {
        stats.increment(KeyChoiceOutcome.UNDONE)
    }

    /** Wort übernommen: Urteil je geänderter Stelle ([KeyChoiceOutcome.judge]) zählen. */
    fun onKeyChoicesCommitted(typed: String, committed: String, marks: List<KeyChoiceResult?>) {
        KeyChoiceOutcome.judge(typed, committed, marks).forEach { stats.increment(it) }
    }

    /**
     * Sprachlage jetzt: Vorhersage des Sprach-HMM für das nächste Wort, eingefroren; ohne Baustein C oder ohne geladene Sprache wirkt Sprache nicht.
     * WHY Wörterbuch-Abfrage auch ohne Baustein C: das Wahrscheinlichkeitsmodell braucht die Häufigkeit ([LanguageContext.frequencies]).
     */
    private fun languageContext(languages: LanguageSource, config: CoreConfig, nowMs: Long): LanguageContext {
        val shares: LanguageShares = if (config.languageEnabled && languages.available.isNotEmpty()) {
            LanguageShares(LanguageHmm.predict(languageTracker.posterior(), languageModel(languages.available, nowMs, config)))
        } else {
            LanguageShares.NONE
        }
        return LanguageContext(shares, languages)
    }

    /** Schritt 6: Wort übernommen. */
    fun onCommitted(
        typed: String,
        committed: String,
        kind: CommitKind,
        atSentenceStart: Boolean,
        prevWord: String?,
        isInDictionary: (String) -> Boolean,
        languages: LanguageSource,
        context: LearnContext,
        touch: TouchInput? = null,
    ): Unit = persistence.batch {
        val current: CoreConfig = config
        val language: LanguageContext = languageContext(languages, current, context.nowMs)
        decisionLog.onCommitted(typed, committed, kind, context, { scoringData(words, letters, ownParts, ownTypo, it, languages.available, learner.phase(context.nowMs, current)) }, current)
        // WHY vor observeLanguage und Lernen: gilt der Stand bei der Entscheidung (Projektregel "Erhebung ≠ Nutzung")
        val decided: TypedCertainty? = synchronized(certainties) { certainties.takeUntil(context.nowMs) }.lastOrNull { it.typed == typed }?.value
        pendingSinceMs = null
        previousWord = previousWordOf(decided, committed, kind, touch)
        val certainty: Double? = certaintyOf(decided, typed, committed, kind)
        // WHY Sprache dieses Worts (mit dem Wort selbst gerechnet) als Aufteilung der Punkte: so verteilt Bayes ein Wort auf die Sprachen
        val parts: Map<String, Double> = observeLanguage(committed, languages, language, context, current)
        learner.onCommitted(typed, committed, kind, atSentenceStart, prevWord, parts, isInDictionary, context, current, touch, certainty)
    }

    /**
     * Sprach-HMM: jedes lernbare Wort von [committed] nacheinander beobachten, Zustand weitergeben, Zähler lernen (wenn Lernen erlaubt).
     * Liefert P(Sprache | Wörter bis zum letzten) ohne Nullen; leer ohne Baustein Sprache.
     * WHY nur lernbare Wörter: Zahlen, Adressen und Kürzel-Ziele mit Satzzeichen haben keine Sprache.  WHY je Wort: "auf dem" sind 2 Wörter.
     */
    private fun observeLanguage(committed: String, languages: LanguageSource, language: LanguageContext, context: LearnContext, config: CoreConfig): Map<String, Double> {
        if (language.shares.shares.isEmpty()) return emptyMap()
        val model: LanguageModel = languageModel(languages.available, context.nowMs, config)
        val scales = DictionaryShares(language, config.probability)
        val learns: Boolean = learner.mayLearn(context, config)
        val words: List<String> = committed.split(' ').filter { WordForms.isLearnable(it) }
        val last: Map<String, Double> = words.fold(languageTracker.posterior()) { state, word ->
            val step: LanguageStep = LanguageHmm.observe(state, model, scales.likelihood(word, languages.available, config))
            if (learns) meant.addLanguageCounts(step.counts, context.nowMs, config.halfLifeDays)
            step.posterior
        }
        if (words.isNotEmpty()) languageTracker.set(last)
        return if (words.isEmpty()) language.shares.shares.filterValues { it > 0.0 } else last.filterValues { it > 0.0 }
    }

    private fun languageModel(available: Set<String>, nowMs: Long, config: CoreConfig): LanguageModel =
        LanguageHmm.model(available, { meant.pointsOf(it, nowMs, config.halfLifeDays) }, config)

    /** Schritt 6: Autokorrektur zurückgenommen.  [isInDictionary] wie bei [onCommitted] (zählt das zurückgeholte Wort als neu?). */
    fun onReverted(typed: String, isInDictionary: (String) -> Boolean, context: LearnContext): Unit = persistence.batch {
        pendingSinceMs = null
        previousWord = null
        learner.onReverted(typed, isInDictionary, context, config)
    }

    /** Schritt 6: [text] (ein Wort oder eine markierte Textstelle) nachträglich gelöscht oder geändert. */
    fun onUnlearned(text: String, nowMs: Long): Unit = persistence.batch {
        learner.onUnlearned(text, nowMs, config)
    }

    /** Schritt 6: das eben als gelöscht gemeldete [committed] geht in einem neuen Wort weiter ([Learner.onContinued]). */
    fun onContinued(committed: String) {
        learner.onContinued(committed)
    }

    /**
     * Wort steht seit [commitMs] im Text, wird aber erst später gelernt ([onCommitted]): seine Korrektur rechnet noch (nachträgliche Korrektur der App).
     * Entscheidungen danach gehören zum nächsten Wort und rechnen bis zum Lernen ohne Wort davor ([previousWordFor]).
     */
    fun onCommitPending(commitMs: Long) {
        pendingSinceMs = commitMs
    }

    /**
     * Wort davor für die Entscheidung [input].  WHY nach [onCommitPending] keins: das Wort direkt davor ist dann das offene, noch nicht gelernte;
     *     das gespeicherte stünde zwei Wörter zurück.  WHY bis zur Übernahme schon: die späte Rechnung des offenen Worts selbst rechnet so wie
     *     rechtzeitig ([DecisionInput.nowMs] = Zeit der Anfrage).
     */
    private fun previousWordFor(input: DecisionInput): PreviousWord? {
        val pendingSince: Long? = pendingSinceMs
        return previousWord.takeIf { pendingSince == null || input.nowMs <= pendingSince }
    }

    /** Feldwechsel: offenes Zurücknehmen gilt, Merkliste der Korrekturen verfällt. */
    fun onFieldChanged() {
        learner.onFieldChanged()
        synchronized(certainties) { certainties.clear() }
        pendingSinceMs = null
        previousWord = null
        decisionLog.onFieldChanged()
    }

    /** Verblasste Wörter und Paare, überzählige Paare und altes Tagebuch löschen (beim Start).  Liefert die Anzahl gelöschter Wörter. */
    fun prune(nowMs: Long): Int = persistence.batch {
        val current: CoreConfig = config
        // WHY beim Start, nur bei leerem Zähler: einmalig nach dem Update auf das Fehler-Modell ([MeantCounts.seed]); danach lernt er mit jedem Wort mit
        if (meant.size == 0 && words.size > 0) meant.seed(words.snapshot(), nowMs, current.halfLifeDays)
        // WHY danach: nach einer frischen Erstbefüllung enthält der Zähler das Wortende schon (dann ohne Wirkung)
        if (words.size > 0) meant.seedSpace(words.snapshot(), nowMs, current.halfLifeDays)
        journal.prune(nowMs)
        pairJournal.prune(nowMs)
        typoJournal.prune(nowMs)
        consciousJournal.prune(nowMs)
        meantJournal.prune(nowMs)
        correctionJournal.prune(nowMs)
        conscious.prune(nowMs, current.halfLifeDays, current.deleteThreshold)
        meant.prune(nowMs, current.halfLifeDays, current.deleteThreshold)
        corrections.prune(nowMs, current.halfLifeDays, current.deleteThreshold)
        typos.prune(nowMs, current.halfLifeDays, current.deleteThreshold)
        pairs.prune(nowMs, current.halfLifeDays, current.deleteThreshold, current.maxPairs)
        words.prune(nowMs, current.halfLifeDays, current.deleteThreshold)
    }

    /** Beim Start, im Hintergrund: Buchstaben-Modell vorab bauen.  WHY: sonst zahlt die erste Entscheidung den vollen Bau (danach nur Unterschiede). */
    fun warmUp() {
        val p: ProbabilityConfig = config.probability
        val version: Long = words.vocabularyVersion
        // WHY alle Tabellen: hier ist noch keine Sprache geladen; die Wörterbuch-Modelle bleiben gemerkt, die erste Entscheidung baut nur noch zusammen
        // WHY Bestand vorher lesen: der Bau darf nur unveränderliche Eingaben nutzen ([BackgroundBuild]), gelernt wird womöglich gleichzeitig
        val vocabulary: List<String> = LetterModelCache.vocabulary(words.snapshot())
        letters.of(version, p.letterPrior, p.letterFlatShare, letterTables) { vocabulary }
    }

    /** Einstellungen: ein Wort von Hand löschen, samt seiner Paare. */
    fun removeWord(word: String): Unit = persistence.batch {
        words.remove(word)
        conscious.remove(word)
        pairs.removeWord(word)
        corrections.removeWord(word)
        learner.forgetRecent()
    }

    /** Einstellungen: alle gelernten Wörter, Paare, Tippfehler, bewussten Punkte, Zähler "gemeint" und Korrektur-Paare löschen. */
    fun clearWords(): Unit = persistence.batch {
        words.clear()
        pairs.clear()
        typos.clear()
        conscious.clear()
        meant.clear()
        corrections.clear()
        learner.forgetRecent()
    }

    /** Einstellungen: gelernten Finger-Versatz löschen.  WHY eigener Knopf: unabhängig von Wörtern (z.B. neue Hülle, neues Handy). */
    fun clearFingerOffsets() {
        fingers.clear()
        learner.forgetRecent()
    }

    /** Einstellungen: alles seit [sinceMs] Gelernte zurücknehmen.  Liefert die Anzahl geänderter Wörter. */
    fun undoLearningSince(sinceMs: Long, nowMs: Long): Int = persistence.batch {
        // WHY forgetRecent: ein späteres Löschen im Textfeld würde sonst Punkte abziehen, die schon zurückgenommen sind
        learner.forgetRecent()
        val current: CoreConfig = config
        pairs.undoSince(sinceMs, nowMs, current.halfLifeDays, current.deleteThreshold)
        typos.undoSince(sinceMs, nowMs, current.halfLifeDays, current.deleteThreshold)
        conscious.undoSince(sinceMs, nowMs, current.halfLifeDays, current.deleteThreshold)
        meant.undoSince(sinceMs, nowMs, current.halfLifeDays, current.deleteThreshold)
        corrections.undoSince(sinceMs, nowMs, current.halfLifeDays, current.deleteThreshold)
        words.undoSince(sinceMs, nowMs, current.halfLifeDays, current.deleteThreshold)
    }

    private companion object {
        const val NANOS_PER_MICRO: Long = 1_000L

        /** WHY 8: gebraucht wird nur die letzte für das übernommene Wort; mehr Tastendrücke liegen zwischen zwei Übernahmen nur bei langen Wörtern. */
        const val OPEN_DECISIONS: Int = 8
    }
}
