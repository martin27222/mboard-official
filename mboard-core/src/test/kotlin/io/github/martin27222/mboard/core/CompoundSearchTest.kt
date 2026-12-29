// WHAT: Suche nach neuen Zusammensetzungen mit einem Tippfehler und nach "Leertaste statt Buchstabe" (Protokolle Nutzer 2026-12-21).
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class CompoundSearchTest {
    private val config: CoreConfig = TEST_CONFIG

    private val table: CompoundTable = SHIPPED_COMPOUNDS.getValue("de")

    /** f aus `main_de_mboard`.  WHY „bei“ 225: bis 2026-12-27 stand hier 212 (nicht aus diesem Wörterbuch); mit der nachgerechneten Skala reichte das knapp nicht mehr für „bei Ordnerauswahl“. */
    private val dicts: LanguageSource = frequencies("de" to mapOf(
        "der" to 252, "bei" to 225, "Ordner" to 136, "Auswahl" to 167, "Signatur" to 128, "genug" to 189, "Tool" to 139, "Haus" to 190,
        "Tür" to 175, "Feature" to 130, "Test" to 170, "Schulhaus" to 90,
    ))

    private val qwertz: Map<Char, KeyPoint> = listOf("qwertzuiopü" to 0.5, "asdfghjklöä" to 0.75, "yxcvbnm" to 1.25)
        .flatMapIndexed { row, (letters, start) -> letters.mapIndexed { i, c -> c to KeyPoint(start + i, row + 0.5) } }
        .toMap()

    private val core: MBoardCore = newCore(config = config, compounds = mapOf("de" to table), endings = SHIPPED_ENDINGS.filterKeys { it == "de" }).also {
        it.words.add("qqqqqqqq", 16_000.0 - it.addOwnVocabulary(emptySet(), config.halfLifeDays), 0L, config.halfLifeDays, emptyMap())
    }

    /** WHY eigene kleine Formenliste: die Suche prüft Schreibfehler-Nachbarn; mit allen Formen der Tabelle ist fast jede Folge zusammensetzbar. */
    private val fronts: Set<String> = setOf("ordner", "buchhaltungs", "schul", "tastatur", "zieh", "weiter")
    private val backs: Set<String> = setOf("auswahl", "tool", "haus", "layout", "tür", "feature", "test")

    private val search = CompoundSearch(config.probability, mapOf("de" to table)) { form, isBack, _ -> form in (if (isBack) backs else fronts) }

    /** Fingerpunkt je Taste = Tastenmitte, außer [at]. */
    private fun decide(typed: String, prev: String? = null, start: Boolean = false, at: Map<Int, KeyPoint> = emptyMap()): Decision {
        val touch = TouchInput(
            typed.mapIndexed { i, c -> at[i] ?: qwertz[c.lowercaseChar()] }, qwertz,
            otherKeys = mapOf(FingerOffsets.SPACE to KeyPoint(5.5, 3.5)), halfSpans = mapOf(FingerOffsets.SPACE to 2.0),
        )
        return core.decide(input(typed, prev = prev, touch = touch, atSentenceStart = start), dicts)
    }

    @Test fun spaceHitAsLetterBeforeNewCompound() {
        // Gerät 2026-12-21: n lag 0,65 Tasten über der Leertaste; der Rest ist ein neues Nomen
        assertEquals(Decision.Correct("bei Ordnerauswahl"), decide("beinordnerauswahl", at = mapOf(3 to KeyPoint(6.3, 2.85))))
        assertEquals(Decision.Correct("Signatur genug"), decide("Signaturngenug", start = true, at = mapOf(8 to KeyPoint(6.3, 2.85))))
    }

    @Test fun extraLetterInNewCompound() {
        assertEquals(Decision.Correct("Buchhaltungstool"), decide("abuchhaltungstool", prev = "das"))
    }

    @Test fun eachSingleTypoIsFound() {
        mapOf(
            "ordnrauswahl" to "Buchstabe fehlt vorn", "ordnerauswah" to "fehlt am Ende", "rdnerauswahl" to "fehlt am Anfang",
            "ordnerrauswahl" to "zu viel an der Fuge", "ordenrauswahl" to "vertauscht", "ordneraauswahl" to "zu viel hinten",
            "ordnearuswahl" to "vertauscht über die Fuge",
        ).forEach { (typed, kind) -> assertTrue("ordnerauswahl" in search.near(typed, emptyList()), "$kind: $typed") }
        assertTrue("schultür" in search.near("schultur", emptyList()), "Umlaut vergessen")
        assertTrue("tür" !in search.near("tur", emptyList()), "ganzes Wort ist keine Zusammensetzung")
    }

    /** Gerät 2026-12-24: "fersehfernbedienunh" blieb stehen, weil nur ein Fehler im ganzen Wort gesucht wurde (bis dahin hier als "nicht gefunden" geprüft). */
    @Test fun oneTypoInEachOfTwoPartsIsFound() {
        assertTrue("ordnerauswahl" in search.near("ordnrauswhl", emptyList()))
        val otherKey: List<Set<Char>> = "ordnrauswajl".map { if (it == 'j') setOf('h') else emptySet() }
        assertTrue("ordnerauswahl" in search.near("ordnrauswajl", otherKey), "Nachbartaste im zweiten Teil")
        assertFalse("ordnerauswahl" in search.near("ordnrauswajl", emptyList()), "Taste zu weit weg")
    }

    @Test fun twoTyposInOnePartOrInShortPartsFindNothing() {
        assertFalse("ordnerauswahl" in search.near("odnrauswahl", emptyList()), "beide Fehler im selben Teil")
        assertFalse("ziehfeature" in search.near("zihfeture", emptyList()), "Teil kürzer als twoTypoMinPart")
    }

    @Test fun correctAndTooShortWordsAreNotFound() {
        assertFalse("ordnerauswahl" in search.near("ordnerauswahl", emptyList()))
        assertEquals(emptySet(), search.near("ab", emptyList()))
    }

    @Test fun correctNewCompoundStays() {
        listOf("Tastaturlayout", "Ordnerauswahl", "Schultool").forEach { assertEquals(Decision.KeepTyped, decide(it), it) }
    }

    @Test fun newNounTypedInLowercaseIsCapitalized() {
        assertEquals(Decision.Correct("Ordnerauswahl"), decide("ordnerauswahl"))
        assertEquals(Decision.Correct("Ziehfeature"), decide("ziehfeature", prev = "das"))
    }

    @Test fun lowercaseStaysWhenCompoundsWithThisEndAreMostlyLowercase() {
        // "…test" hinten: 5.056 Einträge, nur 78 groß (2. Person: "weitertest"), obwohl "Test" allein nur groß im Wörterbuch steht
        assertEquals(Decision.KeepTyped, decide("weitertest"))
    }
}
