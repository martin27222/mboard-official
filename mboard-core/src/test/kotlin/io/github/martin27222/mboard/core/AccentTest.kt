// WHAT: Vergessenes Zusatzzeichen (Brainstorm 2026-12-22, B): "u" statt "ü", "s" statt "ß" als eigener Fehler mit eigener, schnell lernender Quote.
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

class AccentTest {
    private val config: CoreConfig = TEST_CONFIG
    private val p: ProbabilityConfig = config.probability
    private val halfLife: Double = config.halfLifeDays

    /** Tastatur ohne eigene Umlaut-Tasten (Umlaute durch langes Drücken). */
    private val keys: Map<Char, KeyPoint> = listOf("qwertzuiop" to 0.5, "asdfghjkl" to 1.0, "yxcvbnm" to 2.0)
        .flatMapIndexed { row, (letters, start) -> letters.mapIndexed { i, c -> c to KeyPoint(start + i, row + 0.5) } }.toMap()

    private fun MBoardCore.factor(typed: String, candidate: String, touch: TouchInput? = null): Double =
        ErrorModel(typos, meant, corrections, spreads = null, nowMs = 0L, phaseFactor = 1.0, config = config, languagesOf = { emptyMap() }) { 0.0 }
            .weigh(typed, candidate, touch, atSentenceStart = false).weight.factor

    private fun touch(length: Int, layout: Map<Char, KeyPoint> = keys): TouchInput = TouchInput(List(length) { null }, layout)

    @Test fun baseLetters() {
        assertEquals(listOf('a', 'o', 'u', 's', 'a', 'e', 'i', 'o', 'u', 'o', 'u', 'n'), Accents.LETTERS.map { Accents.baseOf(it) })
        listOf('a', 'z', '3', ' ', '-').forEach { assertNull(Accents.baseOf(it)) }
    }

    @Test fun startsAtOwnRateNotAtNeighbourKey() {
        val core: MBoardCore = newCore(config = config)
        listOf("musste" to "müsste", "gros" to "groß", "ano" to "año").forEach { (typed, meant) ->
            assertEquals(p.accentForgotten, core.factor(typed, meant), 1e-12, meant)
        }
    }

    @Test fun learnsWithinAFewDozenLetters() {
        val core: MBoardCore = newCore(config = config)
        core.meant.add("ü", 100.0, MeantObservation.PLAIN, 0L, halfLife)
        core.typos.add(listOf(Edit.Replaced('u', 'ü', 'm')), 10.0, 0L, halfLife)
        val pooled: Double = (10.0 + 20.0 * 0.05) / 120.0
        assertEquals((10.0 + 20.0 * pooled) / 120.0, core.factor("musste", "müsste"), 1e-12)
        // "ö" ohne eigene Zählung: gemeinsame Quote
        assertEquals(pooled, core.factor("konnte", "könnte"), 1e-12)
    }

    @Test fun transcriptionIsNoForgottenAccent() {
        // Gegenprüfung 2026-12-22: 30-mal "grosse" -> "große" hob "uber" -> "über" von 0,05 auf 0,62
        val core: MBoardCore = newCore(config = config)
        repeat(30) { core.commit("grosse", "große") }
        assertEquals(p.accentForgotten, core.factor("uber", "über"), 1e-12)
        assertTrue(core.factor("gros", "groß") <= p.accentForgotten)
        assertTrue(core.factor("grosse", "große") > 2 * p.substituteNear)
    }

    @Test fun wrongKeyOfAccentIsJudgedFromItsBaseKey() {
        val core: MBoardCore = newCore(config = config)
        // "ä" liegt auf a: "s" ist Nachbar von a, "o" nicht
        assertEquals(p.accentForgotten * p.substituteNear, core.factor("wsre", "wäre", touch(4)), 1e-15)
        // WHY Schranke: "ä fehlt + o zu viel" ist hier die wahrscheinlichere Zerlegung
        assertTrue(core.factor("wore", "wäre", touch(4)) < p.accentForgotten * p.substituteNear / 1.5)
    }

    @Test fun ownAccentKeyIsAKeyLikeAnyOther() {
        val core: MBoardCore = newCore(config = config)
        val withKey: Map<Char, KeyPoint> = keys + ('ü' to KeyPoint(10.5, 0.5))
        assertEquals(p.substituteFar, core.factor("musste", "müsste", touch(6, withKey)), 1e-15)
    }

