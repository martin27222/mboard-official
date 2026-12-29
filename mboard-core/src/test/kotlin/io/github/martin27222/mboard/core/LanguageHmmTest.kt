// WHAT: Sprach-HMM (README_MBOARD_MODELL_HAEUFIGKEIT.md "Sprache"): Vorhersage, Bayes je Wort, Zähler und gelernte Werte; Beispiele aus der Erklärung an den Nutzer 2026-12-15.
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

class LanguageHmmTest {
    private val config: CoreConfig = TEST_CONFIG
    private val model = LanguageModel(stay = mapOf("de" to 0.9, "en" to 0.9, "hu" to 0.9), shares = mapOf("de" to 0.6, "en" to 0.3, "hu" to 0.1))

    @Test fun withoutWordsPredictionIsLongTermShare() {
        assertEquals(model.shares, LanguageHmm.predict(emptyMap(), model))
    }

    /** Beispiel 1: DE 99 % -> nächstes Wort DE = 0,9 × 99 % + 0,1 × 60 %. */
    @Test fun predictionStaysOrRedraws() {
        val next: Map<String, Double> = LanguageHmm.predict(mapOf("de" to 0.99, "en" to 0.005, "hu" to 0.005), model)
        assertEquals(0.9 * 0.99 + 0.1 * 0.6, next.getValue("de"), 1e-12)
        assertEquals(0.9 * 0.005 + 0.1 * 0.3, next.getValue("en"), 1e-12)
        assertEquals(1.0, next.values.sum(), 1e-12)
    }

    /** Beispiel 2: "meeting" 100-mal häufiger im Englischen schaltet nach einem deutschen Satz auf Englisch um. */
    @Test fun clearWordSwitchesLanguage() {
        val previous: Map<String, Double> = mapOf("de" to 1.0, "en" to 0.0, "hu" to 0.0)
        val prediction: Map<String, Double> = LanguageHmm.predict(previous, model)
        val step: LanguageStep = LanguageHmm.observe(previous, model, mapOf("de" to 1e-7, "en" to 1e-5, "hu" to 1e-8))
        val z: Double = prediction.getValue("de") * 1e-7 + prediction.getValue("en") * 1e-5 + prediction.getValue("hu") * 1e-8
        assertEquals(prediction.getValue("en") * 1e-5 / z, step.posterior.getValue("en"), 1e-12)
        assertTrue(step.posterior.getValue("en") > 0.7)
    }

    @Test fun wordInNoDictionaryKeepsPredictionAndLearnsNothing() {
        val previous: Map<String, Double> = mapOf("de" to 1.0)
        val step: LanguageStep = LanguageHmm.observe(previous, model, emptyMap())
        assertEquals(LanguageHmm.predict(previous, model), step.posterior)
        assertTrue(step.counts.isEmpty())
    }

    /** Gleich wahrscheinliches Wort: geblieben = P(davor) × b, neu gewürfelt = Rest; Würfel-Zähler = R × π × L ÷ Z = 0,1 × 0,3. */
    @Test fun countsOfOneWordPair() {
        val step: LanguageStep = LanguageHmm.observe(mapOf("de" to 1.0), model, mapOf("de" to 1.0, "en" to 1.0, "hu" to 1.0))
        assertEquals(1.0, step.counts.getValue(LanguageHmm.chanceKey("de")), 1e-12)
        assertEquals(0.1, step.counts.getValue(LanguageHmm.redrawKey("de")), 1e-12)
        assertEquals(0.1 * 0.3, step.counts.getValue(LanguageHmm.shareKey("en")), 1e-12)
    }

    @Test fun firstWordCountsNoStayPair() {
        val step: LanguageStep = LanguageHmm.observe(emptyMap(), model, mapOf("de" to 1.0, "en" to 1e-8, "hu" to 1e-8))
        assertTrue(step.counts.keys.none { it.startsWith("m:Lo:") || it.startsWith("m:Lr:") })
    }

    @Test fun modelWithoutCountersIsStartValues() {
        val learned: LanguageModel = LanguageHmm.model(setOf("de", "en"), { 0.0 }, config)
        assertEquals(mapOf("de" to 0.5, "en" to 0.5), learned.shares)
        assertEquals(config.languageStay, learned.stay.getValue("de"), 1e-12)
    }

    /** b je Sprache geglättet zum gemeinsamen b: Deutsch 100 Paare, davon 20 neu gewürfelt; Englisch ohne Paare bekommt das gemeinsame b. */
    @Test fun stayIsLearnedPerLanguageAndPooled() {
        val counters: Map<String, Double> = mapOf(LanguageHmm.chanceKey("de") to 100.0, LanguageHmm.redrawKey("de") to 20.0, LanguageHmm.shareKey("de") to 90.0)
        val learned: LanguageModel = LanguageHmm.model(setOf("de", "en"), { counters[it] ?: 0.0 }, config)
        val k: Double = config.languagePriorWords
        val common: Double = (20.0 + k * (1.0 - config.languageStay)) / (100.0 + k)
        assertEquals(1.0 - (20.0 + k * common) / (100.0 + k), learned.stay.getValue("de"), 1e-12)
        assertEquals(1.0 - common, learned.stay.getValue("en"), 1e-12)
        assertEquals((90.0 + k / 2) / (90.0 + k), learned.shares.getValue("de"), 1e-12)
    }

