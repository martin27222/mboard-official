// WHAT: "Zusatzzeichen vergessen" je Sprache und Akzentart (Plan F9, Vorgabe Nutzer 2026-12-27): ö in HU ≠ ö in DE, ű lernt von ő.
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

class AccentLanguageTest {
    private val config: CoreConfig = TEST_CONFIG
    private val p: ProbabilityConfig = config.probability
    private val halfLife: Double = config.halfLifeDays

    private fun MBoardCore.factor(typed: String, candidate: String, languages: Map<String, Double>): Double =
        ErrorModel(typos, meant, corrections, spreads = null, nowMs = 0L, phaseFactor = 1.0, config = config, languagesOf = { languages }) { 0.0 }
            .weigh(typed, candidate, touch = null, atSentenceStart = false).weight.factor

    /**
     * [uses]-mal [letter] klein gemeint in [languages], davon [forgotten]-mal als Grundbuchstabe getippt; schreibt alle Zähler wie das Lernen:
     *     Buchstabe gemeint, Fehler-Tabelle, Schreibweise und je Sprache.
     */
    private fun MBoardCore.observe(letter: Char, languages: Map<String, Double>, uses: Int, forgotten: Int) {
        val all: List<AccentUse> = List(uses) { AccentUse(letter, LetterCase.LOWER, forgotten = it < forgotten) }
        meant.add(letter.toString().repeat(uses), 1.0, MeantObservation.PLAIN.copy(accents = all, languages = languages), 0L, halfLife)
        val base: Char = checkNotNull(Accents.baseOf(letter))
        typos.add(List(forgotten) { Edit.Replaced(base, letter, Typos.START) }, 1.0, 0L, halfLife)
    }

    private fun points(core: MBoardCore, key: String): Double = core.meant.pointsOf(key, 0L, halfLife)

    @Test fun startDependsOnAccentKind() {
        val core: MBoardCore = newCore(config = config)
        assertEquals(p.accentForgotten, core.factor("kor", "kör", mapOf("hu" to 1.0)), 1e-12)
        assertEquals(p.accentForgottenHard, core.factor("tor", "tőr", mapOf("hu" to 1.0)), 1e-12)
        assertEquals(p.accentForgottenHard, core.factor("alma", "álma", emptyMap()), 1e-12)
        assertEquals(p.accentForgotten, core.factor("nino", "niño", emptyMap()), 1e-12)
    }

    @Test fun learnsPerLanguageWithTheWordsShare() {
        val core: MBoardCore = newCore(config = config)
        core.observe('ö', mapOf("hu" to 0.7, "de" to 0.3), uses = 1, forgotten = 1)
        assertEquals(0.7, points(core, MeantCounts.accentInKey('ö', "hu")), 1e-12)
        assertEquals(0.7, points(core, MeantCounts.accentForgottenInKey('ö', "hu")), 1e-12)
        assertEquals(0.3, points(core, MeantCounts.accentForgottenInKey('ö', "de")), 1e-12)
        // Anteil ohne Sprache nur in den alten Zählern
        core.observe('ü', emptyMap(), uses = 1, forgotten = 0)
        assertEquals(0.0, points(core, MeantCounts.accentInKey('ü', "")), 1e-12)
        assertEquals(1.0, points(core, MeantCounts.accentKey('ü', LetterCase.LOWER)), 1e-12)
        core.meant.subtract("ö", 1.0, MeantObservation.PLAIN.copy(accents = listOf(AccentUse('ö', LetterCase.LOWER, true)), languages = mapOf("hu" to 0.7, "de" to 0.3)),
            0L, halfLife, deleteThreshold = 1e-9)
        assertEquals(0.0, points(core, MeantCounts.accentForgottenInKey('ö', "hu")), 1e-12)
    }

