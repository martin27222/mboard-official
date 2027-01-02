// WHAT: ν (Anteil neuer Wörter): fest oder aus dem eigenen Tippen gelernt (Plan F7, P0; README_MBOARD_MODELL_NEUE_WOERTER.md "Neue Folge").
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

class NewWordShareTest {
    /** WHY [NO_TYPO_SEARCH]: die Testwörter ("akakak…", "alalal…") wären füreinander Kandidaten. */
    private val learned: CoreConfig = NO_TYPO_SEARCH
    private val fixed: CoreConfig = learned.copy(probability = learned.probability.copy(newWordMode = RateMode.FIXED))
    private val language: LanguageContext = LanguageContext(LanguageShares(emptyMap()), NO_LANGUAGES)

    /** Gewicht des neuen Worts "xyzzy" = ν × P(Buchstabenfolge); Verhältnis gelernt ÷ fest = ν ÷ Startwert. */
    private fun MBoardCore.shareRatio(): Double {
        fun weight(config: CoreConfig): Double {
            val report: DecisionReport = Scoring.explain(input("xyzzy"), scoringData(language), config, isIntendedRetype = false)
            return checkNotNull(report.details).typedWeight
        }
        return weight(learned) / weight(fixed)
    }

    /**
     * [count] verschiedene neue Wörter, je 1 Punkt.  WHY jedes Wort aus einem eigenen Buchstaben-Paar: ähnliche Wörter wären
     *     füreinander Kandidaten und lernten weniger als 1 Punkt (Lernen nach Sicherheit).
     */
    private fun MBoardCore.typeNewWords(count: Int) {
        (0 until count).forEach { i -> type("${'a' + i / 10}${'k' + i % 10}".repeat(6), nowMs = 0L) }
    }

    @Test fun learnedShareFollowsOwnNewWords() {
        val core: MBoardCore = newCore(config = learned)
        core.typeNewWords(100)
        // (100 neue + K × 1 %) ÷ (100 Wörter + K), K = 1.000 → 0,1 = 10 × Startwert
        assertEquals(10.0, core.shareRatio(), 1e-6)
    }

    @Test fun knownWordsOnlyCountAsOpportunity() {
        val core: MBoardCore = newCore(config = learned)
        core.typeNewWords(100)
        (1..100).forEach { _ -> core.type("haus", known = setOf("haus")) }
        assertEquals((100.0 + 10.0) / (200.0 + 1000.0) / 0.01, core.shareRatio(), 1e-6)
    }

    @Test fun deletedNewWordIsTakenBack() {
        val core: MBoardCore = newCore(config = learned)
        core.type("neuwort")
        core.onUnlearned("neuwort", 0L)
        assertEquals(1.0, core.shareRatio(), 1e-9)
    }

    @Test fun correctedWordIsNotNew() {
        val core: MBoardCore = newCore(config = learned)
        (1..100).forEach { _ -> core.commit("hsus", "haus") }
        assertEquals(10.0 / (100.0 + 1000.0) / 0.01, core.shareRatio(), 1e-9)   // nur Gelegenheiten
    }

    private val german: LanguageShares = LanguageShares(mapOf("de" to 1.0))

    /** ν_[language], wie die Entscheidung rechnet. */
    private fun MBoardCore.share(language: String, cfg: CoreConfig = learned): Double {
        val context = LanguageContext(LanguageShares(mapOf(language to 1.0)), NO_LANGUAGES)
        return FrequencyModel(input("xyzzy"), scoringData(context), cfg).newWordShares().getValue(language)
    }

    private fun MBoardCore.count(words: Double, isNew: Boolean, languages: Map<String, Double>) {
        meant.add("wort", words, MeantObservation.PLAIN.copy(isNew = isNew, languages = languages), 0L, learned.halfLifeDays)
    }

    /** ν wandert zum echten Anteil des Tippens, nach oben wie nach unten; der Startwert zählt wie 1.000 Wörter. */
    @Test fun shareMovesToTheTrueShareInBothDirections() {
        listOf(0.05, 0.002).forEach { truth ->
            val core: MBoardCore = newCore(config = learned)
            val start: Double = learned.probability.newWordShareOf("de")
            val shares: List<Double> = (1..20).map {
                core.count(1_000.0 * truth, isNew = true, german.shares)
                core.count(1_000.0 * (1 - truth), isNew = false, german.shares)
                core.share("de")
            }
            assertEquals((start + truth) / 2, shares.first(), 1e-9, "nach 1.000 Wörtern halb Startwert, halb gezählt")
            assertEquals(truth, shares.last(), kotlin.math.abs(start - truth) / 20, "nach 20.000 Wörtern")
            assertEquals(shares, if (truth > start) shares.sorted() else shares.sortedDescending(), "ohne Umweg")
        }
    }

