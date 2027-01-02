// WHAT: Zahlen des Wahrscheinlichkeitsmodells und Umrechnung der Wörterbuch-Häufigkeitswerte (README_MBOARD_MODELL_STARTWERTE.md).
// WHY: eigene Datei neben CoreConfig: eigener Satz Startwerte des Modells; CoreConfig bleibt die eine Stelle für alle Defaults.
package io.github.martin27222.mboard.core

import kotlin.math.pow

/** Bewusste Ereignisse (Zurücknehmen, Neu-Tippen, drittes Wort): fester Faktor B oder als Beobachtung nach Bayes (F7 P3).  Gespeichert als Name. */
enum class ConsciousMode { FIXED, BAYES }

/** Art der Umrechnung f -> Anteil ([DictScale]); gespeichert als Name (Einstellungen). */
enum class DictScaleKind { LOG, RANK }

/**
 * Umrechnung des Häufigkeitswerts f (0..255) eines Hauptwörterbuchs in einen Anteil am Text (0..1).
 * [anchors]: häufige Wörter der Sprache; das stärkste davon im geladenen Wörterbuch legt fest, wo die Skala liegt (Anker-f).
 * WHY Anker statt fester Spitze: die Spitze liegt je Wörterbuch woanders (DE eingebaut "der" f 216, eigenes DE "die" f 254 = Faktor ≈ 15).
 */
sealed interface DictScale {
    val anchors: List<String>

    /** Anteil eines Worts mit [f], wenn das stärkste Ankerwort [anchorF] hat; höchstens 1. */
    fun share(f: Int, anchorF: Int): Double

    val kind: DictScaleKind

    /**
     * f logarithmisch (DE, EN, ES): Anteil = [anchorShare] × [step]^(f − Anker-f).
     * WHY step 1,07: Steigung von ln(Rang) über f in den Wörterbüchern DE (1,073), EN-US und ES (1,07–1,08), eigenes DE (1,06–1,07).
     */
    data class Log(override val anchors: List<String>, val anchorShare: Double, val step: Double) : DictScale {
        init {
            require(anchorShare > 0.0 && anchorShare <= 1.0) { "anchorShare must be in (0,1], was $anchorShare" }
            require(step > 1.0) { "step must be > 1, was $step" }
        }

        override val kind: DictScaleKind get() = DictScaleKind.LOG

        override fun share(f: Int, anchorF: Int): Double = minOf(1.0, anchorShare * step.pow(f - anchorF))
    }

    /**
     * f linear im Rang (HU: 160 Wörter gleichauf bei 254, darunter Rang ≈ 80 + 256 × (254 − f)).
     * Rang = [anchorRank] + [ranksPerStep] × (Anker-f − f), mindestens 1; Anteil nach Zipf = 1 ÷ ([zipfSum] × Rang).
     * WHY nicht [Log]: mit Log-Skala bekäme "döntést" (f 246) 2,7 % statt ≈ 0,004 %; ungarische Vorschläge schlügen jedes Wort der Satzsprache.
     */
    data class Rank(override val anchors: List<String>, val anchorRank: Double, val ranksPerStep: Double, val zipfSum: Double) : DictScale {
        init {
            require(anchorRank >= 1.0) { "anchorRank must be >= 1, was $anchorRank" }
            require(ranksPerStep > 0.0) { "ranksPerStep must be > 0, was $ranksPerStep" }
            require(zipfSum >= 1.0) { "zipfSum must be >= 1, was $zipfSum" }
        }

        override val kind: DictScaleKind get() = DictScaleKind.RANK

        override fun share(f: Int, anchorF: Int): Double =
            minOf(1.0, 1.0 / (zipfSum * maxOf(1.0, anchorRank + ranksPerStep * (anchorF - f))))
    }