    @Test fun hungarianAndGermanLearnApart() {
        val core: MBoardCore = newCore(config = config)
        core.observe('ö', mapOf("hu" to 1.0), uses = 100, forgotten = 50)
        core.observe('ö', mapOf("de" to 1.0), uses = 100, forgotten = 0)
        val hu: Double = core.factor("kor", "kör", mapOf("hu" to 1.0))
        val de: Double = core.factor("kor", "kör", mapOf("de" to 1.0))
        // je Sprache eigene Zählung (50 bzw. 0 von 100) über dem Vorab-Wert aus der anderen Sprache (K = 20)
        assertTrue(hu > 0.4, "hu $hu")
        assertTrue(de < 0.1, "de $de")
        // gemischt nach P(Sprache | Kandidat)
        assertEquals(0.5 * hu + 0.5 * de, core.factor("kor", "kör", mapOf("hu" to 0.5, "de" to 0.5)), 1e-12)
        // ohne Sprache: alle Daten gemeinsam
        val all: Double = core.factor("kor", "kör", emptyMap())
        assertTrue(all > de && all < hu, "alle $all")
    }

    @Test fun unseenLetterLearnsFromItsAccentKind() {
        val core: MBoardCore = newCore(config = config)
        core.observe('ő', mapOf("hu" to 1.0), uses = 100, forgotten = 50)
        core.observe('ó', mapOf("hu" to 1.0), uses = 100, forgotten = 0)
        val doubleAcute: Double = core.factor("tor", "tőr", mapOf("hu" to 1.0))
        val unseen: Double = core.factor("tur", "tűr", mapOf("hu" to 1.0))
        val acute: Double = core.factor("tor", "tór", mapOf("hu" to 1.0))
        assertTrue(unseen > 0.9 * doubleAcute, "ű $unseen, ő $doubleAcute")
        assertTrue(acute < 0.5 * unseen, "ó $acute, ű $unseen")
    }

    /** Gegenprüfung 2026-12-27, Fund 1: niedrige Quote einer anderen Sprache darf den Faktor nicht aufblähen. */
    @Test fun lowRateElsewhereDoesNotInflateOtherAccents() {
        val core: MBoardCore = newCore(config = config)
        core.observe('ö', mapOf("de" to 1.0), uses = 100, forgotten = 1)
        core.observe('ä', mapOf("de" to 1.0), uses = 150, forgotten = 4)
        core.observe('ü', mapOf("de" to 1.0), uses = 200, forgotten = 10)
        core.observe('ö', mapOf("hu" to 1.0), uses = 50, forgotten = 10)
        val hu: Map<String, Double> = mapOf("hu" to 1.0)
        val o: Double = core.factor("kor", "kör", hu)
        val u: Double = core.factor("fut", "füt", hu)
        val a: Double = core.factor("alma", "álma", hu)
        assertTrue(a < 0.6, "á $a")
        assertTrue(u <= 2 * o, "ü $u, ö $o")
    }

    /** Vorgabe Nutzer 2026-12-27: andere Akzentarten wirken mit viel weniger Gewicht; ö in HU hebt á in HU nur wenig, ü (gleiche Art) stark. */
    @Test fun otherAccentKindsWeighLittle() {
        val core: MBoardCore = newCore(config = config)
        core.observe('ö', mapOf("hu" to 1.0), uses = 100, forgotten = 50)
        // Faktor Sprache = (50 × 100 ÷ 5 + 500) ÷ (100 + 500) = 2,5
        assertEquals(p.accentForgottenHard * (1000.0 + p.accentPriorLanguage) / (100.0 + p.accentPriorLanguage), core.factor("alma", "álma", mapOf("hu" to 1.0)), 1e-12)
        assertTrue(core.factor("fut", "füt", mapOf("hu" to 1.0)) > 0.4)
    }