    @Test fun accentByAccidentIsRare() {
        assertEquals(p.substituteFar, newCore(config = config).factor("müsste", "musste", touch(6)), 1e-15)
    }

    @Test fun forgottenUmlautIsCorrectedAndEquallyFrequentWordStays() {
        val dicts: LanguageSource = frequencies("de" to mapOf("der" to 216, "für" to 195, "musste" to 151, "müsste" to 152))
        val core: MBoardCore = newCore(config = config).also { it.addOwnVocabulary(setOf("für", "musste", "müsste"), halfLife) }
        assertEquals(Decision.Correct("für"), core.decide(input("fur", suggestions = listOf("für")), dicts))
        assertEquals(Decision.KeepTyped, core.decide(input("musste", suggestions = listOf("müsste")), dicts))
        assertTrue(core.factor("musste", "müsste") < 0.5)
    }

    @Test fun accentTypedForOtherLetterNeedsLongPressAndWrongKey() {
        // Messung 2026-12-22: "Guß" -> "Gut" (gemeint "Gruß"), "wäe" -> "wie": zählte wie eine Nachbartaste
        val core: MBoardCore = newCore(config = config)
        assertTrue(core.factor("Guß", "Gut", touch(3)) < p.substituteNear / 1_000.0)
        // "ä" statt "ö": richtig lange gedrückt, falsche Grundtaste (a und o liegen weit auseinander)
        assertEquals(p.substituteFar, core.factor("häre", "höre", touch(4)), 1e-12)
        // Gegenprüfung 2026-12-22: mit Fingerpunkt zählte "ó statt ö" (dieselbe Grundtaste) als kein Fehler (Faktor 1)
        listOf("kór" to "kör", "könyv" to "kőnyv", "már" to "mär").forEach { (typed, meant) ->
            val onKeys = TouchInput(typed.map { keys[Accents.baseOf(it) ?: it] }, keys)
            val withPoints = ErrorModel(core.typos, core.meant, core.corrections, core.fingers.spreads(Posture.PORTRAIT, p.defaultSpread), nowMs = 0L, phaseFactor = 1.0, config = config, languagesOf = { emptyMap() }) { 0.0 }
            assertEquals(p.substituteFar, withPoints.weigh(typed, meant, onKeys, atSentenceStart = false).weight.factor, 1e-12, meant)
        }
    }

    @Test fun accentTypedOnItsOwnKeyCountsAsThatKey() {
        // Gegenprüfung 2027-01-01: der Punkt auf der Taste "ä" zählte gegen die Taste "a" ("ä statt ñ": Faktor bis 1e203, "spät" -> "épít")
        val umlauts: Map<Char, KeyPoint> = listOf("qwertzuiopü" to 0.5, "asdfghjklöä" to 1.0, "yxcvbnm" to 2.0)
            .flatMapIndexed { row, (letters, start) -> letters.mapIndexed { i, c -> c to KeyPoint(start + i, row + 0.5) } }.toMap()
        val core: MBoardCore = newCore(config = config)
        val model = ErrorModel(core.typos, core.meant, core.corrections, core.fingers.spreads(Posture.PORTRAIT, p.defaultSpread), nowMs = 0L, phaseFactor = 1.0, config = config, languagesOf = { emptyMap() }) { 0.0 }
        val factor: Double = model.weigh("spät", "spñt", TouchInput("spät".map { umlauts[it] }, umlauts), atSentenceStart = false).weight.factor
        assertTrue(factor < p.substituteNear, factor.toString())
    }

    @Test fun forgottenAccentWinsOnKeyboardWithoutAccentKeys() {
        assertEquals(Decision.Correct("für"), accentCase("fur", "für", "fuhr", prev = "Danke"))
        assertEquals(Decision.Correct("müssen"), accentCase("mussen", "müssen", "mussten"))
    }

    private fun accentCase(typed: String, vararg suggestions: String, prev: String? = null): Decision {
        val core: MBoardCore = newCore(config = config)
        core.words.add("qqqqqqqq", 16_000.0 - core.addOwnVocabulary(emptySet(), halfLife), 0L, halfLife, emptyMap())
        return core.decide(input(typed, suggestions = suggestions.toList(), prev = prev, touch = touch(typed.length)),
            frequencies("de" to mapOf("für" to 235, "fuhr" to 167, "müssen" to 208, "mussten" to 176, "Danke" to 151)))
    }
}
