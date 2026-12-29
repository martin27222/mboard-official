// WHAT: Schranken der Schätzungen (ProbabilityConfig.negligibleShare): Gewichte bleiben wie ohne Schranke, bis auf höchstens ε.
package io.github.martin27222.mboard.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

class NegligibleShareTest {
    /** Wörterbücher mit Formen, deren Geschwister die Beugungs-Schätzung in DE und HU auslösen. */
    private val plain: LanguageSource = frequencies(
        "de" to mapOf("die" to 254, "Zeit" to 180, "Rechner" to 120, "rechnen" to 140, "Rechen" to 90, "Haus" to 175, "Häuser" to 140, "definitiv" to 130,
            "Schule" to 160, "Vorgänger" to 120, "Tür" to 150),
        "hu" to mapOf("ház" to 200, "házak" to 150, "kert" to 170, "fa" to 160, "definitív" to 90, "rech" to 30),
    )

    /** Abfragen je Sprache ([LanguageSource.frequencyIn]); zeigt, dass die Schranken überhaupt etwas weglassen. */
    private var lookups: Int = 0
    private val dicts = LanguageSource(plain.available, plain.frequenciesOf, { word, l -> lookups++; plain.frequencyIn(word, l) }, plain.ngramFrequenciesOf, plain.dictionaryVersion)

    /** Satz Deutsch, Ungarisch winzig wie am Gerät (Protokoll 2026-12-24). */
    private val language = LanguageContext(LanguageShares(mapOf("de" to 0.9998, "hu" to 0.0001, "en" to 0.0001)), dicts)

    private fun weights(epsilon: Double, lambda: Double, typed: String, suggestions: List<String>): Pair<Double, Map<String, Double>> {
        val config: CoreConfig = TEST_CONFIG.copy(probability = TEST_CONFIG.probability.copy(negligibleShare = epsilon, frequencyExponent = lambda))
        val core: MBoardCore = newCore(config = config, compounds = SHIPPED_COMPOUNDS.filterKeys { it in setOf("de", "hu") },
            endings = SHIPPED_ENDINGS.filterKeys { it in setOf("de", "hu") })
        core.addOwnVocabulary(except = emptySet(), config.halfLifeDays)
        val details: ProbabilityDetails = ProbabilityModel.explain(input(typed, prev = "die", suggestions = suggestions), core.scoringData(language), config, false)
            .details ?: error("Rechnung erwartet")
        return details.typedWeight to details.candidates.associate { it.word to it.weight }
    }

    /**
     * Je Kandidat höchstens ≈ λ × ε relativ oder ε × Bezug (größeres von Getipptem und bestem Kandidaten, [ProbabilityModel.explain]), je
     *     weggelassener Teil; beim Getippten ε × Bezug ÷ X; 10 × ε als Spielraum für mehrere Teile.  Ein weggelassener Kandidat (Suche mit Untergrenze,
     *     [Weighing.keys]) wiegt höchstens so viel.
     * WHY mehrere λ: die Untergrenze hängt von λ ab ([ProbabilityConfig.negligibleFrom]), λ ist einstellbar (Gegenprüfung 2026-12-24).
     */
    @Test fun weightsMatchUnboundedWithinEpsilon() {
        listOf(1.0, 0.5, 0.1, 2.0).forEach { lambda -> assertWithinEpsilon(lambda) }
    }

    private fun assertWithinEpsilon(lambda: Double) {
        val epsilon: Double = TEST_CONFIG.probability.negligibleShare
        var exactLookups = 0
        var boundedLookups = 0
        listOf(
            "rechenzei" to listOf("Rechenzeit", "Rechner", "rechnen"), "Rechenzeiten" to listOf("Rechenzeit", "Rechner"),
            "defiiriv" to listOf("definitiv", "definitív"), "Schulvorgänger" to listOf("Schule"), "Haustür" to listOf("Haus", "Häuser"),
            "házakban" to listOf("házak", "ház"), "kertház" to listOf("kert", "ház"),
        ).forEach { (typed, suggestions) ->
            lookups = 0
            val (typedExact, exact) = weights(0.0, lambda, typed, suggestions)
            exactLookups += lookups
            lookups = 0
            val (typedBounded, bounded) = weights(epsilon, lambda, typed, suggestions)
            boundedLookups += lookups
            val limit: Double = 10 * epsilon * maxOf(1.0, lambda)
            val reference: Double = maxOf(typedExact, exact.values.maxOrNull() ?: 0.0)
            val ratio: Double = TEST_CONFIG.probability.correctionRatio
            assertTrue(abs(typedBounded - typedExact) <= limit * maxOf(typedExact, reference / ratio), "λ $lambda, $typed: Getipptes $typedExact -> $typedBounded")
            assertTrue(exact.keys.containsAll(bounded.keys), "λ $lambda, $typed: neue Kandidaten ${bounded.keys - exact.keys}")
            exact.forEach { (word, weight) ->
                val other: Double = bounded[word] ?: 0.0
                assertTrue(abs(other - weight) <= limit * maxOf(weight, reference), "λ $lambda, $typed → $word: $weight -> $other")
            }
        }
        // WHY nur „weniger“: die kleinen Test-Wörterbücher machen die Schranke der seltenen Sprache weit (N_S klein), am Gerät entfallen ≈ 85 %
        assertTrue(boundedLookups < exactLookups, "λ $lambda: Schranken lassen nichts weg ($exactLookups -> $boundedLookups Abfragen)")
    }
}
