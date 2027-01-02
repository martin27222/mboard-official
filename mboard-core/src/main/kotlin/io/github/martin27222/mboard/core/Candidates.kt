// WHAT: Kandidatensuche des Wahrscheinlichkeitsmodells: liefert nur Kandidaten, wiegt nichts (Wiegen: ProbabilityModel).
// WHY: eigenes Modul: die Suche begrenzt nur den Suchraum, sie darf nie entscheiden (README.md § Rules, Grundsatz Autokorrektur); getrennt bleibt
//     sichtbar, welche Bedingungen nur suchen (Gegenprüfung PR 40, Befund 6).
// INVARIANT: die Suche begrenzt nur den Suchraum, sie entscheidet nie (README.md § Rules).
package io.github.martin27222.mboard.core

object Candidates {
    /** Kandidat vor dem Wiegen. */
    class CandidateWord(val word: String, val source: CandidateSource, val rank: Int)

    /**
     * Prüfungen der Suchen, die nur bekannte Formen liefern: [variant] eine Tasten-Variante aus einem Wort ist bekannt (Wörterbuch, eigenes Wort,
     *     Kompositum), [inflection] eine neue Beugungsform hat eine Schätzung ([InflectionModel.near]).  Mit den Untergrenzen des Wiegens ([Weighing.keys]).
     *     [lower]: untere Schranke des Gewichts ([Weighing.lower]), [reference]: Bezug der Untergrenzen; beide für [TypoSearch].
     */
    class Keys(val variant: (String) -> Boolean, val inflection: (String) -> Boolean, val lower: (String) -> Double, val reference: Double)

    /** Ergebnis von [direct]: Formsperre des Getippten ([shapeBlock]) und Vorschläge des Originals.  WHY Sperre mit: [find] braucht sie auch. */
    class Direct(val shape: OwnCandidateBlock, val words: List<CandidateWord>)

    /**
     * Kandidaten ohne Suche: alle Vorschläge des Originals (E6, bis [CoreConfig.originalSuggestionsConsidered]), ohne das Getippte.
     *     WHY eigener Schritt: aus ihnen kommt der Bezug der Untergrenzen ([ProbabilityModel.explain]), bevor gesucht wird.
     *     Eigene Wörter mit Tippfehlern liefert die Suche mit mehreren Tippfehlern ([multiTypo]).  Verworfen: eigene Suche mit fester Fehlerzahl
     *     (1 je [CoreConfig.lettersPerTypo] Buchstaben, höchstens 4), weil Sonderregel statt Wahrscheinlichkeit (Vorgabe Nutzer 2027-01-01).
     * WHY Formsperre ([Scoring.shapeBlock]) für Vorschläge nur, wenn das Original nicht korrigiert: Zahlen, Adressen, Abkürzungen korrigiert
     *     das Original nach seiner Vorprüfung nie; ohne Sperre würde z.B. "x12" auf einen Vorschlag gebogen.  Zu kurze Wörter ("is") bleiben erlaubt.
     */
    fun direct(input: DecisionInput, config: CoreConfig): Direct {
        val shape: OwnCandidateBlock = shapeBlock(input.typed, config)
        val originalsAllowed: Boolean = input.originalCorrection != null || shape == OwnCandidateBlock.NONE || shape == OwnCandidateBlock.TOO_SHORT
        val originals: List<CandidateWord> = if (!originalsAllowed) emptyList() else
            (listOfNotNull(input.originalCorrection) + input.originalSuggestions)
                .filter { it.isNotBlank() && it != input.typed }
                .distinct()
                .take(config.originalSuggestionsConsidered)
                .mapIndexed { rank, word -> CandidateWord(word, CandidateSource.ORIGINAL, rank) }
        return Direct(shape, originals)
    }