    /** Wörterbuch entfernt: sein Anteil am Zustand fällt weg, der Rest zählt auf 100 %. */
    @Test fun removedDictionaryIsIgnored() {
        val two = LanguageModel(stay = mapOf("de" to 0.9, "en" to 0.9), shares = mapOf("de" to 0.5, "en" to 0.5))
        val next: Map<String, Double> = LanguageHmm.predict(mapOf("hu" to 0.5, "de" to 0.5), two)
        assertEquals(0.9 + 0.1 * 0.5, next.getValue("de"), 1e-12)
        assertEquals(setOf("de", "en"), next.keys)
    }

    /** Kern: deutscher Satz, dann ein nur englisches Wort -> Sprache des Worts Englisch; gelernt in den Zählern. */
    @Test fun coreSwitchesAfterClearEnglishWord() {
        val languages: LanguageSource = dictionaries("de" to setOf("das", "ist", "ein", "sehr", "gutes"), "en" to setOf("meeting"))
        val core: MBoardCore = newCore(config = config)
        listOf("das", "ist", "ein", "sehr", "gutes").forEach { core.type(it, languages = languages) }
        core.type("meeting", languages = languages)
        val profile: Map<String, Double> = core.words.get("meeting")?.profile ?: error("meeting not learned")
        // WHY > 0,9 statt ≈ 1: ohne Ankerwort im Test-Wörterbuch ist der Anteil von f 150 klein (≈ 3 · 10⁻⁵), nur ≈ 3.500-mal über "fehlt" (10⁻⁸)
        assertTrue(profile.getValue("en") > 0.9)
        // 5 Wortpaare nach Deutsch (je Gelegenheit ≈ 1), beim letzten neu gewürfelt
        assertTrue(core.meant.pointsOf(LanguageHmm.chanceKey("de"), 0L, config.halfLifeDays) > 4.9)
        assertTrue(core.meant.pointsOf(LanguageHmm.redrawKey("de"), 0L, config.halfLifeDays) > 0.9)
    }

    /**
     * Nachbau mit Zufallsfolge (fester Startwert): wahre Werte b de 0,95, en 0,8, π de 70 %, en 30 %; Wörter teils mehrdeutig; Lernen laufend.
     * Geprüft werden die Wechsel-Wahrscheinlichkeiten P(a → c) = (1 − b_a) × π_c, nur sie bestimmen die Vorhersage.
     * WHY nicht b und π einzeln: bei 2 Sprachen ist "neu gewürfelt, gleiche Sprache" von "geblieben" nicht unterscheidbar; mehrere (b, π)
     *     ergeben dieselben Wechsel.  Mit festen wahren Werten stimmen die Zähler genau (Nachbau 2026-12-15); beim laufenden Lernen
     *     weichen die Wechsel um bis ≈ 15 % ab (Zähler nur vorwärts gerechnet, ohne spätere Wörter).
     */
    @Test fun learnedSwitchesMatchSimulatedSequence() {
        val trueModel = LanguageModel(stay = mapOf("de" to 0.95, "en" to 0.8), shares = mapOf("de" to 0.7, "en" to 0.3))
        // je Sprache 60 % eindeutige Wörter, 40 % das Wort "beide" (in beiden Wörterbüchern gleich häufig)
        val emissions: Map<String, Map<String, Double>> = trueModel.shares.keys.associateWith { mapOf("$it-wort" to 0.6, "beide" to 0.4) }
        val random = kotlin.random.Random(42)
        fun draw(weights: Map<String, Double>): String {
            val x: Double = random.nextDouble()
            var sum = 0.0
            return weights.entries.first { sum += it.value; x < sum }.key
        }
        val counters: MutableMap<String, Double> = mutableMapOf()
        var state: String = draw(trueModel.shares)
        var posterior: Map<String, Double> = emptyMap()
        repeat(100_000) { index ->
            if (index > 0 && random.nextDouble() >= trueModel.stay.getValue(state)) state = draw(trueModel.shares)
            val word: String = draw(emissions.getValue(state))
            val likelihood: Map<String, Double> = emissions.mapValues { it.value[word] ?: config.languageAbsentShare }
            val learned: LanguageModel = LanguageHmm.model(trueModel.shares.keys, { counters[it] ?: 0.0 }, config)
            val step: LanguageStep = LanguageHmm.observe(posterior, learned, likelihood)
            step.counts.forEach { (key, value) -> counters[key] = (counters[key] ?: 0.0) + value }
            posterior = step.posterior
        }
        val learned: LanguageModel = LanguageHmm.model(trueModel.shares.keys, { counters[it] ?: 0.0 }, config)
        fun switch(model: LanguageModel, from: String, to: String): Double = (1.0 - model.stay.getValue(from)) * model.shares.getValue(to)
        listOf("de" to "en", "en" to "de").forEach { (from, to) ->
            val expected: Double = switch(trueModel, from, to)
            assertEquals(expected, switch(learned, from, to), 0.15 * expected, "$from → $to")
        }
    }
}
