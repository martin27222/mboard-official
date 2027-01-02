// WHAT: Wahrscheinlichkeitsmodell (Stufe 5, Schritte 1 bis 4): Fertig-Fälle aus plans/F5_wahrscheinlichkeitsmodell.md mit Startwerten.
// Häufigkeitswerte f = echte Werte der eingebauten Wörterbücher main_de, main_en-US, main_hu (ausgelesen 2026-12-04).
// Eigene Punkte: N = 20.000 wie im Nachbau (README_MBOARD_MODELL_PRUEFUNG.md), ohne Sprachprofil.
package io.github.martin27222.mboard.core

import kotlin.math.exp
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class ProbabilityTest {
    private val config: CoreConfig = TEST_CONFIG

    private val dicts: LanguageSource = frequencies(
        "de" to mapOf(
            "der" to 216, "die" to 211, "und" to 213, "das" to 195, "sondern" to 159, "oder" to 182, "sonder" to 72, "hier" to 160, "her" to 138,
            "hör" to 63, "sie" to 184, "sue" to 47, "ist" to 197, "is" to 120, "Haus" to 137, "Hans" to 134, "Bach" to 119, "korrekt" to 114,
            "do" to 123, "dort" to 163, "Kinder" to 139,
            // WHY ohne Messwert: nur für den Fall "LeerEichen" (Gerät 2026-12-14), Größenordnung wie "Kinder"
            "Leerzeichen" to 130,
            // WHY ohne Messwert: seltene Formen für den Fall "Grossgeschrievene" (Gerät 2026-12-14), die Beugungsform seltener
            "Großgeschrieben" to 40, "Großgeschriebene" to 20,
            // WHY Werte des eigenen DE-Wörterbuchs (README_MBOARD_MODELL_OFFEN.md): dort ist die Groß-Variante häufiger
            "leben" to 186, "Leben" to 202,
        ),
        "en" to mapOf(
            "the" to 222, "it" to 184, "sue" to 100, "is" to 200, "do" to 155, "that" to 192, "this" to 200, "doth" to 73, "die" to 129,
            "dei" to 99, "Hans" to 107, "Bach" to 96, "inner" to 128,
        ),
        "hu" to mapOf("a" to 254, "az" to 254, "és" to 254, "döntést" to 246, "úr" to 253, "is" to 254, "die" to 85, "Bach" to 184),
    )

    /** Kern mit N ≈ 20.000 eigenen Punkten samt Wortschatz ([addOwnVocabulary]); [sentence] wird vorher getippt (setzt die Satzsprache). */
    private fun core(vararg sentence: String, own: Map<String, Double> = emptyMap(), settings: CoreConfig = config): MBoardCore {
        val core: MBoardCore = newCore(config = settings)
        val vocabulary: Double = core.addOwnVocabulary(own.keys.map { it.lowercase() }.toSet() + sentence, config.halfLifeDays)
        // WHY Füllwort ohne ähnliche Wörter: macht N realistisch, ohne Kandidat zu sein
        core.words.add("qqqqqqqq", 20_000.0 - vocabulary, 0L, config.halfLifeDays, emptyMap())
        own.forEach { (word, points) -> core.words.add(word, points, 0L, config.halfLifeDays, emptyMap()) }
        // WHY known: die Satzwörter stehen im Wörterbuch; sonst zählten sie als neue Wörter und höben ν (P0)
        sentence.forEach { core.type(it, known = sentence.toSet(), languages = dicts) }
        return core
    }

    private val german: Array<String> = arrayOf("der", "die", "und", "das", "der")

    /** QWERTZ-Tastenmitten (Tasten-Einheiten, Reihen um 0,25 / 0,75 versetzt) ohne Fingerpunkte: nur Nachbarschaft zählt. */
    private val qwertz: Map<Char, KeyPoint> = listOf("qwertzuiopü" to 0.5, "asdfghjklöä" to 0.75, "yxcvbnm" to 1.25)
        .flatMapIndexed { row, (letters, start) -> letters.mapIndexed { i, c -> c to KeyPoint(start + i, row + 0.5) } }
        .toMap()

    private fun touch(typed: String): TouchInput = TouchInput(typed.map { null }, qwertz)

    private fun MBoardCore.decide(typed: String, vararg suggestions: String): Decision =
        decide(input(typed, suggestions = suggestions.toList(), touch = touch(typed)), dicts)

    /** Rechnung im festen deutschen Satz (de 92 %, en 8 %). */
    private fun MBoardCore.explainGerman(
        typed: String,
        vararg suggestions: String,
        atSentenceStart: Boolean = false,
        intendedRetype: Boolean = false,
        prev: String? = null,
        justReverted: Boolean = false,
        resumed: Boolean = false,
        settings: CoreConfig = config,
    ): DecisionReport {
        val language = LanguageContext(LanguageShares(mapOf("de" to 0.92, "en" to 0.08, "hu" to 0.0)), dicts)
        val input: DecisionInput = input(typed, atSentenceStart = atSentenceStart, suggestions = suggestions.toList(), prev = prev).copy(resumed = resumed)
        return Scoring.explain(input, scoringData(language), settings, intendedRetype, justReverted)
    }

    private fun MBoardCore.details(typed: String, vararg suggestions: String): ProbabilityDetails =
        checkNotNull(explainGerman(typed, *suggestions).details)

    @Test fun aondernBecomesSondernDespiteFrequentOwnOder() {
        val core: MBoardCore = core(*german, own = mapOf("oder" to 79.0))
        assertEquals(Decision.Correct("sondern"), core.decide("aondern", "sondern", "oder", "sonder"))
    }

    @Test fun nachkorrekturStaysInsteadOfMultiWordWithForeignWord() {
        assertEquals(Decision.KeepTyped, core(*german).decide("Nachkorrektur", "Bach korrekt úr"))
    }

    @Test fun mixedSentenceTakesEnglishMultiWordNotHungarian() {
        // WHY eigene Punkte für "do" und "that": das Produkt beider Wörter (Mehrwort-Vorschlag) liegt mit Wörterbuch-Anteilen allein
        //     (je × α ÷ (N + α) ≈ 1/3) unter U; wer englisch schreibt, hat diese Wörter selbst getippt
        val core: MBoardCore = core("der", "the", "die", "it", "das", own = mapOf("do" to 20.0, "that" to 40.0))
        // WHY Fingerpunkt: "s statt a" mit Tipp auf der Grenze; macht "do that" sicherer (ohne ihn s. unten)
        val points: List<KeyPoint?> = "dothst".mapIndexed { i, _ -> if (i == 4) KeyPoint(1.25, 1.5) else null }
        assertEquals(Decision.Correct("do that"), core.decide(input("dothst", suggestions = listOf("döntést", "do that", "doth"), touch = TouchInput(points, qwertz)), dicts))
        // ohne Fingerpunkt auch: "dothst" ist als neues Wort (ν × P(Buchstabenfolge) ≈ 10⁻¹²) unwahrscheinlicher als 2 Fehler in "do that"
        assertEquals(Decision.Correct("do that"), core.decide("dothst", "döntést", "do that", "doth"))
    }

    @Test fun hoerBecomesHier() {
        assertEquals(Decision.Correct("hier"), core(*german).decide("hoer", "hör", "hier", "her"))
    }

    @Test fun validButUnlikelyWordIsCorrected() {
        // "sue" steht im deutschen und englischen Wörterbuch, ist im deutschen Satz aber viel seltener als ein Tippfehler von "sie"
        assertEquals(Decision.Correct("sie"), core(*german).decide("sue", "sie"))
    }

    @Test fun isStaysInEnglishAndGermanSentence() {
        assertEquals(Decision.KeepTyped, core("the", "it", "this", "the").decide("is", "ist"))
        // WHY auch im deutschen Satz (Vorgabe Nutzer, README_MBOARD_MODELL_HAEUFIGKEIT.md "Beispiele"): englisches "is" wiegt mehr als "ist" mit fehlendem "t"
        assertEquals(Decision.KeepTyped, core(*german, own = mapOf("ist" to 200.0)).decide("is", "ist"))
    }

    @Test fun deiBecomesDieUntilReverted() {
        val core: MBoardCore = core(*german)
        // WHY Tastenlage nötig: ohne sie gälte "i statt r" als Nachbartaste und "der" gewönne
        assertEquals(Decision.Correct("die"), core.decide("dei", "die", "der"))
        core.autoCorrectAndRevert("dei", "die")
        core.type("dei")
        assertTrue(core.conscious.scoreAt("dei", 0L, config.halfLifeDays) > 0.0)
        assertEquals(Decision.KeepTyped, core.decide("dei", "die", "der"))
    }

    @Test fun deletedCorrectionRetypedCountsAsConsciousAtOnce() {
        val core: MBoardCore = core(*german)
        core.commit("dei", "die")
        core.onUnlearned("die", 0L)
        // noch nicht übernommen, bewusster Punkt wirkt schon bei der Entscheidung
        assertEquals(Decision.KeepTyped, core.decide("dei", "die"))
    }

    @Test fun correctionContinuedBackToTypedCountsAsConsciousAtOnce() {
        // Gerät 2026-12-29: "dicts" -> "dict", Leerzeichen gelöscht, "s" von Hand angehängt -> wieder aufgenommen und wieder korrigiert (Schleife)
        val core: MBoardCore = core(*german, own = mapOf("dict" to 11.0))
        assertEquals(Decision.Correct("dict"), core.decide("dicts", "dict"))
        core.commit("dicts", "dict")
        core.onUnlearned("dict", 0L)
        core.onContinued("dict")
        val resumed: DecisionInput = input("dicts", suggestions = listOf("dict"), touch = touch("dicts")).copy(resumed = true)
        assertEquals(Decision.KeepTyped, core.decide(resumed, dicts))
        core.onCommitted("dicts", "dicts", CommitKind.DECIDED, false, null, { false }, dicts, context())
        assertEquals(1L, core.stats.get(Stats.REVERTED))
        // beim nächsten Mal bleibt es gleich stehen
        assertEquals(Decision.KeepTyped, core.decide("dicts", "dict"))
    }

    @Test fun correctionContinuedBackToTypedStaysEvenAgainstFrequentOwnWord() {
        // feste Regel (Vorgabe Nutzer 2026-12-29): der bewusste Punkt allein verlöre gegen 3.000 eigene Punkte
        val core: MBoardCore = core(*german, own = mapOf("oder" to 79.0, "sondern" to 3000.0))
        assertEquals(Decision.Correct("sondern"), core.decide("sondernn", "sondern"))
        core.commit("sondernn", "sondern")
        core.onUnlearned("sondern", 0L)
        core.onContinued("sondern")
        val resumed: DecisionInput = input("sondernn", suggestions = listOf("sondern"), touch = touch("sondernn")).copy(resumed = true)
        assertEquals(Decision.KeepTyped, core.decide(resumed, dicts))
        val report: DecisionReport = core.explainGerman("sondernn", "sondern", intendedRetype = true)
        assertEquals(DecisionReason.INTENDED_RETYPE, report.reason)
    }

    private fun MBoardCore.decideResumed(typed: String): Decision =
        decide(input(typed, suggestions = listOf("sondern"), touch = touch(typed)).copy(resumed = true), dicts)

    @Test fun keptWordStaysWhenResumedAgain() {
        // Gegenprüfung 2026-12-29, Befund 1: behalten, dann Leerzeichen gelöscht (z.B. für ein Komma) und neu übernommen -> bleibt
        val own: Map<String, Double> = mapOf("oder" to 79.0, "sondern" to 3000.0)
        val continued: MBoardCore = core(*german, own = own)
        continued.commit("sondernn", "sondern")
        continued.onUnlearned("sondern", 0L)
        continued.onContinued("sondern")
        continued.commit("sondernn", "sondernn")
        continued.onUnlearned("sondernn", 0L)
        assertEquals(Decision.KeepTyped, continued.decideResumed("sondernn"))
        // dasselbe nach Zurückholen per Löschtaste
        val reverted: MBoardCore = core(*german, own = own)
        reverted.autoCorrectAndRevert("sondernn", "sondern")
        reverted.commit("sondernn", "sondernn")
        reverted.onUnlearned("sondernn", 0L)
        assertEquals(Decision.KeepTyped, reverted.decideResumed("sondernn"))
    }

    @Test fun continuedCorrectionMatchesTypedRegardlessOfCase() {
        // Gegenprüfung 2026-12-29, Befund 2: Weitertippen übernimmt die Schreibweise der Korrektur ("sondernn" -> "Sondern" + "n")
        val core: MBoardCore = core(*german, own = mapOf("oder" to 79.0, "sondern" to 3000.0))
        core.commit("sondernn", "Sondern")
        core.onUnlearned("Sondern", 0L)
        core.onContinued("Sondern")
        assertEquals(Decision.KeepTyped, core.decideResumed("Sondernn"))
    }

    @Test fun ownWordKeepsItsPointsWhenTypedCapitalizedMidSentence() {
        // gelernt klein ("hans"), groß getippt mitten im Satz: der Kandidat steht groß da, seine Punkte liegen unter der kleinen Form
        val core: MBoardCore = core(*german, own = mapOf("hans" to 300.0))
        assertEquals(Decision.Correct("Hans"), core.decide("Hsns"))
        assertEquals(Decision.Correct("hans"), core.decide("hsns"))
    }

    @Test fun deletedCorrectionRetypedIsNotCapitalizedAgainAtSentenceStart() {
        val core: MBoardCore = core(*german)
        core.commit("ebay", "Ebay")
        core.onUnlearned("Ebay", 0L)
        val report: DecisionReport = core.explainGerman("ebay", atSentenceStart = true, intendedRetype = true)
        assertEquals(Decision.KeepTyped, core.decide(input("ebay", atSentenceStart = true), dicts))
        assertEquals(DecisionReason.INTENDED_RETYPE, report.reason)
        // ohne Neu-Tippen gilt "Satzanfang groß" weiter
        assertEquals(Decision.Correct("Ebay"), core(*german).decide(input("ebay", atSentenceStart = true), dicts))
    }

    @Test fun justRevertedWordStaysWhileUnchanged() {
        // WHY viele Punkte für "sondern": die Rechnung allein würde trotz des bewussten Punkts des Zurückholens korrigieren
        val core: MBoardCore = core(*german, own = mapOf("oder" to 79.0, "sondern" to 3000.0))
        core.commit("aondern", "sondern")
        core.onReverted("aondern", { false }, context())
        core.onUnlearned("sondern", 0L)
        assertEquals(Decision.KeepTyped, core.decide("aondern", "sondern", "oder", "sonder"))
        val kept: DecisionReport = core.explainGerman("aondern", "sondern", "oder", "sonder", atSentenceStart = true, justReverted = true)
        assertEquals(DecisionReason.JUST_REVERTED, kept.reason)
        assertEquals(Decision.KeepTyped, kept.decision) // auch am Satzanfang nicht großgeschrieben
        // feste Regel, nicht nur der bewusste Punkt des Zurückholens: ohne sie korrigiert die Rechnung trotzdem
        assertEquals(Decision.Correct("sondern"), core.explainGerman("aondern", "sondern", "oder", "sonder").decision)
    }

    @Test fun justRevertedWordIsDecidedAgainOnceEdited() {
        val core: MBoardCore = core(*german, own = mapOf("oder" to 79.0))
        core.commit("aondern", "sondern")
        core.onReverted("aondern", { false }, context())
        core.onUnlearned("sondern", 0L)
        // zurückgeholt, "n" gelöscht: die Rechnung entscheidet, ohne den Punkt des Zurückholens ([Learner.onComposing], Nutzer 2027-01-01: vorher "aondern")
        assertEquals(Decision.Correct("sondern"), core.decide("aonder", "sondern", "sonder"))
    }

    @Test fun resumedWordIsCorrectedUnlessSwitchedOff() {
        val core: MBoardCore = core(*german, own = mapOf("oder" to 79.0))
        assertEquals(Decision.Correct("sondern"), core.explainGerman("aondern", "sondern", "oder", "sonder", resumed = true).decision)
        val off: DecisionReport =
            core.explainGerman("aondern", "sondern", "oder", "sonder", resumed = true, settings = config.copy(correctResumedWords = false))
        assertEquals(Decision.UseOriginal, off.decision)
        assertEquals(DecisionReason.RESUMED_WORD, off.reason)
    }

    @Test fun unknownWordIsCorrectedAlikeAfterFrequentPreviousWord() {
        // WHY "sondern" statt des seltenen "sonder": gegen ν × P("sonser") ≈ 2 · 10⁻⁹ gewinnt "sonder" (Anteil ≈ 10⁻⁷ × 1 Fehler) nicht mehr
        // "sondern" nie nach "die" gesehen: es schrumpft nach dem häufigen Wort davor genauso wie das unbekannte Getippte
        val core: MBoardCore = core(*german)
        assertEquals(Decision.Correct("sondern"), core.explainGerman("sonser", "sonder").decision)
        core.pairs.add("die", "qqqqqqqq", 2_000.0, 0L, config.halfLifeDays)
        assertEquals(Decision.Correct("sondern"), core.explainGerman("sonser", "sonder", prev = "die").decision)
    }

    @Test fun meantCountsAreSeededFromLearnedWordsOnce() {
        val persistence = MemoryPersistence()
        val core: MBoardCore = newCore(persistence, config)
        core.words.add("kann", 10.0, 0L, config.halfLifeDays, emptyMap())
        core.words.add("an", 5.0, 0L, config.halfLifeDays, emptyMap())
        assertEquals(0, core.meant.size)
        core.prune(0L)
        // n: 2 × 10 + 1 × 5; "n nach a": 10 + 5; alle Buchstaben: 4 × 10 + 2 × 5; Wörter: 10 + 5
        assertEquals(25.0, core.meant.pointsOf(MeantCounts.letterKey('n'), 0L, config.halfLifeDays), 1e-9)
        assertEquals(15.0, core.meant.pointsOf(MeantCounts.contextKey('n', 'a'), 0L, config.halfLifeDays), 1e-9)
        assertEquals(50.0, core.meant.pointsOf(MeantCounts.ALL_LETTERS, 0L, config.halfLifeDays), 1e-9)
        assertEquals(15.0, core.meant.pointsOf(MeantCounts.letterKey(Typos.START), 0L, config.halfLifeDays), 1e-9)
        core.prune(0L)
        assertEquals(25.0, core.meant.pointsOf(MeantCounts.letterKey('n'), 0L, config.halfLifeDays), 1e-9)
    }

    @Test fun newWordTypedTwiceStays() {
        val core: MBoardCore = core(*german)
        core.type("Xinner")
        core.type("Xinner")
        assertEquals(Decision.KeepTyped, core.decide("Xinner", "Inner", "Kinder", "inner"))
    }

    @Test fun validWordIsNotBentToRareOwnWord() {
        assertEquals(Decision.KeepTyped, core(*german, own = mapOf("Hans" to 3.0)).decide("Haus", "Hans"))
    }

    @Test fun unknownWordWithoutCandidateStays() {
        val report: DecisionReport = core(*german).explainGerman("xyzzy", settings = NO_TYPO_SEARCH)
        assertEquals(Decision.KeepTyped, report.decision)
        assertEquals(DecisionReason.NO_CANDIDATE, report.reason)
    }

    @Test fun digitsAreNotBentWhenOriginalDoesNotCorrect() {
        assertEquals(Decision.KeepTyped, core(*german).decide("x12", "die"))
    }

    /** Neues Wort: Gewicht = ν × P(Buchstabenfolge); Folge aus den eigenen Wörtern gelernt, ungewohnte Folge wiegt weniger. */
    @Test fun unknownTypedWeighsShareTimesLetterProbability() {
        val core: MBoardCore = core(*german)
        val p: ProbabilityConfig = config.probability
        val letters: LetterModel = LetterModel.of(core.words.snapshot().filter { it.score > 0.0 }.map { it.word }, p.letterPrior, p.letterFlatShare)
        val details: ProbabilityDetails = core.details("xyzzy")
        // ν je Satzsprache (de 92 %, en 8 %), gelernt; Startwert zählt wie [ProbabilityConfig.newWordPriorWords] Wörter
        fun share(language: String): Double {
            fun counted(key: String): Double = core.meant.pointsIn(key, language, 0L, config.halfLifeDays)
            return (counted(MeantCounts.NEW_WORDS_IN) + p.newWordPriorWords * p.newWordShareOf(language)) / (counted(MeantCounts.WORDS_IN) + p.newWordPriorWords)
        }
        assertEquals(share("de"), details.newWordShares.getValue("de"), 1e-15)
        assertEquals((0.92 * share("de") + 0.08 * share("en")) * letters.probability("xyzzy"), details.typedWeight, 1e-30)
        assertEquals(config.probability.correctionRatio * details.typedWeight, details.threshold, 1e-30)
        assertTrue(core.details("dier").typedWeight > core.details("xyzz").typedWeight)
    }

    /**
     * Fall EN-Messung 2026-12-23: ohne eigene Wörter wog "telepathies" flach 0,01 × (1/30)¹² ≈ 1,9 · 10⁻²⁰ und verlor gegen die erfundene
     * Form "telepathties" (Kompositum "telepath|ties" mit eingefügtem t).  Mit dem englischen Wörterbuch als Vorwissen ist die richtige Form
     * eine plausible Buchstabenfolge, die erfundene ("hti") nicht.
     */
    @Test fun englishUnknownWordWithoutOwnWordsFollowsTheDictionary() {
        val p: ProbabilityConfig = config.probability
        val models: LetterModels = LetterModelCache(SAME_THREAD).of(1L, p.letterPrior, p.letterFlatShare, SHIPPED_LETTERS.filterKeys { it == "en" }) { emptyList() }
        val en: Map<String, Double> = mapOf("en" to 1.0)
        val flatModel: LetterModel = LetterModel.of(emptyList(), p.letterPrior, p.letterFlatShare)
        assertTrue(models.probability("telepathies", en) { 1.0 } > 1e4 * flatModel.probability("telepathies"))
        assertTrue(models.probability("telepathies", en) { 1.0 } > 10 * models.probability("telepathties", en) { 1.0 })
    }

    /** F7 P1: Wörterbuch-Teil = Σ P(Sprache | Satz) × Anteil(Wort | Sprache), statt Anteil × Faktor der besten Sprache. */
    @Test fun dictionaryShareMixesLanguagesBySentence() {
        val details: ProbabilityDetails = core(*german).details("die")
        val de: Double = shippedScale("de").share(211, 216)
        val en: Double = shippedScale("en").share(129, 222)
        // hu 0 % im Satz -> trägt nichts bei
        assertEquals(0.92 * de + 0.08 * en, details.typed.dictionary, 1e-15)
        assertEquals("de", details.typed.dictionaryLanguage)
    }

    /**
     * F7 P1 (Entscheidung Nutzer 2026-12-15): H₀ je Sprache mit eigenem N_S, nach Satzsprache gemischt.  Ein nur in ungarischen Sätzen
     * gelerntes Wort zählt im deutschen Satz (hu 0 %) nicht, ein Wort ohne Sprachprofil in jeder Sprache.
     */
    @Test fun ownPointsAreMixedBySentenceLanguage() {
        val core: MBoardCore = core(*german)
        // WHY 10.000 Punkte aus deutschen Sätzen: realistischer Bestand mit Sprachprofil; mit wenigen Punkten ist jede Sprache unsicher (Kp)
        core.words.add("wwwwwwww", 10_000.0, 0L, config.halfLifeDays, mapOf("de" to 0.92, "en" to 0.08))
        core.words.add("zqwxa", 50.0, 0L, config.halfLifeDays, mapOf("hu" to 1.0))
        core.words.add("zqwxb", 50.0, 0L, config.halfLifeDays, emptyMap())
        val hungarian: Double = core.details("zqwxa").typed.value
        val neutral: Double = core.details("zqwxb").typed.value
        // hu 0 % im Satz: die 50 ungarischen Punkte zählen nicht; ohne Profil zählen sie in jeder Sprache (≈ 50 ÷ (N + α))
        assertTrue(hungarian < neutral / 1000.0, "hu $hungarian, neutral $neutral")
        val n: Double = core.details("zqwxb").ownTotal
        assertEquals(50.0 / (n + config.probability.alpha), neutral, 0.2 * neutral)
    }

    /**
     * Gegenprüfung P1, Befund 1: ein 5-mal getipptes ungarisches Wort zählt im ungarischen Satz gegen N_hu, nicht gegen alle eigenen Punkte.
     * H₀ = Σ_S P(S) × (c_S + α × Anteil) ÷ (N_S + α); mit 20.000 Punkten aus deutschen Sätzen bleibt es unter dem häufigsten Wörterbuch-Wort.
     */
    @Test fun rareLanguageOwnWordIsNotInflated() {
        val core: MBoardCore = newCore(config = config)
        core.words.add("wwwwwwww", 20_000.0, 0L, config.halfLifeDays, mapOf("de" to 0.92, "en" to 0.08))
        core.words.add("szevasz", 5.0, 0L, config.halfLifeDays, mapOf("hu" to 0.84, "de" to 0.08, "en" to 0.08))
        val shares = mapOf("hu" to 0.84, "de" to 0.08, "en" to 0.08)
        val language = LanguageContext(LanguageShares(shares), dicts)
        fun h(word: String): Double = checkNotNull(Scoring.explain(input(word), core.scoringData(language), config, isIntendedRetype = false).details).typed.value
        val alpha: Double = config.probability.alpha
        val nHu: Double = 5.0 * 0.84
        val nDe: Double = 20_000.0 * 0.92 + 5.0 * 0.08
        val nEn: Double = 20_000.0 * 0.08 + 5.0 * 0.08
        val own: Double = 0.84 * 5.0 * 0.84 / (nHu + alpha) + 0.08 * 5.0 * 0.08 / (nDe + alpha) + 0.08 * 5.0 * 0.08 / (nEn + alpha)
        assertEquals(own, h("szevasz"), 0.01 * own)
        assertTrue(h("szevasz") < h("az"))
    }

    /** F7 P2: Familien-Punkte × P(Form | Familie) = Anteil(Form) ÷ (Anteil(Form) + Σ Anteil(eigene Familienformen)) statt × 0,1. */
    @Test fun familyPointsAreSplitByDictionaryShareOfTheForm() {
        val core: MBoardCore = core(*german, own = mapOf("Großgeschrieben" to 10.0))
        val scale: DictScale = shippedScale("de")
        val form: Double = scale.share(20, 216)
        val expected: Double = form / (form + scale.share(40, 216)) * 10.0
        assertEquals(expected, core.details("Großgeschriebene").typed.family, 1e-9)
    }

    /** Gegenprüfung F7, Befund 1: eigenes Familienwort ohne Wörterbuch-Eintrag (Tippfehler) gibt keine Punkte an die Form weiter. */
    @Test fun ownFamilyWordWithoutDictionaryEntryGivesNoPoints() {
        val core: MBoardCore = core(*german, own = mapOf("Großgeschriebenx" to 50.0))
        assertEquals(0.0, core.details("Großgeschriebene").typed.family, 1e-12)
    }

    @Test fun ownTotalIsSumOfOwnPoints() {
        val core: MBoardCore = core(own = mapOf("oder" to 79.0))
        assertEquals(20_079.0, core.details("aondern").ownTotal, 1e-6)
    }

    /** Vertippen ohne gelernte Zähler und ohne Glockenkurve (nur Startquoten). */
    private fun typo(
        typed: String,
        meant: String,
        touch: TouchInput? = null,
        atSentenceStart: Boolean = false,
        core: MBoardCore = newCore(config = config),
        meantWord: Double = 0.0,
    ): Double {
        return ErrorModel(core.typos, core.meant, core.corrections, spreads = null, nowMs = 0L, phaseFactor = 1.0, config, { emptyMap() }) { meantWord }.weigh(typed, meant, touch, atSentenceStart).weight.factor
    }

    @Test fun followUpFactorMakesSecondTypoCheaper() {
        val p = TEST_CONFIG.probability
        // "hoer" -> "hier": 1 Schritt (o statt i), "hoer" -> "her": o zu viel
        assertEquals(p.substituteNear, typo("hoer", "hier"), 1e-12)
        // 2 Schritte: zweiter × F
        assertEquals(p.swapped * p.substituteNear * p.followUpFactor, typo("deix", "dies"), 1e-12)
    }

    @Test fun farKeyCostsFarRateWhenLayoutIsKnown() {
        val p = TEST_CONFIG.probability
        val keys: Map<Char, KeyPoint> = mapOf('q' to KeyPoint(0.5, 0.5), 'w' to KeyPoint(1.5, 0.5), 'p' to KeyPoint(9.5, 0.5))
        val touch = TouchInput(listOf(null, null), keys)
        assertEquals(p.substituteNear, typo("qa", "wa", touch), 1e-12)
        assertEquals(p.substituteFar, typo("qa", "pa", touch), 1e-12)
    }

    @Test fun missingSpaceUsesSpaceRate() {
        val p = TEST_CONFIG.probability
        assertEquals(p.spaceMissing, typo("dothat", "do that"), 1e-12)
    }

    @Test fun logScaleIsAnchoredPerDictionary() {
        val scale = DictScale.Log(listOf("der"), anchorShare = 0.03, step = 1.07)
        // gleicher Abstand zum Anker = gleicher Anteil, egal wo die Spitze des Wörterbuchs liegt (eingebaut 216, eigenes 254)
        assertEquals(scale.share(159, 216), scale.share(197, 254), 1e-15)
        assertEquals(0.03, scale.share(216, 216), 1e-15)
        assertEquals(1.0, scale.share(300, 216), 0.0)
    }

    @Test fun rankScaleFollowsZipf() {
        // WHY eigene Skala statt shippedScale("hu"): seit dem MBoard-Wörterbuch HU (2026-12-23) liefert keine Sprache mehr die Rang-Skala aus
        val scale = DictScale.Rank(listOf("a"), anchorRank = 80.0, ranksPerStep = 256.0, zipfSum = 12.0)
        // "döntést" f 246: Rang 80 + 256 × 8 = 2.128 -> 1 ÷ (12 × 2.128)
        assertEquals(1.0 / (12.0 * 2128.0), scale.share(246, 254), 1e-12)
    }

    /** Neue Folge = ν × (1 − P(Kompositum | unbekannt)) × Buchstaben: ein unbekanntes Wort ist neues Kompositum oder neue Folge (Gegenprüfung 2026-12-24, Befund 4). */
    @Test fun newSequenceLeavesOutTheCompoundShare() {
        val table: CompoundTable = compoundTable("de", mapOf(2 to 0.3, 3 to 0.05), front = mapOf("haus" to 4.0), back = mapOf("tür" to 4.0),
            frontTotal = 10.0 to 40, backTotal = 10.0 to 40, twoParts = 0.4)
        val context = LanguageContext(LanguageShares(mapOf("de" to 1.0)), dicts)
        fun unknown(compounds: Map<String, CompoundTable>): Double {
            val core: MBoardCore = newCore(config = config, compounds = compounds, letterTables = SHIPPED_LETTERS.filterKeys { it == "de" })
            return FrequencyModel(input("blumig"), core.scoringData(context), config).ofCandidate("blumig").unknown
        }
        assertTrue(unknown(emptyMap()) > 0.0)
        assertEquals(1.0 - 0.4, unknown(mapOf("de" to table)) / unknown(emptyMap()), 1e-12)  // Standard „bis 2 Teile“
    }

    @Test fun anchorFallsBackToTopOfScale() {
        val core: MBoardCore = newCore(config = config)
        val source = frequencies("xx" to mapOf("wort" to 254))
        val context = LanguageContext(LanguageShares.NONE, source)
        val frequency: Frequency = FrequencyModel(input("wort"), core.scoringData(context), config).ofCandidate("wort")
        assertEquals(0.03, frequency.dictionary, 1e-12)
        assertEquals("xx", frequency.dictionaryLanguage)
    }

    @Test fun logShowsDecisionAndTime() {
        val core: MBoardCore = core(*german)
        core.config = config.copy(decisionLogEnabled = true)
        core.decide(input("aondern", suggestions = listOf("sondern")), dicts) { originalView("sondern") }
        core.commit("aondern", "sondern")
        val entry: LogEntry = core.decisionLog.decided().first()
        val text: String = DecisionLogText.details(entry).joinToString("\n")
        assertTrue(text.contains("Decision: correct to “sondern”"), text)
        assertFalse(text.contains("Punkte-Modell"), text)
        assertTrue(text.contains("µs last key press"), text)
        assertTrue(text.contains("sondern [original rank 1]  typo 1.70e-03 (a for s 0.170 %)"), text)
    }

    private val halfLife: Double get() = config.halfLifeDays

    // --- Groß-/Kleinschreibung ---

    @Test fun caseVariantCostsCaseRateExceptAtSentenceStart() {
        assertEquals(config.probability.caseChanged, typo("leben", "Leben"), 1e-12)
        assertEquals(1.0, typo("leben", "Leben", atSentenceStart = true), 0.0)
    }

    /** Apostroph zählt wie jede Taste (Grundsatz), auch wenn er in der Symbol-Ebene liegt (Messung 2026-12-23). */
    @Test fun apostropheOmittedCountsLikeAnyLetter() {
        val p: ProbabilityConfig = config.probability
        assertEquals(p.omitted, typo("dont", "don't", touch("dont")), 1e-12)
        assertEquals(p.omitted, typo("dont", "don't"), 1e-12)
        assertEquals(p.omitted, typo("dn't", "don't", touch("dn't")), 1e-12)
    }

    @Test fun innerCaseCostsRatePerLetterAlsoAtSentenceStart() {
        // WHY zwei Quoten (2026-12-22): Umschalttaste mitten im Wort zu viel gedrückt ist viel seltener als vergessen
        val p: ProbabilityConfig = config.probability
        assertEquals(p.omitted * p.strayShift, typo("LeerEichen", "Leerzeichen"), 1e-12)
        assertEquals(p.omitted * p.strayShift, typo("LeerEichen", "Leerzeichen", atSentenceStart = true), 1e-12)
        assertEquals(p.strayShift * p.strayShift, typo("IPHone", "Iphone"), 1e-12)
        assertEquals(p.caseChanged, typo("iphone", "iPhone"), 1e-12)
    }

    @Test fun extraLetterIsWeighedByWhichLetterItIs() {
        // Messung 2026-12-22: "dasso" -> "dass" statt "das so"; jeder Buchstabe zu viel zählte wie ein Doppeltipp
        val p: ProbabilityConfig = config.probability
        val any: Double = (1.0 - p.extraRepeatedShare - p.extraNeighbourShare) / 26.0
        val input = TouchInput(List(6) { null }, qwertz)
        assertEquals(p.extra * (p.extraRepeatedShare + any), typo("halllo", "hallo", touch = input), 1e-12)
        val far: Double = typo("hallop", "hall", touch = input)
        assertTrue(far < typo("halloo", "hallo", touch = input) / 100.0)
        // Nachbartaste des Buchstabens davor: seltener als doppelt, häufiger als eine ferne Taste
        val near: Double = typo("hallop", "hallo", touch = input)
        assertTrue(near > typo("halloy", "hallo", touch = input) * 2.0 && near < p.extra * p.extraRepeatedShare)
        // gelernte Doppeltipps machen denselben Buchstaben an fremder Stelle nicht wahrscheinlicher
        val learned: MBoardCore = newCore(config = config)
        learned.meant.add("oben", 1_000.0, MeantObservation.PLAIN, 0L, halfLife)
        learned.typos.add(listOf(Edit.Extra('o', 'o', Typos.END)), 60.0, 0L, halfLife)
        assertEquals(typo("dasso", "dass", touch = input), typo("dasso", "dass", touch = input, core = learned), 1e-9)
        assertTrue(typo("halloo", "hallo", touch = input, core = learned) > 5 * typo("halloo", "hallo", touch = input))
    }

    @Test fun severalUppercaseLettersNoLongerBlockCandidates() {
        // Gerät 2026-12-14: "LeerEichen" blieb, weil 2 Großbuchstaben alle Kandidaten sperrten (Sonderregel, entfernt)
        assertEquals(Decision.Correct("Leerzeichen"), core(*german).decide("LeerEichen", "Leerzeichen", "Lee reichen"))
        // eigenes Wort mit Großbuchstaben im Wort bleibt über seine Häufigkeit, nicht über eine Sperre
        assertEquals(Decision.KeepTyped, core(*german, own = mapOf("iPhone" to 3.0)).decide("iPhone", "Phone", "iphone"))
    }

    @Test fun familyCountsForCandidatesToo() {
        // Gerät 2026-12-14: eigenes "großgeschrieben" (0,91) zog "Grossgeschrievene" auf "Großgeschrieben" (e zu viel) statt
        //     "Großgeschriebene" (Platz 1 des Originals), weil die Familie nur beim Getippten zählte
        val core: MBoardCore = core(*german, own = mapOf("großgeschrieben" to 0.91))
        assertEquals(Decision.Correct("Großgeschriebene"), core.decide("Grossgeschrievene", "Großgeschriebene", "Großgeschrieben"))
    }

    @Test fun caseRateIsNotBoostedByFollowUpFactor() {
        // Fall "vertippe" -> "Vertipper" (Gerät 2026-12-04): Groß/klein zählt nicht als erster Schritt, der Buchstaben-Fehler bekommt kein F
        val p: ProbabilityConfig = config.probability
        assertEquals(p.omitted * p.caseChanged, typo("vertippe", "Vertipper"), 1e-12)
    }

    @Test fun lowercaseNounBecomesCapitalizedButFrequentLowercaseWordStays() {
        val core: MBoardCore = core(*german)
        assertEquals(Decision.Correct("Haus"), core.decide("haus", "Haus"))
        // "Leben" nur 16 Stufen (≈ 3-mal) häufiger als "leben": nötig wären 25-mal (Quote 0,08)
        assertEquals(Decision.KeepTyped, core.decide("leben", "Leben"))
    }

    // --- Schritt 2: Fehler-Modell ---

    @Test fun learnedErrorRateReplacesStartRate() {
        val core: MBoardCore = newCore(config = config)
        core.typos.add(listOf(Edit.Omitted('t', 's')), 100.0, 0L, halfLife)
        core.meant.add("ist", 100.0, MeantObservation.PLAIN, 0L, halfLife)
        val k: Double = config.probability.priorErrors / config.probability.omitted
        val letter: Double = (100.0 + k * config.probability.omitted) / (100.0 + k)
        val context: Double = (100.0 + k * letter) / (100.0 + k)
        assertEquals(context, typo("is", "ist", core = core), 1e-12)
    }

    @Test fun correctionPairIsRateOverHowOftenTheWordWasMeant() {
        // Gerät 2026-12-14: "dass" → "das", 1,87 Paar-Punkte, "das" 314 eigene Punkte; vorher × (1 + 7 × 1,87) ≈ × 14
        val core: MBoardCore = newCore(config = config)
        core.corrections.add("dass", "das", 1.87, 0L, halfLife)
        val base: Double = typo("dass", "das", core = newCore(config = config))
        val k: Double = config.probability.pairPriorErrors / base
        assertEquals((1.87 + k * base) / (314.0 + k), typo("dass", "das", core = core, meantWord = 314.0), 1e-12)
        assertTrue(typo("dass", "das", core = core, meantWord = 314.0) / base < 5.0)
        // selten gemeintes Wort: dieselben Korrekturen sind ein starker Hinweis
        assertTrue(typo("dass", "das", core = core, meantWord = 5.0) / base > 10.0)
        // ohne Paar nie unter die Quote der Buchstaben (Untergrenze)
        assertEquals(base, typo("dass", "das", meantWord = 314.0), 1e-12)
    }

    @Test fun learnedWordCountsItsLettersAsMeant() {
        val core: MBoardCore = newCore(config = config)
        core.type("das")
        assertEquals(1.0, core.meant.pointsOf(MeantCounts.letterKey('d'), 0L, halfLife), 1e-9)
        assertEquals(1.0, core.meant.pointsOf(MeantCounts.contextKey('a', 'd'), 0L, halfLife), 1e-9)
        assertEquals(1.0, core.meant.pointsOf(MeantCounts.letterKey(Typos.START), 0L, halfLife), 1e-9)
        assertEquals(3.0, core.meant.pointsOf(MeantCounts.ALL_LETTERS, 0L, halfLife), 1e-9)
        core.onUnlearned("das", 0L)
        assertEquals(0.0, core.meant.pointsOf(MeantCounts.ALL_LETTERS, 0L, halfLife), 1e-9)
    }

    @Test fun fingerNearMeantKeyRaisesSubstitution() {
        val core: MBoardCore = newCore(config = config)
        val spread = KeySpread(0.3, 0.3)
        val errors = ErrorModel(core.typos, core.meant, core.corrections, KeySpreads(emptyMap(), spread), 0L, 1.0, config, { emptyMap() }) { 0.0 }
        val o: KeyPoint = qwertz.getValue('o')
        val i: KeyPoint = qwertz.getValue('i')
        fun factor(point: KeyPoint): Double = errors.weigh("hoer", "hier", TouchInput(listOf(null, point, null, null), qwertz), false).weight.factor
        val nearI = KeyPoint(o.x - 0.45, o.y)
        val ratio: Double = exp(ErrorModel.logDensity(nearI, i, spread) - ErrorModel.logDensity(nearI, o, spread))
        // F7 P5: nur das Dichte-Verhältnis, ohne g und Quote
        assertEquals(ratio, factor(nearI), 1e-12)
        assertTrue(factor(nearI) > 10.0 * factor(o))
        // ohne Kappung: Punkt näher an "i" als an "o" → Faktor über 1
        val beyond = KeyPoint(o.x - 0.6, o.y)
        assertTrue(factor(beyond) > 1.0, "factor ${factor(beyond)}")
    }

    /** Gegenprüfung P5, Befund 1: Fingerpunkt-Verhältnis außerhalb von F; "hoe" → "hier" = Verhältnis × (r fehlt), ohne × F. */
    @Test fun touchRatioStepIsOutsideFollowUp() {
        val core: MBoardCore = newCore(config = config)
        val spread = KeySpread(0.3, 0.3)
        val errors = ErrorModel(core.typos, core.meant, core.corrections, KeySpreads(emptyMap(), spread), 0L, 1.0, config, { emptyMap() }) { 0.0 }
        val o: KeyPoint = qwertz.getValue('o')
        val point = KeyPoint(o.x - 0.6, o.y)
        val ratio: Double = exp(ErrorModel.logDensity(point, qwertz.getValue('i'), spread) - ErrorModel.logDensity(point, o, spread))
        val factor: Double = errors.weigh("hoe", "hier", TouchInput(listOf(null, point, null), qwertz), false).weight.factor
        assertEquals(ratio * config.probability.omitted, factor, 1e-12)
    }

    @Test fun spreadWithoutTapsIsDefault() {
        val spreads: KeySpreads = newCore(config = config).fingers.spreads(Posture.PORTRAIT, 0.3)
        assertEquals(KeySpread(0.3, 0.3), spreads.of('a'))
    }

    @Test fun manualCorrectionOfKeptWordCreatesCorrectionPair() {
        val core: MBoardCore = newCore(config = config)
        core.type("is")
        core.onUnlearned("is", 0L)
        core.type("ist")
        assertEquals(1.0, core.corrections.pointsOf("is", "ist", 0L, halfLife), 1e-9)
        // kein zurückgenommenes Eingreifen der Tastatur: weder Zähler noch bewusster Punkt
        assertEquals(0L, core.stats.get(Stats.REVERTED))
        assertEquals(0.0, core.conscious.scoreAt("ist", 0L, halfLife), 0.0)
    }

    @Test fun isBecomesIstAfterTwoManualCorrectionsInGermanSentence() {
        val core: MBoardCore = core(*german)
        assertEquals(Decision.KeepTyped, core.explainGerman("is", "ist").decision)
        repeat(2) {
            core.type("is")
            core.onUnlearned("is", 0L)
            core.type("ist")
        }
        assertEquals(Decision.Correct("ist"), core.explainGerman("is", "ist").decision)
    }

    @Test fun revertedCorrectionTakesPointFromCorrectionPair() {
        val core: MBoardCore = newCore(config = config)
        repeat(2) {
            core.type("is")
            core.onUnlearned("is", 0L)
            core.type("ist")
        }
        core.autoCorrectAndRevert("is", "ist")
        assertEquals(1.0, core.corrections.pointsOf("is", "ist", 0L, halfLife), 1e-9)
    }

    // --- Schritt 3: Wort davor ---

    private val handHans: Map<String, Int> = mapOf("hand" to 150, "hans" to 150)

    private fun MBoardCore.decideAfterMeine(source: LanguageSource): Decision =
        decide(input("hanx", prev = "meine", suggestions = listOf("hand", "hans")), source)

    @Test fun ownPairWithPreviousWordDecidesBetweenEqualCandidates() {
        val core: MBoardCore = newCore(config = config)
        val source: LanguageSource = frequencies("de" to handHans)
        assertEquals(Decision.Correct("hand"), core.decideAfterMeine(source))
        core.pairs.add("meine", "hans", 3.0, 0L, halfLife)
        assertEquals(Decision.Correct("hans"), core.decideAfterMeine(source))
    }

    @Test fun dictionaryPairWithPreviousWordDecidesBetweenEqualCandidates() {
        val source: LanguageSource = frequencies("de" to handHans, ngrams = mapOf("de" to mapOf("meine hans" to 200)))
        assertEquals(Decision.Correct("hans"), newCore(config = config).decideAfterMeine(source))
    }

    @Test fun pairFormulaMixesOwnPairsWithFrequency() {
        val core: MBoardCore = newCore(config = config)
        core.pairs.add("meine", "hans", 3.0, 0L, halfLife)
        core.pairs.add("meine", "katze", 5.0, 0L, halfLife)
        val source: LanguageSource = frequencies("de" to mapOf("hans" to 150))
        val context = LanguageContext(LanguageShares.NONE, source)
        val model = FrequencyModel(input("hanx", prev = "meine"), core.scoringData(context), config)
        val p: ProbabilityConfig = config.probability
        // N = 0: H₀ = Anteil + neue Folge (ν × (1 ÷ 30)^5, ohne eigene Wörter flach); Anker fehlt -> Anker-f 254
        val base: Double = p.scaleOf("de").share(150, DictScale.TOP_F) + p.newWordShare * Math.pow(1.0 / 30, 5.0)
        assertEquals(8.0, model.pairsAfterPrev, 1e-9)
        // Abschlag D je Paar (2 Paare), dafür zählt die Häufigkeit ohne Wort davor K + 2 D
        assertEquals((3.0 - p.pairDiscount + (p.pairPrior + 2 * p.pairDiscount) * base) / (8.0 + p.pairPrior), model.ofCandidate("hans").value, 1e-12)
    }

    @Test fun noPairAtSentenceStart() {
        val core: MBoardCore = newCore(config = config)
        val model = FrequencyModel(input("hanx", prev = "meine", atSentenceStart = true), core.scoringData(LanguageContext.NONE), config)
        assertEquals(null, model.prev)
    }

    // --- E10: Lernen nach Sicherheit ---

    @Test fun keptWordWithStrongNeighbourLearnsLessThanFullPoint() {
        val core: MBoardCore = core(*german, own = mapOf("Hans" to 3.0))
        assertEquals(Decision.KeepTyped, core.decide("Haus", "Hans"))
        core.type("Haus", languages = dicts)
        val score: Double = core.words.scoreAt("Haus", 0L, halfLife)
        assertTrue(score > 0.0 && score < 1.0, "score $score")
    }

    @Test fun newWordWithoutCandidatesLearnsFullPoint() {
        val core: MBoardCore = core(*german, settings = NO_TYPO_SEARCH)
        assertEquals(Decision.KeepTyped, core.decide("Zxqvw"))
        core.type("Zxqvw", languages = dicts)
        assertEquals(1.0, core.words.scoreAt("Zxqvw", 0L, halfLife), 1e-9)
    }

}