    /**
     * Alle Kandidaten: [direct] (aus [Candidates.direct]), dann die Suchen (Trennung, Tasten-Varianten, Komposita, neue Beugungen) ohne Doppelte.
     */
    fun find(
        input: DecisionInput, data: ScoringData, own: OwnWords, frequencies: FrequencyModel, errors: ErrorModel, config: CoreConfig,
        direct: Direct, keys: Keys,
    ): List<CandidateWord> {
        val shape: OwnCandidateBlock = direct.shape
        val originals: List<CandidateWord> = direct.words.filter { it.source == CandidateSource.ORIGINAL }
        val directWords: Set<String> = direct.words.map { it.word }.toSet()
        val splits: List<CandidateWord> = SplitSearch(input, data, config).pairs(own, frequencies)
            .filter { it !in directWords }
            .map { CandidateWord(it, CandidateSource.OWN, 0) }
        val known: Set<String> = directWords + splits.map { it.word }
        val nearKeys: List<Set<Char>> = if (shape != OwnCandidateBlock.NONE) emptyList() else nearKeys(input, errors, config)
        val variants: List<CandidateWord> = if (shape != OwnCandidateBlock.NONE) emptyList() else
            keyVariants(input, nearKeys)
                .filter { it !in known && it != input.typed }
                // WHY bekannt auch als Kompositum: "Sxhulvorgänger" -> "Schulvorgänger" steht in keinem Wörterbuch
                // WHY Mehrwort-Text ohne Untergrenze: seine Wörter werden ohne sie gewogen ([FrequencyModel.ofCandidate])
                .filter { text -> if (' ' in text) text.split(' ').all { frequencies.isKnown(it) } else keys.variant(text) }
                .map { CandidateWord(it, CandidateSource.OWN, 0) }
        val found: Set<String> = known + variants.map { it.word }
        val compounds: List<CandidateWord> = if (shape != OwnCandidateBlock.NONE) emptyList() else
            compoundForms(input.typed, nearKeys, frequencies)
                .filter { it !in found && it != input.typed }
                .map { CandidateWord(it, CandidateSource.OWN, 0) }
        val foundOrCompound: Set<String> = found + compounds.map { it.word }
        val inflections: List<CandidateWord> = if (shape != OwnCandidateBlock.NONE) emptyList() else
            frequencies.inflectionsNear(input.typed, originals.map { it.word }.filter { ' ' !in it }, keys.inflection)
                .map { Scoring.candidateForm(it, input.typed) }
                .filter { it !in foundOrCompound && it != input.typed }
                .distinct()
                .map { CandidateWord(it, CandidateSource.OWN, 0) }
        val foundSoFar: Set<String> = foundOrCompound + inflections.map { it.word }
        val multiTypo: List<CandidateWord> = if (shape != OwnCandidateBlock.NONE) emptyList() else
            multiTypo(input, data, own, frequencies, errors, config, keys).filter { it !in foundSoFar && it != input.typed }.map { CandidateWord(it, CandidateSource.OWN, 0) }
        return direct.words + splits + variants + compounds + inflections + multiTypo
    }

    /**
     * Wörter der Listen und eigene Wörter mit beliebig vielen Tippfehlern ([TypoSearch]), in jeder Schreibweise ([Scoring.candidateForm]).
     * WHY eigene Wörter auch bei gültigem Getippten: die Häufigkeit entscheidet, nicht "steht im Wörterbuch" (README_MBOARD_MODELL.md).
     * Sprachen der Schranke: die des Satzes, ohne Satzsprache die der Listen ([FrequencyModel.searchBound] rechnet dann mit dem größten Anteil).
     */
    private fun multiTypo(
        input: DecisionInput, data: ScoringData, own: OwnWords, frequencies: FrequencyModel, errors: ErrorModel, config: CoreConfig, keys: Keys,
    ): List<String> {
        val p: ProbabilityConfig = config.probability
        if (p.typoSearchMaxSteps == 0) return emptyList()
        // WHY Wörter vorher gelesen: der Bau läuft womöglich im Hintergrund, [OwnWords.scored] ist unveränderlich
        val ownWords: OwnTypoWords = data.ownTypo.of(own.vocabularyVersion, data.commonWords) { own.scored.map { it.entry.word } }
            .withPoints(own.scored, frequencies.prev?.let { own.followersOf(it) }.orEmpty())
        val languages: Set<String> = data.language.shares.shares.keys.ifEmpty { data.commonWords.keys }
        // WHY × Faktor der Fehlerphase: die Annahme "keine gelernte Quote über typoSearchIndelRate" gilt für die Quote ohne Phase
        val search = TypoSearch(TypoSteps(input.typed, input.touch, errors, minOf(1.0, p.typoSearchIndelRate * errors.phaseFactor)), data.commonWords, ownWords, languages, frequencies::searchBound,
            p.frequencyExponent, p.negligibleShare, p.typoSearchMaxSteps)
        val found: MutableList<String> = ArrayList()
        search.search(keys.reference) { form, source ->
            val texts: List<String> = source.spellingsOf(form).map { Scoring.candidateForm(it, input.typed) }.distinct().filter { it != input.typed }
            found.addAll(texts)
            texts.maxOfOrNull { keys.lower(it) } ?: 0.0
        }
        return found.distinct()
    }

