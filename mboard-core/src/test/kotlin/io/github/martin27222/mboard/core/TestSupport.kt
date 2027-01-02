// WHAT: Test-Hilfen: Persistenz im Speicher, feste Uhr.
// WHY: Kern-Tests laufen ohne Android und ohne Datei, die Uhr steuert der Test.
package io.github.martin27222.mboard.core

import java.io.File

const val DAY_MS: Long = 86_400_000L

/**
 * Startwerte der mitgelieferten Sprachdateien `language_<sprache>.tsv`, Sprache aus dem Dateinamen wie in der App (`MBoardLanguageTables`).
 * WHY die echten Dateien: Tests prüfen die ausgelieferten Werte mit.  WHY Fehler statt leer: sonst rechneten alle Tests still ohne Sprache.
 */
val SHIPPED_LANGUAGES: Map<String, LanguageDefaults> = run {
    val dir = File("../app/src/main/assets/mboard")
    val files: Map<String, File> = requireNotNull(dir.listFiles()) { "no assets at ${dir.absolutePath}" }
        .mapNotNull { file -> LanguageFileNames.languageOf("language", file.name)?.let { it to file } }.toMap()
    require(files.isNotEmpty()) { "no language files in ${dir.absolutePath}" }
    files.mapValues { (language, file) ->
        file.useLines { LanguageDefaults.parse(it) }.also { LanguageFileNames.requireSame(file.name, language, it.language) }
    }
}

val SHIPPED_SCALES: Map<String, DictScale> = LanguageDefaults.scales(SHIPPED_LANGUAGES)

fun shippedScale(language: String): DictScale = SHIPPED_SCALES[language] ?: error("no language file for $language")

/** Mitgelieferte Buchstaben-Tabellen `letters_<sprache>.tsv` ([LetterTable]), Sprache aus dem Dateinamen wie in der App. */
val SHIPPED_LETTERS: Map<String, LetterTable> = requireNotNull(File("../app/src/main/assets/mboard").listFiles()) { "no assets" }
    .mapNotNull { file -> LanguageFileNames.languageOf("letters", file.name)?.let { it to file } }.toMap()
    .mapValues { (language, file) -> file.useLines { LetterTable.parse(it) }.also { LanguageFileNames.requireSame(file.name, language, it.language) } }

/**
 * Mitgelieferte Kompositum-Tabellen `compounds_<sprache>.tsv` ([CompoundTable]).
 * WHY ganze Tabelle statt Auszug: die Glättung hängt an der Zahl gezählter Formen und an allen Zählungen; ein Auszug mit echten Summen wiegt falsch.
 */
val SHIPPED_COMPOUNDS: Map<String, CompoundTable> = requireNotNull(File("../app/src/main/assets/mboard").listFiles()) { "no assets" }
    .mapNotNull { file -> LanguageFileNames.languageOf("compounds", file.name)?.let { it to file } }.toMap()
    .mapValues { (language, file) -> file.useLines { CompoundTable.parse(it) }.also { LanguageFileNames.requireSame(file.name, language, it.language) } }

/** Mitgelieferte Endungs-Tabellen `endings_<sprache>.tsv` ([EndingTable]); gehören zu den Kompositum-Tabellen (Naht-Regel, [OwnParts]). */
val SHIPPED_ENDINGS: Map<String, EndingTable> = requireNotNull(File("../app/src/main/assets/mboard").listFiles()) { "no assets" }
    .mapNotNull { file -> LanguageFileNames.languageOf("endings", file.name)?.let { it to file } }.toMap()
    .mapValues { (language, file) -> file.useLines { EndingTable.parse(it) }.also { LanguageFileNames.requireSame(file.name, language, it.language) } }

