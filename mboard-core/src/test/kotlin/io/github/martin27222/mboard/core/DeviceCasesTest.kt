// WHAT: Fehlentscheidungen vom Gerät (Protokolle Nutzer 2026-12-04, Release ohne PR 39/40 und Release .109) als Regressionstests des Wahrscheinlichkeitsmodells.
// WHY: eigene Datei: Werte (N ≈ 6.600 eigene Punkte, Anteile im Wörterbuch) stammen aus den Protokollen, nicht aus dem Nachbau wie in ProbabilityTest.
// Häufigkeitswerte f so gewählt, dass Anteil = 3 % × 1,07^(f − 216) den Protokoll-Anteil trifft (Anker "der" f 216).
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class DeviceCasesTest {
    private val config: CoreConfig = TEST_CONFIG

    private val dicts: LanguageSource = frequencies(
        "de" to mapOf(
            "der" to 216,
            // vertippe 2,3e-8, vertippen 4,3e-8, vertippt 3,7e-7
            "vertippe" to 8, "vertippen" to 17, "vertippt" to 49,
            // muss 0,19 %, nicht ≈ 0,6 %
            "muss" to 175, "nicht" to 192,
            // war 0,48 %, wäre 0,089 %, Ware 0,004 %
            "war" to 189, "wäre" to 164, "Ware" to 118, "richtig" to 160,
            // leben 0,020 %, Leben 0,060 %
            "leben" to 142, "Leben" to 158,
            // Protokolle 2026-12-13: Nachname 0,000507 %, Name ≈ 0,019 %, nach ≈ 0,4 %, gehen 0,095 %, gehe 0,023 %, ich ≈ 1 %
            "Nachname" to 88, "Nachnamen" to 91, "Name" to 141, "nach" to 186, "Nach" to 150,
            "gehen" to 165, "gehe" to 144, "Gehen" to 150, "ich" to 200, "du" to 200, "bist" to 172, "Adresse" to 156, "oder" to 200,
            // Weiterschauen 1,6e-8; klein steht es nicht im Wörterbuch
            "Weiterschauen" to 2,
            // bearbeiten 9,0e-6
            "bearbeiten" to 96, "Bearbeiten" to 96,
            "Tastatur" to 110, "Wahl" to 130,
            // Kompositum und Leertaste statt n (Gerät 2026-12-13), Werte ohne Protokoll
            "Schule" to 160, "Vorgänger" to 120, "gehst" to 150, "ins" to 185, "das" to 200, "Haus" to 175, "keine" to 185, "Zeit" to 180,
            // Protokolle 12:39–12:42: hoffentlich 0,0049 %, funktionieren 0,0048 %, großen 0,037 %, Größen 0,0014 %
            "hoffentlich" to 121, "funktionieren" to 121, "großen" to 151, "Größen" to 103, "jetzt" to 170, "ohne" to 175, "gut" to 170,
            // Messung 2026-12-22 (eigenes DE, Anker "die" f 254, hier − 38): brachen 1,2e-5, brauchen 0,040 %
            "brachen" to 100, "brauchen" to 152,
            // WHY mit Wörterbuch-Anteil (2026-12-24): eigene Wörter heben ihren Kompositum-Teil nach eigen ÷ Wörterbuch ([OwnParts]); ohne Eintrag
            //     zählten "auf", "dem" wie nie gesehene Wörter.  auf ≈ 0,5 %, dem ≈ 0,4 %, unter ≈ 0,1 %
            "auf" to 190, "dem" to 186, "unter" to 165,
            // Protokoll 2026-12-24: Fernbedienung 0,000495 % (eigenes DE f 133, Fernsehen f 166, fernsehen f 132, hier − 38 wie oben)
            "Fernbedienung" to 95, "Fernsehen" to 128, "fernsehen" to 94,
            // Protokolle 2027-01-01: und 2,00 %, auch 0,969 %, Leerzeichen 6,82e-5 %; ohne Protokoll: aber ≈ 0,4 %, zwar ≈ 0,05 % (nur als Paar belegt)
            "und" to 210, "auch" to 199, "aber" to 186, "zwar" to 156, "Leerzeichen" to 58,
        ),
        // EN eigenes Wörterbuch: "the" f 254 (Anker 4 %), "and" ≈ 2,5 %
        "en" to mapOf("the" to 254, "and" to 247, "I" to 231, "don't" to 219, "won't" to 193),
        // Paar im eigenen DE f 213 = 0,19 %
        // Protokoll 2027-01-01: "und zwar" 0,479 % nach Wort davor
        ngrams = mapOf("de" to mapOf("Wir brauchen" to 175, "und zwar" to 189)),
    )

    /** Wortpaar-Tabelle der App (`word_pairs_de.tsv`, 2026-12-22) für die hier benutzten Paare: "wir brauchen" 1,07^−62 = 1,5 %. */
    private val wordPairs: Map<String, WordPairTable> =
        mapOf("de" to WordPairTable.parse(sequenceOf("# ${WordPairTable.FORMAT} de", "wir\tbrauchen\t62")))

    private val compounds: Map<String, CompoundTable> = SHIPPED_COMPOUNDS.filterKeys { it in setOf("de", "en") }

    private val language = LanguageContext(LanguageShares(mapOf("de" to 0.92, "en" to 0.08)), dicts)

    /** QWERTZ-Tastenmitten wie in ProbabilityTest. */
    private val qwertz: Map<Char, KeyPoint> = listOf("qwertzuiopü" to 0.5, "asdfghjklöä" to 0.75, "yxcvbnm" to 1.25)
        .flatMapIndexed { row, (letters, start) -> letters.mapIndexed { i, c -> c to KeyPoint(start + i, row + 0.5) } }
        .toMap()

    /** Kern mit N = 6.600 eigenen Punkten wie auf dem Gerät; [own] und der Wortschatz ([addOwnVocabulary]) sind darin enthalten; [pairTables] wie in der App. */
    private fun deviceCore(own: Map<String, Double>, pairTables: Map<String, WordPairTable> = wordPairs): MBoardCore {
        val core: MBoardCore = newCore(config = config, compounds = compounds, endings = SHIPPED_ENDINGS.filterKeys { it in compounds }, wordPairs = pairTables)
        val vocabulary: Double = core.addOwnVocabulary(own.keys.map { it.lowercase() }.toSet(), config.halfLifeDays)
        // WHY Füllwort ohne ähnliche Wörter: macht N realistisch, ohne Kandidat zu sein
        core.words.add("qqqqqqqq", 6_600.0 - own.values.sum() - vocabulary, 0L, config.halfLifeDays, emptyMap())
        own.forEach { (word, points) -> core.words.add(word, points, 0L, config.halfLifeDays, emptyMap()) }
        return core
    }

    private fun MBoardCore.explain(
        typed: String,
        vararg suggestions: String,
        prev: String? = null,
        touch: TouchInput? = null,
        cfg: CoreConfig = config,
    ): Decision {
        val input: DecisionInput = input(typed, suggestions = suggestions.toList(), prev = prev, touch = touch)
        return Scoring.explain(input, scoringData(language), cfg, isIntendedRetype = false).decision
    }

    @Test fun rareInflectionStaysWhenOwnFamilyIsKnown() {
        // "vertippe" (gültig, selten) gegen eigenes "vertippen" (1 Buchstabe fehlt) und "Vertipper" (+ Groß/klein): Familie schützt das Getippte
        val core: MBoardCore = deviceCore(mapOf("vertippen" to 0.53, "vertippt" to 0.77, "Vertipper" to 1.71, "tippe" to 2.57, "getippt" to 4.72))
        assertEquals(Decision.KeepTyped, core.explain("vertippe", "vertippen", "vertippt"))
        // ohne Familie: "vertippen" wiegt etwa 8-mal so viel wie das Getippte
        val noFamily: CoreConfig = config.copy(probability = config.probability.copy(familyMinStem = 100))
        assertEquals(Decision.Correct("vertippen"), core.explain("vertippe", "vertippen", "vertippt", cfg = noFamily))
    }

    @Test fun missingSpaceWithTypoInSecondWordIsSplit() {
        // Original bot "muss nicht" nicht an (Leerzeichen fehlt + t fehlt)
        val core: MBoardCore = deviceCore(mapOf("muss" to 11.82, "nicht" to 30.0, "ich" to 50.0))
        // WHY schon ohne eigenes Wortpaar (bis 2026-12-22 Bedingung): sonst gewann "mussich" (Einwand Nutzer); getrennt oder zusammen wiegt das Modell
        // WHY mit Fingerpunkt: n liegt direkt über der Leertaste; oben auf der n-Taste getroffen war n gemeint -> "muss nicht" …
        val high: TouchInput = touchAt("mussnich", mapOf(4 to KeyPoint(6.25, 2.1)))
        assertEquals(Decision.Correct("muss nicht"), core.explain("mussnich", "müssen", "musst", touch = high))
        // … nahe der Leertaste getroffen war die Leertaste gemeint -> "muss ich" (wie "gehenich")
        val low: TouchInput = touchAt("mussnich", mapOf(4 to KeyPoint(6.25, 2.9)))
        assertEquals(Decision.Correct("muss ich"), core.explain("mussnich", "müssen", "musst", touch = low))
        // Mitte der n-Taste: entscheidet die gelernte Streuung; mit ruhigem Finger (0,2 Tasten) war n gemeint, Startwert 0,3 ist dafür zu grob
        val steady: CoreConfig = config.copy(probability = config.probability.copy(defaultSpread = 0.2))
        val middle: TouchInput = touchAt("mussnich", mapOf(4 to KeyPoint(6.25, 2.5)))
        assertEquals(Decision.Correct("muss nicht"), core.explain("mussnich", "müssen", "musst", touch = middle, cfg = steady))
        // eigenes Wortpaar bestätigt es (Fall vor 2026-12-22, damals ohne Fingerpunkt)
        core.pairs.add("muss", "nicht", 1.0, 0L, config.halfLifeDays)
        assertEquals(Decision.Correct("muss nicht"), core.explain("mussnich", "müssen", "musst", touch = middle, cfg = steady))
    }

    /** Messung EN 2026-12-23: Tippfehler in Wörtern mit Apostroph blieben stehen, obwohl das Original das Wort vorschlug ("I dpn't" → "don't"). */
    @Test fun typoInWordWithApostropheIsCorrected() {
        val core: MBoardCore = deviceCore(emptyMap())
        assertEquals(Decision.Correct("don't"), core.explain("dpn't", "don't", "donut", prev = "I"))
        assertEquals(Decision.Correct("won't"), core.explain("wom't", "won't", "wont", prev = "I"))
    }

    @Test fun missingSpaceIsSplitWithoutLearnedPair() {
        // Gleiche Art wie "mussnich": das Wortpaar wurde noch nie getippt, die neue Zusammensetzung ("mussich", "gehtnich") ist nie besser
        val core: MBoardCore = deviceCore(mapOf("geht" to 9.0, "das" to 60.0, "weiß" to 6.0, "nicht" to 30.0, "ich" to 50.0, "auch" to 20.0))
        assertEquals(Decision.Correct("geht nicht"), core.explain("gehtnicht"))
        assertEquals(Decision.Correct("geht auch"), core.explain("gehtauhc"))
        assertEquals(Decision.Correct("weiß nicht"), core.explain("weißnicjt"))
    }

    @Test fun functionWordsWithoutSpaceAreNoCompound() {
        // Messung 2026-12-22: "aufdem", "unterdem" blieben stehen; "dem" zählte 8.951-mal als hinterer Teil, fast immer nur Beugung ("laufen|dem")
        val core: MBoardCore = deviceCore(mapOf("auf" to 60.0, "unter" to 15.0, "dem" to 50.0))
        assertEquals(Decision.Correct("auf dem"), core.explain("aufdem", "auf dem", prev = "schon"))
        assertEquals(Decision.Correct("unter dem"), core.explain("unterdem", "unter dem", prev = "lag"))
    }

    @Test fun unknownCompoundOfTwoKnownWordsIsSplit() {
        // "Tastaturlayout" steht in keinem Wörterbuch; beide Teile sind bekannt, wurden aber nie als zwei Wörter hintereinander getippt.
        // Erwartung Nutzer: bleibt.  Vom 2026-12-24 morgens bis zur gezählten Glättung (Witten-Bell, CompoundTable) wurde es getrennt: die Teile
        //     wogen mit (n + 1) ÷ (N + Formen) rund 3-mal zu wenig.
        val core: MBoardCore = deviceCore(mapOf("Layout" to 4.0, "Modell" to 5.0))
        assertEquals(Decision.KeepTyped, core.explain("Tastaturlayout"))
        // auch nicht mit Tippfehler-Abstand im rechten Teil (Mehrzahl)
        assertEquals(Decision.KeepTyped, core.explain("Wahlmodelle"))
    }

    @Test fun warwBecomesWaereWithoutLearnedPair() {
        // Erwartung Nutzer: "wäre".  Bis 2026-12-22 gewann "war" (w zu viel), bis 16 eigene Paare "richtig wäre" gelernt waren; w liegt aber
        //     weder neben a noch neben r, sondern neben e: ein w zu viel ist dort sehr unwahrscheinlich ([ProbabilityConfig.extraRepeatedShare])
        val core: MBoardCore = deviceCore(mapOf("war" to 7.57, "wäre" to 18.04, "was" to 67.88))
        assertEquals(Decision.Correct("wäre"), core.explain("warw", "wäre", "Ware", "war", prev = "richtig"))
    }

    @Test fun lowercaseValidWordIsNotCapitalized() {
        val core: MBoardCore = deviceCore(mapOf("Leben" to 0.91, "eben" to 6.84))
        assertEquals(Decision.KeepTyped, core.explain("leben", "Leben", "lieben"))
    }

    @Test fun lowercaseVerbOnlyKnownAsNounStaysAsCompound() {
        // Erwartung Nutzer: "weiterschauen" bleibt.  Als Kompositum "weiter" + "schauen" (≈ 1·10⁻⁹) wiegt es mehr als die Hälfte von
        //     "Weiterschauen" mit Groß/klein-Quote 0,08 (≈ 1,3·10⁻⁹); bis F6 korrigierte es zu "Weiterschauen" (nur U, Nomen-Regel)
        val core: MBoardCore = deviceCore(mapOf("weiter" to 3.0, "schauen" to 1.0))
        // Kurz am 2026-12-24 "Weiterschauen" (Teile mit (n + 1) ÷ (N + Formen) geglättet, s. „Tastaturlayout“); ohne Kompositum-Weg weiter "Weiterschauen"
        assertEquals(Decision.KeepTyped, core.explain("weiterschauen", "Weiterschauen"))
        val noCompound: CoreConfig = config.copy(probability = config.probability.copy(compoundMaxParts = 1))
        assertEquals(Decision.Correct("Weiterschauen"), core.explain("weiterschauen", "Weiterschauen", cfg = noCompound))
    }

    /** QWERTZ mit Ziffernreihe darüber (y −0,5) und Leertaste darunter (Mitte 5,5|3,5, 5 Tasten breit). */
    private fun touchAt(typed: String, at: Map<Int, KeyPoint>): TouchInput = TouchInput(
        typed.indices.map { at[it] },
        qwertz,
        otherKeys = "1234567890".mapIndexed { i, c -> c to KeyPoint(0.5 + i, -0.5) }.toMap() + (FingerOffsets.SPACE to KeyPoint(5.5, 3.5)),
        halfSpans = mapOf(FingerOffsets.SPACE to 2.0),
    )

    @Test fun oneTypoInEachPartOfLongWordIsCorrected() {
        // Gerät 2026-12-24: bis dahin suchte MBoard nur Wörter mit einem Fehler insgesamt; bei zweien war das Gemeinte nie Kandidat
        val core: MBoardCore = deviceCore(mapOf("fernsehen" to 1.0, "Fernbedienung" to 1.0))
        // n fehlt vorn, h statt g hinten: blieb stehen
        assertEquals(Decision.Correct("Fernsehfernbedienung"), core.explain("fersehfernbedienunh", touch = touchAt("fersehfernbedienunh", emptyMap())))
        // e zu viel vorn, r und n vertauscht hinten, Leerzeichen fehlt: wurde "fernsehene Fernbedienung"
        assertEquals(Decision.Correct("fernsehen Fernbedienung"),
            core.explain("fernsehenefenrbedienung", "Fernsehsendern", "fernsehenden", touch = touchAt("fernsehenefenrbedienung", emptyMap())))
    }

    @Test fun compoundStaysAgainstTwoFrequentWords() {
        // Gerät 2026-12-13: "Nachname" -> "Nach Name"; das schwächste Wort ("Name") allein wog 2.000-mal so viel wie "Nachname"
        val core: MBoardCore = deviceCore(mapOf("nach" to 30.0, "Name" to 0.92))
        assertEquals(Decision.KeepTyped, core.explain("Nachname", "Nachnamen", "Nach Name", prev = "und"))
    }

    @Test fun letterOnSpaceBorderBecomesSpace() {
        // Gerät 2026-12-13: "gehenich" -> "gehen ich" statt "gehe ich"; n lag auf der Grenze zur Leertaste (n 6,25|2,5)
        val core: MBoardCore = deviceCore(mapOf("gehen" to 6.39, "gehe" to 0.7, "ich" to 50.0))
        val touch: TouchInput = touchAt("gehenich", mapOf(4 to KeyPoint(6.25, 3.0)))
        assertEquals(Decision.Correct("gehe ich"), core.explain("gehenich", "gehen ich", "gehe ich", touch = touch))
        // ohne Fingerpunkt: "Leerzeichen fehlt" (0,05 %) gegen "n statt Leerzeichen" (Startquote 0,17 %) und häufigeres "gehen"
        assertEquals(Decision.Correct("gehen ich"), core.explain("gehenich", "gehen ich", "gehe ich", touch = touchAt("gehenich", emptyMap())))
    }

    @Test fun spaceCandidateComesFromKeyProbability() {
        // Gerät 2026-12-13: "dunbist" blieb, "du bist" war kein Kandidat (Original bot es nicht an)
        val core: MBoardCore = deviceCore(mapOf("du" to 40.0, "bist" to 10.0))
        val touch: TouchInput = touchAt("dunbist", mapOf(2 to KeyPoint(6.25, 3.0)))
        assertEquals(Decision.Correct("du bist"), core.explain("dunbist", "sunburst", touch = touch))
        // n mitten auf der Taste: Leertaste ist Nachbartaste, bleibt also Kandidat (Suche entscheidet nicht); "du bist" gewinnt dann über die
        //     Startquote, weil "dunbist" als neue Folge wenig gewohnt ist (Buchstaben-Faktor)
        assertEquals(Decision.Correct("du bist"), core.explain("dunbist", "sunburst", touch = touchAt("dunbist", mapOf(2 to KeyPoint(6.25, 2.5)))))
    }

    @Test fun digitInsideWordIsWeighedByFingerPoint() {
        // Gerät 2026-12-13: "Adr3sse" und "od3r" blieben (Formsperre "nicht nur Buchstaben")
        val core: MBoardCore = deviceCore(mapOf("oder" to 130.0))
        val nearE: TouchInput = touchAt("Adr3sse", mapOf(3 to KeyPoint(2.5, -0.05)))
        assertEquals(Decision.Correct("Adresse"), core.explain("Adr3sse", "Adresse", touch = nearE))
        assertEquals(Decision.Correct("oder"), core.explain("od3r", "oder", touch = touchAt("od3r", mapOf(2 to KeyPoint(2.5, -0.1)))))
        // reine Zahl bleibt gesperrt
        assertEquals(Decision.KeepTyped, core.explain("2026", "2016"))
    }

    @Test fun twoNeighbourTyposOnKeyBordersAreCorrected() {
        // "bearbwiren": w und r lagen je auf der Grenze zu e und t (Protokoll: Finger 0,5 Tasten daneben)
        val points: List<KeyPoint?> = "bearbwiren".mapIndexed { i, _ ->
            when (i) {
                5 -> KeyPoint(2.0, 0.5) // zwischen w (1,5) und e (2,5)
                7 -> KeyPoint(4.0, 0.5) // zwischen r (3,5) und t (4,5)
                else -> null
            }
        }
        val core: MBoardCore = deviceCore(emptyMap())
        assertEquals(Decision.Correct("bearbeiten"), core.explain("bearbwiren", "bearbeiten", "Bearbeiten", touch = TouchInput(points, qwertz)))
        // ohne Fingerpunkte: 2 Nachbartasten-Fehler auf Startquote liegen unter U, aber über U × Buchstaben-Faktor von "bearbwiren"
        assertEquals(Decision.Correct("bearbeiten"), core.explain("bearbwiren", "bearbeiten", "Bearbeiten", touch = TouchInput(points.map { null }, qwertz)))
    }

    /**
     * Zähler "gemeint" wie auf dem Gerät (N ≈ 6.900 Wörter ≈ 40.000 Buchstaben), Fehler-Tabelle ohne "zu viel":
     * die gelernte Quote "d zu viel" fällt dann auf ≈ 0,001 % (Protokoll 0,000935 %).
     */
    private fun MBoardCore.typedManyLetters() {
        val text: List<String> = "das ist jetzt aber wirklich gut und ohne fehler geschrieben wenn man sich hoffentlich nicht vertippt".split(' ')
        val letters: Int = text.sumOf { it.length }
        text.forEach { meant.add(it, 40_000.0 / letters, MeantObservation.PLAIN, 0L, config.halfLifeDays) }
    }

    @Test fun longWordWithExtraLetterAndSwapIsCorrectedDespiteLowLearnedRates() {
        // Gerät 12:39:21: "hoffdentlcih" blieb ("d zu viel" gelernt 0,000935 %, "ic vertauscht" 0,0269 %)
        val core: MBoardCore = deviceCore(emptyMap())
        core.typedManyLetters()
        core.pairs.add("jetzt", "noch", 10.94, 0L, config.halfLifeDays)
        assertEquals(Decision.Correct("hoffentlich"), core.explain("hoffdentlcih", "hoffentlich", "h öffentlich", prev = "jetzt"))
        // ohne Untergrenze jetzt auch (auf dem Gerät blieb es): als neues Wort wiegt "hoffdentlcih" nur ν × P(Buchstabenfolge), weit unter dem
        //     alten festen U (Befund 3)
        val noFloor: CoreConfig = config.copy(probability = config.probability.copy(learnedRateFloor = 0.0))
        assertEquals(Decision.Correct("hoffentlich"), core.explain("hoffdentlcih", "hoffentlich", "h öffentlich", prev = "jetzt", cfg = noFloor))
    }

    @Test fun missingLetterPlusExtraNeighbourIsCorrected() {
        // Gerät 12:42:46: "funtjionieren" blieb ("k fehlt" + "j zu viel" 0,000348 %)
        val core: MBoardCore = deviceCore(mapOf("funktionieren" to 0.98, "funfkioniert" to 0.98, "funktioniert" to 6.93))
        core.typedManyLetters()
        core.pairs.add("gut", "so", 16.94, 0L, config.halfLifeDays)
        assertEquals(Decision.Correct("funktionieren"), core.explain("funtjionieren", "funktionieren", "Funktionären", prev = "gut"))
        // ohne Untergrenze jetzt auch (auf dem Gerät blieb es): als neues Wort wiegt "funtjionieren" nur ν × P(Buchstabenfolge), weit unter dem
        //     alten festen U (Befund 3)
        val noFloor: CoreConfig = config.copy(probability = config.probability.copy(learnedRateFloor = 0.0))
        assertEquals(Decision.Correct("funktionieren"), core.explain("funtjionieren", "funktionieren", "Funktionären", prev = "gut", cfg = noFloor))
    }

    @Test fun ssForSharpSIsOneStepAndBeatsLearnedTypo() {
        // Gerät 12:41:49: "grossen" -> "hrossen" (eigener, gelernter Tippfehler); "ss statt ß" kostete 2 Schritte
        val core: MBoardCore = deviceCore(mapOf("hrossen" to 0.98, "grosser" to 1.84, "grosse" to 0.57, "gross" to 5.0, "Größen" to 0.98))
        core.typedManyLetters()
        core.pairs.add("ohne", "dass", 1.99, 0L, config.halfLifeDays)
        assertEquals(Decision.Correct("großen"), core.explain("grossen", "Größen", "frissen", "großen", prev = "ohne"))
    }

    @Test fun transcriptionIsOneStep() {
        val edits: List<Edit> = Typos.align("grossen", "großen") { 1.0 }.edits
        assertEquals(listOf<Edit>(Edit.Transcribed("ss", 'ß', 'o')), edits)
        assertEquals(listOf<Edit>(Edit.Transcribed("ue", 'ü', 'f')), Typos.align("fuer", "für") { 1.0 }.edits)
    }

    @Test fun transcriptionReadsTheKeyThatLearningWrites() {
        listOf("grossen" to "großen", "maedchen" to "Mädchen", "schoener" to "schöner", "fuehren" to "führen").forEach { (typed, meant) ->
            val read: Edit = Typos.align(typed, meant) { 1.0 }.edits.single()
            val written: List<Edit> = Typos.learnable(typed, meant, config)
            assertTrue(read.contextKey in written.map { it.contextKey }, "$typed: ${read.contextKey} not in ${written.map { it.contextKey }}")
        }
    }

    @Test fun learnedTranscriptionRaisesItsRate() {
        // 5-mal "maedchen" -> "Mädchen" von Hand korrigiert: "ae statt ä" wird wahrscheinlicher als die Startquote
        val core: MBoardCore = deviceCore(emptyMap())
        fun rate(): Double {
            val report: DecisionReport = Scoring.explain(input("maedchen", suggestions = listOf("Mädchen")), core.scoringData(language), config, isIntendedRetype = false)
            return checkNotNull(report.details).candidates.first { it.word == "Mädchen" }.typo.factor
        }
        val before: Double = rate()
        core.typos.add(Typos.learnable("maedchen", "Mädchen", config), 5.0, 0L, config.halfLifeDays)
        assertTrue(rate() > 2 * before, "before $before, after ${rate()}")
    }

    @Test fun familyMeansSameStemWithShortEndings() {
        assertTrue(WordForms.sameFamily("vertippe", "Vertipper", minStem = 4, maxEnding = 2))
        assertTrue(WordForms.sameFamily("vertippe", "vertippt", minStem = 4, maxEnding = 2))
        assertFalse(WordForms.sameFamily("die", "dies", minStem = 4, maxEnding = 2))
        assertFalse(WordForms.sameFamily("leben", "Leben", minStem = 4, maxEnding = 2))
        assertFalse(WordForms.sameFamily("vertippe", "getippt", minStem = 4, maxEnding = 2))
    }

    @Test fun compoundWithTypoInOnePartIsCorrected() {
        // Gerät 2026-12-13: "Sxhulvorgänger" blieb; x lag nahe c.  "Schulvorgänger" steht in keinem Wörterbuch: Kompositum "schul" + "vorgänger"
        // WHY Wortschatz von 80 Wörtern: "Schulvorgänger" wiegt als Kompositum nur ≈ 0,5 U ("vorgänger" hinten selten); korrigiert wird,
        //     weil "sx", "xh" im eigenen Wortschatz fehlen (Buchstaben-Faktor).  Mit 3 eigenen Wörtern ist jede Folge gleich ungewohnt.
        val core: MBoardCore = deviceCore(COMMON_GERMAN_WORDS.associateWith { 1.0 })
        val touch: TouchInput = touchAt("Sxhulvorgänger", mapOf(1 to KeyPoint(2.85, 2.5)))
        assertEquals(Decision.Correct("Schulvorgänger"), core.explain("Sxhulvorgänger", touch = touch))
        // ohne Kompositum-Regel kein bekanntes Wort -> kein Kandidat
        val off: CoreConfig = config.copy(probability = config.probability.copy(compoundMaxParts = 1))
        assertEquals(Decision.KeepTyped, core.explain("Sxhulvorgänger", touch = touch, cfg = off))
    }

    /**
     * Plan ν je Sprache (N3): ein einmal gelernter Tippfehler („vorgnger“, 1 Punkt) hebt sich als Kompositum-Teil ([OwnParts], β = ½ statt 1).
     * Erwartung: „Schulvorgnger“ bleibt.  Ohne eigenen Wortschatz in den Teilen (β = 0, Stand bis 2026-12-24) wurde es zu „Schule vorgnger“ getrennt,
     *     ohne den gelernten Tippfehler wird es „Schulvorgänger“.  WHY bleibt statt korrigiert: der Fehler steht als eigenes Wort im Wortschatz;
     *     Löschen des Worts nimmt den Punkt zurück.
     */
    @Test fun onceLearnedTypoAsPartDoesNotSplit() {
        val vocabulary: Map<String, Double> = COMMON_GERMAN_WORDS.associateWith { 1.0 }
        assertEquals(Decision.Correct("Schulvorgänger"), deviceCore(vocabulary).explain("Schulvorgnger", "Schulvorgänger"))
        val learned: MBoardCore = deviceCore(vocabulary + ("vorgnger" to 1.0))
        assertEquals(Decision.KeepTyped, learned.explain("Schulvorgnger", "Schulvorgänger"))
        val tableOnly: CoreConfig = config.copy(probability = config.probability.copy(compoundOwnExponent = 0.0))
        assertEquals(Decision.Correct("Schule vorgnger"), learned.explain("Schulvorgnger", "Schulvorgänger", cfg = tableOnly))
    }

    @Test fun compoundOfTwoKnownPartsStaysWhenTyped() {
        // richtig getipptes neues Kompositum: wiegt Faktor × H(Schule) × H(Vorgänger), weit über U
        val core: MBoardCore = deviceCore(emptyMap())
        assertEquals(Decision.KeepTyped, core.explain("Schulvorgänger", "Schulvorgang"))
    }

    @Test fun verbPlusPronounWeighsLittleAsCompound() {
        // "gehenich" = "gehen" + "ich" zählt als Kompositum, aber "ich" steht hinten fast nie (Tabelle): weit unter "gehe ich"
        val core: MBoardCore = deviceCore(mapOf("gehen" to 6.39, "gehe" to 0.7, "ich" to 50.0))
        val details: ProbabilityDetails = probability(core, "gehenich", "gehen ich", "gehe ich")
        val compound: CompoundMatch = details.typed.compound ?: error("Kompositum erwartet")
        assertEquals(listOf("gehen", "ich"), compound.parts)
        val gehe: ProbabilityCandidate = details.candidates.first { it.word == "gehe ich" }
        assertTrue(gehe.weight > 10 * details.threshold, "gehe ich ${gehe.weight}, Schwelle ${details.threshold}")
    }

    private fun probability(core: MBoardCore, typed: String, vararg suggestions: String): ProbabilityDetails {
        val report: DecisionReport = Scoring.explain(input(typed, suggestions = suggestions.toList()), core.scoringData(language), config, isIntendedRetype = false)
        return checkNotNull(report.details)
    }

    @Test fun letterOnSpaceBorderInsideWordGivesTwoWords() {
        // Gerät 2026-12-13: "gehstnins" -> gemeint "gehst ins", n lag nahe der Leertaste
        val core: MBoardCore = deviceCore(mapOf("gehst" to 2.0, "ins" to 8.0))
        val touch: TouchInput = touchAt("gehstnins", mapOf(5 to KeyPoint(6.25, 3.0)))
        assertEquals(Decision.Correct("gehst ins"), core.explain("gehstnins", "gehst ins", touch = touch))
    }

    /**
     * Gegenprüfung PR 40, Befund 1: fehlendes Leerzeichen vor einem Nomen.  Mit Teilen nach Stellung wiegt "dashaus" als Kompositum
     * P(vorn = "das") × P(hinten = "haus"), und "das" steht vorn fast nie (plans/F6_kompositum_tabelle_DONE.md).
     */
    @Test fun missingSpaceBeforeNounIsSplit() {
        val core: MBoardCore = deviceCore(mapOf("das" to 40.0, "keine" to 10.0))
        assertEquals(Decision.Correct("das Haus"), core.explain("dashaus", "das Haus"))
        assertEquals(Decision.Correct("keine Zeit"), core.explain("keinezeit", "keine Zeit"))
    }

    @Test fun missingSpaceBetweenEnglishWordsIsSplit() {
        val core: MBoardCore = deviceCore(mapOf("and" to 5.0, "the" to 10.0))
        assertEquals(Decision.Correct("and the"), core.explain("andthe", "and the"))
    }

    @Test fun wordBeforeFromPairTableCorrectsRareValidWord() {
        // Messung Alltag 2026-12-22 "Wir brachen" (soll "brauchen"): "brachen" ist gültig, aber selten.  Ohne Wortpaar-Tabelle blieb es stehen:
        //     das Wörterbuch kennt "wir brauchen" nur mit 0,19 % (16 Stufen), die Tabelle mit 1,5 %.  "Wir" am Satzanfang zählt als "wir".
        val core: MBoardCore = deviceCore(emptyMap())
        assertEquals(Decision.Correct("brauchen"), core.explain("brachen", "brauchen", prev = "Wir"))
        // WHY auch ohne Tabelle geprüft: zeigt, dass die Tabelle entscheidet
        val withoutTable: MBoardCore = deviceCore(emptyMap(), pairTables = emptyMap())
        assertEquals(Decision.KeepTyped, withoutTable.explain("brachen", "brauchen", prev = "Wir"))
    }

    /**
     * Messung 2026-12-27 (Thread „Skala nachrechnen“, echte C++-Suche, MBoard-Wörterbuch HU): Akzent vergessen, "almanak" soll "almának" werden.
     *     WHY Fall: mit der nachgerechneten Skala hat die Endungs-Tabelle eine Zeile „a + nak“ ohne Längung, die "almanak" als Form plausibler macht.
     *     f = echte Werte des Wörterbuchs, Vorschläge = echte Suche; frisches MBoard (keine eigenen Wörter).  Gemessen: almának 7 × Getipptes.
     */
    @Test fun forgottenAccentInHungarianInflectionIsCorrected() {
        val hungarian: LanguageSource = frequencies("hu" to mapOf(
            "a" to 254, "az" to 241, "alma" to 146, "álma" to 142, "almának" to 94, "álmának" to 99, "Almának" to 84, "Álmának" to 50,
            "álmainak" to 101, "állanak" to 107, "álmában" to 133, "almánál" to 75, "állának" to 73, "almanach" to 107, "Alma" to 127,
        ))
        val core: MBoardCore = newCore(config = config, compounds = SHIPPED_COMPOUNDS.filterKeys { it == "hu" }, endings = SHIPPED_ENDINGS.filterKeys { it == "hu" },
            letterTables = SHIPPED_LETTERS.filterKeys { it == "hu" })
        val context = LanguageContext(LanguageShares(mapOf("hu" to 1.0)), hungarian)
        val suggestions: List<String> = listOf("álmának", "almának", "Almának", "Álmának", "állanak", "álmában", "almánál", "állának")
        val typed: DecisionInput = input("almanak", suggestions = suggestions, prev = "az")
        val report: DecisionReport = Scoring.explain(typed, core.scoringData(context), config, isIntendedRetype = false)
        assertEquals(Decision.Correct("almának"), report.decision)
        // WHY Abstand geprüft: zeigt, wie knapp es ist, wenn die Tabelle "almanak" weiter stärkt
        val details: ProbabilityDetails = checkNotNull(report.details)
        val meant: Double = details.candidates.first { it.word == "almának" }.weight
        assertTrue(meant > 2 * details.threshold, "almának $meant, Schwelle ${details.threshold}")
    }

    @Test fun compoundTableOfNotLoadedLanguageIsIgnored() {
        // "Schulvorgänger" ist nur als Kompositum bekannt; ohne geladenes deutsches Wörterbuch wirkt die deutsche Tabelle nicht (Plan F6, T5)
        val core: MBoardCore = deviceCore(COMMON_GERMAN_WORDS.associateWith { 1.0 })
        val touch: TouchInput = touchAt("Sxhulvorgänger", mapOf(1 to KeyPoint(2.85, 2.5)))
        val typed: DecisionInput = input("Sxhulvorgänger", touch = touch)
        assertEquals(Decision.Correct("Schulvorgänger"), core.decide(typed, dicts))
        val onlyHungarian = LanguageSource(setOf("hu"), dicts.frequenciesOf, dicts.frequencyIn, dicts.ngramFrequenciesOf, dicts.dictionaryVersion)
        assertEquals(Decision.KeepTyped, core.decide(typed, onlyHungarian))
    }

    @Test fun revertedSingleLetterIsNotCorrectedAgain() {
        // Gerät 2026-12-29 (beta .233): "U" (U-Bahn) -> "Zu", per Löschtaste zurückgeholt, Leertaste -> wieder "Zu", endlos.
        // WHY Ursache: ein Buchstabe ist nicht lernbar, die Sperre "eben zurückgeholt" hing am Lernen und fehlte
        val core: MBoardCore = deviceCore(mapOf("zu" to 300.0, "Zu" to 30.0))
        val typed: DecisionInput = input("U", suggestions = listOf("Zu", "zu"))
        assertEquals(Decision.Correct("Zu"), core.decide(typed, dicts))
        core.autoCorrectAndRevert("U", "Zu")
        assertEquals(Decision.KeepTyped, core.decide(typed.copy(resumed = true), dicts))
        // übernommen, Leerzeichen gelöscht (z.B. für ein Komma), wieder übernommen: bleibt
        core.commit("U", "U")
        core.onUnlearned("U", 0L)
        assertEquals(Decision.KeepTyped, core.decide(typed.copy(resumed = true), dicts))
    }

    @Test fun revertedSingleLetterIsLearned() {
        // Vorgabe Nutzer 2026-12-29: zurückgeholtes "U" lernt wie jedes Wort; ein neues "U" an anderer Stelle bleibt dann stehen
        // WHY "zu" 30 Punkte: bei 300 eigenen Punkten braucht es 2 Mal Zurückholen (gemessen 2026-12-29), vorher nie
        val core: MBoardCore = deviceCore(mapOf("zu" to 30.0, "Zu" to 3.0))
        val fresh: DecisionInput = input("U", suggestions = listOf("Zu", "zu"), prev = "fahre")
        assertEquals(Decision.Correct("Zu"), core.decide(fresh, dicts))
        core.autoCorrectAndRevert("U", "Zu")
        core.commit("U", "U")
        core.type("fahre")
        assertEquals(Decision.KeepTyped, core.decide(fresh, dicts))
        // Gegenprüfung 2026-12-29, Befund 1: Leerzeichen gelöscht, wieder übernommen -> der Punkt bleibt
        val resumed: MBoardCore = deviceCore(mapOf("zu" to 30.0, "Zu" to 3.0))
        resumed.autoCorrectAndRevert("U", "Zu")
        resumed.commit("U", "U")
        resumed.onUnlearned("U", 0L)
        resumed.commit("U", "U")
        resumed.type("fahre")
        assertEquals(Decision.KeepTyped, resumed.decide(fresh, dicts))
    }

    @Test fun revertedWordWithDigitIsLearned() {
        // Gerät 2026-12-30: "U3" (U-Bahn-Linie) -> "Um", 7 Mal zurückgeholt, jedes neue "U3" wieder "Um" (Wort mit Ziffer bekam keinen Punkt)
        val core: MBoardCore = deviceCore(mapOf("um" to 30.0, "Um" to 3.0))
        val fresh: DecisionInput = input("U3", suggestions = listOf("Um", "um"), prev = "fahre")
        assertEquals(Decision.Correct("Um"), core.decide(fresh, dicts))
        core.autoCorrectAndRevert("U3", "Um")
        core.commit("U3", "U3")
        core.type("fahre")
        assertEquals(Decision.KeepTyped, core.decide(fresh, dicts))
    }

    @Test fun revertedNumberIsNotLearned() {
        // WHY: reine Zahlen (Beträge, Codes) nie lernen; Wörter mit Ziffer nur, wenn sie mit einem Buchstaben beginnen
        assertEquals(listOf(true, true, true, false, false), listOf("U3", "MP3", "U", "2026", "3U").map { WordForms.isLearnableReverted(it) })
        assertEquals(false, WordForms.isLearnable("U3"))
    }

    @Test fun lastWordOfRevertedSplitStaysWhereNothingIsLearned() {
        // Gegenprüfung 2026-12-29, Befund 2: "da it" -> "damit" zurückgeholt, offen bleibt nur "it"
        val core: MBoardCore = deviceCore(mapOf("ist" to 3000.0))
        val blocked: LearnContext = context(fieldBlocksLearning = true)
        core.commit("da it", "damit", context = blocked)
        core.onReverted("da it", { false }, blocked)
        core.onUnlearned("damit", 0L)
        assertEquals(Decision.KeepTyped, core.decide(input("it", suggestions = listOf("ist"), prev = "da").copy(resumed = true), dicts))
    }

    @Test fun revertedWordStaysWhereNothingIsLearned() {
        // Inkognito, Passwort, App "nicht lernen", Lernen aus: die Sperre gilt trotzdem (sonst dieselbe Schleife bei jedem Wort)
        val core: MBoardCore = deviceCore(mapOf("sondern" to 3000.0))
        val typed: DecisionInput = input("aondern", suggestions = listOf("sondern"))
        assertEquals(Decision.Correct("sondern"), core.decide(typed, dicts))
        val blocked: LearnContext = context(fieldBlocksLearning = true)
        core.commit("aondern", "sondern", context = blocked)
        core.onReverted("aondern", { false }, blocked)
        core.onUnlearned("sondern", 0L)
        assertEquals(Decision.KeepTyped, core.decide(typed.copy(resumed = true), dicts))
        // Feldwechsel beendet die Sperre
        core.onFieldChanged()
        assertEquals(Decision.Correct("sondern"), core.decide(typed, dicts))
    }

    @Test fun keyPositionCountsForResumedWord() {
        // Gerät 2027-01-01: "undzwar" wieder aufgenommen -> "und war"; ohne Tastenlage zählte "z statt Leerzeichen" wie eine Nachbartaste
        // eigene Punkte wie im Protokoll (dort N 21.800, hier 6.600)
        val core: MBoardCore = deviceCore(mapOf("und" to 592.33, "zwar" to 7.18, "war" to 45.79))
        val resumed: TouchInput = touchAt("undzwar", emptyMap())
        assertEquals(Decision.Correct("und zwar"), core.explain("undzwar", "und war", "und zwar", touch = resumed))
        // so vor der Änderung (Tastenlage fehlte ganz)
        assertEquals(Decision.Correct("und war"), core.explain("undzwar", "und war", "und zwar"))
    }

    @Test fun wrongOwnWordsLoseOnceDeleted() {
        // Gerät 2027-01-01: "auvy" -> eigenes "auvh" (Paar "aber auvh"), "leerEichen" -> eigenes "LeerEichen"; Nutzer löscht beide Wörter
        // eigene Punkte wie im Protokoll: auch 316,58 (Paar 13,62), auvh 1,78 (Paar 1,78), Leerzeichen 12,12, LeerEichen 0,87
        val own: Map<String, Double> = mapOf("auch" to 316.58, "Leerzeichen" to 12.12)
        val learned: MBoardCore = deviceCore(own + mapOf("auvh" to 1.78, "LeerEichen" to 0.87))
        learned.pairs.add("aber", "auch", 13.62, 0L, config.halfLifeDays)
        learned.pairs.add("aber", "auvh", 1.78, 0L, config.halfLifeDays)
        assertEquals(Decision.Correct("auvh"), learned.explain("auvy", "auch", prev = "aber", touch = touchAt("auvy", emptyMap())))
        assertEquals(Decision.Correct("LeerEichen"), learned.explain("leerEichen", "Leerzeichen", touch = touchAt("leerEichen", emptyMap())))
        val core: MBoardCore = deviceCore(own)
        core.pairs.add("aber", "auch", 13.62, 0L, config.halfLifeDays)
        assertEquals(Decision.Correct("auch"), core.explain("auvy", "auch", prev = "aber", touch = touchAt("auvy", emptyMap())))
        assertEquals(Decision.Correct("Leerzeichen"), core.explain("leerEichen", "Leerzeichen", touch = touchAt("leerEichen", emptyMap())))
    }

    @Test fun editedRevertedWordLearnsOnlyFinalForm() {
        // Gerät 2027-01-01: "Lübecknel" -> "Lübeck el" zurückgeholt (Punkt), zu "Lübecknél" bearbeitet -> wieder "Lübecknel" (Vorgabe Nutzer:
        //     gelernt wird die zuletzt übernommene Form)
        val core: MBoardCore = deviceCore(emptyMap())
        core.autoCorrectAndRevert("Lübecknel", "Lübeck el")
        assertTrue(core.words.scoreAt("Lübecknel", 0L, config.halfLifeDays) > 0.0)
        assertEquals(Decision.KeepTyped, core.decide(input("Lübecknél", suggestions = listOf("Lübecknel")).copy(resumed = true), dicts))
        assertEquals(0.0, core.words.scoreAt("Lübecknel", 0L, config.halfLifeDays))
        core.commit("Lübecknél", "Lübecknél")
        assertTrue(core.words.scoreAt("Lübecknél", 0L, config.halfLifeDays) > 0.0)
        assertEquals(0.0, core.words.scoreAt("Lübecknel", 0L, config.halfLifeDays))
    }

    @Test fun revertedWordEditedAndBackKeepsItsPoints() {
        // Gegenprüfung PR 255, Befund 1: zurückgeholt, "x" angehängt und gelöscht, übernommen -> Punkt bleibt, das nächste "aondern" bleibt stehen
        val core: MBoardCore = deviceCore(mapOf("sondern" to 5.0))
        val typed: DecisionInput = input("aondern", suggestions = listOf("sondern"), textToCursor = "ich aondern")
        assertEquals(Decision.Correct("sondern"), core.decide(typed, dicts))
        core.autoCorrectAndRevert("aondern", "sondern")
        val points: Double = core.words.scoreAt("aondern", 0L, config.halfLifeDays)
        core.decide(typed, dicts)
        core.decide(input("aondernx", suggestions = listOf("sondern"), textToCursor = "ich aondernx"), dicts)
        assertEquals(0.0, core.words.scoreAt("aondern", 0L, config.halfLifeDays))
        core.decide(typed, dicts)
        assertEquals(points, core.words.scoreAt("aondern", 0L, config.halfLifeDays), 1e-9)
        core.commit("aondern", "aondern")
        core.onFieldChanged()
        assertEquals(Decision.KeepTyped, core.decide(input("aondern", suggestions = listOf("sondern")), dicts))
    }

    @Test fun otherWordElsewhereDoesNotEditRevertedWord() {
        // Gegenprüfung PR 255, Befund 2: zurückgeholt, Cursor in ein anderes Wort (wieder aufgenommen, übernommen) -> Punkt bleibt
        val core: MBoardCore = deviceCore(mapOf("sondern" to 5.0))
        core.autoCorrectAndRevert("aondern", "sondern")
        val points: Double = core.words.scoreAt("aondern", 0L, config.halfLifeDays)
        core.decide(input("aondern", suggestions = listOf("sondern"), textToCursor = "nicht ich aondern"), dicts)
        core.decide(input("nicht", textToCursor = "nicht").copy(resumed = true), dicts)
        assertEquals(points, core.words.scoreAt("aondern", 0L, config.halfLifeDays), 1e-9)
        core.commit("nicht", "nicht")
        assertEquals(points, core.words.scoreAt("aondern", 0L, config.halfLifeDays), 1e-9)
        core.onFieldChanged()
        assertEquals(Decision.KeepTyped, core.decide(input("aondern", suggestions = listOf("sondern")), dicts))
    }

    @Test fun missingLetterInShortFirstWordOfMissingSpaceIsSplit() {
        // Gerät 2027-01-01 (Fall 7): "unzwar" -> "zwar"; "und zwar" braucht 2 Fehler (d fehlt + Leerzeichen fehlt), die Trennung berichtigte den
        //     2-Buchstaben-Teil "un" nicht.  Eigene Punkte wie im Protokoll von "undzwar"
        val core: MBoardCore = deviceCore(mapOf("und" to 592.33, "zwar" to 7.18, "war" to 45.79))
        assertEquals(Decision.Correct("und zwar"), core.explain("unzwar", "zwar", touch = touchAt("unzwar", emptyMap())))
    }
}

