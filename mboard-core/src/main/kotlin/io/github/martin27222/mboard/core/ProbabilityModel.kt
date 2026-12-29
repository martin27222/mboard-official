// WHAT: Wahrscheinlichkeitsmodell (Stufe 5, plans/F5_wahrscheinlichkeitsmodell.md): Gewicht = Vertippen × Häufigkeit^λ, Formeln README_MBOARD_MODELL.md.
// WHY: eigene Datei neben Scoring: dort stehen nur die Regeln vor der Bewertung, Kandidaten-Suche unter den eigenen Wörtern und Schreibweise.
// Vertippen: ErrorModel (Schritt 2).  Häufigkeit mit Wort davor: FrequencyModel (Schritt 3).  Kandidatensuche: Candidates.
package io.github.martin27222.mboard.core

import kotlin.math.pow

/**
 * Häufigkeit H eines Worts samt Teilen (README_MBOARD_MODELL_HAEUFIGKEIT.md, README_MBOARD_MODELL_WORT_DAVOR.md).
 * [own]: eigene Punkte (ohne Sprache; in [value] je Sprache nach Profil, [FrequencyModel.h0]).  [conscious]: bewusste Punkte (nur beim Getippten).
 * [family]: eigene Punkte der Wortfamilie × P(Form | Familie) ([FrequencyModel.familyOf]; Anzeige: größte Sprache) (jedes Wort aus dem Wörterbuch), in [value] wie [own].
 * [dictionary]: Σ P(Sprache | Satz) × Wörterbuch-Anteil (Anzeige), größter Beitrag [dictionaryLanguage]; 0 = in keinem Wörterbuch.
 * [dictionaryAfterPrev]: [dictionary] gilt nach dem Wort davor (Paar in der Wortpaar-Tabelle oder in den Folgewort-Daten des Wörterbuchs).
 * [pair]: eigene Paar-Punkte (Wort davor, Wort); null = ohne nutzbares Wort davor.
 * [parts]: Mehrwort-Text: H je Wort (das zweite nach dem ersten als Wort davor usw.), [value] = Produkt; Felder davor dann leer.
 * [compound]: beste Zerlegung als Kompositum ([CompoundModel]); null = keine.
 * [inflection]: geschätzter Anteil am Text als neue Beugungsform eines bekannten Worts ([InflectionModel]), größter über die Sprachen.
 * [unknown]: Anteil "neue Folge" = ν × P(Buchstabenfolge) ([LetterModel.probability]).
 */
data class Frequency(
    val own: Double,
    val family: Double,
    val conscious: Double,
    val dictionary: Double,
    val dictionaryLanguage: String?,
    val dictionaryAfterPrev: Boolean,
    val pair: Double?,
    val value: Double,
    val parts: List<WordFrequency> = emptyList(),
    val compound: CompoundMatch? = null,
    val unknown: Double = 0.0,
    val inflection: Double = 0.0,
)

/** Kompositum-Zerlegung: [parts] klein (z.B. "schul", "vorgänger"), [value] = P(Sprache | Satz) × P(n Teile) × Produkt der Teil-Wahrscheinlichkeiten. */
data class CompoundMatch(val language: String, val parts: List<String>, val value: Double)

/** H eines Worts in einem Mehrwort-Text. */
data class WordFrequency(val word: String, val frequency: Frequency)

/**
 * [typo]: Vertippen-Wahrscheinlichkeit ([ErrorModel.weigh]); [correctionPoints]: Punkte des Korrektur-Paars "getippt -> dieses Wort".
 * [frequency]: bei Mehrwort-Vorschlägen das Produkt der Wörter ([Frequency.parts]).
 */
data class ProbabilityCandidate(
    val word: String,
    val source: CandidateSource,
    val rank: Int,
    val typo: TypoWeight,
    val correctionPoints: Double,
    val frequency: Frequency,
    val weight: Double,
)

/**
 * [typed]: Häufigkeit des Getippten (H₀ mindestens U, [FrequencyModel.ofTyped]); [typedWeight] = H^λ.  [ownTotal]: N (Summe eigener Punkte).
 * [prev]: Wort davor, wie es zählt (null = keins); [pairsAfterPrev]: Paare(davor), Summe eigener Paar-Punkte nach [prev].
 * [candidates]: gewogen, schwerster zuerst.  [threshold]: Gewicht, ab dem korrigiert wird (X × [typedWeight]).
 * [newWordShares]: ν je Satzsprache, wie gerechnet ([FrequencyModel.newWordShares]).
 * [certainty]: Anteil "so gemeint" = [typedWeight] ÷ ([typedWeight] + Summe der Kandidaten-Gewichte); Lernen nach Sicherheit (E10).
 */
data class ProbabilityDetails(
    val typed: Frequency,
    val typedWeight: Double,
    val ownTotal: Double,
    val prev: String?,
    val pairsAfterPrev: Double,
    val candidates: List<ProbabilityCandidate>,
    val threshold: Double,
    val certainty: Double,
    val newWordShares: Map<String, Double>,
)

/**
 * Eigene Wörter und Paare einer Entscheidung, einmal erhoben: Wörter mit aktuellem Score, N, Paare nach dem Wort davor und nach jedem
 * möglichen linken Teil der eigenen Wort-Trennung.
 * WHY: vorher lief jeder Tastendruck über alle eigenen Wörter für N, ähnliche Wörter, Wortfamilie und noch einmal je Schnittstelle der
 *     Trennung (bei 13 Buchstaben 10-mal); Gerät 2026-12-04: 12 bis 30 ms je Tastendruck.  Jetzt ein Durchlauf über die Wörter, Paare nur nach den gefragten.
 * WHY eingefroren: alle Teile der Entscheidung sehen denselben Stand.
 */
/** Eigene Wörter nach Buchstabenzahl.  WHY: ein Wort außerhalb hält den erlaubten Abstand nie ein; spart je Trennstelle fast alle Vergleiche. */
class WordsByLength(scored: List<ScoredWord>) {
    private val groups: Map<Int, List<ScoredWord>> by lazy { scored.groupBy { it.entry.word.length } }

    fun of(lengths: IntRange): Sequence<ScoredWord> = lengths.asSequence().flatMap { groups[it].orEmpty() }
}

