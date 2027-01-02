// WHAT: Alle Zahlen und Schalter der Bewertungsschicht an EINER Stelle (Defaults = Startwerte).
// WHY: Double: Rechnung in Double; die Android-Seite wandelt beim Lesen aus den Einstellungen (Float) um.
package io.github.martin27222.mboard.core

data class CoreConfig(
    /** Baustein A (Kürzel) aktiv. */
    val shortcutsEnabled: Boolean = true,
    /** Baustein B: Wörter lernen. */
    val learningEnabled: Boolean = true,
    /** Baustein B: eigene Bewertung (Wahrscheinlichkeitsmodell); aus = das Original entscheidet. */
    val scoringEnabled: Boolean = true,
    /** Bis an eine ältere Autokorrektur zurückgelöscht -> Getipptes kommt zurück (wie beim letzten Wort). */
    val revertOlderEnabled: Boolean = true,
    /** Reichweite dafür in Wörtern: 3 = die Korrektur darf das drittletzte Wort sein.  WHY 15: eigene Einstellung des Entwicklers als Standard (vorher 3). */
    val revertOlderWords: Int = 15,
    /** Am Satzanfang groß korrigieren (ohne Umschalt-Automatik der Tastatur).  Satzanfang: [SentenceStart]. */
    val capitalizeSentenceStart: Boolean = true,
    /** Leertaste statt Buchstabe getroffen: zwei Wörter zu einem verbinden ("irge dwie" -> "irgendwie", [JoinedWords]). */
    val joinWordsEnabled: Boolean = true,
    /** Fehlerquote an die letzten Wörter anpassen ([TypingPhase]).  WHY aus (Vorgabe Nutzer 2027-01-02): Messung ohne Gewinn (±2 Wörter). */
    val phaseEnabled: Boolean = false,
    /** Streuung der Fingerpunkte an die letzten Wörter anpassen ([SpreadPhase]).  WHY aus (Vorgabe Nutzer 2027-01-02): Messung ohne Gewinn (±1 Wort). */
    val spreadPhaseEnabled: Boolean = false,
    /**
     * Entscheidung auch je Tastendruck (für die Vorschlagsleiste); aus = nur am Wortende ([decidesNow]).
     * WHY aus (Vorgabe Nutzer 2027-01-01): Leiste ungenutzt; spart Akku, kein Ruckeln beim Tippen; Korrektur darf nachträglich kommen.
     */
    val decideWhileTyping: Boolean = false,
    /**
     * Wieder aufgenommenes Wort (Cursor zurück ins Wort, z.B. Leerzeichen gelöscht) beim nächsten Übernehmen korrigieren; aus = nie (Original).
     * Ein eben zurückgeholtes Wort bleibt immer, solange es unverändert ist ([Learner.isJustReverted]).  WHY an: Vorgabe Nutzer 2026-12-25.
     */
    val correctResumedWords: Boolean = true,
    /**
     * Wörter am Satzanfang lernen (Zurücknehmen einer Korrektur zählt immer).
     * WHY aus (Vorgabe Nutzer): am Satzanfang ist unklar, ob groß Absicht (Nomen, Name) oder nur Satzanfang ist.
     */
    val learnSentenceStart: Boolean = false,
    /** So viele zuletzt übernommene Wörter verlieren ihren Punkt wieder, wenn sie gelöscht oder geändert werden. */
    val unlearnReachWords: Int = 16,
    /** Wort getippt und stehen gelassen. */
    val pointsTyped: Double = 1.0,
    /** Autokorrektur von Hand zurückgenommen (auch Neu-Tippen, drittes Wort; [consciousEventPoints]). */
    val pointsReverted: Double = 2.0,
    /** Vorschlag in der Leiste angetippt. */
    val pointsPicked: Double = 2.0,
    /** Nach so vielen Tagen ist ein Score halbiert. */
    val halfLifeDays: Double = 90.0,
    /** Ab diesem Score gilt ein eigenes Wort beim Übernehmen als bestätigt: seine Fingerpunkte lernen den Finger-Versatz ([Learner]).
     *  WHY Name nicht geändert: Einstellungs-Schlüssel bliebe sonst ungelesen (Wert des Nutzers verloren). */
    val candidateMinScore: Double = 1.5,
    /** Unter diesem Score wird ein Wort aus der Datenbank gelöscht. */
    val deleteThreshold: Double = 0.1,
    /** Baustein E: Tippfehler-Schritte aus bestätigten Korrekturen lernen ([TypoTable]); das Modell liest daraus die Fehlerquoten ([ErrorModel]). */
    val typosEnabled: Boolean = true,
    /** 1 erlaubter Tippfehler je so vielen Buchstaben ([Similarity.maxDistanceFor]).  WHY 2: eigene Einstellung des Entwicklers als Standard (vorher 3, ohne Beleg). */
    val lettersPerTypo: Int = 2,
    /** Baustein F: Tipp-Ort (Fingerpunkt je Buchstabe, [TouchInput]) als Glockenkurve in die Vertipp-Wahrscheinlichkeit einrechnen ([ErrorModel]). */
    val touchEnabled: Boolean = true,
    /**
     * Baustein G: gelernten Finger-Versatz ([FingerOffsets]) vom Fingerpunkt abziehen, bevor Tastatur und Tipp-Ort ihn sehen.
     * Gelernt wird auch, wenn aus (WHY: Vergleich an/aus ohne Datenverlust).
     */
    val fingerOffsetEnabled: Boolean = true,
    /**
     * K in w = n ÷ (n + K × Streuungsverhältnis): nach so vielen Tipps wird der Mittelwert einer Stufe zur Hälfte genutzt.
     * WHY 30: Yin et al. 2013 (Google) fanden ein persönliches Modell je Taste erst ab ca. 55 Tipps besser; Teil-Nutzung erlaubt früher.
     */
    val fingerHalfTaps: Double = 30.0,
    /** Höchstens so viele Tasten wird ein Fingerpunkt verschoben.  WHY: Sicherheitsnetz gegen falsch gelernte Daten. */
    val fingerMaxShift: Double = 0.5,
    /** Stufe 2: Tasten davor, deren Mitte höchstens so weit (in Tasten) von der echten Taste davor liegt.  WHY 1,2: schräge Nachbarn liegen 1,12 entfernt. */
    val fingerNeighbourRadius: Double = 1.2,
    /** Darüber verblassen die alten Tipps einer Taste anteilig.  WHY: neue Haltung oder Hülle wird gelernt. */
    val fingerMaxTapsPerKey: Double = 2000.0,
    /**
     * Baustein H: Tastenwahl nach Wahrscheinlichkeit ([KeyChoice]) statt nach dem Tasten-Rechteck des Originals (Vorgabe Nutzer).
     * Wählbar: Buchstaben, Leertaste, Punkt; Ziffern und andere Satzzeichen bleiben beim Rechteck.
     */
    val keyChoiceEnabled: Boolean = true,
    /**
     * Kern je Taste: Fingerpunkt höchstens so weit (in Tasten, je Achse) von der Mitte der getroffenen Taste → sie gilt immer.
     * WHY 0,2 (innere 40 %): Vorgabe Nutzer "sinnvoll, nicht zu groß"; außerhalb soll die Wahrscheinlichkeit entscheiden.  Startwert ohne Beleg.
     */
    val keyChoiceCore: Double = 0.2,
    /** Anteil Gleichverteilung in P(Buchstabe) ([KeyPrior]).  WHY 0,5: Vorgabe Nutzer "auf halbem Weg zur Gleichverteilung". */
    val keyChoicePriorUniform: Double = 0.5,
    /** Glättung der Häufigkeit nach dem Buchstaben davor, in Buchstaben ([KeyPrior]).  Startwert ohne Beleg. */
    val keyChoicePriorSmoothing: Double = 10.0,
    /** Baustein C: Sprache des Satzes schätzen ([LanguageHmm]); P(Sprache) geht in die Häufigkeit der Kandidaten ein ([ProbabilityModel]). */
    val languageEnabled: Boolean = true,
    /**
     * Startwert b der Bleibe-Quote ([LanguageHmm.model]): nächstes Wort ohne neues Würfeln in derselben Sprache; danach je Sprache gelernt.
     * WHY 0,95: Vorgabe Nutzer 2026-12-15, ohne Messung.
     */
    val languageStay: Double = 0.95,
    /** Vorab-Gewicht von b und der Würfel-Verteilung π in Wörtern: so viele Wörter zählt der Startwert.  WHY 10: wie K = 1 ÷ (1 − 0,9); ohne Messung. */
    val languagePriorWords: Double = 10.0,
    /**
     * P(Wort | Sprache), wenn das Wort im Wörterbuch dieser Sprache fehlt (und Untergrenze für seltene Einträge), [DictionaryShares.likelihood].
     * WHY 10⁻⁸: Größenordnung eines neuen Worts, ν × P(Buchstabenfolge) ≈ 1 % × 10⁻⁶.  **Annahme**, ohne Beleg.
     */
    val languageAbsentShare: Double = 1e-8,
    /** Baustein D: Wortpaare lernen; sie gehen als P(Wort | Wort davor) in die Häufigkeit ein ([FrequencyModel]). */
    val pairsEnabled: Boolean = true,
    /** Obergrenze gespeicherter Wortpaare; beim Start werden die schwächsten darüber gelöscht. Startwert ohne Beleg. */
    val maxPairs: Int = 20_000,
    /**
     * So viele Vorschläge des Originals werden mitbewertet ([Candidates.find]); 1 = nur sein Korrekturziel.
     * WHY 18: so viele liefert das Original (Vorgabe Nutzer 2027-01-01: „18 lassen, aber einstellbar“).
     * WHY Obergrenze: je Vorschlag eine Wörterbuch-Abfrage je Sprache, bei jedem Tastendruck.
     */
    val originalSuggestionsConsidered: Int = 18,
    /** Entscheidungs-Protokoll der letzten Wörter führen.  WHY aus: speichert Getipptes im Arbeitsspeicher (nur zum Debuggen). */
    val decisionLogEnabled: Boolean = false,
    /**
     * So viele letzte Wörter behält das Protokoll (Vorgabe Nutzer: 50, höchstens 500).
     * WHY 50: ein Fehler soll noch im Protokoll stehen, wenn er erst nach weiterem Tippen gemeldet wird.
     */
    val decisionLogWords: Int = 50,
    /** Werte des Modells (README_MBOARD_MODELL_STARTWERTE.md). */
    val probability: ProbabilityConfig = ProbabilityConfig(),
) {
    /**
     * Eigene Punkte je bewusstem Ereignis.  Bayes ([ConsciousMode.BAYES]): eine Beobachtung = [pointsTyped]; sonst [pointsReverted].
     * WHY eine Stelle: Lernen und Entscheidung lesen denselben Wert.
     */
    val consciousEventPoints: Double
        get() = if (probability.consciousMode == ConsciousMode.BAYES) pointsTyped else pointsReverted

    /**
     * Rechnet eine Anfrage die Entscheidung?  [atWordEnd]: gestellt beim Übernehmen des Worts, sonst je Tastendruck (Leiste).
     * false: [Decision.KeepTyped] ohne Rechnung und ohne Protokoll; die Leiste zeigt die Vorschläge des Originals ohne Autokorrektur.
     */
    fun decidesNow(atWordEnd: Boolean): Boolean = atWordEnd || decideWhileTyping

    init {
        require(halfLifeDays > 0.0) { "halfLifeDays must be > 0, was $halfLifeDays" }
        require(revertOlderWords in 1..RevertTrail.LIMIT) { "revertOlderWords must be in 1..${RevertTrail.LIMIT}, was $revertOlderWords" }
        require(unlearnReachWords in 1..MAX_UNLEARN_REACH_WORDS) { "unlearnReachWords must be in 1..$MAX_UNLEARN_REACH_WORDS, was $unlearnReachWords" }
        require(lettersPerTypo in MIN_LETTERS_PER_TYPO..MAX_LETTERS_PER_TYPO) {
            "lettersPerTypo must be in $MIN_LETTERS_PER_TYPO..$MAX_LETTERS_PER_TYPO, was $lettersPerTypo"
        }
        require(fingerHalfTaps in 0.0..MAX_FINGER_HALF_TAPS) { "fingerHalfTaps must be in 0..$MAX_FINGER_HALF_TAPS, was $fingerHalfTaps" }
        require(fingerMaxShift in 0.0..MAX_FINGER_SHIFT) { "fingerMaxShift must be in 0..$MAX_FINGER_SHIFT, was $fingerMaxShift" }
        require(fingerNeighbourRadius in 0.0..MAX_FINGER_RADIUS) { "fingerNeighbourRadius must be in 0..$MAX_FINGER_RADIUS, was $fingerNeighbourRadius" }
        require(fingerMaxTapsPerKey >= MIN_FINGER_TAPS_PER_KEY) { "fingerMaxTapsPerKey must be >= $MIN_FINGER_TAPS_PER_KEY, was $fingerMaxTapsPerKey" }
        require(keyChoiceCore in 0.0..MAX_KEY_CHOICE_CORE) { "keyChoiceCore must be in 0..$MAX_KEY_CHOICE_CORE, was $keyChoiceCore" }
        require(keyChoicePriorUniform in 0.0..1.0) { "keyChoicePriorUniform must be in 0..1, was $keyChoicePriorUniform" }
        require(keyChoicePriorSmoothing >= 0.0) { "keyChoicePriorSmoothing must be >= 0, was $keyChoicePriorSmoothing" }
        require(languageStay > 0.0 && languageStay < 1.0) { "languageStay must be in (0,1), was $languageStay" }
        require(languagePriorWords > 0.0) { "languagePriorWords must be > 0, was $languagePriorWords" }
        require(languageAbsentShare > 0.0 && languageAbsentShare < 1.0) { "languageAbsentShare must be in (0,1), was $languageAbsentShare" }
        require(maxPairs >= 0) { "maxPairs must be >= 0, was $maxPairs" }
        require(originalSuggestionsConsidered in 1..MAX_ORIGINAL_SUGGESTIONS) {
            "originalSuggestionsConsidered must be in 1..$MAX_ORIGINAL_SUGGESTIONS, was $originalSuggestionsConsidered"
        }
        require(decisionLogWords in 1..MAX_DECISION_LOG_WORDS) { "decisionLogWords must be in 1..$MAX_DECISION_LOG_WORDS, was $decisionLogWords" }
    }

    companion object {
        /** Obergrenze für [unlearnReachWords].  WHY: Merkliste liegt im Arbeitsspeicher, gelöschter Text wird nur so weit zerlegt. */
        const val MAX_UNLEARN_REACH_WORDS: Int = 100

        /** Grenzen für [lettersPerTypo].  WHY ab 2: bei 1 wäre jedes Wort gleicher Länge ein Kandidat. */
        const val MIN_LETTERS_PER_TYPO: Int = 2
        const val MAX_LETTERS_PER_TYPO: Int = 10

        /** Grenzen für den Finger-Versatz.  WHY 1 Taste: weiter verschoben läge der Punkt auf einer anderen Taste. */
        const val MAX_FINGER_HALF_TAPS: Double = 1000.0
        const val MAX_FINGER_SHIFT: Double = 1.0
        const val MAX_FINGER_RADIUS: Double = 3.0
        const val MIN_FINGER_TAPS_PER_KEY: Double = 50.0

        /** Obergrenze für [keyChoiceCore].  WHY 0,5: dann gilt die ganze Taste (Tastenwahl praktisch aus). */
        const val MAX_KEY_CHOICE_CORE: Double = 0.5

        /**
         * Obergrenze für [originalSuggestionsConsidered]: so viele liefert das Original (`MAX_RESULTS` in `jni/src/defines.h`, `SuggestedWords.MAX_SUGGESTIONS`).
         * Verworfen: C++ auf bis 50 einstellbar, weil 50 statt 18 in der realistischen Messung +2 von 5.696 brachte, Rechenzeit +15 % (2027-01-01).
         */
        const val MAX_ORIGINAL_SUGGESTIONS: Int = 18

        /** Obergrenze für [originalSuggestionsConsidered] bis 2027-01-01. */
        private const val FORMER_MAX_ORIGINAL_SUGGESTIONS: Int = 20

        /**
         * Gespeicherter Wert von [originalSuggestionsConsidered]: 19 und 20 (alte Obergrenze) → [MAX_ORIGINAL_SUGGESTIONS].
         * WHY: beide hießen schon „alle“ (das Original liefert 18); ohne Umrechnung wiese die Prüfung alle Einstellungen zurück.
         */
        fun storedOriginalSuggestions(stored: Int): Int =
            if (stored in MAX_ORIGINAL_SUGGESTIONS + 1..FORMER_MAX_ORIGINAL_SUGGESTIONS) MAX_ORIGINAL_SUGGESTIONS else stored

        /** Obergrenze für [decisionLogWords].  WHY: das Protokoll liegt im Arbeitsspeicher der Tastatur. */
        const val MAX_DECISION_LOG_WORDS: Int = 500
    }
}