/** Startwerte wie auf dem Gerät: [CoreConfig] mit denen der Sprachdateien ([SHIPPED_LANGUAGES]). */
/**
 * Für Fälle, die nicht die Suche mit mehreren Tippfehlern prüfen, aber Kauderwelsch tippen.  WHY: ohne Tastenlage gilt jede Taste als Nachbar
 *     (0,17 %), die Suche fände dann eigene Wörter mit 5 Fehlern ("xyzzy" → "jazz").
 */
val NO_TYPO_SEARCH: CoreConfig by lazy { TEST_CONFIG.copy(probability = TEST_CONFIG.probability.copy(typoSearchMaxSteps = 0)) }

val TEST_CONFIG: CoreConfig = CoreConfig(
    probability = ProbabilityConfig(dictionaryScales = SHIPPED_SCALES, newWordShares = LanguageDefaults.newWordShares(SHIPPED_LANGUAGES)),
    // WHY aus: sonst hinge jeder Test mit einer Folge von Wörtern an deren Fehlerzahl; die Fehlerphase prüft TypingPhaseTest, die Wirkung die Messung
    phaseEnabled = false,
    // WHY aus: wie die Fehlerphase; Streuungsphase prüft SpreadPhaseTest
    spreadPhaseEnabled = false,
)

class MemoryWordSink : WordSink {
    val saved: MutableMap<String, WordEntry> = mutableMapOf()
    override fun upsert(entry: WordEntry) { saved[entry.word] = entry }
    override fun delete(word: String) { saved.remove(word) }
    override fun deleteAll() { saved.clear() }
}

class MemoryJournalSink : JournalSink {
    val saved: MutableList<JournalEntry> = mutableListOf()
    override fun upsert(entry: JournalEntry) {
        saved.removeAll { it.word == entry.word && it.bucketMs == entry.bucketMs }
        saved.add(entry)
    }
    override fun deleteWord(word: String) { saved.removeAll { it.word == word } }
    override fun deleteFrom(bucketMs: Long) { saved.removeAll { it.bucketMs >= bucketMs } }
    override fun deleteBefore(bucketMs: Long) { saved.removeAll { it.bucketMs < bucketMs } }
    override fun deleteAll() { saved.clear() }
}

class MemoryPersistence : Persistence {
    /** Zahl der Aufrufe von [batch] (auch verschachtelte). */
    var batches: Int = 0
    override fun <T> batch(block: () -> T): T {
        batches++
        return block()
    }
    override val words: MemoryWordSink = MemoryWordSink()
    override val journal: MemoryJournalSink = MemoryJournalSink()
    override val pairs: MemoryWordSink = MemoryWordSink()
    override val pairJournal: MemoryJournalSink = MemoryJournalSink()
    val savedWords: MutableMap<String, WordEntry> get() = words.saved
    val savedJournal: MutableList<JournalEntry> get() = journal.saved
    val savedPairs: MutableMap<String, WordEntry> get() = pairs.saved
    override val typos: MemoryWordSink = MemoryWordSink()
    override val typoJournal: MemoryJournalSink = MemoryJournalSink()
    override val conscious: MemoryWordSink = MemoryWordSink()
    override val consciousJournal: MemoryJournalSink = MemoryJournalSink()
    override val meant: MemoryWordSink = MemoryWordSink()
    override val meantJournal: MemoryJournalSink = MemoryJournalSink()
    override val corrections: MemoryWordSink = MemoryWordSink()
    override val correctionJournal: MemoryJournalSink = MemoryJournalSink()
    val savedFingers: MutableMap<FingerKey, FingerStats> = mutableMapOf()
    override val fingers: FingerSink = object : FingerSink {
        override fun upsert(row: FingerRow) { savedFingers[row.key] = row.stats }
        override fun delete(key: FingerKey) { savedFingers.remove(key) }
        override fun deleteAll() { savedFingers.clear() }
    }
    val savedShortcuts: MutableMap<String, String> = mutableMapOf()
    val savedRules: MutableMap<String, AppMode> = mutableMapOf()
    val savedStats: MutableMap<String, Long> = mutableMapOf()