/** [vocabularyVersion]: [WordStore.vocabularyVersion], gelesen vor [scored].  WHY davor: ändert sich der Bestand dazwischen, ist das Modell neuer als die Nummer und wird beim nächsten Mal neu gebaut, nie veraltet gemerkt. */
class OwnWords private constructor(
    val vocabularyVersion: Long,
    val scored: List<ScoredWord>,
    private val followers: Map<String, Map<String, Double>>,
    private val collected: Set<String>,
    val byLength: WordsByLength,
    val repairedLefts: List<RepairedLeft>,
) {
    /**
     * N: Summe aller eigenen Punkte.
     * WHY je Entscheidung neu statt mitgeführt: jeder Eintrag verblasst ab seinem eigenen Zeitpunkt; eine laufende Summe bräuchte eine zweite Buchführung.
     */
    val total: Double = scored.sumOf { it.score }

    /**
     * Eigene Wörter mit Punkten nach Tabellen-Form ([Compounds.tableForm]) für [OwnParts]; einmal für alle Sprachen.
     * WHY gemeinsam: jede Sprache gruppierte sonst alle eigenen Wörter neu.  WHY lazy (sperrt): Bauten mehrerer Sprachen laufen in mehreren Threads.
     */
    val byTableForm: Map<String, List<ScoredWord>> by lazy { scored.filter { it.score > 0.0 }.groupBy { Compounds.tableForm(it.entry.word) } }

    /** WHY nach Wortanfang abgelegt: je Kandidat alle eigenen Wörter zu prüfen war der größte Teil der Rechenzeit (PC 1,3 ms je Kandidat). */
    private val byStem: MutableMap<Int, Map<String, List<ScoredWord>>> = HashMap()

    /** Eigene Wörter der Familie von [word] ([WordForms.sameFamily]). */
    fun familyOf(word: String, minStem: Int, maxEnding: Int): List<ScoredWord> {
        val stem: String = WordForms.stem(word, minStem) ?: return emptyList()
        val stems: Map<String, List<ScoredWord>> = byStem.getOrPut(minStem) {
            scored.mapNotNull { own -> WordForms.stem(own.entry.word, minStem)?.let { it to own } }.groupBy({ it.first }, { it.second })
        }
        return stems[stem].orEmpty().filter { WordForms.sameFamily(word, it.entry.word, minStem, maxEnding) }
    }

    /** Eigene Folgewörter nach [prev] mit Paar-Score; nur für das Wort davor und die linken Trennungs-Teile erhoben. */
    fun followersOf(prev: String): Map<String, Double> {
        val key: String = PairStore.normalizedPrev(prev)
        // WHY fail fast: ein nicht erhobenes Wort davor sähe aus wie eines ohne Paare (Paare 0) und verfälschte H still
        require(key in collected) { "pairs after '$prev' were not collected" }
        return followers[key] ?: emptyMap()
    }

    /** Eigene Paare nach [prev], Abschlag je Paar [discount] ([ProbabilityConfig.pairDiscount]). */
    fun contextOf(prev: String, discount: Double): PairContext {
        val points: Collection<Double> = followersOf(prev).values
        return PairContext(prev, points.sum(), points.sumOf { minOf(it, discount) }, discount)
    }

    companion object {
        fun of(input: DecisionInput, data: ScoringData, config: CoreConfig): OwnWords {
            val vocabularyVersion: Long = data.words.vocabularyVersion
            val scored: List<ScoredWord> = data.words.snapshot().map { ScoredWord(it, Decay.scoreAt(it, input.nowMs, config.halfLifeDays)) }
            val byLength = WordsByLength(scored)
            val repairedLefts: List<RepairedLeft> = SplitSearch(input, data, config).repairedLefts(byLength)
            val prevs: Set<String> = (listOfNotNull(PairStore.usablePrev(input.prevWord, input.atSentenceStart, config)) +
                Candidates.innerPrevs(input, repairedLefts, config)).toSet()
            return OwnWords(vocabularyVersion, scored, data.pairs.followersOf(prevs, input.nowMs, config.halfLifeDays), prevs.map { PairStore.normalizedPrev(it) }.toSet(), byLength, repairedLefts)
        }
    }
}

/**
 * Wort davor [prev] mit seinen eigenen Paaren.  [total]: Paare(davor), Summe der Paar-Punkte.  [reserve]: Summe der Abschläge.
 * WHY Abschlag höchstens so groß wie die Punkte des Paars: verblasste Punkte liegen unter [discount]; so geht genau die abgezogene Masse
 *     an die Häufigkeit ohne Wort davor, die Summe über alle Wörter bleibt 1.
 */
class PairContext(val prev: String, val total: Double, val reserve: Double, private val discount: Double) {
    /** H(w | davor) = (Paar − Abschlag + (K + Abschläge) × [base]) ÷ (Paare + K), K = [prior]. */
    fun mixed(pair: Double, base: Double, prior: Double): Double =
        (maxOf(0.0, pair - discount) + (prior + reserve) * base) / (total + prior)
}

