// Ungarische Fälle mit den ausgelieferten Tabellen (Komposita, Endungen, Buchstaben) als Regressionstests (Fallliste, README.md § Projektregeln).
// WHY eigene Datei: Satzsprache Ungarisch und HU-Wörterbuch-Werte; DeviceCasesTest rechnet mit deutschem Gerät.
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import org.junit.Test

class HungarianCasesTest {
    private val config: CoreConfig = TEST_CONFIG

    /** f aus dem MBoard-Wörterbuch HU (2026-12-24); Anker „a“, „az“, „és“. */
    private val dicts: LanguageSource = frequencies(
        "hu" to mapOf(
            "a" to 254, "az" to 241, "és" to 237, "vallás" to 147, "vallási" to 154, "vallásos" to 146, "vallások" to 127,
            "keret" to 144, "kerete" to 122, "keretén" to 136, "keretében" to 168, "keretek" to 143, "kereten" to 106, "keretet" to 135, "keretből" to 118,
        ),
    )

    private val language = LanguageContext(LanguageShares(mapOf("hu" to 1.0)), dicts)

    private fun core(): MBoardCore = newCore(
        config = config, compounds = SHIPPED_COMPOUNDS.filterKeys { it == "hu" }, endings = SHIPPED_ENDINGS.filterKeys { it == "hu" },
        letterTables = SHIPPED_LETTERS.filterKeys { it == "hu" },
    )

    private fun MBoardCore.explain(typed: String, vararg suggestions: String): Decision =
        Scoring.explain(input(typed, suggestions = suggestions.toList()), scoringData(language), config, isIntendedRetype = false).decision

    /**
     * Messung 2026-12-23: fehlendes Leerzeichen blieb, „valláskeretén“ wog als neues Kompositum mehr als zwei bekannte Wörter.  Behoben mit dem
     *     Anteil der Komposita an unbekannten Wörtern (2026-12-24); Pflichtfall bei jeder Änderung der Kompositum-Gewichte (Plan ν je Sprache).
     */
    @Test fun missingSpaceBetweenKnownWordsIsAdded() {
        assertEquals(Decision.Correct("vallás keretén"), core().explain("valláskeretén", "vallás keretén"))
    }
}
