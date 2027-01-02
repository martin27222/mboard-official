// WHAT: Bewusst hingenommene Fehlentscheidungen (Protokolle und Vorgabe Nutzer 2026-12-22): das Modell rechnet richtig, die Absicht war die seltenere.
// WHY: als Test: zeigt, wenn eine Änderung am Modell diese Fälle kippt.  Kippt einer zur gewollten Seite: Erwartung anpassen (mit WHY).
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

class AcceptedExceptionsTest {
    private val config: CoreConfig = TEST_CONFIG

    /** f so, dass 3 % × 1,07^(f − 216) den Anteil im Protokoll trifft. */
    private val dicts: LanguageSource = frequencies("de" to mapOf("der" to 216, "Core" to 73, "Score" to 87, "uns" to 201, "und" to 212, "benutzerfreundlich" to 80))
    private val language = LanguageContext(LanguageShares(mapOf("de" to 1.0)), dicts)

    /** Kern mit [total] eigenen Punkten wie auf dem Gerät. */
    private fun coreWith(total: Double, own: Map<String, Double>): MBoardCore {
        val core: MBoardCore = newCore(config = config)
        val vocabulary: Double = core.addOwnVocabulary(own.keys.map { it.lowercase() }.toSet(), config.halfLifeDays)
        core.words.add("qqqqqqqq", total - own.values.sum() - vocabulary, 0L, config.halfLifeDays, emptyMap())
        own.forEach { (word, points) -> core.words.add(word, points, 0L, config.halfLifeDays, emptyMap()) }
        return core
    }

    /** Gewicht des Kandidaten ÷ Gewicht des Getippten; [factor] = Vertippen aus dem Protokoll. */
    private fun MBoardCore.ratio(typed: String, prev: String?, candidate: String, factor: Double, deliberate: Double = 0.0): Double {
        val model = FrequencyModel(input(typed, prev = prev), scoringData(language), config)
        return factor * model.ofCandidate(candidate).value / model.ofTyped(0.0, deliberate).value
    }

    @Test fun rareEnglishWordLosesAgainstOwnWord() {
        // "Core" -> "Score" (s fehlt): nie selbst getippt gegen 13 eigene Punkte; Protokoll 3,4-fach.  Einmal zurückholen hilft
        val core: MBoardCore = coreWith(14_681.0, mapOf("Score" to 13.15))
        assertTrue(core.ratio("Core", null, "Score", 7.70e-3) > config.probability.correctionRatio)
        core.words.add("Core", 5.0, 0L, config.halfLifeDays, emptyMap())
        assertTrue(core.ratio("Core", null, "Score", 7.70e-3) < config.probability.correctionRatio)
    }

    @Test fun validWordLosesWhenFingerIsNearerToTheOtherKey() {
        // "treffen uns" -> "und": Finger näher an d als an s (149 %); Protokoll 7,5-fach
        val core: MBoardCore = coreWith(16_302.0, mapOf("und" to 430.06, "uns" to 3.70))
        assertTrue(core.ratio("uns", "treffen", "und", 1.49) > config.probability.correctionRatio)
    }

    @Test fun sevenTyposInAnOwnWordAreFound() {
        // "benuzterfeuenlciuz": gekippt zur gewollten Seite (2027-01-01): eigene Wörter stehen in der Suche mit beliebig vielen Fehlern
        //     ([TypoSearch]); vorher KeepTyped, weil die eigene Suche höchstens 4 Fehler zuließ
        val core: MBoardCore = coreWith(16_302.0, mapOf("benutzerfreundlich" to 5.0))
        val report: DecisionReport = Scoring.explain(input("benuzterfeuenlciuz"), core.scoringData(language), config)
        assertEquals(Decision.Correct("benutzerfreundlich"), report.decision)
    }
}