/** Häufigkeiten für eine Entscheidung.  WHY eine Instanz je Entscheidung: N, Paare(davor) und Anker-f werden einmal erhoben und eingefroren. */
class FrequencyModel(
    private val input: DecisionInput,
    private val data: ScoringData,
    private val config: CoreConfig,
    private val own: OwnWords = OwnWords.of(input, data, config),
) {
    private val p: ProbabilityConfig = config.probability
    val ownTotal: Double = own.total
    val prev: String? = PairStore.usablePrev(input.prevWord, input.atSentenceStart, config)
    private val before: PairContext? = prev?.let { own.contextOf(it, p.pairDiscount) }
    val pairsAfterPrev: Double = before?.total ?: 0.0
    private val scales: DictionaryShares = DictionaryShares(data.language, p)

    /**
     * N_S je Sprache = Σ Punkte × Profil-Anteil + N₀ (ohne Sprache gelernte Punkte zählen in jeder Sprache, [FrequencyModel.h0]).
     * WHY lazy: nur mit Satzsprache gebraucht.
     * WHY Feld je Sprache der Satzsprache statt Map je Profil-Sprache: je Entscheidung über alle eigenen Wörter, Map mit Zahl-Objekten kostete
     *     ≈ 6 % der Rechenzeit (README_MBOARD_RECHENZEIT.md); andere Sprachen fielen am Ende ohnehin weg, Reihenfolge der Summen gleich.
     */
    val languageTotals: Map<String, Double> by lazy {
        val languages: List<String> = data.language.shares.shares.keys.toList()
        val sums = DoubleArray(languages.size)
        var neutral = 0.0
        own.scored.forEach { word ->
            languages.forEachIndexed { i, language -> word.entry.profile[language]?.let { part -> sums[i] += word.score * part } }
            neutral += word.score * maxOf(0.0, 1.0 - word.entry.profile.values.sum())
        }
        languages.withIndex().associate { (i, language) -> language to sums[i] + neutral }
    }

    /**
     * P(Sprache | [text]) ∝ P(Sprache | Satz) × Π P(Wort | Sprache) über die lernbaren Wörter, wie das Sprach-HMM beim Lernen
     *     ([LanguageHmm.observe], [DictionaryShares.likelihood]); Wort in keinem Wörterbuch: kein Hinweis.  Leer = ohne Satzsprache.
     * WHY dieselbe Rechnung wie beim Lernen: gelernt wird "Akzent vergessen" je Sprache mit diesen Anteilen ([MeantCounts.accentInKey]).
     * WHY Produkt bei Mehrwort-Text: ein Sprachwechsel mitten im Vorschlag ist selten.  **Annahme**.
     */
    fun languagesOf(text: String): Map<String, Double> {
        val prior: Map<String, Double> = data.language.shares.shares
        if (prior.isEmpty()) return emptyMap()
        val likelihoods: List<Map<String, Double>> = text.split(' ').filter { WordForms.isLearnable(it) }
            .map { scales.likelihood(it, prior.keys, config) }.filter { it.isNotEmpty() }
        val joint: Map<String, Double> = prior.mapValues { (language, share) -> likelihoods.fold(share) { acc, l -> acc * (l[language] ?: 0.0) } }
        val z: Double = joint.values.sum()
        return if (z > 0.0) joint.mapValues { it.value / z } else prior
    }

    /**
     * Für eigene Punkte, Paare und Wörterbuch eines groß beginnenden Worts zählt auch die klein beginnende Form: am Satzanfang und bei groß Getipptem.
     * WHY bei groß Getipptem: Kandidaten stehen dann groß da ([Scoring.candidateForm], Original ebenso), ihre eigenen Punkte liegen aber unter
     *     der gelernten kleinen Form; ohne sie zählte ein eigenes Wort mitten im Satz 0 Punkte.  Gleich für Getipptes und Kandidaten (ein Maßstab).
     * WHY sonst nicht: aus klein Getipptem würde "Wäre", "Und" so häufig wie "wäre", "und" (Gerät 2026-12-21, "wäre" -> "Wäre").
     */
    private val lowerFormCounts: Boolean = input.atSentenceStart || WordForms.startsUppercase(input.typed)

    /**
     * Häufigkeit des Getippten; [consciousPoints]: bewusste Punkte (E2).  [negligibleFrom]: wie bei [ofCandidate], Bezug = bester billiger Kandidat
     *     ÷ X ([ProbabilityModel.explain]).
     * WHY U als Untergrenze von H₀ statt des fertigen Gewichts: nach einem häufigen Wort davor schrumpft jedes dort nie gesehene Wort um
     *     (K + Abschläge) ÷ (Paare + K); bliebe U davon ausgenommen, würden seltene Wörter nach "ich" kaum noch korrigiert (gleicher Maßstab für alle).
     */
    fun ofTyped(consciousPoints: Double, consciousWeight: Double, negligibleFrom: Double): Frequency =
        word(input.typed, consciousPoints, consciousWeight, before, negligibleFrom)

    /**
     * Häufigkeit eines Kandidaten.  Mehrwort-Text: H(Wort 1 | Wort davor) × H(Wort 2 | Wort 1) × …, die echte Wahrscheinlichkeit der Wortfolge
     *     (README_MBOARD_MODELL_WORT_DAVOR.md "Mehrwort-Vorschlag").
     * WHY Produkt statt schwächstes Wort: mit dem schwächsten Wort wog "Nach Name" so viel wie "Name" allein und schlug "Nachname" 2.000-fach
     *     (Gerät 2026-12-13); jede Zusammensetzung aus zwei häufigen Wörtern wurde getrennt.
     * [negligibleFrom]: Häufigkeit, unter der eine Schätzung die Entscheidung nicht ändert ([ProbabilityConfig.negligibleFrom], [word]).
     *     0 = nur nach dem eigenen Gewicht.  Mehrwort-Text: nur nach dem eigenen
     *     Gewicht jedes Worts.  WHY: die Häufigkeit des Texts ist ein Produkt; welcher Faktor wie viel zählt, steht erst nach allen fest.
     */
    fun ofCandidate(text: String, negligibleFrom: Double): Frequency {
        val words: List<Pair<String, PairContext?>> = wordsOf(text)
        val parts: List<WordFrequency> = words.map { (word, context) ->
            WordFrequency(word, word(word, consciousPoints = 0.0, consciousWeight = 0.0, context, if (words.size == 1) negligibleFrom else 0.0))
        }
        val single: Frequency? = parts.singleOrNull()?.frequency
        return single ?: Frequency(0.0, 0.0, 0.0, 0.0, null, false, null, parts.fold(1.0) { acc, part -> acc * part.frequency.value }, parts)
    }

    /**
     * Untere Schranke von [ofCandidate]: H ohne Schätzungen (neue Beugung, Kompositum), Mehrwort-Text als Produkt.
     * WHY gilt: die Schätzungen kommen nur hinzu ([word]), und H wächst mit jedem Teil (Wort davor: [PairContext.mixed] steigt mit H₀).
     */
    fun lowerOf(text: String): Double = wordsOf(text).fold(1.0) { acc, (word, context) -> baseOf(word, context).let { acc * mixedOf(it, context, it.rest) } }

    /** Wörter eines Kandidaten-Texts mit ihrem Wort davor: das erste nach dem Wort vor dem Getippten, jedes weitere nach dem Wort davor im Text. */
    private fun wordsOf(text: String): List<Pair<String, PairContext?>> {
        val words: List<String> = text.split(' ').filter { it.isNotEmpty() }
        require(words.isNotEmpty()) { "empty candidate text" }
        return words.mapIndexed { index, word ->
            // WHY Wort davor im Text nicht über einen Satzanfang: Kandidaten enthalten keine Satzzeichen, usablePrev prüft das Wort selbst
            word to if (index == 0) before else
                PairStore.usablePrev(words[index - 1], atSentenceStart = false, config)?.let { own.contextOf(it, p.pairDiscount) }
        }
    }

    /**
     * H₀ = (eigen + α × Wörterbuch) ÷ (N + α); mit Wort davor [PairContext.mixed]; dazu B × bewusst ÷ (N + α).
     * WHY bewusst außerhalb der Paar-Mischung: sonst höbe ein häufiges Paar eines Kandidaten mit dem Wort davor den Schutz (E2) auf,
     *     weil H₀ mit (K + Abschläge) ÷ (Paare + K) schrumpft.
     * [context]: Wort davor mit seinen Paaren (null = ohne).
     * Eigene Punkte der Wortfamilie ([familyOf]) zählen bei jedem Wort, das im Wörterbuch steht, beim Getippten wie bei Kandidaten.
     * WHY für alle: sonst bekam die seltene Beugungsform als Kandidat keinen Beleg, das Getippte schon ("Grossgeschrievene" → "Großgeschrieben"
     *     statt "Großgeschriebene", Gerät 2026-12-14).  WHY nur mit Wörterbuch: sonst bekäme ein Tippfehler ("vertippn") Punkte seiner Familie.
     */
    private fun word(
        word: String, consciousPoints: Double, consciousWeight: Double, context: PairContext?, negligibleFrom: Double,
    ): Frequency {
        val base: Base = baseOf(word, context)
        val floor: Double = floorOf(base, negligibleFrom)
        val compound: CompoundMatch? = compounds.best(word, floor)
        val inflection: Map<String, Double> = inflections.shares(word, inflectionLanguages(word, floor))
        // WHY Summe ohne Bedingung: drei Wege, auf denen ein Wort entsteht (bekannt, neu zusammengesetzt, neue Folge); für ein bekanntes Wort
        //     sind die beiden letzten winzig.  Verworfen: "nur wenn unbekannt" als Schalter (Gegenprüfung PR 40, Befund 5)
        val total: Double = h0(base.personal, base.family, base.dictionary, inflection) + (compound?.value ?: 0.0) + base.unknown
        val value: Double = mixedOf(base, context, total) + consciousWeight / (ownTotal + p.alpha)
        return Frequency(base.personal.score, base.family.strongest(), consciousPoints, base.dictionary?.mixed ?: 0.0, base.dictionary?.language,
            base.dictionary?.afterPrev == true, base.pair, value, compound = compound, unknown = base.unknown, inflection = inflection.values.maxOrNull() ?: 0.0)
    }

    /**
     * Untergrenze der Schätzungen: größeres von ε × Rest und [negligibleFrom]; Rest = H₀ ohne Beugung + neue Folge, untere Schranke des
     *     ganzen ([ProbabilityConfig.negligibleShare]).  Teile der Grund-Häufigkeit wirken mit Faktor ≤ 1 auf H (Wort davor, [PairContext.mixed]).
     */
    private fun floorOf(base: Base, negligibleFrom: Double): Double = maxOf(p.negligibleShare * base.rest, negligibleFrom)

    /** H nach dem Wort davor ([PairContext.mixed]) für die Häufigkeit ohne Wort davor [total]. */
    private fun mixedOf(base: Base, context: PairContext?, total: Double): Double =
        if (context == null || base.pair == null) total else context.mixed(base.pair, total, p.pairPrior)

    /**
     * Teile von H ohne Schätzungen: eigene Punkte, Wörterbuch, Wortfamilie, neue Folge, eigene Paar-Punkte; [rest] = H₀ ohne Beugung + neue Folge.
     * WHY eigene Klasse: erst wiegt die Entscheidung ohne Schätzungen ([lowerOf]), dann mit; beide lesen dieselben Teile.
     */
    private class Base(val personal: Personal, val dictionary: DictionaryShare?, val family: Family, val unknown: Double, val pair: Double?, val rest: Double)

    /** Je "Wort davor|Wort" ([baseOf]).  WHY gemerkt: untere Schranke und volle Rechnung fragen dieselben Wörter; Familie und Buchstaben kosten Rechenzeit. */
    private val bases: MutableMap<String, Base> = HashMap()

    private fun baseOf(word: String, context: PairContext?): Base = bases.getOrPut((context?.let { "1${it.prev}" } ?: "0") + "\u0000" + word) {
        val personal: Personal = Scoring.personal(word, lowerFormCounts, input.nowMs, data.words, config)
        val dictionary: DictionaryShare? = dictionaryShare(word, context?.prev)
        val family: Family = if (dictionary != null) familyOf(word) else Family.NONE
        val unknown: Double = unknownOf(word)
        Base(personal, dictionary, family, unknown, context?.let { pairPoints(it.prev, word) }, h0(personal, family, dictionary, emptyMap()) + unknown)
    }

    private val inflections = InflectionModel(
        data.endings,
        shareOf = { form, language -> scales.lookup.frequencyIn(form, language, lowerFormCounts)?.let { scales.shareOf(language, it) } },
        shareAt = scales::shareOf,
    )

    /**
     * Sprachen, deren geschätzte neue Beugung von [word] mehr als [floor] bringen kann; ohne Satzsprache alle mit Geschwister-Paaren.
     * Obere Schranke je Sprache S: P(S | Satz) × α × max Anteil_S × größtes "gibt es" ÷ (N_S + α); die Schätzung steht in H₀ an der Stelle des
     *     Wörterbuch-Anteils und ist höchstens [InflectionModel.maxShare] × [InflectionModel.existsBound].
     * WHY: die Schätzungen kosteten im deutschen Satz die meisten Wörterbuch-Abfragen je Tastendruck, für Ungarisch (0,01 %) mit Beiträgen unter
     *     10⁻⁹ des Gewichts (README_MBOARD_RECHENZEIT.md).  Fehler je weggelassener Sprache höchstens ε × Gewicht ([ProbabilityConfig.negligibleShare]);
     *     wie die Kandidatensuche begrenzt das nur den Rechenweg nach Wahrscheinlichkeit, keine Sonderregel.
     */
    private fun inflectionLanguages(word: String, floor: Double): Set<String> = inflectionBounds.filter { (language, bound) ->
        // WHY "gibt es" 0 zuerst: ohne Geschwister-Paar gibt es keine Schätzung (auch ohne Satzsprache, Schranke unendlich)
        inflections.existsBound(word, language).let { exists -> exists > 0.0 && !p.isNegligible(bound * exists, floor) }
    }.keys

    /** Obere Schranke je Sprache für [inflectionLanguages], je Entscheidung einmal; ohne Satzsprache unendlich (nie weggelassen). */
    private val inflectionBounds: Map<String, Double> by lazy {
        data.endings.keys.associateWith { language ->
            val prior: Double = data.language.priorOf(language) ?: return@associateWith Double.POSITIVE_INFINITY
            prior * p.alpha * inflections.maxShare(language) / ((languageTotals[language] ?: 0.0) + p.alpha)
        }
    }

    private val letters: LetterModels by lazy {
        data.letters.of(own.vocabularyVersion, p.letterPrior, p.letterFlatShare, data.letterTables) { LetterModelCache.vocabulary(own.scored.map { it.entry }) }
    }

    /**
     * Σ_S P(S | Satz) × ν_S × P(kein Kompositum | unbekannt, S) × P_S(Buchstabenfolge): Wahrscheinlichkeit von [word] als neues, noch unbekanntes
     *     Wort ([LetterModels]).  WHY (1 − Kompositum-Anteil): ein unbekanntes Wort ist neues Kompositum ([CompoundModel]) oder neue Folge, beides zusammen ν.
     */
    private fun unknownOf(word: String): Double = letters.probability(word, data.language.shares.shares, ::newSequenceShare)

    /**
     * P(neue Folge) in [language] = ν × P(kein Kompositum | unbekanntes Wort); ohne Kompositum-Tabelle, mit Einstellung „aus“ oder ohne Satzsprache
     *     (null) = ν.
     */
    private fun newSequenceShare(language: String?): Double =
        newWordShare(language) * (1.0 - (language?.let { data.compounds[it] }?.compoundShare(p.compoundMaxParts) ?: 0.0))

    /** ν je Sprache, je Entscheidung einmal erhoben; null = ohne Satzsprache. */
    private val newWordShareOf: MutableMap<String?, Double> = HashMap()

    /**
     * ν_[language], fest oder gelernt ([ProbabilityConfig.newWordMode]); ohne Satzsprache (null) über alle Sprachen gezählt.
     * WHY je Sprache: P(neu | Satz) = Σ P(S | Satz) × ν_S (totale Wahrscheinlichkeit); wie oft ein Wort im Wörterbuch fehlt, hängt an Sprache und
     *     Wörterbuch (gezählt HU 5,4 %, DE 4,6 %).
     */
    private fun newWordShare(language: String?): Double = newWordShareOf.getOrPut(language) {
        val start: Double = language?.let { p.newWordShareOf(it) } ?: p.newWordShare
        when (p.newWordMode) {
            RateMode.FIXED -> start
            RateMode.LEARNED -> LearnedRate.of(
                hits = data.meant.pointsIn(MeantCounts.NEW_WORDS_IN, language, input.nowMs, config.halfLifeDays),
                opportunities = data.meant.pointsIn(MeantCounts.WORDS_IN, language, input.nowMs, config.halfLifeDays),
                start = start, priorErrors = p.newWordPriorWords * start, floorShare = 0.0,
            )
        }
    }

    /** ν je Satzsprache fürs Entscheidungsprotokoll.  WHY: am Gerät gilt der gelernte Wert, der Startwert allein erklärt kein Gewicht. */
    fun newWordShares(): Map<String, Double> = data.language.shares.shares.keys.associateWith { newWordShare(it) }

    /** Wort steht in einem Wörterbuch, hat eigene Punkte oder lässt sich als Kompositum zerlegen. */
    fun isKnown(word: String): Boolean = isListed(word) || compounds.isCompound(word)

    /**
     * Wie [isKnown] für einen Kandidaten aus einem Wort, der mit [negligibleFrom] gewogen wird ([ofCandidate]): ein Kompositum zählt nur, wenn
     *     es mehr als die Untergrenze des Wiegens wiegen kann ([CompoundModel.best] mit derselben Untergrenze, gemerkt fürs Wiegen).
     * WHY: ob eine Tasten-Variante in einer Sprache mit winzigem Satzanteil zerlegbar ist, kostete ein Drittel aller Wörterbuch-Abfragen je
     *     Tastendruck (Geschwister-Formen HU), für Kandidaten, deren Kompositum-Anteil unter ε des Bezugs liegt (README_MBOARD_RECHENZEIT.md).
     */
    fun isKnown(word: String, negligibleFrom: Double): Boolean =
        isListed(word) || compounds.best(word, candidateFloor(word, negligibleFrom)) != null

    /** [form] hat eine Schätzung als neue Beugung in einer Sprache ([InflectionModel.isEstimable]). */
    fun isEstimable(form: String): Boolean = inflections.isEstimable(form, data.endings.keys)

    /** Wie [isEstimable], nur in Sprachen, deren Schätzung beim Wiegen mit [negligibleFrom] gerechnet wird ([inflectionLanguages]). */
    fun isEstimable(form: String, negligibleFrom: Double): Boolean =
        inflections.isEstimable(form, inflectionLanguages(form, candidateFloor(form, negligibleFrom)))

    /**
     * Untergrenze, mit der [word] (ein Wort) als Kandidat gewogen wird ([ofCandidate] → [word] → [floorOf]).
     * WHY Wort davor aus [wordsOf]: dieselbe Quelle wie beim Wiegen; sonst liefen "bekannt?" und Gewicht bei einer Änderung still auseinander.
     */
    private fun candidateFloor(word: String, negligibleFrom: Double): Double {
        val (single: String, context: PairContext?) = wordsOf(word).single()
        return floorOf(baseOf(single, context), negligibleFrom)
    }

    /** Wort steht in einem Wörterbuch oder hat eigene Punkte. */
    private fun isListed(word: String): Boolean =
        isInDictionary(word) || Scoring.personal(word, lowerFormCounts, input.nowMs, data.words, config).score > 0.0

    /** [word] oder seine klein beginnende Form steht in einem Hauptwörterbuch (unabhängig von [lowerFormCounts], wie bisher). */
    private fun isInDictionary(word: String): Boolean = scales.lookup.frequencies(word, lowerFormCounts = true).isNotEmpty()

    /**
     * H₀ je Sprache, nach Satzsprache gemischt (F7 P1, Entscheidung Nutzer 2026-12-15):
     *     `H₀ = Σ_S P(S | Satz) × (c_S(w) + P_S(Form | Familie) × Familie_S + α × Anteil(w | S)) ÷ (N_S + α)`, c_S = Punkte × Profil-Anteil S
     *     + ohne Sprache gelernter Teil ([familyOf]).
     * WHY je Sprache eigener Nenner N_S: wie viel die eigenen Punkte gegen das Wörterbuch zählen, hängt davon ab, wie viel in dieser Sprache
     *     getippt wurde; mit einem gemeinsamen N zählte ein 5-mal getipptes ungarisches Wort im ungarischen Satz wie 7.700 Punkte (Gegenprüfung P1).
     * WHY ohne Sprache gelernte Punkte in jeder Sprache: Profil fehlt (alt oder Baustein aus), sie passen in jeden Satz.
     * [inflection]: geschätzter Anteil je Sprache, in deren Wörterbuch das Wort fehlt ([InflectionModel]); steht an der Stelle von Anteil(w | S).
     * Ohne Satzsprache (Baustein aus): (eigen + Familie + α × größter Anteil) ÷ (N + α).
     */
    private fun h0(personal: Personal, family: Family, dictionary: DictionaryShare?, inflection: Map<String, Double>): Double {
        val sentence: Map<String, Double> = data.language.shares.shares
        if (sentence.isEmpty()) {
            val share: Double = (inflection + dictionary?.byLanguage.orEmpty()).values.maxOrNull() ?: 0.0
            val familyPart: Double = family.strongest()
            return (personal.score + familyPart + p.alpha * share) / (ownTotal + p.alpha)
        }
        return sentence.entries.sumOf { (language, prior) ->
            val ownPart: Double = inLanguage(personal.score, personal.profile, language) +
                (family.formShare[language] ?: 0.0) * family.wordsIn(language).sumOf { inLanguage(it.score, it.entry.profile, language) }
            val share: Double = dictionary?.byLanguage?.get(language) ?: inflection[language] ?: 0.0
            prior * (ownPart + p.alpha * share) / ((languageTotals[language] ?: 0.0) + p.alpha)
        }
    }

    /** Punkte [score] in Sprache [language]: Profil-Anteil plus der ohne Sprache gelernte Teil. */
    private fun inLanguage(score: Double, profile: Map<String, Double>, language: String): Double =
        score * ((profile[language] ?: 0.0) + maxOf(0.0, 1.0 - profile.values.sum()))

    private val compounds = CompoundModel(p, data.compounds, data.endings, ::backSiblings, ::hasBackSiblings, ::isPart, { language -> data.language.priorOf(language) ?: 1.0 }, ::compoundCaseShare, ::compoundNewWordShare, ::ownPartsOf)

    /**
     * ν für ein Kompositum der Sprache [language]: ohne Satzsprache dasselbe ν wie die neue Folge ([newSequenceShare] mit null).
     * WHY: beide Wege teilen sich ν; ohne Satzsprache nahm das Kompositum sonst ν der Tabellen-Sprache, die neue Folge ν über alle (Gegenprüfung 2026-12-24).
     */
    private fun compoundNewWordShare(language: String): Double = newWordShare(language.takeIf { data.language.priorOf(it) != null })

    /**
     * Eigener Wortschatz in den Teilen von [table] ([OwnParts]), gemerkt je Wortschatz-Stand ([OwnPartsCache]).
     * WHY eigene [DictionaryShares] für den Bau: er läuft womöglich im Hintergrund weiter, während diese Entscheidung [scales] noch nutzt
     *     (HashMap, nicht für zwei Threads).
     */
    private fun ownPartsOf(table: CompoundTable): OwnParts {
        val language: String = table.language
        val settings = OwnPartsSettings(own.vocabularyVersion, data.language.dictionaryVersion, p.compoundOwnExponent, p.alpha, config.halfLifeDays, p.scaleOf(language), data.endings[language]?.lowestF)
        val buildScales: DictionaryShares by lazy { DictionaryShares(data.language, p) }
        return data.ownParts.of(settings, table, { form -> buildScales.bothCases(form, language).sum }) { shareOf ->
            ownPartFactors(table, settings, shareOf, buildScales)
        }
    }

    /**
     * Faktor je eigener Form (klein, ab Teil-Mindestlänge) in der Sprache von [table]: (1 + c_S ÷ (α × D_S))^β ([OwnParts]), D_S aus [shareOf].
     * Ohne Endungs-Tabelle der Sprache keine Anpassung.  WHY: ihr kleinstes f gibt den Anteil eines Worts, das im Wörterbuch fehlt; ausgelieferte
     *     Kompositum-Tabellen haben eine (Test CompoundsTest.shippedCompoundTablesHaveEndings).
     * WHY Groß/klein zusammen: die Tabelle zählt Teile klein ("feature" aus "Zieh|feature", eigen "Feature").
     */
    private fun ownPartFactors(table: CompoundTable, settings: OwnPartsSettings, shareOf: (String) -> Double, shares: DictionaryShares): Map<String, Double> {
        val language: String = table.language
        val lowestF: Int = settings.lowestF ?: return emptyMap()
        if (settings.exponent == 0.0) return emptyMap()
        val missingShare: Double = shares.shareOf(language, lowestF)
        return own.byTableForm.mapValues { (_, words) -> words.filter { it.entry.word.length >= table.minPart } }
            .filterValues { it.isNotEmpty() }
            .mapValues { (form, words) ->
                val points: Double = words.sumOf { inLanguage(it.score, it.entry.profile, language) }
                val share: Double = shareOf(form)
                (1.0 + points / (settings.alpha * (if (share > 0.0) share else missingShare))).pow(settings.exponent)
            }.filterValues { it > 1.0 }
    }

    /**
     * Neue Zusammensetzungen mit höchstens einem Tippfehler je Teil zu [typed] ([CompoundSearch]); leer, wenn [typed] im Wörterbuch steht.
     * WHY dann leer (Rechenzeit): eine Zusammensetzung mit Fehler wiegt höchstens ≈ 10⁻⁸ (größte Zählungen beider Stellen × Fehlerquote), so
     *     viel wie das seltenste Wörterbuch-Wort; sie könnte nie gewinnen.
     */
    fun compoundsNear(typed: String, nearKeys: List<Set<Char>>): Set<String> =
        if (isInDictionary(typed)) emptySet() else compounds.near(typed, nearKeys)

    /**
     * Neue Beugungsformen mit höchstens einem Tippfehler zu [typed], gebildet aus [suggested] ([InflectionModel.near]), soweit [keeps]; leer, wenn
     *     [typed] im Wörterbuch steht.
     * WHY dann leer (Rechenzeit): in derselben Sprache ist eine geschätzte Form immer seltener als das seltenste Wörterbuch-Wort
     *     (μ ÷ (1 + n × μ) < 1 ÷ n) und könnte mit Fehler dazu nicht gewinnen.  Steht [typed] nur im Wörterbuch einer anderen Sprache, gilt das
     *     praktisch auch (Gegenprüfung: erst ab P(Satzsprache) > 0,9999 möglich).
     */
    fun inflectionsNear(typed: String, suggested: List<String>, keeps: (String) -> Boolean): List<String> =
        if (isInDictionary(typed)) emptyList() else inflections.near(typed, suggested, keeps)

    /**
     * P(Schreibweise von [word] | Teile [parts]), gezählt aus den Zusammensetzungen der Tabelle ([CompoundTable.upperShare]).
     * Erwartung für den letzten Teil ohne Zählung = Anteil seiner Großform im Wörterbuch; steht dort nur eine Schreibweise, bleibt
     *     [ProbabilityConfig.compoundOtherCase] für die andere.  Zählt die kleine Form mit ([lowerFormCounts]), ist groß immer möglich (1).
     * WHY nur erster und letzter Teil: gezählt sind Zerlegungen in 2 Teile; ein mittlerer Teil sagt nichts Eigenes.
     */
    private fun compoundCaseShare(word: String, parts: List<String>, table: CompoundTable): Double {
        val isUpper: Boolean = WordForms.startsUppercase(word)
        if (isUpper && lowerFormCounts) return 1.0
        val prior: Double? = scales.bothCases(parts.last(), table.language).upperRatio?.coerceIn(p.compoundOtherCase, 1.0 - p.compoundOtherCase)
        val upper: Double = table.upperShare(parts.first(), parts.last(), prior)
        return if (isUpper) upper else 1.0 - upper
    }

    /** [backSiblings] nicht leer, ohne zu schätzen ([InflectionModel.hasSiblings]). */
    private fun hasBackSiblings(form: String, language: String): Boolean = Compounds.backForms(form).any { inflections.hasSiblings(it, language) }

    /**
     * Geschwister-Formen des hinteren Kompositum-Teils [form] (klein) im Wörterbuch, je kleine Form beide Schreibweisen zusammen
     *     ([InflectionModel.siblings]): Anteil = Summe, Schätzung je Anteil = Summe der Schätzungen ÷ Summe der Anteile.
     * WHY beide: Teile stehen klein in der Tabelle, Nomen groß im Wörterbuch ("leist" neben "Leiste").  WHY zusammen: die Tabelle zählt klein,
     *     eine Form zählte sonst zweimal mit verschiedenem Gewicht (Gegenprüfung 2026-12-23).
     */
    private fun backSiblings(form: String, language: String): List<SiblingEstimate> =
        Compounds.backForms(form).flatMap { inflections.siblings(it, language) }
            .groupBy { Compounds.tableForm(it.sibling) }
            .map { (sibling, estimates) ->
                val share: Double = estimates.sumOf { it.share }
                SiblingEstimate(sibling, share, estimates.sumOf { it.share * it.perShare } / share)
            }

    /**
     * Kompositum-Teil [form] (klein, [Compounds.tableForm]) ist ein Wort: im Wörterbuch von [language] (groß oder klein) oder eigenes Wort.
     * WHY eigenes Wort ohne Sprache: Namen und eigene Begriffe stehen in keinem Wörterbuch, passen aber in jedes Kompositum (Glättungswert).
     */
    private fun isPart(form: String, language: String): Boolean {
        // WHY Großform + deren klein beginnende Form statt [DictionaryLookup.bothCases]: verschieden, wenn klein(groß(x)) ≠ x ("ıst" → "Ist" → "ist",
        //     "ı" im Lang-Druck-Menü von "i"); im Normalfall dieselben Abfragen, also gemerkt (Gegenprüfung 2026-12-24)
        val upper: String = WordForms.upperFirst(form)
        return scales.lookup.frequencyIn(upper, language, lowerFormCounts = true) != null ||
            Scoring.personal(upper, true, input.nowMs, data.words, config).score > 0.0
    }

    /**
     * Eigene Wörter derselben Familie ([WordForms.sameFamily]) und P(Form | Familie) je Sprache (F7 P2):
     *     Anteil(Form) ÷ (Anteil(Form) + Σ Anteil(eigene Familienformen)) im Wörterbuch der Sprache.
     * WHY: Familien-Punkte sagen "diese Familie wird getippt"; welche Form gemeint ist, verteilt das Wörterbuch nach Häufigkeit.
     *     Ersetzt den festen Familien-Faktor 0,1.  **Annahme**: Familie = Form + eigene verwandte Formen; Formen, die nur im Wörterbuch stehen,
     *     fehlen im Nenner (keine Abfrage nach Wortanfang) → P(Form | Familie) eher zu hoch.  Familienform ohne Wörterbuch-Eintrag der Sprache zählt dort nicht.
     */
    private fun familyOf(word: String): Family {
        val words: List<ScoredWord> = own.familyOf(word, p.familyMinStem, p.familyMaxEnding)
        if (words.isEmpty()) return Family.NONE
        val form: Map<String, Double> = plainShares(word)
        val others: List<Pair<ScoredWord, Map<String, Double>>> = words.map { it to familyShares(it.entry.word) }
        // WHY nur Familienwörter mit Wörterbuch-Anteil in der Sprache (Gegenprüfung F7, Befund 1): ein eigenes Wort ohne Eintrag (Tippfehler
        //     "vertippn", Name) steht nicht im Nenner; im Zähler gäbe es seine Punkte sonst zu 100 % an die Form weiter.
        val byLanguage: Map<String, List<ScoredWord>> = form.keys.associateWith { language ->
            others.filter { (_, shares) -> (shares[language] ?: 0.0) > 0.0 }.map { it.first }
        }
        val formShare: Map<String, Double> = form.mapValues { (language, share) ->
            share / (share + others.sumOf { it.second[language] ?: 0.0 })
        }
        return Family(byLanguage, formShare)
    }

    /**
     * Wörterbuch-Anteil eines eigenen Familienworts je Sprache: gespeicherte Form oder groß beginnende, der größere.
     * WHY auch groß: eigene Wörter werden klein gespeichert ([WordForms.storedForm]), das Wörterbuch führt manche nur groß ("Großgeschrieben").
     */
    private fun familyShares(word: String): Map<String, Double> {
        val plain: Map<String, Double> = plainShares(word)
        val upper: Map<String, Double> = plainShares(WordForms.upperFirst(word))
        return (plain.keys + upper.keys).associateWith { maxOf(plain[it] ?: 0.0, upper[it] ?: 0.0) }
    }

    /** Wörterbuch-Anteil von [word] je Sprache, ohne Wort davor. */
    private fun plainShares(word: String): Map<String, Double> = scales.plain(word)

    /** [byLanguage]: eigene Familienwörter mit Wörterbuch-Eintrag je Sprache; [formShare]: P(Form | Familie) je Sprache. */
    private class Family(val byLanguage: Map<String, List<ScoredWord>>, val formShare: Map<String, Double>) {
        fun wordsIn(language: String): List<ScoredWord> = byLanguage[language].orEmpty()

        /** Ohne Satzsprache: Familien-Punkte der Sprache mit dem größten P(Form | Familie) (wie der größte Wörterbuch-Anteil in [h0]). */
        fun strongest(): Double = formShare.maxByOrNull { it.value }?.let { (language, share) -> share * wordsIn(language).sumOf { it.score } } ?: 0.0

        companion object {
            val NONE: Family = Family(emptyMap(), emptyMap())
        }
    }

    private fun pairPoints(prev: String, word: String): Double =
        formsOf(word).maxOf { data.pairs.scoreAt(prev, it, input.nowMs, config.halfLifeDays) }

    /** Schreibweisen, unter denen [word] zählt ([lowerFormCounts]). */
    private fun formsOf(word: String): List<String> = if (lowerFormCounts) listOf(word, WordForms.lowerFirst(word)).distinct() else listOf(word)

    /** [byLanguage]: Wörterbuch-Anteil je Sprache (ohne P(Sprache)); [mixed]: Σ P(S | Satz) × Anteil (Anzeige); [language]: größter Beitrag. */
    private class DictionaryShare(val byLanguage: Map<String, Double>, val mixed: Double, val language: String, val afterPrev: Boolean)

    /**
     * Wörterbuch-Anteil je Sprache, nur für Sprachen, in deren Wörterbuch [word] steht.  Mit [prev] zählt der erste Anteil, der größer ist
     * als der des Worts allein: P(Wort | davor) aus der Wortpaar-Tabelle ([WordPairTable]), dann f nach dem Wort davor (Paar im Wörterbuch).
     * WHY Tabelle zuerst: sie speichert P genau, das Wörterbuch nur in 16 Stufen zwischen f allein und 255 (README_WORTPAARE.md).
     * WHY "größer": ohne Paar liefert das Original f allein; mit Paar liegt f zwischen f allein und 255 (`ProbabilityUtils::computeProbabilityForBigram`).
     *     **Annahme**: dieses f steht auf derselben Skala wie f allein, nur bedingt auf das Wort davor.
     */
    private fun dictionaryShare(word: String, prev: String?): DictionaryShare? {
        val plain: Map<String, Int> = scales.lookup.frequencies(word, lowerFormCounts)
        if (plain.isEmpty()) return null
        val alone: Map<String, Double> = plain.mapValues { (language, f) -> scales.shareOf(language, f) }
        val fromTable: Map<String, Double> = prev?.let { tableShares(it, word, alone) } ?: emptyMap()
        // WHY Wörterbuch nur ohne Tabellen-Treffer gefragt: spart je Kandidat eine Abfrage des Originals, das Ergebnis zählte nicht
        val afterPrev: Map<String, Int> = prev?.takeIf { alone.keys.any { it !in fromTable } }
            ?.let { data.language.ngramFrequencies(it, word, lowerFormCounts) } ?: emptyMap()
        val fromDictionary: Map<String, Double> = plain.mapNotNull { (language, f) ->
            afterPrev[language]?.takeIf { it > f }?.let { language to scales.shareOf(language, it) }
        }.toMap()
        val byLanguage: Map<String, Double> = alone.mapValues { (language, share) -> fromTable[language] ?: fromDictionary[language] ?: share }
        val weighted: Map<String, Double> = byLanguage.mapValues { (language, share) -> share * (data.language.priorOf(language) ?: 1.0) }
        val top: String = weighted.maxBy { it.value }.key
        val mixed: Double = if (data.language.shares.shares.isEmpty()) weighted.getValue(top) else weighted.values.sum()
        return DictionaryShare(byLanguage, mixed, top, top in fromTable || top in fromDictionary)
    }

    /**
     * P([word] | [prev]) je Sprache aus der Wortpaar-Tabelle, wo größer als der Anteil allein ([alone]; nur diese Sprachen).
     * WHY nur größer: was nach dem Wort davor fehlt oder seltener ist, zählt wie heute (gemessen: ein Abschlag darunter half nicht, README_WORTPAARE.md).
     */
    private fun tableShares(prev: String, word: String, alone: Map<String, Double>): Map<String, Double> =
        alone.mapNotNull { (language, share) ->
            val table: WordPairTable = data.wordPairs[language] ?: return@mapNotNull null
            formsOf(word).mapNotNull { table.shareAfter(prev, it) }.maxOrNull()?.takeIf { it > share }?.let { language to it }
        }.toMap()
}

