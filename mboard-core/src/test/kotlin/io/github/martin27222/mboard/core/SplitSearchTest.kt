// WHAT: "Leerzeichen fehlt", auch mit einem Tippfehler links oder rechts (Messung 2026-12-22: 42 % richtig, das Gemeinte war oft kein Kandidat).
package io.github.martin27222.mboard.core

import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.junit.Test

class SplitSearchTest {
    private val config: CoreConfig = TEST_CONFIG

    /** f aus dem Wörterbuch `main_de_mboard`. */
    private val german: Map<String, Int> = mapOf(
        "auf" to 236, "dem" to 230, "Weg" to 194, "weg" to 196, "heute" to 207, "wird" to 224, "es" to 241,
        "wir" to 235, "das" to 247, "dass" to 229, "so" to 228, "noch" to 225, "nicht" to 242, "nichts" to 210,
        "bitte" to 208, "der" to 252, "und" to 250, "Hund" to 177, "Hand" to 185, "ich" to 249, "Tisch" to 172,
        "vermisse" to 153, "Schlüssel" to 171, "den" to 239, "will" to 212, "die" to 254, "Zahlen" to 171,
        "zahlen" to 172, "Zahl" to 177, "für" to 235, "fuhr" to 167, "Danke" to 151, "danke" to 205,
    )

    private val dicts: LanguageSource = frequencies("de" to german)
    private val common: CommonWords = CommonWords.parse(sequenceOf("# ${CommonWords.FORMAT} de") + german.entries.asSequence().map { (word, f) -> "$word\t$f" })

    private val keys: Map<Char, KeyPoint> = listOf("qwertzuiop" to 0.5, "asdfghjkl" to 1.0, "yxcvbnm" to 2.0)
        .flatMapIndexed { row, (letters, start) -> letters.mapIndexed { i, c -> c to KeyPoint(start + i, row + 0.5) } }.toMap()

    /** WHY ohne die Testwörter als eigene: geprüft wird, dass auch nie getippte Wörter gefunden werden. */
    private val core: MBoardCore = newCore(config = config, commonWords = mapOf("de" to common)).also {
        val vocabulary: Double = it.addOwnVocabulary(german.keys.map { word -> word.lowercase() }.toSet(), config.halfLifeDays)
        it.words.add("qqqqqqqq", 16_000.0 - vocabulary, 0L, config.halfLifeDays, emptyMap())
    }

    private fun decide(typed: String, prev: String? = null, start: Boolean = false): Decision = core.decide(
        input(typed, prev = prev, atSentenceStart = start, touch = TouchInput(
            typed.map { keys[it.lowercaseChar()] }, keys, otherKeys = mapOf(FingerOffsets.SPACE to KeyPoint(5.0, 3.5)), halfSpans = mapOf(FingerOffsets.SPACE to 2.0),
        )), dicts,
    )

    @Test fun capitalInsideTheWordMarksTheSecondWord() {
        assertEquals(Decision.Correct("dem Weg"), decide("demWeg", prev = "auf"))
        assertEquals(Decision.Correct("die Zahlen"), decide("dieZahlen", prev = "will"))
        // bis 2026-12-22 "Der Und": "Und" zählte so viel wie "und", ein Großbuchstabe im Wort kostete fast nichts
        assertEquals(Decision.Correct("Der Hund"), decide("DerHund", start = true))
    }

    @Test fun shortSecondWordIsFound() {
        assertEquals(Decision.Correct("wird es"), decide("wirdes", prev = "heute"))
        // bis 2026-12-22 "dass", "nichts": ein o zu viel zählte so viel wie ein Doppeltipp.  Seit 2027-01-01 wieder "dass": die Suche mit
        //     mehreren Tippfehlern findet es erstmals ([TypoSearch]); WHY erwartet: ohne Wortpaare ("wir das") ist es ≈ 1,25-mal so wahrscheinlich
        //     wie "das so" (2,7e-8 zu 2,2e-8), das bleibt Kandidat Nr. 2
        assertEquals(Decision.Correct("dass"), decide("dasso", prev = "wir"))
        assertEquals(Decision.Correct("nicht so"), decide("nichtso", prev = "noch"))
    }

    @Test fun typoInEitherWordIsFoundWithoutOwnWords() {
        assertEquals(Decision.Correct("dem Tisch"), decide("demTisc", prev = "auf"))
        assertEquals(Decision.Correct("den Schlüssel"), decide("denSchlüsel"))
        assertEquals(Decision.Correct("bitte noch"), decide("bitetnoch"))
        assertEquals(Decision.Correct("Schlüssel für"), decide("Schlüselfür"))
    }

    @Test fun singleWordsAreNotSplit() {
        listOf("Zahlen", "Schlüssel", "vermisse", "nichts").forEach { assertEquals(Decision.KeepTyped, decide(it), it) }
    }

    @Test fun commonWordsFindEachSingleTypoInEverySpelling() {
        mapOf("Wg" to "Weg", "wweg" to "weg", "wgeg" to null, "Tsich" to "Tisch", "Tosch" to "Tisch", "fur" to "für", "schlussel" to "Schlüssel")
            .forEach { (typed, meant) -> assertEquals(meant != null, meant in common.near(typed), typed) }
        assertTrue("Weg" in common.near("weeg") && "weg" in common.near("weeg"))
        assertTrue("Weg" !in common.near("weg"), "gleiche Buchstaben sind kein Tippfehler")
    }

    @Test fun brokenCommonWordsFileFails() {
        assertFailsWith<IllegalArgumentException> { CommonWords.parse(sequenceOf("# etwas anderes", "der")) }
        assertFailsWith<IllegalArgumentException> { CommonWords.parse(sequenceOf("# ${CommonWords.FORMAT} de", "der\t300")) }
        assertFailsWith<IllegalStateException> { CommonWords.parse(emptySequence()) }
    }

    @Test(timeout = 5_000) fun shippedListsLoadAndLongInputStaysFast() {
        val shipped: Map<String, CommonWords> = listOf("de", "en").associateWith { language ->
            File("../app/src/main/assets/mboard/common_words_$language.tsv").useLines { CommonWords.parse(it) }
        }
        shipped.forEach { (language, words) -> assertEquals(language, words.language) }
        assertTrue("Schlüssel" in shipped.getValue("de").near("schlüsel"))
        // 48 Buchstaben = längstes lernbares Wort, viele Trennstellen
        val full: MBoardCore = newCore(config = config, commonWords = shipped)
        repeat(3) { full.decide(input("dasdiederdemdenwirichundfürwegesnochdasdiederdem"), dicts) }
    }
}
