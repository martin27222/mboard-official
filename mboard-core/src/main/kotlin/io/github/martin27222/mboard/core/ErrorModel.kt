// WHAT: Fehler-Modell des Wahrscheinlichkeitsmodells (Stufe 5 Schritt 2): Wahrscheinlichkeit, ein gemeintes Wort als das Getippte zu tippen.
// WHY: eigene Datei: Quoten aus eigenen Zählern (Fehler ÷ gemeint), Glockenkurve um die Tasten und Korrektur-Paare sind ein Thema;
//     ProbabilityModel kombiniert nur noch Vertippen × Häufigkeit.  Formeln: README_MBOARD_MODELL_VERTIPPEN.md.
// WHY: Zähler "gemeint" und Korrektur-Paare: MeantCounts.kt.
package io.github.martin27222.mboard.core

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Vertippen-Rechnung für eine Entscheidung.  WHY eine Instanz je Entscheidung: Zeitpunkt und Streuung werden einmal erhoben.
 * [spreads]: null = ohne Glockenkurve (kein Fingerpunkt oder Baustein "Tipp-Ort" aus).
 */
class ErrorModel(
    private val typos: TypoTable,
    private val meant: MeantCounts,
    private val corrections: CorrectionPairs,
    private val spreads: KeySpreads?,
    private val nowMs: Long,
    val phaseFactor: Double, // Faktor der Fehlerphase ([TypingPhase]) auf jede gelernte Quote, 1 = ohne
    private val config: CoreConfig,
    private val languagesOf: (String) -> Map<String, Double>,
    private val meantWord: (String) -> Double,
) {
    private val p: ProbabilityConfig = config.probability

    /**
     * Umschalttaste vergessen und Leerzeichen fehlt, gelernt: (Treffer + K × Startquote) ÷ (Gelegenheiten + K), K = [ProbabilityConfig.wordRatePriorWords],
     *     mindestens Untergrenze × Startquote ([LearnedRate]).
     * WHY Gelegenheiten: vergessen kann man die Umschalttaste nur bei groß gemeinten Wörtern, das Leerzeichen an jeder Wortgrenze.
     */
    private val shiftMissedRate: Double = wordRate(MeantCounts.SHIFT_MISSED, MeantCounts.SHIFT_NEEDED, p.caseChanged)

    private val spaceRate: Double = wordRate(MeantCounts.SPACE_HITS, MeantCounts.WORDS, p.spaceMissing)

    private fun wordRate(hitsKey: String, opportunitiesKey: String, start: Double): Double = LearnedRate.of(
        hits = meant.pointsOf(hitsKey, nowMs, config.halfLifeDays),
        opportunities = meant.pointsOf(opportunitiesKey, nowMs, config.halfLifeDays),
        start = start, priorErrors = p.wordRatePriorWords * start, floorShare = p.learnedRateFloor,
    )

    /**
     * F gelernt (F7 P4): Quote "weiterer Fehler je Buchstabe in einem Wort mit Fehler" = (Fehler über den ersten + K × F₀ × q) ÷ (Buchstaben danach + K),
     *     K = Vorab-Fehler ÷ (F₀ × q), mindestens Untergrenze × F₀ × q ([LearnedRate]); F = Quote ÷ q, mindestens 1.
     * q = Startquote je Buchstabe ([ProbabilityConfig.startRatePerLetter]).  WHY q aus den Startquoten statt gemessen: gezählt werden nur bemerkte
     *     Fehler, eine gemessene Grundquote wäre zu klein und F zu groß.
     */
    val followUp: Double = run {
        val q: Double = p.startRatePerLetter
        val rate: Double = LearnedRate.of(
            hits = meant.pointsOf(MeantCounts.FOLLOW_UP_HITS, nowMs, config.halfLifeDays),
            opportunities = meant.pointsOf(MeantCounts.FOLLOW_UP_CHANCES, nowMs, config.halfLifeDays),
            start = p.followUpFactor * q, priorErrors = p.priorErrors, floorShare = p.learnedRateFloor,
        )
        maxOf(1.0, rate / q)
    }

    /**
     * Wahrscheinlichkeit, [candidate] als [typed] zu tippen: Produkt der Quoten der wahrscheinlichsten Zerlegung, ab dem 2. Schritt × F,
     * dazu Groß-/Kleinschreibung (erster Buchstabe nicht am Satzanfang, übrige immer), darauf das Korrektur-Paar ([pairRate]).
     * WHY F auf alle außer dem wahrscheinlichsten Schritt: unabhängig von der Reihenfolge im Wort (wie im Nachbau).
     * WHY Fingerpunkt-Schritte außerhalb von F und Sortierung (Gegenprüfung P5, Befund 1): ihr Faktor ist ein Dichte-Verhältnis, keine
     *     Fehler-Wahrscheinlichkeit; sonst belegte ein Verhältnis > 1 den Platz "erster Fehler" und ein zweites würde auf 1 gekappt.
     * WHY Groß/klein nicht am Satzanfang: dort bestimmt die Satzanfang-Regel die Schreibweise, nicht der Tippende.
     * WHY Groß/klein außerhalb von F: sonst würde die Quote 0,2 zum "ersten" Schritt und machte den Buchstaben-Fehler 3-mal billiger
     *     ("vertippe" -> "Vertipper": Groß/klein wirkte nur noch × 0,6 statt × 0,2).
     */
    fun weigh(typed: String, candidate: String, touch: TouchInput?, atSentenceStart: Boolean): ProbabilityTypo {
        val word = MeantWord(LetterCase.of(candidate, atSentenceStart)) { languagesOf(candidate) }
        val alignment: List<PlacedEdit> = Typos.align(typed, candidate) { -ln(rate(it, touch, word)) }.placed
        val letters: List<WeighedEdit> = alignment.map { WeighedEdit(it.edit, rate(it, touch, word), keyDistance(it, touch), touchRatio(it, touch) != null) }
        val case: CaseChanges = caseChanges(typed, candidate, atSentenceStart)
        val caseEdits: List<WeighedEdit> = listOfNotNull(
            // WHY andere Richtung ohne eigene Quote: groß Getipptes wird nie klein korrigiert ([Scoring.candidateForm]), sie kommt fast nie vor
            if (case.first) WeighedEdit(Edit.CaseChanged(candidate.first()), if (candidate.first().isUpperCase()) shiftMissedRate else p.caseChanged, null) else null,
            if (case.wordStarts > 0) WeighedEdit(Edit.InnerCaseChanged(case.wordStarts), shiftMissedRate.pow(case.wordStarts), null) else null,
            if (case.inner > 0) WeighedEdit(Edit.InnerCaseChanged(case.inner), p.caseChanged.pow(case.missedInside) * p.strayShift.pow(case.strayInside), null) else null,
        )
        val edits: List<WeighedEdit> = letters + caseEdits
        val ratioProduct: Double = letters.filter { it.isRatio }.fold(1.0) { acc, e -> acc * e.factor }
        val factors: List<Double> = letters.filterNot { it.isRatio }.map { it.factor }.sortedDescending()
        val letterProduct: Double = ratioProduct * factors.drop(1).fold(factors.firstOrNull() ?: 1.0) { acc, f -> acc * minOf(1.0, f * followUp) }
        val product: Double = caseEdits.fold(letterProduct) { acc, e -> acc * e.factor }
        val pairPoints: Double = if (typed == candidate) 0.0 else corrections.pointsOf(typed, candidate, nowMs, config.halfLifeDays)
        return ProbabilityTypo(TypoWeight(pairRate(product, pairPoints, candidate), edits), pairPoints)
    }

    /**
     * Korrektur-Paar als Quote wie jede andere: (Paar-Punkte + K × Vertippen) ÷ (gemeint + K), K = [ProbabilityConfig.pairPriorErrors] ÷ Vertippen,
     * gemeint = eigene Punkte von [candidate]; mindestens Untergrenze × Vertippen, höchstens max(1, Vertippen).
     * WHY statt (1 + M × Punkte): 2 Korrekturen bei 314-mal "das" sind selten (≈ 0,3 %), bei 5-mal ein starker Hinweis; M sah nur die
     *     Korrekturen (Gerät 2026-12-14: "dass" → "das" mit × 14).  WHY Untergrenze wie bei den Buchstaben: gezählt werden nur bemerkte Fehler.
     */
    private fun pairRate(product: Double, pairPoints: Double, candidate: String): Double {
        if (product <= 0.0) return 0.0
        val k: Double = p.pairPriorErrors / product
        val learned: Double = (pairPoints + k * product) / (meantWord(candidate) + k)
        // WHY Obergrenze max(1, Vertippen): ohne Fingerpunkt ist der Wert eine Wahrscheinlichkeit (≤ 1); ein Dichte-Verhältnis darf darüber liegen (F7 P5)
        return maxOf(minOf(learned, maxOf(1.0, product)), p.learnedRateFloor * product)
    }

    /**
     * Quote eines Schritts: (Fehler + K × Startquote) ÷ (gemeint + K) je Buchstabe, K = [ProbabilityConfig.priorErrors] ÷ Startquote, darüber auf dieselbe Art je (Buchstabe davor, Buchstabe),
     * mindestens Untergrenze × Startquote.
     * Buchstabe statt Buchstabe mit Fingerpunkt: Dichte(Punkt | gemeinte Taste) ÷ Dichte(Punkt | getroffene Taste), ohne Kappung.
     * [word]: Schreibweise und Sprachen des gemeinten Worts, für "Zusatzzeichen vergessen".
     */
    private fun rate(placed: PlacedEdit, touch: TouchInput?, word: MeantWord): Double {
        // WHY mit Fingerpunkt nur das Dichte-Verhältnis, ohne Quote, g und Kappung (F7 P5, Entscheidung Nutzer 2026-12-15): die Quote ist die über
        //     alle Fingerpunkte summierte Dichte jenseits der Tastengrenze, mal Verhältnis zählte den Fehler doppelt (Nachbau 58 statt 61 von 74).
        //     Persönliches steckt in der gelernten Streuung je Taste.  Größer 1 möglich: Punkt liegt näher an der gemeinten Taste.
        //     Zuerst geprüft: die Quote wird dann nicht gebraucht (Rechenzeit).
        touchRatio(placed, touch)?.let { return it }
        val edit: Edit = placed.edit
        if (edit !is Edit.Replaced) return rateByEdit.getOrPut(edit) { learnedRate(edit, touch) }
        return forgottenAccent(edit, placed, touch, word) ?: learnedRate(edit, touch)
    }

    /** WHY gemerkt: diese Schritte hängen an keinem Fingerpunkt; dieselben kommen je Entscheidung in vielen Kandidaten und Zellen vor. */
    private val rateByEdit: MutableMap<Edit, Double> = HashMap()

    /** Gelernte Quote von [edit] mal Faktor der Fehlerphase, höchstens 1; Rechnung s. [rate]. */
    private fun learnedRate(edit: Edit, touch: TouchInput?): Double {
        val start: Double = startRate(edit, touch)
        val keys: MeantKeys = meantKeys(edit) ?: return minOf(1.0, phaseFactor * start)
        val halfLife: Double = config.halfLifeDays
        val k: Double = p.priorErrors / start
        val letterRate: Double = (typos.pointsOf(edit.key, nowMs, halfLife) + k * start) / (meant.pointsOf(keys.letter, nowMs, halfLife) + k)
        // WHY dasselbe K auf der Stufe mit Buchstabe davor: Vorab-Wissen ist dieselbe Startquote, nur über die Buchstaben-Quote vermittelt
        val learned: Double = if (keys.context == null) letterRate else
            (typos.pointsOf(edit.contextKey, nowMs, halfLife) + k * letterRate) / (meant.pointsOf(keys.context, nowMs, halfLife) + k)
        // WHY Untergrenze: gezählt werden nur korrigierte Fehler, eine sinkende Quote ist kein Beleg ([ProbabilityConfig.learnedRateFloor])
        return minOf(1.0, phaseFactor * maxOf(learned, p.learnedRateFloor * start))
    }

    /**
     * Zusatzzeichen vergessen ("musste" für "müsste"): P = q × P(getippt | Taste des Grundbuchstabens); null = kein solcher Schritt.
     * Zwei Schritte des Fingers: Grundtaste treffen (Faktor 1, wenn sie es ist, sonst wie jede andere Taste), dann lange drücken (vergessen: q).
     * WHY nicht, wenn der Buchstabe eine eigene Taste hat: dort ist er eine Taste wie jede andere.
     */
    private fun forgottenAccent(edit: Edit.Replaced, placed: PlacedEdit, touch: TouchInput?, word: MeantWord): Double? {
        val base: Char = Accents.baseOf(edit.meant) ?: return null
        if (touch?.centreOf(edit.meant) != null) return null
        val case: LetterCase = word.cases.getOrNull(placed.meantIndex) ?: error("no case for meant index ${placed.meantIndex} of ${word.cases.size}")
        if (Accents.isForgotten(edit.typed, edit.meant)) return accentRate(edit.meant, case, word.languages)
        // WHY ohne q: "ä statt ö" ist richtig lange gedrückt, nur die Grundtaste war falsch; "ó statt ö" ist die richtige Taste, aber das falsche
        //     Zeichen im Aufklapp-Menü (Quote wie ferne Taste: **Annahme**, ohne Messung).  WHY nur ohne eigene Taste des Getippten: sonst
        //     rechnete der Punkt auf "ä" gegen die Taste "a" (Gegenprüfung 2027-01-01: "ä statt ñ" bis 1e203)
        Accents.baseOf(edit.typed)?.takeIf { touch?.centreOf(edit.typed) == null }?.let { typedBase ->
            return if (typedBase == base) p.substituteFar else rate(PlacedEdit(Edit.Replaced(typedBase, base, edit.before), placed.typedIndex, placed.meantIndex), touch, word)
        }
        // WHY ohne Tastenlage nicht: ob das Getippte neben dem Grundbuchstaben liegt, ist dann unbekannt; es gilt die Quote der Nachbartaste
        if (touch == null) return null
        return accentRate(edit.meant, case, word.languages) * rate(PlacedEdit(Edit.Replaced(edit.typed, base, edit.before), placed.typedIndex, placed.meantIndex), touch, word)
    }

    /**
     * q für [meant] in Schreibweise [case] beim Kandidaten mit Sprachen [languages] (P(Sprache | Kandidat), [languagesOf]):
     *     Σ P(Sprache) × q in der Sprache ([languageRate]); Rest ohne Sprache (Baustein Sprache aus): q über alle Sprachen ([allLanguagesRate]).
     * WHY gemischt (Vorgabe Nutzer 2026-12-27): ob ein Akzent vergessen wird, hängt an der Sprache; welche gemeint ist, weiß nur P(Sprache | Kandidat).
     */
    private fun accentRate(meant: Char, case: LetterCase, languages: Map<String, Double>): Double {
        val inLanguages: Double = languages.entries.sumOf { (language, share) -> share * languageRate(meant, case, language) }
        return inLanguages + maxOf(0.0, 1.0 - languages.values.sum()) * bounded(allLanguagesRate(meant, case))
    }

    /**
     * q über alle Sprachen (alte Zähler ohne Sprache): Start je Akzentart ([ProbabilityConfig.accentStartOf]) × gemeinsamer Faktor über alle
     * Zusatzbuchstaben ([Accents.LETTERS]) außer ß ([pooledFactor]), darüber je Buchstabe [meant], darüber je Schreibweise [case];
     * jede Stufe zählt vorab wie [ProbabilityConfig.accentPriorLetters] Beobachtungen; Untergrenze erst beim Mischen ([bounded]).
     * Stufe Schreibweise: Vorab-Wert = Quote des Buchstabens ohne die Zähler dieser Schreibweise × Faktor der Schreibweise ([caseFactor]), dann
     * die eigenen Zähler (Buchstabe, Schreibweise).  WHY ohne: sonst zählte dieselbe Beobachtung auf beiden Stufen (Gegenprüfung 2026-12-23:
     * 1-mal "Ubel" -> "Übel" hob q von 5 % auf 22 % statt 14 %).  Die gemeinsame Stufe enthält alle Daten (wie bisher, kleiner Anteil).
     * WHY gemeinsame Stufe: wer das lange Drücken bei "ü" oft vergisst, vergisst es auch bei "ö"; "ő" oder "ñ" kommen selten vor.
     * WHY ohne ß: bis 2026-12-22 wurde auch "ss statt ß" als "s statt ß" gezählt; die alten Punkte sollen nur bei ß wirken, bis sie verblasst sind.
     * WHY Faktor über alle Buchstaben gemeinsam: große Zusatzbuchstaben sind selten ("Über", "Öl"); je Buchstabe allein lernte er kaum.
     */
    private fun allLanguagesRate(meant: Char, case: LetterCase): Double = allLanguagesRates.getOrPut(meant to case) {
        val ownHits: Double = caseHits(meant, case)
        val ownCount: Double = caseCount(meant, case)
        // WHY maxOf: die Zähler je Schreibweise sind eine Teilmenge (gleiche Punkte, gleiches Verblassen); nur getrenntes Aufräumen kleiner Reste weicht ab
        val letter: Double = shrunk(maxOf(0.0, accentHits(meant) - ownHits), maxOf(0.0, accentCount(meant) - ownCount), pooledRate(meant, except = null))
        shrunk(ownHits, ownCount, letter * caseFactor(case))
    }

    /** WHY gemerkt: dieselben Buchstaben kommen je Entscheidung in vielen Kandidaten und Zellen vor; jede Quote liest bis zu 33 Zähler. */
    private val allLanguagesRates: MutableMap<Pair<Char, LetterCase>, Double> = HashMap()

    /**
     * q in [language]: Quote des Buchstabens über alle Sprachen ohne die Zähler dieser Sprache ([baseRate]) × Faktor der Sprache
     *     ([languageFactor]) × Faktor der Schreibweise ([caseFactor], über alle Sprachen und Zusatzbuchstaben).
     * WHY ohne die Zähler der Sprache im Vorab-Wert: sonst zählte dieselbe Beobachtung zweimal (wie bei der Schreibweise).
     * WHY Faktor der Schreibweise statt eigener Stufe je Buchstabe: ihre Zähler kennen keine Sprache, als Stufe glichen sie die Sprachen wieder an;
     *     als Verhältnis zur Quote über alle Daten zählte eine neue Beobachtung über Sprache und Schreibweise doppelt, solange alte Zähler ohne
     *     Schreibweise da sind (Gegenprüfung 2026-12-27, Fund 2: 25 % bei höchstens 20 % beobachtet).
     * Ohne Zähler der Sprache: Faktor 1, Ergebnis = Quote des Buchstabens × Faktor der Schreibweise (wie [allLanguagesRate] ohne dessen Stufe je
     *     Buchstabe und Schreibweise).
     */
    private fun languageRate(meant: Char, case: LetterCase, language: String): Double = languageRates.getOrPut(Triple(meant, case, language)) {
        bounded(baseRate(meant, language) * languageFactor(meant, language) * caseFactor(case))
    }

    private val languageRates: MutableMap<Triple<Char, LetterCase, String>, Double> = HashMap()

    /** Mindestens [floor], höchstens 1. */
    private fun bounded(rate: Double): Double = minOf(1.0, maxOf(rate, floor))

    /**
     * Untergrenze × Startquote der Umlaute ([ProbabilityConfig.learnedRateFloor], [ProbabilityConfig.accentForgotten]), für jede Akzentart.
     * WHY nicht der Startwert der Art: der höhere Startwert von Akut und Doppelakut ist eine Annahme; als Untergrenze könnte Lernen ihn nie
     *     senken (Gegenprüfung 2026-12-27, Fund 3: á 0 von 500 vergessen blieb 15 %).
     */
    private val floor: Double = p.learnedRateFloor * p.accentForgotten

    /**
     * Quote von [letter] über alle Sprachen ohne [language] als Vorab-Wert und Erwartung der Sprach-Stufen, mindestens [floor].
     * WHY Untergrenze (Gegenprüfung 2026-12-27, Fund 1): mit DE ö ≈ 1 % zählte ein vergessenes ö in HU wie 100 statt 20 und hob á von 15 %
     *     auf 44 %; eine gesunkene Quote ist kein Beleg ([ProbabilityConfig.learnedRateFloor]).
     */
    private fun baseRate(letter: Char, language: String): Double = maxOf(letterRate(letter, except = language), floor)

    /**
     * Quote von [letter] über alle Sprachen, ohne Schreibweise; [except]: ohne die Zähler dieser Sprache (null = alle Daten).
     * WHY maxOf: die Zähler je Sprache sind ein Anteil derselben Beobachtungen; nur getrenntes Aufräumen kleiner Reste weicht ab.
     */
    private fun letterRate(letter: Char, except: String?): Double = letterRates.getOrPut(letter to except) {
        shrunk(maxOf(0.0, accentHits(letter) - inHits(letter, except)), maxOf(0.0, accentCount(letter) - inCount(letter, except)), pooledRate(letter, except))
    }

    private val letterRates: MutableMap<Pair<Char, String?>, Double> = HashMap()

    /** Vorab-Wert der Buchstaben-Stufe: Startquote der Akzentart von [letter] × gemeinsamer Faktor ([pooledFactor]). */
    private fun pooledRate(letter: Char, except: String?): Double = p.accentStartOf(letter) * pooledFactor(except)

    /**
     * Gemeinsamer Faktor über alle Zusatzbuchstaben außer ß ([POOLED_ACCENTS]): beobachtet ÷ erwartet, erwartet = Σ gemeint × Startquote
     *     ([ratio], Vorab-Faktor 1); [except] wie bei [letterRate].
     * WHY Faktor statt Quote (Vorgabe Nutzer 2026-12-27, Startwerte je Akzentart): "á" und "ü" teilen, wie oft vergessen wird im Verhältnis
     *     zum Start; bei gleichen Startwerten ist das genau die frühere gemeinsame Quote.
     */
    private fun pooledFactor(except: String?): Double = pooledFactors.getOrPut(except) {
        val hits: Double = POOLED_ACCENTS.sumOf { maxOf(0.0, accentHits(it) - inHits(it, except)) }
        val counts: List<Pair<Char, Double>> = POOLED_ACCENTS.map { it to maxOf(0.0, accentCount(it) - inCount(it, except)) }
        ratio(hits, counts.sumOf { it.second }, counts.sumOf { (letter, count) -> count * p.accentStartOf(letter) }, prior = 1.0, weight = p.accentPriorLetters)
    }

    private val pooledFactors: MutableMap<String?, Double> = HashMap()

    /**
     * Faktor der Sprache [language] für [meant]: Stufen Sprache (alle Zusatzbuchstaben außer ß) → Akzentart ([Accents.sameMark]) → Buchstabe,
     *     je Stufe beobachtet ÷ erwartet aus den Zählern der Sprache ([ratio]), erwartet = Σ gemeint × [baseRate];
     *     Vorab-Faktor = Faktor der Stufe davor, zuerst 1.
     * WHY je Stufe ohne die Buchstaben der nächsten: jede Beobachtung zählt auf genau einer Stufe (wie bei der Schreibweise).
     * WHY Akzentart (Vorgabe Nutzer 2026-12-27): wer "ő" weglässt, lässt meist auch "ű" weg; "ű" kommt selten vor.
     * WHY Stufe Sprache mit eigenem, großem Vorab-Gewicht ([ProbabilityConfig.accentPriorLanguage], Vorgabe Nutzer 2026-12-27): andere
     *     Akzentarten sagen über eine Art wenig; mit K = 20 erbte ein á ohne Daten den Faktor von ö (ö 50 von 100 vergessen → á 85 %).
     */
    private fun languageFactor(meant: Char, language: String): Double {
        val levels: List<Pair<Set<Char>, Double>> = listOf(
            POOLED_ACCENTS.toSet() to p.accentPriorLanguage, Accents.sameMark(meant) to p.accentPriorLetters, setOf(meant) to p.accentPriorLetters,
        )
        return levels.withIndex().fold(1.0) { prior, (i, level) ->
            val (letters: Set<Char>, weight: Double) = level
            val own: Set<Char> = letters - levels.getOrNull(i + 1)?.first.orEmpty()
            val counts: List<Pair<Char, Double>> = own.map { it to inCount(it, language) }
            ratio(own.sumOf { inHits(it, language) }, counts.sumOf { it.second }, counts.sumOf { (letter, count) -> if (count > 0.0) count * baseRate(letter, language) else 0.0 }, prior, weight)
        }
    }

    /**
     * Faktor beobachtet ÷ erwartet mit Vorab-Faktor [prior]: (Treffer ÷ s + K × [prior]) ÷ (Gelegenheiten + K), s = erwartet ÷ Gelegenheiten
     *     (mittlere erwartete Quote), K = [weight] Buchstaben; ohne Erwartung [prior].
     * WHY s: so zählt K wie [shrunk] Buchstaben, gleich welche Quote erwartet ist; bei einer Quote ist Faktor × s genau [shrunk].
     */
    private fun ratio(hits: Double, opportunities: Double, expected: Double, prior: Double, weight: Double): Double =
        if (expected <= 0.0) prior else shrunk(hits * opportunities / expected, opportunities, prior, weight)

    /** (Treffer + K × Vorab-Wert) ÷ (Gelegenheiten + K), K = [ProbabilityConfig.accentPriorLetters]. */
    private fun shrunk(hits: Double, opportunities: Double, prior: Double): Double = shrunk(hits, opportunities, prior, p.accentPriorLetters)

    private fun shrunk(hits: Double, opportunities: Double, prior: Double, weight: Double): Double =
        (hits + weight * prior) / (opportunities + weight)

    /**
     * Faktor der Schreibweise [case], über alle Zusatzbuchstaben: beobachtet ÷ erwartet = (Treffer + K × A) ÷ (Gelegenheiten × H ÷ N + K × A).
     * H, N: Treffer und Gelegenheiten aller Schreibweisen; A: deren Quote mit Vorab-Wert ([allCasesRate]); K × A: vorab erwartete Treffer.
     * WHY beobachtet ÷ erwartet: ohne Unterschied zwischen den Schreibweisen ist der Faktor 1, auch wenn erst eine Schreibweise Daten hat
     *     (Gegenprüfung 2026-12-23: Quote ÷ Quote gab nach 1-mal "Ubel" -> "Übel" Faktor 1,3 für groß).
     * WHY nur aus den Zählern je Schreibweise: sie beginnen leer (alte Zähler kennen Groß/klein nicht).
     */
    private fun caseFactor(case: LetterCase): Double {
        val prior: Double = p.accentPriorLetters * allCasesRate
        val expected: Double = if (allCasesCount > 0.0) pooledCaseCount(case) * allCasesHits / allCasesCount else 0.0
        return (pooledCaseHits(case) + prior) / (expected + prior)
    }

    private val allCasesHits: Double by lazy { LetterCase.entries.sumOf { pooledCaseHits(it) } }

    private val allCasesCount: Double by lazy { LetterCase.entries.sumOf { pooledCaseCount(it) } }

    /**
     * Vorab-Wert A: mittlere Startquote der gezählten Buchstaben × gemeinsamer Faktor.
     * WHY ohne Zähler Startwert der Umlaute: dann ist der Faktor 1 für jedes A > 0 (Zähler und Nenner gleich).
     */
    private val allCasesRate: Double by lazy {
        val expected: Double = POOLED_ACCENTS.sumOf { letter -> LetterCase.entries.sumOf { caseCount(letter, it) } * p.accentStartOf(letter) }
        val start: Double = if (allCasesCount > 0.0) expected / allCasesCount else p.accentForgotten
        shrunk(allCasesHits, allCasesCount, start * pooledFactor(except = null))
    }

    private fun pooledCaseHits(case: LetterCase): Double = POOLED_ACCENTS.sumOf { caseHits(it, case) }

    private fun pooledCaseCount(case: LetterCase): Double = POOLED_ACCENTS.sumOf { caseCount(it, case) }

    private fun caseHits(letter: Char, case: LetterCase): Double = meant.pointsOf(MeantCounts.accentForgottenKey(letter, case), nowMs, config.halfLifeDays)

    private fun caseCount(letter: Char, case: LetterCase): Double = meant.pointsOf(MeantCounts.accentKey(letter, case), nowMs, config.halfLifeDays)

    private fun accentHits(meant: Char): Double =
        Accents.baseOf(meant)?.let { typos.pointsOf(Edit.Replaced(it, meant, Typos.START).key, nowMs, config.halfLifeDays) } ?: 0.0

    private fun accentCount(letter: Char): Double = meant.pointsOf(MeantCounts.letterKey(letter), nowMs, config.halfLifeDays)

    /** Zähler von [letter] in [language] ([MeantCounts.accentInKey]); null = keine Sprache, 0. */
    private fun inHits(letter: Char, language: String?): Double =
        language?.let { meant.pointsOf(MeantCounts.accentForgottenInKey(letter, it), nowMs, config.halfLifeDays) } ?: 0.0

    private fun inCount(letter: Char, language: String?): Double =
        language?.let { meant.pointsOf(MeantCounts.accentInKey(letter, it), nowMs, config.halfLifeDays) } ?: 0.0

    /** Nenner einer Quote; [context] null = ohne Stufe mit Buchstabe davor.  Ganz null = Quote je Wort ([shiftMissedRate], [spaceRate]) oder nicht gelernt. */
    private class MeantKeys(val letter: String, val context: String?)

    private fun meantKeys(edit: Edit): MeantKeys? = when (edit) {
        is Edit.Replaced -> MeantKeys(MeantCounts.letterKey(edit.meant), MeantCounts.contextKey(edit.meant, edit.before))
        is Edit.Transcribed -> MeantKeys(MeantCounts.letterKey(edit.meant), MeantCounts.contextKey(edit.meant, edit.before))
        is Edit.Omitted -> if (edit.meant == ' ') null else MeantKeys(MeantCounts.letterKey(edit.meant), MeantCounts.contextKey(edit.meant, edit.before))
        // WHY Buchstabe zu viel: jeder gemeinte Buchstabe ist eine Gelegenheit; mit Buchstabe davor: Gelegenheiten = Vorkommen des Buchstabens davor
        is Edit.Extra -> MeantKeys(MeantCounts.ALL_LETTERS, MeantCounts.letterKey(edit.before))
        // WHY Buchstabenpaar: nur wo "ne" gemeint ist, kann "en" daraus werden; durch alle "n" geteilt blieb die Quote fast am Startwert (Gerät
        //     2026-12-21, "eien").  WHY ohne Buchstabe davor: Folgen aus 3 Buchstaben werden nicht gezählt
        is Edit.Swapped -> MeantKeys(MeantCounts.contextKey(edit.second, edit.first), context = null)
        is Edit.CaseChanged, is Edit.InnerCaseChanged -> null
    }

    /**
     * Startquote eines Schritts.  Buchstabe statt Buchstabe: Nachbartaste oder ferne Taste nach den Tastenmitten.
     * WHY ohne Tastenlage (Wort wieder aufgenommen) Nachbartaste: die meisten Tauschfehler treffen Nachbarn; ferne Quote würde fast jede Korrektur sperren.  **Annahme**.
     */
    private fun startRate(edit: Edit, touch: TouchInput?): Double = when (edit) {
        is Edit.Replaced -> {
            // WHY Abstand zur Spanne der gemeinten Taste: die Leertaste ist breit, ihre Mitte liegt weit weg von "n"
            val a: KeyPoint? = touch?.centreOf(edit.typed)
            val gap: KeyPoint? = a?.let { touch.gapTo(it, edit.meant) }
            // WHY Ziffer ohne bekannte Lage ferne Taste: Ziffern liegen in einer anderen Reihe oder Ebene; Nachbar nur mit Tastenlage belegbar
            val digit: Boolean = edit.typed.isDigit() || edit.meant.isDigit()
            val typedBase: Char? = if (a == null) Accents.baseOf(edit.typed) else null
            when {
                // WHY ferne Taste: ein Zusatzzeichen aus Versehen braucht langes Drücken; seltener als jede Nachbartaste.  **Annahme**, ohne Messung
                typedBase == edit.meant -> p.substituteFar
                // WHY Produkt: aus Versehen lange gedrückt UND die falsche Grundtaste ("Guß" für "Gut"); bis 2026-12-22 zählte es wie eine Nachbartaste
                typedBase != null -> p.substituteFar * startRate(Edit.Replaced(typedBase, edit.meant, edit.before), touch)
                gap != null -> if (hypot(gap.x, gap.y) <= p.neighbourRadius) p.substituteNear else p.substituteFar
                digit -> p.substituteFar
                else -> p.substituteNear
            }
        }
        // WHY wie Nachbartaste: Ersatzschreibung ist üblich, kein Griff auf die ferne Taste.  **Annahme**, ohne Beleg
        is Edit.Transcribed -> p.substituteNear
        // WHY Apostroph/Bindestrich wie Buchstaben, auch in der Symbol-Ebene: eigene Startquote 5 % brachte EN +39, kostete DE 11 Fälle
        //     ("Flughafen-Bauleiter", "ging's"; Messung 2026-12-23); gelernt wird ohnehin je Zeichen
        is Edit.Omitted -> if (edit.meant == ' ') spaceRate else p.omitted
        is Edit.Extra -> p.extra * extraShare(edit, touch)
        is Edit.Swapped -> p.swapped
        // WHY Fehler: Groß/klein kommt nie aus der Zerlegung ([Typos.align] vergleicht klein), es wird in [weigh] eigens gewogen
        is Edit.CaseChanged, is Edit.InnerCaseChanged -> error("case edits are weighed in weigh()")
    }

    /**
     * P(genau dieser Buchstabe | ein Buchstabe zu viel): Doppeltipp, Nachbartaste des Buchstabens davor oder danach, sonst irgendeiner
     *     ([ProbabilityConfig.extraRepeatedShare]).
     * WHY Doppeltipp nicht auf davor und danach geteilt: "ll" ist ein Ereignis, das zu genau einem gemeinten Buchstaben gehört.
     * WHY ohne Tastenlage Nachbarn wie alle anderen: ob ein Buchstabe Nachbar ist, ist dann unbekannt.
     */
    private fun extraShare(edit: Edit.Extra, touch: TouchInput?): Double {
        val around: List<Char> = listOf(edit.before, edit.after).filter { it.isLetter() }.map { Accents.baseOf(it) ?: it }.distinct()
        val typed: Char = Accents.baseOf(edit.typed) ?: edit.typed
        val anyShare: Double = (1.0 - p.extraRepeatedShare - p.extraNeighbourShare) / LETTER_KEYS
        val repeated: Double = if (typed in around) p.extraRepeatedShare else 0.0
        val neighbours: Set<Char>? = touch?.let { input -> around.flatMap { neighboursOf(it, input) }.toSet() - around.toSet() }
        val neighbour: Double = when {
            neighbours.isNullOrEmpty() -> p.extraNeighbourShare / LETTER_KEYS
            typed in neighbours -> p.extraNeighbourShare / neighbours.size
            else -> 0.0
        }
        return repeated + neighbour + anyShare
    }

    private val neighbourKeys: MutableMap<Char, List<Char>> = HashMap()

    /** Buchstaben-Tasten höchstens [ProbabilityConfig.neighbourRadius] neben [key].  WHY gemerkt: je Entscheidung dieselbe Tastenlage, viele Kandidaten. */
    private fun neighboursOf(key: Char, touch: TouchInput): List<Char> = neighbourKeys.getOrPut(key) {
        val centre: KeyPoint = touch.keys[key] ?: return@getOrPut emptyList()
        touch.keys.filter { (other, point) -> other != key && hypot(point.x - centre.x, point.y - centre.y) <= p.neighbourRadius }.keys.toList()
    }

    /**
     * Dichte(Punkt | gemeinte Taste) ÷ Dichte(Punkt | getroffene Taste), 2D-Glockenkurve je Taste und Achse; null = nicht berechenbar
     * (kein Fingerpunkt, Taste ohne Lage, kein "Buchstabe statt Buchstabe").  WHY im Logarithmus: weit entfernte Punkte unterlaufen sonst zu 0 ÷ 0.
     */
    private fun touchRatio(placed: PlacedEdit, touch: TouchInput?): Double? {
        val edit: Edit.Replaced = placed.edit as? Edit.Replaced ?: return null
        return keyRatio(touch ?: return null, placed.typedIndex, edit.typed, edit.meant)
    }

    /**
     * Dichte(Punkt des [index]-ten Zeichens | Taste [meant]) ÷ Dichte(Punkt | Taste [typed]); null = nicht berechenbar (ohne Glockenkurve,
     * kein Fingerpunkt, Taste ohne Lage).  Gilt für Buchstaben, Ziffern und die Leertaste gleich (eine Rechnung für jede Taste).
     */
    fun keyRatio(touch: TouchInput, index: Int, typed: Char, meant: Char): Double? {
        val table: KeySpreads = spreads ?: return null
        val point: KeyPoint = touch.points.getOrNull(index) ?: return null
        val meantGap: KeyPoint = touch.gapTo(point, meant) ?: return null
        val typedGap: KeyPoint = touch.gapTo(point, typed) ?: return null
        return exp(
            logDensitySpanned(meantGap, touch.halfSpans[meant] ?: 0.0, table.of(meant)) -
                logDensitySpanned(typedGap, touch.halfSpans[typed] ?: 0.0, table.of(typed))
        )
    }

    /**
     * Faktor eines Schritts [edit] am [index]-ten getippten Zeichen, dieselbe Rechnung wie beim Wiegen ([rate]), ohne F ([followUp]).
     * WHY ohne Schreibweisen: ein gemeinter Buchstabe ist eine Taste mit Mitte ([TouchInput.keys]) oder kein Zusatzzeichen; "Zusatzzeichen
     *     vergessen" gilt dort nie ([forgottenAccent]); bräche das, wirft [forgottenAccent] statt still zu rechnen.  Aufrufer prüfen das vorher.
     */
    fun stepFactor(touch: TouchInput?, edit: Edit, index: Int): Double = rate(PlacedEdit(edit, index, index), touch, MeantWord.KEYS_ONLY)

    /**
     * Obere Schranke von [stepFactor] für "[typed] zu viel nach [before]" über jedes Zeichen danach ([TypoSteps]): danach [typed] selbst
     *     (Doppeltipp), eine Nachbartaste von [typed] oder [before], sonst wie Wortende.  WHY genügt: jedes andere Zeichen danach bringt keinen
     *     Doppeltipp und höchstens mehr Nachbarn, auf die sich der Anteil verteilt ([extraShare]).
     */
    fun extraBound(typed: Char, before: Char, touch: TouchInput?): Double {
        val near: List<Char> = touch?.let { input -> listOf(typed, before).flatMap { neighboursOf(Accents.baseOf(it) ?: it, input) } }.orEmpty()
        return (listOf(typed, Typos.END) + near).distinct().maxOf { after -> stepFactor(touch, Edit.Extra(typed, before, after), 0) }
    }


    private fun keyDistance(placed: PlacedEdit, touch: TouchInput?): Double? {
        val edit: Edit.Replaced = placed.edit as? Edit.Replaced ?: return null
        return if (spreads == null) null else touch?.distance(placed.typedIndex, edit.meant)
    }

    companion object {
        /** Buchstaben, auf die sich "irgendein Buchstabe zu viel" verteilt. */
        private const val LETTER_KEYS: Double = 26.0

        private val POOLED_ACCENTS: String = Accents.LETTERS.filter { it != 'ß' }

        /**
         * Leerzeichen, die beim Übergang [typed] -> [committed] dazukamen ("aufdem" -> "auf dem": 1); höchstens so viele, wie Zeichen dazukamen.
         * WHY die Obergrenze: ersetzt die Korrektur einen Buchstaben durch ein Leerzeichen, fehlte kein Leerzeichen.
         */
        fun missingSpaces(typed: String, committed: String): Int =
            maxOf(0, minOf(committed.count { it == ' ' } - typed.count { it == ' ' }, committed.length - typed.length))

        /**
         * Der erste Buchstabe ist einmal groß und einmal klein, auch wenn es verschiedene Buchstaben sind ("vornder" -> "Ordner").
         * WHY auch dann: vertippt und Umschalttaste vergessen sind zwei Fehler; sonst wäre Großschreibung bei falschem Anfang kostenlos.
         */
        fun caseDiffers(typed: String, candidate: String): Boolean {
            val a: Char = typed.firstOrNull()?.takeIf { it.isLetter() } ?: return false
            val b: Char = candidate.firstOrNull()?.takeIf { it.isLetter() } ?: return false
            return a.isUpperCase() != b.isUpperCase()
        }

        /**
         * Abweichungen in Groß/klein.  [first]: erster Buchstabe; [wordStarts]: Anfänge weiterer Wörter eines Mehrwort-Kandidaten, groß
         * gemeint und klein getippt ("beiordner" -> "bei Ordner"); [inner]: übrige Buchstaben ("LeerEichen").
         */
        class CaseChanges(val first: Boolean, val wordStarts: Int, val missedInside: Int, val strayInside: Int) {
            val inner: Int get() = missedInside + strayInside
        }

        /**
         * WHY Zahl statt Stelle: [Typos.align] vergleicht klein, gleiche Buchstaben liefert es nicht; die Zahl ist exakt, solange alle
         *     Abweichungen in eine Richtung gehen, sonst eine Untergrenze.  **Annahme**: reicht.  Getippte Großbuchstaben gelten zuerst als Wortanfänge.
         * WHY erster Buchstabe nicht am Satzanfang: dort bestimmt die Satzanfang-Regel die Schreibweise.
         */
        fun caseChanges(typed: String, candidate: String, atSentenceStart: Boolean): CaseChanges {
            val typedUpper: Int = typed.drop(1).count { it.isUpperCase() }
            val candidateUpper: Int = candidate.drop(1).count { it.isUpperCase() }
            val startsUpper: Int = candidate.zipWithNext().count { (before, letter) -> before == ' ' && letter.isUpperCase() }
            // WHY getrennt: Umschalttaste vergessen ("iphone") ist häufig, mitten im Wort gedrückt ("derHund") sehr selten
            val insideMissing: Int = (candidateUpper - startsUpper) - maxOf(0, typedUpper - startsUpper)
            return CaseChanges(
                first = !atSentenceStart && caseDiffers(typed, candidate),
                wordStarts = maxOf(0, startsUpper - typedUpper),
                missedInside = maxOf(0, insideMissing),
                strayInside = maxOf(0, -insideMissing),
            )
        }

        /**
         * Logarithmus der Dichte am Abstand [gap] (Punkt − Tastenmitte, waagerecht schon außerhalb der Spanne, [KeyGap]), ohne den
         * gemeinsamen Faktor 1 ÷ 2π.  Breite Taste ([halfSpan] > 0): waagerecht gleich verteilt über die Spanne, daneben Glockenkurve,
         * normiert auf ihre Fläche: exp(−½ (Abstand ÷ σ)²) ÷ (2 × Spanne + √(2π) σ) × √(2π).  Bei Spanne 0 = 2D-Glockenkurve ([logDensity]).
         * WHY normiert: Tipps auf die Leertaste verteilen sich auf ihre ganze Breite, je Stelle ist die Dichte kleiner.
         * Gleichverteilung über die Spanne: **Annahme**.
         */
        fun logDensitySpanned(gap: KeyPoint, halfSpan: Double, spread: KeySpread): Double {
            val dx: Double = gap.x / spread.sdX
            val dy: Double = gap.y / spread.sdY
            return -0.5 * (dx * dx + dy * dy) - ln(2.0 * halfSpan + SQRT_TWO_PI * spread.sdX) + ln(SQRT_TWO_PI) - ln(spread.sdY)
        }

        private val SQRT_TWO_PI: Double = sqrt(2.0 * PI)

        /** Logarithmus der 2D-Glockenkurve ohne den gemeinsamen Faktor 1 ÷ 2π. */
        fun logDensity(point: KeyPoint, centre: KeyPoint, spread: KeySpread): Double {
            val dx: Double = (point.x - centre.x) / spread.sdX
            val dy: Double = (point.y - centre.y) / spread.sdY
            return -0.5 * (dx * dx + dy * dy) - ln(spread.sdX * spread.sdY)
        }
    }
}

/** Vertippen eines Kandidaten samt Punkten seines Korrektur-Paars (fürs Protokoll). */
class ProbabilityTypo(val weight: TypoWeight, val correctionPoints: Double)

/**
 * Gemeintes Wort beim Wiegen: Schreibweise je Zeichen ([LetterCase.of]) und P(Sprache | Wort), diese erst beim ersten Zusatzbuchstaben erhoben.
 * WHY erst dann: P(Sprache | Wort) fragt das Wörterbuch ab; die meisten Kandidaten brauchen sie nie.
 */
private class MeantWord(val cases: List<LetterCase>, languagesOf: () -> Map<String, Double>) {
    val languages: Map<String, Double> by lazy(LazyThreadSafetyMode.NONE, languagesOf)

    companion object {
        /** Gemeint ist eine Taste mit Mitte ([ErrorModel.stepFactor]): Zusatzzeichen vergessen gilt dort nie. */
        val KEYS_ONLY: MeantWord = MeantWord(emptyList()) { emptyMap() }
    }
}