object ProbabilityModel {
    /**
     * Entscheidung nach dem Wahrscheinlichkeitsmodell (Regeln davor: [Scoring.explain]).
     * [isIntendedRetype]: Korrektur gelöscht und neu getippt; zählt schon jetzt als 1 bewusster Punkt (gelernt wird er erst beim Übernehmen).
     * Bezug der Untergrenzen ([Weighing]): größeres von Getipptem und bestem billigem Kandidaten (Vorschläge des Originals und ähnliche eigene
     *     Wörter, ohne Schätzungen gewogen, [FrequencyModel.lowerOf]); beim Getippten selbst dieser Kandidat ÷ X.
     * WHY: entschieden wird "bester ≥ X × Getipptes"; ein Beitrag unter ε × bester Kandidat ändert weder Gewinner noch Schwelle um mehr als ≈ ε;
     *     die Sicherheit (fließt in die Lernpunkte) um höchstens Zahl der weggelassenen Kandidaten × wenige ε.  Mitten im Wort ist das Getippte fast unmöglich (H ≈ 10⁻¹²), am Getippten gemessen fiel dort kaum eine Schätzung weg
     *     (README_MBOARD_RECHENZEIT.md).  Der billige Kandidat wiegt am Ende mindestens so viel, also gilt die Schranke auch für das Ganze.
     */
    fun explain(input: DecisionInput, data: ScoringData, config: CoreConfig, isIntendedRetype: Boolean): DecisionReport {
        val p: ProbabilityConfig = config.probability
        val own: OwnWords = OwnWords.of(input, data, config)
        val frequencies = FrequencyModel(input, data, config, own)
        val errors: ErrorModel = errorModel(input, data, config, frequencies)
        val weighing = Weighing(input, frequencies, errors, config)
        val conscious: Double = Scoring.personal(input.typed, input.atSentenceStart, input.nowMs, data.conscious, config).score +
            if (isIntendedRetype) 1.0 else 0.0
        val direct: Candidates.Direct = Candidates.direct(input, own, config)
        val cheapest: Double = direct.words.maxOfOrNull { weighing.lower(it.word) } ?: 0.0
        val typed: Frequency = frequencies.ofTyped(conscious, consciousWeight(conscious, isIntendedRetype, config), p.negligibleFrom(cheapest / p.correctionRatio, 1.0))
        val typedWeight: Double = typed.value.pow(p.frequencyExponent)
        val reference: Double = maxOf(typedWeight, cheapest)
        val candidates: List<ProbabilityCandidate> = Candidates.find(input, data, own, frequencies, errors, config, direct, weighing.keys(reference))
            .map { weighing.weigh(it, reference) }
            // WHY Quelle und Platz als Gleichstand-Regel: dann gilt die Reihenfolge des Originals (E6), eigene Wörter zuletzt
            .sortedWith(compareByDescending<ProbabilityCandidate> { it.weight }.thenByDescending { it.source }.thenBy { it.rank })
        val threshold: Double = p.correctionRatio * typedWeight
        val certainty: Double = typedWeight / (typedWeight + candidates.sumOf { it.weight })
        val details = ProbabilityDetails(typed, typedWeight, frequencies.ownTotal, frequencies.prev, frequencies.pairsAfterPrev, candidates, threshold, certainty, frequencies.newWordShares())
        val best: ProbabilityCandidate? = candidates.firstOrNull()
        return if (best != null && best.weight >= threshold) {
            DecisionReport(Decision.Correct(best.word), DecisionReason.PROBABLE_CORRECTION, data.language.shares, details)
        } else {
            val reason: DecisionReason = when {
                // WHY eigener Grund: gelöscht und neu getippt = Schreibweise gewollt -> am Satzanfang nicht wieder großschreiben
                //     ([Scoring.capitalizedAtSentenceStart]); feste Regel seit 2026-12-29 in [Scoring] (Vorgabe Nutzer), hier nur der bewusste Punkt
                isIntendedRetype -> DecisionReason.INTENDED_RETYPE
                best == null -> DecisionReason.NO_CANDIDATE
                else -> DecisionReason.TYPED_PROBABLE
            }
            DecisionReport(Decision.KeepTyped, reason, data.language.shares, details)
        }
    }

