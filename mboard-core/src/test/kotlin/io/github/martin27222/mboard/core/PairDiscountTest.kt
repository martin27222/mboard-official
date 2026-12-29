// WHAT: Wort davor: ein einziges gesehenes Paar darf nicht entscheiden (Protokolle Nutzer 2026-12-21, Release .143+).
// WHY: Faktoren und Punkte aus dem Protokoll statt nachgetippt: geprüft wird nur die Formel "mit Wort davor", nicht das Vertippen.
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

class PairDiscountTest {
    private val config: CoreConfig = TEST_CONFIG

    /** Formel bis 2026-12-21: ohne Abschlag, K = 5. */
    private val before: CoreConfig = config.copy(probability = config.probability.copy(pairPrior = 5.0, pairDiscount = 0.0))

    private val halfLife: Double = config.halfLifeDays

    /** f so, dass 3 % × 1,07^(f − 216) den Anteil im Protokoll trifft; [ngrams] = Anteil nach dem Wort davor. */
    private val dicts: LanguageSource = frequencies(
        "de" to mapOf(
            "der" to 216, "musste" to 151, "müsste" to 133, "Idee" to 140, "Ideen" to 132, "wäre" to 164, "Wäre" to 164,
            "Feature" to 96, "zieh" to 126, "worden" to 165, "werden" to 195,
        ),
        ngrams = mapOf("de" to mapOf("bessere Idee" to 189, "korrigiert worden" to 181, "korrigiert werden" to 208)),
    )

    private val compounds: Map<String, CompoundTable> = SHIPPED_COMPOUNDS.filterKeys { it == "de" }

    /**
     * Wie im Protokoll: N = 16.000 eigene Punkte, [own] Wörter, nach [prev] die [pairs] und dazu so viele andere Folgewörter
     * ([otherFollowers]), dass [pairsTotal] Punkte zusammenkommen.  WHY Zahl der Folgewörter angenommen: sie steht nicht im Protokoll.
     */
    private fun model(
        typed: String, own: Map<String, Double>, prev: String, pairs: Map<String, Double>, pairsTotal: Double, otherFollowers: Int, cfg: CoreConfig,
    ): FrequencyModel {
        val core: MBoardCore = newCore(config = cfg, compounds = compounds, endings = SHIPPED_ENDINGS.filterKeys { it == "de" })
        core.words.add("qqqqqqqq", 16_000.0 - own.values.sum(), 0L, halfLife, emptyMap())
        own.forEach { (word, points) -> core.words.add(word, points, 0L, halfLife, emptyMap()) }
        pairs.forEach { (word, points) -> core.pairs.add(prev, word, points, 0L, halfLife) }
        val rest: Double = pairsTotal - pairs.values.sum()
        (0 until otherFollowers).forEach { i ->
            core.pairs.add(prev, "folge" + ('a' + i / 26) + ('a' + i % 26), rest / otherFollowers, 0L, halfLife)
        }
        val language = LanguageContext(LanguageShares(mapOf("de" to 1.0)), dicts)
        return FrequencyModel(input(typed, prev = prev), core.scoringData(language), cfg)
    }

    /** Gewicht des Kandidaten ÷ Gewicht des Getippten; [factor] = Vertippen aus dem Protokoll.  Korrigiert wird ab X = 2. */
    private fun FrequencyModel.ratio(candidate: String, factor: Double): Double =
        factor * ofCandidate(candidate).value / ofTyped(0.0, 0.0).value

    @Test fun oneSeenPairDoesNotReplaceEquallyFrequentWord() {
        // "ich musste" -> "müsste": beide Wörter gleich häufig, "ich müsste" einmal gesehen
        val ratios: (CoreConfig, Int) -> Double = { cfg, others ->
            model("musste", mapOf("musste" to 6.4, "müsste" to 8.7), "ich", mapOf("müsste" to 0.90), 281.56, others, cfg).ratio("müsste", 5.23e-2)
        }
        assertTrue(ratios(before, 100) > 2.0, "vorher ${ratios(before, 100)}")
        listOf(60, 100, 200).forEach { assertTrue(ratios(config, it) < 1.0, "$it Folgewörter: ${ratios(config, it)}") }
    }

    @Test fun oneSeenPairDoesNotReplaceDictionaryPair() {
        // "bessere Idee" -> "Ideen"
        val ratios: (CoreConfig) -> Double = { cfg ->
            model("Idee", mapOf("Idee" to 14.8, "Ideen" to 6.4), "bessere", mapOf("Ideen" to 0.97), 1.91, 1, cfg).ratio("Ideen", 5.85e-2)
        }
        assertTrue(ratios(before) > 2.0, "vorher ${ratios(before)}")
        assertTrue(ratios(config) < 1.0, "jetzt ${ratios(config)}")
    }