    /**
     * Neue Zusammensetzungen: das Getippte selbst groß ("ordnerauswahl" -> "Ordnerauswahl") und jede mit einem Tippfehler in einem oder zwei
     * Teilen ([CompoundSearch.near]), klein und groß.  WHY beide Schreibweisen: welche gemeint ist, wiegt das Modell (P(Schreibweise | letzter Teil), Umschalttaste vergessen).
     */
    private fun compoundForms(typed: String, nearKeys: List<Set<Char>>, frequencies: FrequencyModel): List<String> {
        val near: List<String> = frequencies.compoundsNear(typed, nearKeys).flatMap { bothCases(it, typed) }
        val capitalized: String = WordForms.upperFirst(typed)
        return (near + listOf(capitalized).filter { frequencies.isKnown(it) }).distinct()
    }

    /** [word] wie getippt und groß; groß Getipptes nur groß ([Scoring.candidateForm]). */
    fun bothCases(word: String, typed: String): List<String> =
        if (WordForms.startsUppercase(typed)) listOf(WordForms.upperFirst(word)) else listOf(word, WordForms.upperFirst(word)).distinct()

    /**
     * Formsperre des Wahrscheinlichkeitsmodells: wie [Scoring.shapeBlock], eine Ziffer zählt aber wie ein Buchstabe, solange das Wort
     * mindestens einen Buchstaben hat.
     * WHY Ziffer wie Buchstabe: eine Ziffer ist eine Taste wie jede andere; ob sie gemeint war, wiegt der Fingerpunkt ("Adr3sse": Tipp am
     *     Rand der 3 -> "Adresse"; "B2B" mitten auf der 2 bleibt, weil die Dichte von "w" dort winzig ist).  Gerät 2026-12-13: "od3r" blieb stehen.
     * WHY nur mit Buchstabe: reine Zahlen sind eine eigene, häufige Klasse, die weder Wörterbuch noch eigene Wörter kennen; ihr Gewicht U
     *     wäre falsch klein.  Andere Zeichen (@, Punkt, Apostroph) bleiben gesperrt wie bisher (Adressen, Abkürzungen).
     */
    fun shapeBlock(typed: String, config: CoreConfig): OwnCandidateBlock {
        val digitsAsLetters: Boolean = typed.any { it.isLetter() } && typed.all { it.isLetterOrDigit() }
        // WHY Ersatz durch 'x': gleiche Länge, die übrigen Sperren gelten unverändert
        val shape: String = if (digitsAsLetters) typed.map { if (it.isDigit()) DIGIT_STAND_IN else it }.joinToString("") else typed
        return Scoring.shapeBlock(shape, config)
    }

    private const val DIGIT_STAND_IN: Char = 'x'