    companion object {
        /** Anker-f, wenn kein Ankerwort im Wörterbuch steht: oberstes Ende der Skala (Bauskripte von HeliBoard und MBoard: 15..254). */
        const val TOP_F: Int = 254

        /**
         * Rang-Skala, gemessen am eingebauten HU-Wörterbuch; auch Vorlage, wenn eine andere Sprache auf Rang umgestellt wird.
         * WHY 80: mittlerer Rang der 160 gleichauf liegenden Wörter; zipfSum 12 ≈ ln(65.000 Wörter) + 0,58 -> Summe ≈ 1
         */
        private val RANK_TEMPLATE: Rank = Rank(emptyList(), anchorRank = 80.0, ranksPerStep = 256.0, zipfSum = 12.0)

        /** Sprachen ohne Datei `language_<sprache>.tsv` ([LanguageDefaults]): Log-Skala wie DE, Anker = [TOP_F].  **Annahme**: Wörterbuch nach HeliBoard-Bauskript (Log-Skala). */
        val FALLBACK: Log = Log(emptyList(), anchorShare = 0.03, step = 1.07)

        /** Startwert einer Sprache aus [scales] (geladene Sprachdateien), sonst [FALLBACK]. */
        fun defaultOf(language: String, scales: Map<String, DictScale>): DictScale = scales[language] ?: FALLBACK

        /**
         * Startwerte einer Skala der Art [kind] (Einstellungen): [default] (Startwert der Sprache) bei gleicher Art, sonst Vorlage mit
         * seinen Ankerwörtern.  WHY Anker behalten: sie hängen an der Sprache, nicht an der Art der Umrechnung.
         */
        fun templateOf(default: DictScale, kind: DictScaleKind): DictScale {
            if (default.kind == kind) return default
            return when (kind) {
                DictScaleKind.LOG -> FALLBACK.copy(anchors = default.anchors)
                DictScaleKind.RANK -> RANK_TEMPLATE.copy(anchors = default.anchors)
            }
        }
    }
}

/**
 * Startwerte: README_MBOARD_MODELL_STARTWERTE.md (geprüft im Nachbau, nicht im Alltag).
 * Quoten = Wahrscheinlichkeit je gemeintem Buchstaben; Gewichte relativ zu "genau so gemeint" = 1.
 */