    /** Fund 2: alte Zähler ohne Schreibweise und neue in einer Sprache zählen eine Beobachtung nicht doppelt. */
    @Test fun oldCountersWithoutCaseDoNotCountTwice() {
        val core: MBoardCore = newCore(config = config)
        core.meant.add("ö".repeat(100), 1.0, MeantObservation.PLAIN, 0L, halfLife)
        core.typos.add(List(5) { Edit.Replaced('o', 'ö', Typos.START) }, 1.0, 0L, halfLife)
        core.observe('ö', mapOf("de" to 1.0), uses = 100, forgotten = 20)
        val de: Double = core.factor("kor", "kör", mapOf("de" to 1.0))
        assertTrue(de <= 0.2, "de $de")
    }

    /** Fund 3: der höhere Startwert von á ist keine Untergrenze, Lernen kann ihn senken. */
    @Test fun hardStartIsNoFloor() {
        val core: MBoardCore = newCore(config = config)
        core.observe('á', mapOf("hu" to 1.0), uses = 500, forgotten = 0)
        val a: Double = core.factor("alma", "álma", mapOf("hu" to 1.0))
        assertTrue(a < p.accentForgottenHard, "á $a")
        assertEquals(p.learnedRateFloor * p.accentForgotten, a, 1e-12)
    }

    @Test fun oldCountersWithoutLanguageWorkAsBefore() {
        val core: MBoardCore = newCore(config = config)
        core.observe('ü', emptyMap(), uses = 50, forgotten = 20)
        core.observe('ő', emptyMap(), uses = 10, forgotten = 5)
        listOf("uber" to "über", "tor" to "tőr", "tur" to "tűr").forEach { (typed, candidate) ->
            val before: Double = core.factor(typed, candidate, emptyMap())
            assertEquals(before, core.factor(typed, candidate, mapOf("hu" to 1.0)), 1e-12, candidate)
            assertEquals(before, core.factor(typed, candidate, mapOf("de" to 0.4, "hu" to 0.6)), 1e-12, candidate)
        }
    }

    @Test fun sameStartsGiveTheFormerSharedRate() {
        val same: CoreConfig = config.copy(probability = p.copy(accentForgottenHard = p.accentForgotten))
        val core: MBoardCore = newCore(config = same)
        core.observe('ü', emptyMap(), uses = 30, forgotten = 6)
        core.observe('á', emptyMap(), uses = 10, forgotten = 4)
        val k: Double = p.accentPriorLetters
        val q: Double = p.accentForgotten
        val pooled: Double = (10.0 + k * q) / (40.0 + k)
        // ö ohne eigene Zählung, klein: Faktor der Schreibweise (alle klein) ist 1
        val factor: Double = ErrorModel(core.typos, core.meant, core.corrections, spreads = null, nowMs = 0L, phaseFactor = 1.0, config = same, languagesOf = { emptyMap() }) { 0.0 }
            .weigh("kor", "kör", touch = null, atSentenceStart = false).weight.factor
        assertEquals(pooled, factor, 1e-12)
    }

    /** Ganze Entscheidung: P(Sprache | Kandidat) aus Satzsprache und Wörterbuch ([FrequencyModel.languagesOf]); f so gewählt, dass q den Ausschlag gibt (HU ≈ 42 %, DE ≈ 8 %). */
    @Test fun hungarianWordIsCorrectedGermanStays() {
        val core: MBoardCore = newCore(config = config)
        core.observe('ö', mapOf("hu" to 1.0), uses = 100, forgotten = 50)
        core.observe('ö', mapOf("de" to 1.0), uses = 100, forgotten = 0)
        val words: Map<String, Int> = mapOf("kör" to 150, "kor" to 120)
        val dicts: LanguageSource = frequencies("hu" to words, "de" to words)
        fun decide(language: String): Decision =
            Scoring.explain(input("kor", suggestions = listOf("kör")), core.scoringData(LanguageContext(LanguageShares(mapOf(language to 1.0)), dicts)), config, isIntendedRetype = false).decision
        assertEquals(Decision.Correct("kör"), decide("hu"))
        assertEquals(Decision.KeepTyped, decide("de"))
    }
}
