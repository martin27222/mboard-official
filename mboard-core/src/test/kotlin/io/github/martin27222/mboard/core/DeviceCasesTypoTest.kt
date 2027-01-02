// WHAT: Geräte-Fälle mit mehreren Tippfehlern je Wort (Protokolle Nutzer 2027-01-01) gegen die echten Wortlisten: Suche [TypoSearch] samt Entscheidung.
// WHY: eigene Datei neben DeviceCasesTest: braucht die mitgelieferten Wortlisten und Spanisch; DeviceCasesTest liegt an der Längengrenze.
// f aus den MBoard-Wörterbüchern (wie common_words_<sprache>.tsv); N ≈ 22.000 eigene Punkte wie im Protokoll.
package io.github.martin27222.mboard.core

import java.io.File
import kotlin.test.assertEquals
import org.junit.Test

class DeviceCasesTypoTest {
    private val config: CoreConfig = TEST_CONFIG

    private val dicts: LanguageSource = frequencies(
        "de" to mapOf(
            "die" to 254, "der" to 252, "und" to 250, "eine" to 234, "da" to 221, "Option" to 156, "sicher" to 200, "Sicht" to 172, "sieht" to 196,
            "sticht" to 118, "seicht" to 96, "Optik" to 137, "Otto" to 157,
        ),
        "en" to mapOf("the" to 254, "option" to 167, "shiver" to 110),
        "es" to mapOf(
            "de" to 254, "que" to 246, "la" to 247, "tranquilidad" to 153, "ten" to 163, "aquí" to 210, "tema" to 180, "químicas" to 134,
            "ligas" to 134, "liga" to 148, "lo" to 230, "fax" to 130, "y" to 242, "en" to 242, "ligad" to 33, "d" to 152,
        ),
    )

    /** Mitgelieferte Wortlisten der drei Sprachen des Wörterbuchs (Suchraum wie in der App). */
    private val lists: Map<String, CommonWords> = listOf("de", "en", "es").associateWith { language ->
        File("../app/src/main/assets/mboard/common_words_$language.tsv").useLines { CommonWords.parse(it) }
    }

    /** Tastenlage wie im Protokoll (Tastenmitten in Tasten, Reihe 0 bei y 1,5; aus den Fingerpunkten und der Tastenwahl geschlossen). */
    private val layout: Map<Char, KeyPoint> = listOf("qwertzuiopü" to 0.5, "asdfghjklöä" to 1.0, "yxcvbnm" to 2.0)
        .flatMapIndexed { row, (letters, start) -> letters.mapIndexed { i, c -> c to KeyPoint(start + i, row + 1.5) } }
        .toMap()

    private fun core(): MBoardCore {
        val core: MBoardCore = newCore(config = config, commonWords = lists)
        // WHY Füllwort ohne ähnliche Wörter: macht N realistisch, ohne Kandidat zu sein
        core.words.add("qqqqqqqq", 22_000.0, 0L, config.halfLifeDays, emptyMap())
        return core
    }

    /** [points]: Fingerpunkte des Protokolls nach Abzug des Versatzes, je getipptes Zeichen x, y. */
    private fun explain(typed: String, points: List<Double>, prev: String, shares: Map<String, Double>, vararg suggestions: String): DecisionReport {
        val touch = TouchInput(points.chunked(2) { (x, y) -> KeyPoint(x, y) }.also { require(it.size == typed.length) }, layout)
        val input: DecisionInput = input(typed, suggestions = suggestions.toList(), prev = prev, touch = touch)
        return Scoring.explain(input, core().scoringData(LanguageContext(LanguageShares(shares), dicts)), config, isIntendedRetype = false)
    }

    private fun DecisionReport.candidates(): List<String> = details?.candidates.orEmpty().map { it.word }

    @Test fun threeTyposInLongSpanishWordAreCorrected() {
        // Fall 1 (Gerät 2027-01-01, 19:23): e statt r, "na" statt "an", f statt d; das Original und die Suchen mit einem Fehler fanden es nie
        val report: DecisionReport = explain("tenaquilifad", listOf(4.58, 1.27, 3.27, 1.44, 7.48, 3.30, 1.03, 2.69, 0.83, 1.51, 6.50, 1.70, 7.72, 1.32, 8.86, 2.66, 7.69, 1.51, 3.86, 2.57, 1.41, 2.27, 3.36, 2.60), "la", mapOf("es" to 0.82, "de" to 0.09, "en" to 0.09),
            "tema químicas", "ten aquí ligas", "ten aquí ligad", "ten aquí liga d", "ten aquí lo fax")
        assertEquals(Decision.Correct("tranquilidad"), report.decision, report.candidates().take(5).toString())
    }

    @Test fun fourTyposInShortGermanWordAreCorrected() {
        // Fall 2 (Gerät 2027-01-01, 09:49): "pt" vertauscht, p doppelt, u statt i, k statt o
        val report: DecisionReport = explain("Otppukn", listOf(8.62, 1.52, 4.79, 1.41, 9.78, 1.42, 9.74, 1.60, 7.14, 1.49, 8.57, 1.94, 7.22, 3.34), "eine", mapOf("de" to 0.96, "en" to 0.03, "es" to 0.01))
        assertEquals(Decision.Correct("Option"), report.decision, report.candidates().take(5).toString())
    }

    @Test fun fiveTyposStayLessLikelyThanTheTypedWord() {
        // Fall 9 (Gerät 2027-01-01, 09:48): gemeint "sicher" (5 Fehler).  WHY erwartet "so gemeint": nach Wahrscheinlichkeit ist das Getippte als
        //     neues Wort (≈ 8e-14) wahrscheinlicher als "Sicht" (3 Fehler, ≈ 5e-15) und alle Kandidaten zusammen; "sicher" (≈ 1e-17) liegt unter
        //     ε × Getipptes, die Suche darf es auslassen (Messung 2027-01-01, Schritte ohne Grenze: gefunden bei 80.000 von 99.000)
        val report: DecisionReport = explain("sjivjt", listOf(2.03, 2.46, 7.42, 2.85, 7.95, 1.40, 5.05, 3.49, 6.88, 2.39, 4.59, 1.40), "da", mapOf("de" to 0.96, "en" to 0.03, "es" to 0.01), "Sicht", "sticht", "shiver", "seicht")
        assertEquals(Decision.KeepTyped, report.decision, report.candidates().take(5).toString())
        assertEquals("Sicht", report.candidates().first())
    }
}