    override val shortcuts: ShortcutSink = object : ShortcutSink {
        override fun upsert(key: String, target: String) { savedShortcuts[key] = target }
        override fun delete(key: String) { savedShortcuts.remove(key) }
    }
    override val appRules: AppRuleSink = object : AppRuleSink {
        override fun upsert(packageName: String, mode: AppMode) { savedRules[packageName] = mode }
        override fun delete(packageName: String) { savedRules.remove(packageName) }
    }
    override val stats: StatSink = object : StatSink {
        override fun save(name: String, value: Long) { savedStats[name] = value }
    }

    /** Stand, wie ihn ein Neustart laden würde. */
    fun state(): PersistedState = PersistedState(
        savedWords.values.toList(), savedShortcuts.toMap(), savedRules.toMap(), savedStats.toMap(), savedJournal.toList(),
        savedPairs.values.toList(), pairJournal.saved.toList(), typos.saved.values.toList(), typoJournal.saved.toList(),
        savedFingers.map { FingerRow(it.key, it.value) }, conscious.saved.values.toList(), consciousJournal.saved.toList(),
        meant.saved.values.toList(), meantJournal.saved.toList(), corrections.saved.values.toList(), correctionJournal.saved.toList(),
    )
}

/** Kein Wörterbuch geladen: Sprache wirkt nicht (Tests, die nur Wort-Scores prüfen). */
val NO_LANGUAGES: LanguageSource = LanguageSource.NONE

/** Quelle aus [frequenciesOf]; Abfrage je Sprache daraus abgeleitet (wie am Gerät: gleich `frequenciesOf(Wort)[Sprache]`). */
fun lookupSource(
    frequenciesOf: (String) -> Map<String, Int>,
    ngramFrequenciesOf: (String, String) -> Map<String, Int> = LanguageContext.NO_NGRAMS,
    available: Set<String> = emptySet(),
): LanguageSource = LanguageSource(available, frequenciesOf, { word, language -> frequenciesOf(word)[language] }, ngramFrequenciesOf, 0L)

/** Häufigkeitswert für Wörter aus [dictionaries] (Tests, in denen nur "steht im Wörterbuch" zählt). */
const val ANY_F: Int = 150

/** Hauptwörterbücher je Sprache, z.B. `dictionaries("de" to setOf("und"), "en" to setOf("and"))`; jedes Wort mit [ANY_F]. */
fun dictionaries(vararg byLanguage: Pair<String, Set<String>>): LanguageSource =
    frequencies(*byLanguage.map { (language, words) -> language to words.associateWith { ANY_F } }.toTypedArray())

/**
 * Hauptwörterbücher mit Häufigkeitswert f je Wort, z.B. `frequencies("de" to mapOf("der" to 216, "sondern" to 159))`.
 * [ngrams]: f nach dem Wort davor, Schlüssel "davor wort" je Sprache; fehlendes Paar = f allein (wie das Original).
 */
fun frequencies(vararg byLanguage: Pair<String, Map<String, Int>>, ngrams: Map<String, Map<String, Int>> = emptyMap()): LanguageSource {
    val lookup: (String) -> Map<String, Int> = { word -> byLanguage.mapNotNull { (language, words) -> words[word]?.let { language to it } }.toMap() }
    return lookupSource(lookup, { prev, word -> lookup(word).mapValues { (language, f) -> ngrams[language]?.get("$prev $word") ?: f } }, byLanguage.map { it.first }.toSet())
}

/** Einträge mit Entscheidung, neuester zuerst ([MissedEntry] ausgelassen). */
fun DecisionLog.decided(): List<LogEntry> = snapshot().filterIsInstance<LogEntry>()

/** Daten der Bewertung wie im Kern ([MBoardCore.decide]), mit eigener Sprachlage. */
fun MBoardCore.scoringData(language: LanguageContext, phaseFactor: Double = 1.0, spreadScale: Double = 1.0): ScoringData =
    ScoringData(words, pairs, typos, conscious, meant, corrections, fingers, language, letters, compounds, commonWords, endings, wordPairs, letterTables, ownParts, ownTypo, phaseFactor, spreadScale)