    @Test fun oneSeenPairDoesNotCapitalizeWord() {
        // "quadratisches wäre" -> "Wäre"
        val ratios: (CoreConfig) -> Double = { cfg ->
            model("wäre", mapOf("wäre" to 55.9, "Wäre" to 2.4), "quadratisches", mapOf("Wäre" to 0.99), 0.99, 0, cfg).ratio("Wäre", 8.0e-2)
        }
        assertTrue(ratios(before) > 2.0, "vorher ${ratios(before)}")
        assertTrue(ratios(config) < 1.0, "jetzt ${ratios(config)}")
    }

    @Test fun twiceSeenPairBeatsNewCompound() {
        // "das ziehfeature" -> "das Feature" (4 Buchstaben zu viel).  WHY gegen "Ziehfeature" statt gegen das klein Getippte (seit 2026-12-22):
        // klein ist ein neues Nomen unwahrscheinlich (P(Schreibweise | letzter Teil)); die vergessene Umschalttaste haben beide gemeinsam
        val ratios: (CoreConfig, Int) -> Double = { cfg, others ->
            val model: FrequencyModel = model("ziehfeature", mapOf("Feature" to 14.6), "das", mapOf("Feature" to 1.84), 320.06, others, cfg)
            4.32e-10 * model.ofCandidate("Feature").value / model.ofCandidate("Ziehfeature").value
        }
        assertTrue(ratios(before, 100) > 2.0, "vorher ${ratios(before, 100)}")
        // Erwartung Nutzer: "das Ziehfeature".  Kurz am 2026-12-24 "das Feature" (Teile mit (n + 1) ÷ (N + Formen) geglättet); jetzt gezählte
        //     Glättung und eigenes "Feature" (14,6 Punkte) als Teil ([OwnParts]); ohne eigenen Wortschatz (β = 0) gewinnt "das Feature"
        listOf(60, 100, 200).forEach { assertTrue(ratios(config, it) < 1.0, "$it Folgewörter: ${ratios(config, it)}") }
        val tableOnly: CoreConfig = config.copy(probability = config.probability.copy(compoundOwnExponent = 0.0))
        assertTrue(ratios(tableOnly, 100) > 1.0, "nur Tabelle: ${ratios(tableOnly, 100)}")
    }

    @Test fun fingerPointBeatsFrequentPair() {
        // "korrigiert wo4ren" -> "worden" statt "werden": der Fingerpunkt spricht 230-mal stärker für "worden"
        val worden = 5.09e-3
        val werden = 2.24e-5
        val lead: (CoreConfig, Int) -> Double = { cfg, others ->
            val m: FrequencyModel = model("woooren", mapOf("werden" to 64.8, "worden" to 1.79), "korrigiert", mapOf("werden" to 4.42), 12.48, others, cfg)
            worden * m.ofCandidate("worden").value / (werden * m.ofCandidate("werden").value)
        }
        assertTrue(lead(before, 5) < 1.0, "vorher ${lead(before, 5)}")
        listOf(1, 5, 8).forEach { assertTrue(lead(config, it) > 1.0, "$it Folgewörter: ${lead(config, it)}") }
    }

    @Test fun oftenSeenPairStillDecides() {
        // 30-mal "ich müsste", nie "ich musste": jetzt ist es ein Muster, kein Zufall
        val m: FrequencyModel = model("musste", mapOf("musste" to 6.4, "müsste" to 38.0), "ich", mapOf("müsste" to 30.0), 281.56, 100, config)
        assertTrue(m.ratio("müsste", 5.23e-2) > 2.0)
    }

    @Test fun fadedPairLeavesItsWholeMassToTheBase() {
        // Paare 2,0 und 0,4 (unter D): abgezogen wird 0,75 + 0,4, nicht 2 × 0,75
        val m: FrequencyModel = model("musste", mapOf("musste" to 6.4, "müsste" to 8.7), "bald", mapOf("müsste" to 0.4), 2.4, 1, config)
        val withoutPair: FrequencyModel = model("musste", mapOf("musste" to 6.4, "müsste" to 8.7), "bald", emptyMap(), 0.0, 0, config)
        listOf("müsste", "musste").forEach { word ->
            assertEquals((20.0 + 0.75 + 0.4) / (2.4 + 20.0) * withoutPair.ofCandidate(word).value, m.ofCandidate(word).value, 1e-12)
        }
    }

    @Test fun discountedMassGoesToWordsWithoutPair() {
        // Summe über alle Wörter bleibt 1: abgezogen wird genau, was die Häufigkeit ohne Wort davor dazubekommt; auch bei verblassten Paaren
        val points: List<Double> = listOf(3.0, 1.0, 0.4)
        val bases: List<Double> = listOf(0.2, 0.3, 0.1, 0.4) // das letzte Wort ohne Paar
        val context = PairContext("davor", points.sum(), points.sumOf { minOf(it, 0.75) }, discount = 0.75)
        assertEquals(1.0, (points + 0.0).zip(bases).sumOf { (pair, base) -> context.mixed(pair, base, prior = 20.0) }, 1e-12)
    }
}
