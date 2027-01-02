// WHAT: Fälle der entfernten Punkte-Regeln (F8) im Wahrscheinlichkeitsmodell, mit Wörterbuch-Häufigkeiten und realistischem N.
// WHY: eigene Datei: ohne Häufigkeiten (NO_LANGUAGES) entschiede das leere Setup statt des Modells (Gegenprüfung F8, R1).
package io.github.martin27222.mboard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormerRuleCasesTest {
    private val config: CoreConfig = TEST_CONFIG

    // WHY ohne Messwert: Größenordnung wie die Werte in ProbabilityTest
    private val dicts: LanguageSource = frequencies(
        "de" to mapOf(
            "der" to 216, "die" to 211, "und" to 213, "das" to 195, "Haus" to 137, "haus" to 137, "Hans" to 134, "Tippfehler" to 90,
            "Morgen" to 170, "guten" to 160, "hallo" to 150, "außer" to 175,
        ),
        "en" to mapOf("the" to 222, "is" to 200),
    )
    private val sentence: List<String> = listOf("der", "die", "und", "das", "der")

    /** QWERTZ-Tastenmitten (Tasten-Einheiten), wie in ProbabilityTest. */
    private val qwertz: Map<Char, KeyPoint> = listOf("qwertzuiopü" to 0.5, "asdfghjklöä" to 0.75, "yxcvbnm" to 1.25)
        .flatMapIndexed { row, (letters, start) -> letters.mapIndexed { i, c -> c to KeyPoint(start + i, row + 0.5) } }
        .toMap()

    /** Kern mit N ≈ 20.000 eigenen Punkten samt Wortschatz, deutscher Satz davor. */
    private fun core(own: Map<String, Double> = emptyMap(), cfg: CoreConfig = config): MBoardCore {
        val core: MBoardCore = newCore(config = cfg)
        val vocabulary: Double = core.addOwnVocabulary(own.keys.map { it.lowercase() }.toSet() + sentence, cfg.halfLifeDays)
        // WHY Füllwort ohne ähnliche Wörter: macht N realistisch, ohne Kandidat zu sein
        core.words.add("qqqqqqqq", 20_000.0 - vocabulary, 0L, cfg.halfLifeDays, emptyMap())
        own.forEach { (word, points) -> core.words.add(word, points, 0L, cfg.halfLifeDays, emptyMap()) }
        sentence.forEach { core.type(it, known = sentence.toSet(), languages = dicts) }
        return core
    }

    private fun touch(typed: String): TouchInput = TouchInput(typed.map { null }, qwertz)

    // Vorgabe Nutzer 2026-12-14 (Sperre "mehrere Großbuchstaben" entfernt): "abce" wird korrigiert; groß getippt "ABCE" bleibt im Modell
    // stehen (Großschreibung im Wort ist ein eigener, seltener Schritt).  WHY geändert (F8, dem Nutzer gemeldet): Punkte-Modell gab "Abcd".
    @Test fun ownWordWithCapitalsTyped() {
        assertEquals(Decision.Correct("abcd"), core(mapOf("abcd" to 5.0)).decide(input("abce", touch = touch("abce")), dicts))
        assertEquals(Decision.KeepTyped, core(mapOf("abcd" to 5.0)).decide(input("ABCE", touch = touch("ABCE")), dicts))
    }

    // Regel "einmal getippt schützt nicht": im Modell reicht 1 eigener Punkt gegen 1 Tippfehler.  WHY geändert (F8, dem Nutzer gemeldet).
    @Test fun wordTypedOnceAgainstOriginalCorrection() {
        assertEquals(Decision.Correct("Tippfehler"), core().decide(input("Tipfehler", original = "Tippfehler"), dicts))
        assertEquals(Decision.KeepTyped, core(mapOf("Tipfehler" to 1.0)).decide(input("Tipfehler", original = "Tippfehler"), dicts))
    }

    // Regel "Paar schützt das Getippte nicht": ebenso, 1 eigener Punkt hält "Morgne" auch nach "guten".  WHY geändert (F8, dem Nutzer gemeldet).
    @Test fun wordTypedOnceAfterPairWord() {
        assertEquals(Decision.Correct("Morgen"), core().decide(input("Morgne", original = "Morgen", prev = "guten"), dicts))
        assertEquals(Decision.KeepTyped, core(mapOf("Morgne" to 1.0)).decide(input("Morgne", original = "Morgen", prev = "guten"), dicts))
    }

    // Gespräch Nutzer 2026-12-15: stehen gelassenes "Morgne" wird nach 1 Korrektur von Hand wieder korrigiert
    @Test fun keptTypoIsCorrectedAgainAfterHandCorrection() {
        val core: MBoardCore = core()
        val morgne: DecisionInput = input("Morgne", original = "Morgen", prev = "guten")
        core.type("Morgne", prev = "guten")
        assertEquals(Decision.KeepTyped, core.decide(morgne, dicts))
        core.onUnlearned("Morgne", 0L)
        core.type("Morgen", prev = "guten")
        assertEquals(Decision.Correct("Morgen"), core.decide(morgne, dicts))
    }

    // Gespräch Nutzer 2026-12-15: zurückgenommenes "Ausser" wird nach Korrekturen von Hand wieder zu "Außer".
    // WHY Standard "bewusst nach Bayes": mit festem Faktor B blieb "Ausser" auch nach 6 Korrekturen stehen.
    @Test fun revertedWordIsCorrectedAgainAfterHandCorrections() {
        val core: MBoardCore = core()
        core.autoCorrectRevertAndContinue(typed = "Ausser", corrected = "Außer", finalWord = "Ausser")
        val ausser: DecisionInput = input("Ausser", original = "Außer")
        assertEquals(Decision.KeepTyped, core.decide(ausser, dicts))
        repeat(2) {
            core.commit("Ausser", "Ausser")
            core.onUnlearned("Ausser", 0L)
            core.type("Außer")
        }
        assertEquals(Decision.Correct("Außer"), core.decide(ausser, dicts))
    }

    // README_MBOARD_CORE: gültiges "Haus" nie auf eigenes "Hans" umbiegen; im Modell über die Wörterbuch-Häufigkeit erfüllt
    @Test fun validDictionaryWordStaysDespiteOwnNeighbour() {
        assertEquals(Decision.KeepTyped, core(mapOf("Hans" to 5.0)).decide(input("Haus", typedInDictionary = true), dicts))
    }

    // Anlass TouchTest: Finger nahe "a" → eigenes "haus"
    @Test fun ownWordOnTheNeighbourKeyWins() {
        val input: DecisionInput = input("hsus", suggestions = emptyList(), touch = TouchInput(listOf(null, KeyPoint(1.6, 1.5), null, null), qwertz))
        assertEquals(Decision.Correct("haus"), core(mapOf("haus" to 3.0)).decide(input, dicts))
    }

    private fun keyDistanceOf(cfg: CoreConfig): Double? {
        val core: MBoardCore = core(mapOf("haus" to 3.0), cfg)
        val input: DecisionInput = input("hsus", suggestions = emptyList(), touch = TouchInput(listOf(null, KeyPoint(1.6, 1.5), null, null), qwertz))
        val language = LanguageContext(LanguageShares.NONE, dicts)
        val details: ProbabilityDetails = checkNotNull(Scoring.explain(input, core.scoringData(language), cfg, false).details)
        val haus: ProbabilityCandidate = details.candidates.first { it.word == "haus" }
        return haus.typo.edits.firstNotNullOfOrNull { it.keyDistance }
    }

    // Satzanfang: Ziel des Originals wird großgeschrieben (vorher nur mit Punkte-Modell geprüft)
    @Test fun sentenceStartCapitalizesOriginalCorrection() {
        assertEquals(Decision.Correct("Hallo"), core().decide(input("hsllo", original = "hallo", atSentenceStart = true), dicts))
    }

    // Baustein "Tipp-Ort" aus → Fingerpunkt zählt nicht (keine Glockenkurve, kein Abstand im Protokoll)
    @Test fun touchSwitchOffIgnoresFingerPoint() {
        assertNotNull(keyDistanceOf(config))
        assertNull(keyDistanceOf(config.copy(touchEnabled = false)))
    }

    // Baustein "Sprache" aus → keine Sprachlage in der Entscheidung
    @Test fun languageSwitchOffLeavesNoLanguageShares() {
        fun sharesOf(cfg: CoreConfig): LanguageShares {
            val core: MBoardCore = core(cfg = cfg.copy(decisionLogEnabled = true))
            core.decide(input("hsllo", original = "hallo"), dicts)
            core.commit("hsllo", "hallo")
            return core.decisionLog.decided().first().report.languages
        }
        assertTrue(sharesOf(config).shares.isNotEmpty())
        assertEquals(LanguageShares.NONE, sharesOf(config.copy(languageEnabled = false)))
    }

    // Einstellung "Vorschläge des Originals": 1 = nur sein Korrekturziel wird gewogen
    @Test fun originalSuggestionsLimit() {
        val input: DecisionInput = input("hsllo", original = "Hans", suggestions = listOf("Hans", "hallo"))
        assertEquals(Decision.Correct("hallo"), core().decide(input, dicts))
        // WHY Suche mit mehreren Tippfehlern aus: sie findet das eigene Wort "halle" (2 Fehler); der Fall prüft nur die Grenze der Vorschläge
        assertEquals(Decision.KeepTyped, core(cfg = NO_TYPO_SEARCH.copy(originalSuggestionsConsidered = 1)).decide(input, dicts))
    }
}