data class ProbabilityConfig(
    /** α: Gewicht des ganzen Wörterbuchs in getippten Wörtern.  WHY 10.000: Nachbau 10.000 bis 30.000 gleich, darunter schlechter. */
    val alpha: Double = 10_000.0,
    /**
     * ν: Anteil neuer Wörter (in keinem Wörterbuch, nicht eigen, kein Kompositum) an allem Getippten; Gewicht eines neuen Worts
     *     = ν × P(Buchstabenfolge) ([LetterModel.probability]).  WHY 1 %: Nachbau 2026-12-13 (74 Fälle) 1 % bis 3 % am besten (61–62),
     *     0,3 % und darunter schlechter (58–59); Größenordnung üblicher Anteile unbekannter Wörter (unverifiziert für eigene Texte).
     */
    val newWordShare: Double = 0.01,
    /** ν je Sprache aus den Sprachdateien ([LanguageDefaults.newWordShare]); fehlt eine Sprache, gilt [newWordShare] ([newWordShareOf]). */
    val newWordShares: Map<String, Double> = emptyMap(),
    /**
     * ν fest ([newWordShareOf]) oder je Sprache gelernt: (neue Wörter + K × ν) ÷ (alle Wörter + K), K = [newWordPriorWords]
     *     ([LearnedRate]).  WHY ohne Untergrenze (Vorgabe Nutzer 2026-12-24, bis dahin nie unter dem Startwert): ν soll dem
     *     eigenen Tippen in beide Richtungen folgen.  Wegkorrigierte neue Wörter zählen erst nach dem Zurücknehmen; gegen die Schleife nach unten
     *     hält der Startwert (bei 15.000 Punkten ohne ein neues Wort noch ν ÷ 16).
     *     WHY Start gelernt: Vorgabe Nutzer 2026-12-14 ("ν lernen"), umschaltbar.
     */
    val newWordMode: RateMode = RateMode.LEARNED,
    /**
     * K von ν: der Startwert zählt wie so viele getippte Wörter der Sprache.  WHY 1.000 (Entscheidung Nutzer 2026-12-24): neue Wörter sind selten,
     *     mit 100 (bis dahin [priorErrors] ÷ ν) verdoppelten 2 neue unter 100 Wörtern ν schon.
     */
    val newWordPriorWords: Double = 1_000.0,
    /**
     * Suchgrenze der Tasten-Kandidaten: eine andere Taste wird probiert, wenn ihr Faktor P(getippt | gemeint) mindestens so groß ist.
     * WHY 0,05 %: ohne Fingerpunkt jede Nachbartaste (0,17 %); mit Fingerpunkt (Dichte-Verhältnis, F7 P5) bei Punkt in der Tastenmitte die
     *     waagerechten Nachbarn (Abstand 1, Streuung 0,3: ≈ 0,39 %), schräge (Abstand ≈ 1,2: ≈ 0,03 %) erst mit Punkt Richtung Nachbar.
     *     WHY fest statt abgeleitet: abgeleitet fiel die Grenze bei Untergrenze 0 auf 0, dann würden alle Tasten probiert (Rechenzeit).
     *     Reine Suchgrenze, entscheidet nicht.
     */
    val keyVariantMinFactor: Double = 0.0005,
    /** K des Buchstaben-Modells: Gewicht der kürzeren Stufe (Buchstaben davor) und der Modell-Längen bei der Länge neuer Wörter ([LetterModel]).  Ohne Beleg. */
    val letterPrior: Double = 5.0,
    /**
     * λ des Buchstaben-Modells: flacher Anteil je Zeichen (jedes Zeichen gleich wahrscheinlich).  WHY 5 %: Nachbau 1 % bis 30 % gleich
     *     (61 von 74); 5 % kostet ein gewohntes Wort mit 7 Zeichen × 0,7 ("schule" 6 → 4,6 × 10⁻⁶),
     *     hebt ungewohnte Stellen ("thx" 4,5 × 10⁻¹⁰ → 2,4 × 10⁻⁶, "xinner" 2 × 10⁻¹⁴ → 2 × 10⁻⁸; Nachbau-Wortschatz 4.300 Wörter).
     */
    val letterFlatShare: Double = 0.05,
    /**
     * Kompositum aus höchstens so vielen Teilen (1 = aus, 2 oder 3; Vorgabe Nutzer: wählbar).  WHY Start 2: je weiterer Teil wachsen die
     *     Zerlegungen quadratisch (Rechenzeit); 3 Teile ("Schulvorgangsleiter") seltener.
     */
    val compoundMaxParts: Int = 2,
    /**
     * β: wie stark der eigene Wortschatz die Kompositum-Teile hebt ([OwnParts]); 0 = nur die Tabelle, 1 = volles Verhältnis eigen ÷ Wörterbuch.
     * WHY ½: Messung 2026-12-24 (README_MBOARD_MODELL_KOMPOSITUM.md); ein einmal getipptes seltenes Wort (auch ein gelernter
     *     Tippfehler) soll als Teil nicht wie ein häufiger zählen.
     */
    val compoundOwnExponent: Double = 0.5,
    /**
     * ε: Schätzungen einer Sprache (neue Beugung, neues Kompositum) entfallen, wenn ihre obere Schranke höchstens ε × den Rest des Worts
     *     bringt ([FrequencyModel]); das Gewicht ändert sich dadurch um höchstens ε je Sprache.  0 = immer alle Sprachen.
     * WHY: im deutschen Satz (HU 0,01 %) waren 86 % der Wörterbuch-Abfragen je Tastendruck Schätzungen für Ungarisch, jede mit Beitrag
     *     unter 10⁻⁹ des Gewichts (Messung 2026-12-24, README_MBOARD_RECHENZEIT.md).  WHY 10⁻³ (Vorgabe Nutzer 2026-12-24): unter jeder
     *     Entscheidungs-Grenze (X ≥ 1, Protokoll zeigt 3 Stellen); gegenüber 10⁻⁴ 28 % weniger C++-Aufrufe je Tastendruck, `messung_woerter`
     *     DE + HU (40.598 Fälle) bei 10⁻³ und 10⁻² unverändert.  WHY nicht 10⁻²: die Grenze gilt je weggelassenem Teil; bei vielen Teilen
     *     wüchse die Summe ohne sichere Grenze (bei 10⁻² bis zur Größe des Bezugs).
     */
    val negligibleShare: Double = 1e-3,
    /** X: ein Kandidat korrigiert, wenn er mindestens so viel mal mehr wiegt als das Getippte.  WHY > 1: falsche Korrektur stört mehr als fehlende. */
    val correctionRatio: Double = 2.0,
    /** B: bewusste Punkte (Zurücknehmen, Neu-Tippen) des Getippten zählen so viel mal (E2).  WHY 25 statt 50: Vorgabe Nutzer 2026-12-14. */
    val consciousFactor: Double = 25.0,
    /**
     * Fest: bewusste Punkte × [consciousFactor].  Bayes: Ereignis = Beobachtung "so gemeint": [CoreConfig.pointsTyped] eigene Punkte und
     *     −1 im Korrektur-Paar ([Learner]), ohne Faktor.  WHY Start Bayes (Vorgabe Nutzer 2026-12-15): bei fest hob eine spätere Korrektur
     *     von Hand ein einmal zurückgenommenes Wort nicht mehr auf ("Ausser" blieb nach 6 Korrekturen zu "Außer").  Folge: "Xinner" kann nach
     *     einmal Zurücknehmen weiter korrigiert werden, wenn ein Kandidat viel häufiger ist.  Vorgabe Nutzer 2026-12-14: wählbar.
     */
    val consciousMode: ConsciousMode = ConsciousMode.BAYES,
    /**
     * F₀: der 2. und jeder weitere Tippfehler im Wort ist so viel mal wahrscheinlicher (Tippfehler kommen gehäuft, E9).  Startwert; gelernt
     *     aus korrigierten Wörtern ([ErrorModel], F7 P4).  WHY 3: Nachbau 3 bis 10 gleich, 1 und 2 schlechter.
     */
    val followUpFactor: Double = 3.0,
    /** λ: Hochzahl auf der Häufigkeit (Reserve-Regler, E9). */
    val frequencyExponent: Double = 1.0,
    /** Buchstabe statt Nachbartaste (1 % verteilt auf ca. 6 Nachbarn). */
    val substituteNear: Double = 0.0017,
    /** Buchstabe statt ferner Taste.  Wert des Nachbaus (10-fach höher: "thx" -> "the"). */
    val substituteFar: Double = 0.0002,
    /** Tasten, deren Mitten höchstens so weit auseinander liegen (in Tasten), gelten als Nachbarn.  WHY 1,2: schräge Nachbarn (Nachbau). */
    val neighbourRadius: Double = 1.2,
    /** Buchstabe fehlt.  WHY 1 : 130: Schätzung Nutzer 2026-12-14 (vorher 0,67 %), ohne Messung. */
    val omitted: Double = 0.0077,
    /** Buchstabe zu viel, je gemeintem Buchstaben, alle Buchstaben zusammen.  WHY 1 : 500: Schätzung Nutzer 2026-12-14 (vorher 0,13 %), ohne Messung. */
    val extra: Double = 0.002,
    /**
     * Welcher Buchstabe zu viel ist: Anteil Doppeltipp (gleich dem Buchstaben davor oder danach); Anteil [extraNeighbourShare] verteilt auf die
     *     Nachbartasten beider Buchstaben; der Rest gleich verteilt auf alle Buchstaben.
     * WHY aufgeteilt: [extra] ist die Quote für irgendeinen Buchstaben; bis 2026-12-22 bekam sie jeder einzelne ganz, die Summe war rund
     *     30-mal zu groß ("dasso" -> "dass" statt "das so").  Werte: **Annahme**, ohne Messung; je Buchstabe lernbar ([ErrorModel]).
     */
    val extraRepeatedShare: Double = 0.5,
    val extraNeighbourShare: Double = 0.3,
    /**
     * Umschalttaste mitten im Wort zu viel ("derHund" getippt, "derhund" gemeint).
     * WHY wie [extra]: eine Taste zu viel.  Bis 2026-12-22 galt [caseChanged] (vergessen, 8 %); ein Großbuchstabe mitten im Wort zählte dadurch
     *     kaum als Hinweis auf ein fehlendes Leerzeichen.  **Annahme**, ohne Messung.
     */
    val strayShift: Double = 0.002,
    /** Nachbarn vertauscht. */
    val swapped: Double = 0.002,
    /**
     * Leerzeichen fehlt (je Lücke eines Mehrwort-Vorschlags), Startwert der gelernten Quote ([ErrorModel], F7 P6).  WHY 1 : 500: Schätzung Nutzer 2026-12-14.  Die Senkung auf 0,05 %
     *     (2026-12-13) sollte falsche Trennungen verhindern; deren Ursache war vermutlich die nicht geladene Kompositum-Tabelle.
     */
    val spaceMissing: Double = 0.002,
    /**
     * Zusatzzeichen vergessen ("u" statt "ü", "s" statt "ß"), Startwert der gelernten Quote ([ErrorModel]).  WHY 5 %: Größenordnung der
     *     gemessenen Werte (Gerät 2026-12-21: ü 5,2 %, ä 2,6 %, ö 1,0 %, noch mit trägem Lernen).  **Annahme**.
     */
    val accentForgotten: Double = 0.05,
    /**
     * Startwert derselben Quote für Akut und Doppelakut ("a" statt "á", "o" statt "ő", [Accents.HARD_MARKS]).
     * WHY 10 % (Vorgabe Nutzer 2026-12-27): umständlicher zu tippen, werden öfter weggelassen; 15 % brachte in der HU-Messung (frisch) −16 fest, −13 echte Sätze.  **Annahme**.
     */
    val accentForgottenHard: Double = 0.10,
    /**
     * Vorab-Gewicht dieser Quote in gemeinten Zusatzbuchstaben.  WHY 20 statt 1 ÷ Startquote der Nachbartaste (588): Menschen unterscheiden
     *     sich hier stark, die eigene Zählung soll nach wenigen Dutzend Buchstaben gelten (10 von 100 vergessen -> 9,9 % statt 1,6 %).
     */
    val accentPriorLetters: Double = 20.0,
    /**
     * Vorab-Gewicht der Stufe "Sprache über alle Akzentarten" (Faktor der Sprache, [ErrorModel]) in gemeinten Zusatzbuchstaben.
     * WHY 100 (Vorgabe Nutzer 2026-12-27: andere Akzentarten mit viel weniger Gewicht): ö 50 von 100 vergessen hebt á ohne Daten von 10 %
     *     auf 55 % statt 85 %, ö 10 von 50 auf 20 % statt 31 %.  **Annahme**, ohne Messung.
     */
    val accentPriorLanguage: Double = 100.0,
    /**
     * Umschalttaste vergessen ("leben" für "Leben"), Startwert der gelernten Quote ([ErrorModel]); fest für andere Abweichungen in Groß/klein.
     * WHY 0,08: Mittelwert zwischen 0,2 ("leben" blieb, "weiterschauen" nicht) und 0,02 (beide bleiben), Vorgabe Nutzer 2026-12-04.
     *     Variante muss bei X = 2 mindestens 25-mal so häufig sein.
     */
    val caseChanged: Double = 0.08,
    /**
     * Fehler, die die Startquote vorab zählt: K = [priorErrors] ÷ Startquote gemeinte Fälle, bis die eigene Quote zur Hälfte zählt.
     * WHY K aus der Startquote statt fest: die Unsicherheit einer Quote wächst mit ihrer Seltenheit; mit 1 Fehler vorab ist die Startquote
     *     etwa so unsicher wie die angenommene Streuung zwischen Menschen (Faktor ≈ 2).  **Annahme**, ohne Messung (Vorgabe Nutzer 2026-12-14).
     *     Verworfen: K = 500 für alle Quoten (häufige Fehler lernten zu träge, Wortebene zu sprunghaft).
     */
    val priorErrors: Double = 1.0,
    /**
     * Vorab-Gewicht der Quoten je Wort (Umschalttaste vergessen, Leerzeichen fehlt) in Gelegenheiten: der Startwert zählt wie so viele beobachtete Wörter.
     * WHY 100 statt 1 ÷ Startquote (Gegenprüfung F7, Befund 6; Entscheidung Nutzer 2026-12-15): mit K = 12,5 sprang Groß/klein nach 3 Korrekturen
     *     auf 10 Wörter von 0,08 auf 0,16, und stehen gelassene Autokorrekturen heben die Quote selbst (Schleife).
     */
    val wordRatePriorWords: Double = 100.0,
    /**
     * Wie [priorErrors], für Korrektur-Paare (ein Wortpaar "getippt -> gemeint").
     * WHY kleiner: einzelne Verwechslungen ("dass"/"das", "is"/"ist") streuen zwischen Menschen viel stärker als Buchstaben-Quoten; mit 1
     *     brauchte "is" -> "ist" rund 13 Korrekturen.  0,1: "dass" -> "das" (1,87 Punkte, "das" 314-mal) × 3,6 statt × 14 → "dass" bleibt;
     *     "is" -> "ist" nach 2 Korrekturen.  **Annahme**, ohne Messung.
     */
    val pairPriorErrors: Double = 0.1,
    /**
     * Untergrenze einer gelernten Fehlerquote als Anteil ihrer Startquote (1 = nie unter die Startquote; 0 = ohne Untergrenze).
     * WHY: der Zähler "Fehler" sieht nur Fehler, die korrigiert wurden (Autokorrektur, Korrektur von Hand), der Nenner jeden Buchstaben.
     *     Eine nach unten gelernte Quote ist daher kein Beleg; korrigiert die Tastatur nicht, sinkt sie weiter (selbstverstärkend:
     *     "zu viel" fiel auf dem Gerät auf ≈ 0,001 % statt 0,13 %, "hoffdentlcih" und "funtjionieren" blieben, 2026-12-04).
     */
    val learnedRateFloor: Double = 1.0,
    /** Breite der Glockenkurve (Streuung in Tasten), solange keine Tipps gemessen sind.  WHY 0,3: Nachbau 0,3 bis 0,35 am besten. */
    val defaultSpread: Double = 0.3,
    /**
     * K: Vorab-Gewicht der Häufigkeit ohne Wort davor, in Beobachtungen ("Mit Wort davor").
     * WHY 20: MacKay und Peto (1995) maßen für ein ähnliches Modell 1,4 bis 60; mit 20 kippen die Gerätefälle vom 2026-12-21 richtig ("musste").
     */
    val pairPrior: Double = 20.0,
    /**
     * D: Abschlag je beobachtetem Paar (Pitman-Yor / Kneser-Ney), in Punkten.
     * WHY: ein einmal gesehenes Paar ist meist Zufall.  0,75: üblicher Wert bei Kneser-Ney (Jurafsky und Martin, Speech and Language Processing).
     *     Aus eigenen Daten schätzbar: n1 ÷ (n1 + 2 × n2), n1/n2 = Zahl der 1-mal/2-mal gesehenen Paare; braucht ganze Zählungen (Punkte verblassen).
     */
    val pairDiscount: Double = 0.75,
    /** Wortfamilie (gleicher Anfang, Endung höchstens [familyMaxEnding] Buchstaben anders); Anteil der Form aus dem Wörterbuch (F7 P2). */
    /** Höchstens so viele Buchstaben am Ende dürfen sich je Wort unterscheiden, damit zwei Wörter als verwandt gelten. */
    val familyMaxEnding: Int = 2,
    /** Gemeinsamer Anfang mindestens so lang.  WHY 4: kurze Wörter ("die", "dies") sind keine Beugungsformen voneinander. */
    val familyMinStem: Int = 4,
    /**
     * Eigene Wort-Trennung: beide Teile mindestens so viele Buchstaben ("mussnich" -> "muss nicht").
     * WHY 2: einbuchstabige Teile ("a", "I") gäben zu viele zufällige Trennungen.
     */
    val splitMinPart: Int = 2,
    /**
     * Eigene Wort-Trennung: höchstens so viele Tippfehler in einem der beiden Teile (der andere stimmt), wenn die Wörter noch nie hintereinander getippt wurden.
     * WHY 1: wie bei der Suche nach Zusammensetzungen ([CompoundSearch]); mit 2 bis 4 wurden neue Namen getrennt ("Schwarzenbichler" ->
     *     "Schwarzen sicher", gemessen 2026-12-22) und die Rechenzeit stieg um rund 60 %.
     */
    val splitMaxTypos: Int = 1,
    /**
     * Suche mit mehreren Tippfehlern ([TypoSearch]): höchstens so viele bearbeitete Einträge je Entscheidung; 0 = Suche aus.
     * WHY Grenze: die Schranke ε stoppt die Suche sonst erst, wenn ein Kandidat den Bezug hebt; ohne guten Kandidaten (Name, neues Wort) läuft
     *     sie bis hierher.  Wert: Messung README_MBOARD_RECHENZEIT_SCHRANKEN.md.
     */
    val typoSearchMaxSteps: Int = 20_000,
    /**
     * Obere Schranke der gelernten Quote je Lücken-Schritt (Buchstabe fehlt, zu viel, umschrieben) in der Suche mit mehreren Tippfehlern ([TypoSteps.indel]).
     * WHY 0,05: 6-mal die Startquote "fehlt" (0,77 %), 25-mal "zu viel" (0,2 %); lernt jemand eine höhere, findet die Suche Wörter mit
     *     vielen solchen Schritten etwas später, sie entscheidet aber nichts anders.  **Annahme**, ohne Messung.
     */
    val typoSearchIndelRate: Double = 0.05,
    /** Fehlerphase ([TypingPhase]): Anteil der Basis im Faktor.  Vorgabe Nutzer 2027-01-01: 40 % Basis, 60 % letzte Wörter. */
    val phaseBaseShare: Double = 0.4,
    /** Fehlerphase: Wörter im gleitenden Mittel (α = 2 ÷ (N + 1)).  Vorgabe Nutzer 2027-01-01: letzte 10 Wörter. */
    val phaseWords: Int = 10,
    /** Fehlerphase: Wörter der langen Quote (Basis des Faktors).  WHY 500: rund ein Tag Tippen, gleicht Phasen aus.  **Annahme**, ohne Messung. */
    val phaseBaseWords: Int = 500,
    /** Fehlerphase: Gewicht der Startquote in Wörtern, bis genug eigene vorliegen ([TypingPhase]).  WHY 10: wie die kurze Quote.  **Annahme**, ohne Messung. */
    val phaseStartWeightWords: Int = 10,
    /** Fehlerphase: Vorwissen a in erwarteten Fehlern ([TypingPhase]).  WHY 1: ein einzelner Vertipper hebt das Verhältnis höchstens auf 2 (Gegenprüfung PR 265/266, Fund 2).  **Annahme**, ohne Messung. */
    val phasePriorErrors: Double = 1.0,
    /** Streuungsphase: Vorwissen a in Werten mit z² = 1 ([SpreadPhase]).  WHY 10: ein Wort mit 5 Buchstaben; gleitend liegen rund 55 Werte vor.  **Annahme**. */
    val spreadPriorValues: Double = 10.0,
    /** Fehlerphase: Pause in ms, nach der die Phase verworfen wird.  Vorgabe Nutzer 2027-01-01: 1 Minute. */
    val phaseResetMs: Long = 60_000L,
    /**
     * Zwei Tippfehler, einer je Teil ([CompoundSearch], [SplitSearch]), werden nur gesucht, wenn jeder falsche Teil getippt mindestens so lang ist.
     * WHY: ein kurzer Teil mit Fehler passt auf fast alles ("ges" -> 400 Kandidaten); ohne Mindestlänge 2,3-mal so viele Kandidaten je
     *     Tastendruck.  Gemessen 2026-12-24, README_MBOARD_MODELL_WORT_DAVOR.md.
     */
    val twoTypoMinPart: Int = 5,
    /**
     * Zusammensetzung in der Schreibweise, die ihr letzter Teil im Wörterbuch nicht hat ("ordnerauswahl", nur "Auswahl" im Wörterbuch).
     * WHY 2,5 %: der Wörterbuch-Bau lässt Schreibweisen unter 5 % weg (README_BUILD_DICTS.md), im Mittel fehlt also die Hälfte davon.
     */
    val compoundOtherCase: Double = 0.025,
    /**
     * Umrechnung f -> Anteil je Sprache; fehlende Sprachen: [DictScale.FALLBACK].  Startwerte aus den Sprachdateien ([LanguageDefaults]).
     * WHY leer als Vorgabe: der Kern kennt keine Sprache; welche es gibt, sagen allein die Dateien.
     */
    val dictionaryScales: Map<String, DictScale> = emptyMap(),
) {
    init {
        require(alpha > 0.0) { "alpha must be > 0, was $alpha" }
        require(newWordShare > 0.0 && newWordShare < 1.0) { "newWordShare must be in (0,1), was $newWordShare" }
        require(newWordShares.values.all { it > 0.0 && it < 1.0 }) { "newWordShares must be in (0,1), were $newWordShares" }
        require(keyVariantMinFactor > 0.0 && keyVariantMinFactor < 1.0) { "keyVariantMinFactor must be in (0,1), was $keyVariantMinFactor" }
        require(letterPrior > 0.0) { "letterPrior must be > 0, was $letterPrior" }
        require(letterFlatShare > 0.0 && letterFlatShare < 1.0) { "letterFlatShare must be in (0,1), was $letterFlatShare" }
        require(compoundOwnExponent in 0.0..1.0) { "compoundOwnExponent must be in [0,1], was $compoundOwnExponent" }
        require(negligibleShare in 0.0..1e-3) { "negligibleShare must be in [0,1e-3], was $negligibleShare" }
        require(twoTypoMinPart >= 1) { "twoTypoMinPart must be >= 1, was $twoTypoMinPart" }
        require(compoundMaxParts in 1..3) { "compoundMaxParts must be in 1..3, was $compoundMaxParts" }
        require(compoundOtherCase > 0.0 && compoundOtherCase < 0.5) { "compoundOtherCase must be in (0,0.5), was $compoundOtherCase" }
        require(correctionRatio >= 1.0) { "correctionRatio must be >= 1, was $correctionRatio" }
        require(consciousFactor >= 0.0) { "consciousFactor must be >= 0, was $consciousFactor" }
        require(followUpFactor >= 1.0) { "followUpFactor must be >= 1, was $followUpFactor" }
        require(frequencyExponent > 0.0) { "frequencyExponent must be > 0, was $frequencyExponent" }
        listOf(substituteNear, substituteFar, omitted, extra, swapped, spaceMissing, caseChanged, strayShift, accentForgotten, accentForgottenHard).forEach { rate ->
            require(rate > 0.0 && rate < 1.0) { "typo rates must be in (0,1), was $rate" }
        }
        require(extraRepeatedShare > 0.0 && extraNeighbourShare > 0.0 && extraRepeatedShare + extraNeighbourShare < 1.0) {
            "extra shares must be > 0 and sum to < 1, were $extraRepeatedShare, $extraNeighbourShare"
        }
        require(neighbourRadius > 0.0) { "neighbourRadius must be > 0, was $neighbourRadius" }
        require(priorErrors > 0.0) { "priorErrors must be > 0, was $priorErrors" }
        require(newWordPriorWords > 0.0) { "newWordPriorWords must be > 0, was $newWordPriorWords" }
        require(wordRatePriorWords > 0.0) { "wordRatePriorWords must be > 0, was $wordRatePriorWords" }
        require(accentPriorLetters > 0.0) { "accentPriorLetters must be > 0, was $accentPriorLetters" }
        require(accentPriorLanguage > 0.0) { "accentPriorLanguage must be > 0, was $accentPriorLanguage" }
        require(pairPriorErrors > 0.0) { "pairPriorErrors must be > 0, was $pairPriorErrors" }
        require(learnedRateFloor in 0.0..1.0) { "learnedRateFloor must be in [0,1], was $learnedRateFloor" }
        require(splitMaxTypos >= 0) { "splitMaxTypos must be >= 0, was $splitMaxTypos" }
        require(typoSearchMaxSteps >= 0) { "typoSearchMaxSteps must be >= 0, was $typoSearchMaxSteps" }
        require(phaseBaseShare in 0.0..1.0) { "phaseBaseShare must be in [0,1], was $phaseBaseShare" }
        require(phaseWords >= 1 && phaseStartWeightWords >= 1) { "phaseWords and phaseStartWeightWords must be >= 1, was $phaseWords, $phaseStartWeightWords" }
        require(phaseBaseWords > phaseWords) { "phaseBaseWords must be > phaseWords, was $phaseBaseWords" }
        require(spreadPriorValues > 0.0) { "spreadPriorValues must be > 0, was $spreadPriorValues" }
        require(phasePriorErrors > 0.0 && phaseResetMs > 0L) { "phasePriorErrors and phaseResetMs must be > 0, was $phasePriorErrors, $phaseResetMs" }
        require(typoSearchIndelRate > 0.0 && typoSearchIndelRate <= 1.0) { "typoSearchIndelRate must be in (0,1], was $typoSearchIndelRate" }
        require(defaultSpread > 0.0) { "defaultSpread must be > 0, was $defaultSpread" }
        require(pairPrior > 0.0) { "pairPrior must be > 0, was $pairPrior" }
        require(pairDiscount in 0.0..1.0) { "pairDiscount must be in [0,1], was $pairDiscount" }
        require(familyMaxEnding >= 0) { "familyMaxEnding must be >= 0, was $familyMaxEnding" }
        require(familyMinStem >= 1) { "familyMinStem must be >= 1, was $familyMinStem" }
        require(splitMinPart >= 1) { "splitMinPart must be >= 1, was $splitMinPart" }
    }

    /**
     * q: Startquote eines Tippfehlers je gemeintem Buchstaben = statt (≈ 6 Nachbartasten) + fehlt + zu viel + vertauscht ≈ 2,2 %.
     * WHY 6: [substituteNear] ist 1 % verteilt auf etwa 6 Nachbarn.  Nenner des gelernten F.
     */
    val startRatePerLetter: Double get() = 6.0 * substituteNear + omitted + extra + swapped

    /** Startwert von ν in [language]. */
    fun newWordShareOf(language: String): Double = newWordShares[language] ?: newWordShare

    /** Startquote "Zusatzzeichen vergessen" von [letter] (klein) nach seiner Akzentart ([Accents.HARD_MARKS]). */
    fun accentStartOf(letter: Char): Double = if (Accents.markOf(letter) in Accents.HARD_MARKS) accentForgottenHard else accentForgotten

    fun scaleOf(language: String): DictScale = DictScale.defaultOf(language, dictionaryScales)

    /** Schätzung mit oberer Schranke [bound] entfällt unter der Untergrenze [floor].  WHY floor > 0: 0 = alles rechnen, auch Beiträge 0. */
    fun isNegligible(bound: Double, floor: Double): Boolean = floor > 0.0 && bound <= floor

    /**
     * Häufigkeit H, unter der ein weggelassener Teil das Gewicht eines Kandidaten (Vertippen × H^λ) um höchstens ε × [reference] ändert:
     *     min(ε, ε^(1/λ)) × ([reference] ÷ Vertippen)^(1/λ).
     * WHY min: für λ ≤ 1 ist (H + δ)^λ − H^λ ≤ δ^λ, also δ ≤ ε^(1/λ) × R; für λ > 1 ist der Zuwachs ≈ λ × H^(λ−1) × δ, bei H ≈ R also ≈ λ × ε
     *     mit δ ≤ ε × R (Gegenprüfung 2026-12-24: λ ist einstellbar, 0,1 bis 3).  Vertippen 0: Gewicht bleibt 0, jede Schätzung entfällt.
     */
    fun negligibleFrom(reference: Double, typoFactor: Double): Double = when {
        negligibleShare == 0.0 -> 0.0
        typoFactor <= 0.0 -> Double.POSITIVE_INFINITY
        else -> minOf(negligibleShare, negligibleShare.pow(1.0 / frequencyExponent)) * (reference / typoFactor).pow(1.0 / frequencyExponent)
    }
}