/**
 * Etwa 80 häufige deutsche Wörter als eigener Wortschatz fürs Buchstaben-Modell ([LetterModel]).
 * WHY ~80 Wörter: mit einer Handvoll Wörter ist jede Folge ähnlich ungewohnt (Maßstab Leave-one-out), der Faktor bleibt nahe 1.
 */
val COMMON_GERMAN_WORDS: List<String> = ("schule schauen schon suchen machen lachen sache schalter haben sagen gehen kommen sehen lassen stehen " +
    "finden bleiben liegen heißen denken nehmen tun dürfen glauben halten nennen zeigen führen sprechen bringen leben fahren meinen " +
    "fragen kennen gelten stellen spielen arbeiten brauchen folgen lernen bestehen verstehen setzen bekommen beginnen erzählen " +
    "versuchen schreiben laufen erklären entsprechen sitzen ziehen scheinen fallen gehören entstehen erhalten treffen helfen " +
    "schaffen erreichen tragen schließen bieten handeln steigen erwarten aber auch nicht noch schnell schwer schön schlecht").split(' ')

/**
 * Eigener Wortschatz wie auf einem benutzten Gerät: 4.000 häufigste Wörter des eingebauten deutschen Wörterbuchs (`main_de.dict`, AOSP,
 * Apache-2.0), klein, je [OWN_VOCABULARY_POINTS] Punkte.  WHY: das Buchstaben-Modell ([LetterModel]) lernt aus den eigenen Wörtern; mit
 * einer Handvoll Testwörtern wäre es flach und ein kurzes neues Wort viel wahrscheinlicher als auf dem Gerät.
 */
val OWN_VOCABULARY_DE: List<String> =
    (object {}.javaClass.getResourceAsStream("/own_vocabulary_de.txt") ?: error("own_vocabulary_de.txt fehlt")).bufferedReader().readLines()
        .filter { it.isNotBlank() }

/** WHY so wenig: der Wortschatz soll das Buchstaben-Modell füllen, kaum aber N und die Häufigkeit eines Kandidaten verändern. */
const val OWN_VOCABULARY_POINTS: Double = 0.01

/** Fügt [OWN_VOCABULARY_DE] hinzu, ohne Wörter aus [except] (klein; die der Test selbst setzt oder als Kandidat stören).  Liefert die Punkte. */
fun MBoardCore.addOwnVocabulary(except: Set<String>, halfLifeDays: Double): Double {
    val added: List<String> = OWN_VOCABULARY_DE.filter { it !in except }
    added.forEach { words.add(it, OWN_VOCABULARY_POINTS, 0L, halfLifeDays, emptyMap()) }
    return added.size * OWN_VOCABULARY_POINTS
}

/** WHY ohne Kompositum-Tabelle als Vorgabe: nur Tests zu Komposita brauchen sie ([compoundTable]). */
/** Punkte je bewusstem Ereignis (Zurücknehmen, Neu-Tippen, drittes Wort) im Standard ([CoreConfig.consciousEventPoints]). */
val REVERT_POINTS: Double = TEST_CONFIG.consciousEventPoints

fun newCore(
    persistence: MemoryPersistence = MemoryPersistence(),
    config: CoreConfig = TEST_CONFIG,
    compounds: Map<String, CompoundTable> = emptyMap(),
    commonWords: Map<String, CommonWords> = emptyMap(),
    endings: Map<String, EndingTable> = emptyMap(),
    wordPairs: Map<String, WordPairTable> = emptyMap(),
    letterTables: Map<String, LetterTable> = emptyMap(),
    background: java.util.concurrent.Executor = SAME_THREAD,
): MBoardCore = MBoardCore(MemoryPersistence().state(), persistence, config, compounds, commonWords, endings, wordPairs, letterTables, background)