    /** Ein Wort mit 70 % DE und 30 % EN zählt anteilig; Zurücknehmen zieht genau diese Anteile ab; die andere Sprache bleibt beim Startwert. */
    @Test fun sharesAreLearnedPerLanguage() {
        val core: MBoardCore = newCore(config = learned)
        val start: Double = learned.probability.newWordShareOf("de")
        core.count(100.0, isNew = true, mapOf("de" to 0.7, "en" to 0.3))
        assertEquals((70 + 1000 * start) / 1070, core.share("de"), 1e-9)
        assertEquals((30 + 1000 * learned.probability.newWordShareOf("en")) / 1030, core.share("en"), 1e-9)
        assertEquals(learned.probability.newWordShareOf("hu"), core.share("hu"), 1e-9)
        core.count(50.0, isNew = false, german.shares)
        core.meant.subtract("wort", 100.0, MeantObservation.PLAIN.copy(isNew = true, languages = mapOf("de" to 0.7, "en" to 0.3)), 0L, learned.halfLifeDays, learned.deleteThreshold)
        assertEquals(1000 * start / 1050, core.share("de"), 1e-9)
        assertEquals(learned.probability.newWordShareOf("en"), core.share("en"), 1e-9)
    }

    /** Ohne Sprache Gelerntes (Baustein aus) zählt in jeder Sprache; der alte gemeinsame Zähler zählt nicht mehr (Neustart 2026-12-24). */
    @Test fun wordsWithoutLanguageCountEverywhereAndOldCounterNowhere() {
        val state: PersistedState = MemoryPersistence().state().copy(
            meant = listOf(WordEntry("m:new", 500.0, 0L, emptyMap()), WordEntry(MeantCounts.WORDS, 1_000.0, 0L, emptyMap())),
        )
        val core = MBoardCore(state, MemoryPersistence(), learned, emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap(), SAME_THREAD)
        assertEquals(learned.probability.newWordShareOf("de"), core.share("de"), 1e-9)
        core.count(100.0, isNew = true, emptyMap())
        listOf("de", "en").forEach { assertEquals((100 + 1000 * learned.probability.newWordShareOf(it)) / 1100, core.share(it), 1e-9) }
    }

    /** Erstbefüllung aus schon gelernten Wörtern ([MeantCounts.seed]) lässt ν beim Startwert: ob ein Wort neu war, ist nicht mehr bekannt. */
    @Test fun seedFromLearnedWordsKeepsStartShare() {
        val state: PersistedState = MemoryPersistence().state().copy(words = listOf(WordEntry("haus", 15_000.0, 0L, mapOf("de" to 1.0))))
        val core = MBoardCore(state, MemoryPersistence(), learned, emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap(), SAME_THREAD)
        core.prune(0L)
        assertTrue(core.meant.size > 0)
        assertEquals(learned.probability.newWordShareOf("de"), core.share("de"), 1e-9)
    }

    /** Gemischter Satz: neue Folge = Σ P(S | Satz) × ν_S × P_S(Buchstaben); Startwert je Sprache, fehlt er, der allgemeine. */
    @Test fun mixedSentenceWeighsSharesByLanguage() {
        val cfg: CoreConfig = fixed.copy(probability = fixed.probability.copy(newWordShares = mapOf("de" to 0.04, "en" to 0.02)))
        val core: MBoardCore = newCore(config = cfg)
        fun unknown(shares: Map<String, Double>): Double =
            FrequencyModel(input("xyzzy"), core.scoringData(LanguageContext(LanguageShares(shares), NO_LANGUAGES)), cfg).ofCandidate("xyzzy").unknown
        val letters: Double = unknown(mapOf("hu" to 1.0)) / cfg.probability.newWordShare
        assertEquals((0.7 * 0.04 + 0.3 * 0.02) * letters, unknown(mapOf("de" to 0.7, "en" to 0.3)), letters * 1e-12)
        assertEquals(cfg.probability.newWordShare * letters, unknown(emptyMap()), letters * 1e-12)
    }

    /** Abbruch zwischen zwei Schreibvorgängen beim Lernen eines Worts: ν bleibt eine Wahrscheinlichkeit nahe dem Startwert. */
    /**
     * Abbruch nach jedem Schreibvorgang: je Sprache nie mehr neue als alle Wörter, ν bleibt in (0, 1).
     * WHY 1.000 Punkte: verschiebt ν deutlich (de 1 % → 42 %); mit 1 Punkt läge jede Abweichung in der Toleranz (Gegenprüfung 2026-12-24).
     */
    @Test fun abortBetweenWritesKeepsShareSane() {
        val full = MemoryPersistence()
        val core = MBoardCore(full.state(), full, learned, emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap(), SAME_THREAD)
        core.count(1_000.0, isNew = true, mapOf("de" to 0.7, "en" to 0.3))
        assertEquals((700.0 + 1_000.0 * learned.probability.newWordShareOf("de")) / (700.0 + 1_000.0), core.share("de"), 1e-9)
        val rows: List<WordEntry> = full.state().meant
        (0..rows.size).forEach { written ->
            val cut = MBoardCore(MemoryPersistence().state().copy(meant = rows.take(written)), MemoryPersistence(), learned, emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap(), SAME_THREAD)
            listOf("de", "en").forEach { language ->
                val newWords: Double = cut.meant.pointsIn(MeantCounts.NEW_WORDS_IN, language, 0L, learned.halfLifeDays)
                val words: Double = cut.meant.pointsIn(MeantCounts.WORDS_IN, language, 0L, learned.halfLifeDays)
                assertTrue(newWords <= words + 1e-9, "$language nach $written Schreibvorgängen: $newWords neu von $words")
                assertTrue(cut.share(language) > 0.0 && cut.share(language) < 1.0, "$language nach $written Schreibvorgängen: ${cut.share(language)}")
            }
        }
    }
}