    /**
     * Je Stelle des Getippten die anderen Tasten, die gemeint sein können: Faktor P(getippt | gemeint) mindestens
     * [ProbabilityConfig.keyVariantMinFactor], ohne Fingerpunkt alle Nachbartasten, mit Fingerpunkt die Tasten, zu denen der Punkt nah genug liegt
     * (Dichte-Verhältnis, F7 P5).  Leertaste immer.  Leer ohne Tasten.
     */
    private fun nearKeys(input: DecisionInput, errors: ErrorModel, config: CoreConfig): List<Set<Char>> {
        val touch: TouchInput = input.touch ?: return emptyList()
        val typed: String = input.typed
        val keys: List<Char> = touch.keys.keys.toList() + listOf(FingerOffsets.SPACE).filter { touch.centreOf(it) != null }
        val minFactor: Double = config.probability.keyVariantMinFactor
        return typed.indices.map { index ->
            val hit: Char = typed[index].lowercaseChar()
            val before: Char = if (index > 0) typed[index - 1].lowercaseChar() else Typos.START
            keys.filter { key -> key != hit && (key == FingerOffsets.SPACE || errors.stepFactor(touch, Edit.Replaced(hit, key, before), index) >= minFactor) }.toSet()
        }
    }

    /**
     * Kandidaten aus der Tasten-Wahrscheinlichkeit: an genau einer Stelle eine andere Taste aus [nearKeys] (Buchstabe oder Leertaste)
     * ("dunbist" -> "du bist", n nahe der Leertaste).
     * Gewogen wie jeder Kandidat; die Suche entscheidet nichts.
     * WHY: das Original bietet "Buchstabe statt Leerzeichen" nicht an, die eigene Trennung nur "Leerzeichen fehlt".
     * WHY eine Stelle: zwei Stellen gäben (Wortlänge × Tasten)² Abfragen je Tastendruck; mehrfache Fehler liefern Original und eigene Wörter.
     * WHY Schreibweise der getippten Stelle: groß getippt bleibt groß; nach einem Leerzeichen gibt es den Rest wie getippt und groß
     *     ("beinordnerauswahl" -> "bei Ordnerauswahl"), die Schreibweise wiegt das Modell.
     * WHY Leertaste ohne Mindestfaktor: höchstens eine Variante je Buchstabe, und ein Finger 0,7 Tasten neben der Leertaste (0,0275 %, Gerät
     *     2026-12-21) wiegt gegen ein unbekanntes langes Wort (10⁻¹⁹) trotzdem genug.
     */
    private fun keyVariants(input: DecisionInput, nearKeys: List<Set<Char>>): List<String> {
        val typed: String = input.typed
        return nearKeys.flatMapIndexed { index, keys ->
            keys.flatMap { key ->
                val left: String = typed.substring(0, index)
                val right: String = typed.substring(index + 1)
                if (key == FingerOffsets.SPACE) listOf("$left $right", "$left ${WordForms.upperFirst(right)}")
                else listOf(left + (if (typed[index].isUpperCase()) key.uppercaseChar() else key) + right)
            }
        }.filter { text -> !text.startsWith(' ') && !text.endsWith(' ') }.distinct()
    }

    /**
     * Wörter, nach denen ein Kandidat ein weiteres Wort haben kann ([FrequencyModel.ofCandidate]): alle Anfänge des Getippten (eigene
     * Trennung, Leertaste statt Buchstabe), berichtigte Anfänge [repairedLefts] ([SplitSearch]) und die Wörter vor dem letzten in
     * Mehrwort-Vorschlägen des Originals, nur als Wort davor nutzbare.
     * WHY vorab: die eigenen Paare werden einmal je Entscheidung erhoben ([OwnWords]).
     */
    fun innerPrevs(input: DecisionInput, repairedLefts: List<RepairedLeft>, config: CoreConfig): Set<String> {
        val prefixes: List<String> = (1 until input.typed.length).map { input.typed.substring(0, it) }
        val suggested: List<String> = (listOfNotNull(input.originalCorrection) + input.originalSuggestions)
            .flatMap { it.split(' ').filter { word -> word.isNotEmpty() }.dropLast(1) }
        return (prefixes + repairedLefts.map { it.word } + suggested).mapNotNull { PairStore.usablePrev(it, atSentenceStart = false, config) }.toSet()
    }
}