/**
 * Kompositum-Tabelle im Format von `compound_table.py` ([CompoundTable.parse]).  [parts]: Anteile bei Einstellung „bis 3 Teile“;
 *     [twoParts]: Anteil 2 Teile bei „bis 2“ (Bau: dort zählt ein Wort mit Zerlegung in 2 und 3 Teile ganz als 2-teilig).
 */
fun compoundTable(
    language: String,
    parts: Map<Int, Double>,
    front: Map<String, Double>,
    back: Map<String, Double>,
    frontTotal: Pair<Double, Int>,
    backTotal: Pair<Double, Int>,
    frontUpper: Map<String, Double> = emptyMap(),
    backUpper: Map<String, Double> = emptyMap(),
    upperTotal: Double = frontTotal.first / 2,
    backInflected: Map<String, Double> = emptyMap(),
    minPart: Int = 3,
    keyPrior: Double = 20.0,
    keyTotals: Map<String, Pair<Double, Double>> = emptyMap(),
    keyInflected: Map<Pair<String, String>, Double> = emptyMap(),
    twoParts: Double = parts.getValue(2),
): CompoundTable = CompoundTable.parse(
    (listOf("# ${CompoundTable.FORMAT} $language $minPart") +
        "parts\t2\t2\t$twoParts" + parts.map { (n, share) -> "parts\t3\t$n\t$share" } +
        "front_total\t${frontTotal.first}\t${frontTotal.second}" + "back_total\t${backTotal.first}\t${backTotal.second}\t${backInflected.values.sum()}" + "upper_total\t$upperTotal" +
        front.map { (form, n) -> "front\t$form\t$n\t${frontUpper[form] ?: 0.0}" } + back.map { (form, n) -> "back\t$form\t$n\t${backUpper[form] ?: 0.0}\t${backInflected[form] ?: 0.0}" } +
        "key_prior\t$keyPrior" + keyTotals.map { (key, n) -> "key_total\t$key\t${n.first}\t${n.second}" } +
        keyInflected.map { (keyForm, n) -> "key_inflected\t${keyForm.first}\t${keyForm.second}\t$n" }).asSequence()
)

fun context(
    nowMs: Long = 0L,
    appMode: AppMode = AppMode.NORMAL,
    fieldBlocksLearning: Boolean = false,
    privateField: Boolean = false,
): LearnContext = LearnContext(appMode, fieldBlocksLearning, nowMs, privateField)

/** Werte des Originals, wie die Brücke sie fürs Protokoll erhebt. */
fun originalView(vararg suggestions: String, hasCorrection: Boolean = false): OriginalView = OriginalView(
    allowsCorrection = true,
    hasCorrection = hasCorrection,
    threshold = 0.2f,
    scoreLimit = 900_000,
    suggestions = suggestions.map { OriginalSuggestion(it, 1_000_000, 0.1f, "main") },
)

/** Entscheidung ohne Werte des Originals (Tests, die das Protokoll nicht prüfen). */
fun MBoardCore.decide(input: DecisionInput, languages: LanguageSource = NO_LANGUAGES): Decision = decide(input, languages) { originalView() }

/** Entscheidung ohne Wörterbücher (Tests, die das Protokoll, aber nicht die Sprache prüfen). */
fun MBoardCore.decide(input: DecisionInput, original: () -> OriginalView): Decision = decide(input, NO_LANGUAGES, original)

fun input(
    typed: String,
    original: String? = null,
    nowMs: Long = 0L,
    atSentenceStart: Boolean = false,
    typedInDictionary: Boolean = false,
    correctionAllowed: Boolean = true,
    appMode: AppMode = AppMode.NORMAL,
    prev: String? = null,
    suggestions: List<String> = listOfNotNull(original),
    touch: TouchInput? = null,
    capitalizeStart: Boolean = atSentenceStart,
    textToCursor: String = "",
): DecisionInput =
    DecisionInput(typed, atSentenceStart, capitalizeStart, typedInDictionary, original, correctionAllowed, appMode, nowMs, prev, suggestions, touch, textToCursor)