    /**
     * Gewicht bewusster Ereignisse im Zähler von H ([ProbabilityConfig.consciousMode], F7 P3).  Fest: B × bewusste Punkte.
     * Bayes: 0, weil Zurücknehmen und Neu-Tippen schon als eigene Punkte ([CoreConfig.consciousEventPoints]) und im Korrektur-Paar gelernt sind;
     *     nur ein Neu-Tippen, das noch nicht übernommen (gelernt) ist, zählt jetzt schon mit diesen Punkten.
     */
    private fun consciousWeight(conscious: Double, isIntendedRetype: Boolean, config: CoreConfig): Double = when (config.probability.consciousMode) {
        ConsciousMode.FIXED -> config.probability.consciousFactor * conscious
        ConsciousMode.BAYES -> if (isIntendedRetype) config.consciousEventPoints else 0.0
    }

    /** Glockenkurve nur mit Fingerpunkten und eingeschaltetem Baustein "Tipp-Ort" ([CoreConfig.touchEnabled]). */
    fun errorModel(input: DecisionInput, data: ScoringData, config: CoreConfig, frequencies: FrequencyModel): ErrorModel {
        val touch: TouchInput? = input.touch
        val spreads: KeySpreads? = if (config.touchEnabled && touch != null) data.fingers.spreads(touch.posture, config.probability.defaultSpread) else null
        // WHY eigene Punkte als "gemeint" fürs Korrektur-Paar: zählen, wie oft das Wort geschrieben wurde, verblassen wie die Paare
        return ErrorModel(data.typos, data.meant, data.corrections, spreads, input.nowMs, config, frequencies::languagesOf) { word ->
            Scoring.personal(word, true, input.nowMs, data.words, config).score
        }
    }
}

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
    )

    private fun keeps(text: String, reference: Double, bounded: (Double) -> Boolean, exact: () -> Boolean): Boolean {
        val from: Double = negligibleFrom(text, reference)
        return bounded(from) || (frequencies.ofCandidate(text, from).value > from && exact())
    }
}