/** Tippt [word] unverändert, wie die Tastatur es meldet: Entscheidung, dann Übernahme.  [decided]: Entscheidung schon gemeldet (oder absichtlich keine). */
fun MBoardCore.type(
    word: String,
    nowMs: Long = 0L,
    atSentenceStart: Boolean = false,
    known: Set<String> = emptySet(),
    prev: String? = null,
    languages: LanguageSource = NO_LANGUAGES,
    decided: Boolean = false,
) {
    if (!decided) decide(input(word, nowMs = nowMs, atSentenceStart = atSentenceStart, typedInDictionary = word in known, prev = prev), languages)
    onCommitted(word, word, CommitKind.DECIDED, atSentenceStart, prev, { it in known }, languages, context(nowMs))
}

/** Tastatur übernimmt [committed] für das getippte [typed] (Autokorrektur oder angetippter Vorschlag). */
fun MBoardCore.commit(
    typed: String,
    committed: String,
    kind: CommitKind = CommitKind.DECIDED,
    context: LearnContext = context(),
    prev: String? = null,
) {
    onCommitted(typed, committed, kind, false, prev, { false }, NO_LANGUAGES, context)
}

/** Tastatur korrigiert [typed] zu [corrected], Nutzer nimmt es per Löschtaste zurück (Reihenfolge wie im Original). */
fun MBoardCore.autoCorrectAndRevert(typed: String, corrected: String, nowMs: Long = 0L) {
    commit(typed, corrected, context = context(nowMs))
    onReverted(typed, { false }, context(nowMs))
    onUnlearned(corrected, nowMs)
}

/** Wie [autoCorrectAndRevert], danach tippt der Nutzer weiter: das zurückgeholte Wort wird (ggf. verändert) erneut übernommen. */
fun MBoardCore.autoCorrectRevertAndContinue(typed: String, corrected: String, finalWord: String, nowMs: Long = 0L) {
    autoCorrectAndRevert(typed, corrected, nowMs)
    type(finalWord, nowMs)
}

/** Alle Sprachen der Tests.  WHY: Tests fragen Schätzungen ohne Schranke ab ([InflectionModel.shares]). */
private val ALL_TEST_LANGUAGES: Set<String> = setOf("de", "en", "es", "hu")

/** Beste Zerlegung ohne Untergrenze. */
fun CompoundModel.best(word: String): CompoundMatch? = best(word, floor = 0.0)

/** Schätzungen über alle Sprachen der Tests. */
fun InflectionModel.shares(word: String): Map<String, Double> = shares(word, ALL_TEST_LANGUAGES)

/** Häufigkeit eines Kandidaten ohne Entscheidungs-Bezug ([FrequencyModel.ofCandidate], nur nach dem eigenen Gewicht begrenzt). */
fun FrequencyModel.ofCandidate(text: String): Frequency = ofCandidate(text, negligibleFrom = 0.0)

/** Häufigkeit des Getippten ohne Entscheidungs-Bezug ([FrequencyModel.ofTyped], nur nach dem eigenen Gewicht begrenzt). */
fun FrequencyModel.ofTyped(consciousPoints: Double, consciousWeight: Double): Frequency = ofTyped(consciousPoints, consciousWeight, negligibleFrom = 0.0)

/** Neue Beugungsformen mit Schätzung in irgendeiner Sprache der Tests ([InflectionModel.near]). */
fun InflectionModel.near(typed: String, known: List<String>): List<String> = near(typed, known) { isEstimable(it, ALL_TEST_LANGUAGES) }

/** Neubau im selben Thread ([BackgroundBuild]): Tests sehen sofort den neuen Stand, Ergebnisse wie ohne Hintergrund. */
val SAME_THREAD: java.util.concurrent.Executor = java.util.concurrent.Executor { it.run() }
