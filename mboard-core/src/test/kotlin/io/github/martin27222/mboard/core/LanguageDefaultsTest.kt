// WHAT: Einlesen der Sprachdateien `language_<sprache>.tsv` ([LanguageDefaults]): gültige Dateien, jede Fehlerart, mitgelieferte Dateien.
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import org.junit.Test

class LanguageDefaultsTest {
    private fun parse(vararg lines: String): LanguageDefaults = LanguageDefaults.parse(lines.asSequence())

    private val header: String = "# ${LanguageDefaults.FORMAT} xx"

    @Test fun logScaleWithCommentsAndLink() {
        val d: LanguageDefaults = parse(header, "# WHY Kommentar", "", "scale\tlog", "anchors\tder, die", "anchor_share\t0.03", "step\t1.07",
            "dictionary_url\thttps://example.org/xx.dict")
        assertEquals(LanguageDefaults("xx", DictScale.Log(listOf("der", "die"), 0.03, 1.07), "https://example.org/xx.dict", newWordShare = null), d)
    }

    /** Startwert für ν je Sprache: aus der Datei, sonst der allgemeine; außerhalb (0, 1) ist die Datei fehlerhaft. */
    @Test fun newWordShareIsOptional() {
        fun with(share: String): LanguageDefaults = parse(header, "scale\tlog", "anchor_share\t0.03", "step\t1.07", "new_word_share\t$share")
        val shares: Map<String, Double> = LanguageDefaults.newWordShares(mapOf("xx" to with("0.03"), "yy" to with("0.03").copy(newWordShare = null)))
        assertEquals(mapOf("xx" to 0.03), shares)
        val config = ProbabilityConfig(newWordShares = shares)
        assertEquals(0.03, config.newWordShareOf("xx"))
        assertEquals(config.newWordShare, config.newWordShareOf("yy"))
        listOf("0", "1", "-0.1", "viel").forEach { assertFailsWith<IllegalArgumentException>(it) { with(it) } }
    }

    @Test fun rankScaleWithoutLinkOrAnchors() {
        val d: LanguageDefaults = parse(header, "scale\tRANK", "anchor_rank\t80", "ranks_per_step\t256", "zipf_sum\t12")
        assertEquals(DictScale.Rank(emptyList(), 80.0, 256.0, 12.0), d.scale)
        assertNull(d.dictionaryUrl)
    }

    @Test fun brokenFilesFail() {
        val log: Array<String> = arrayOf("scale\tlog", "anchor_share\t0.03", "step\t1.07")
        val cases: List<Array<String>> = listOf(
            arrayOf(),                                                         // leer
            arrayOf("# mboard-language 2 xx", *log),                           // falsches Format
            arrayOf("# ${LanguageDefaults.FORMAT} Deutsch", *log),             // Sprache kein Kürzel
            arrayOf(header, "anchor_share\t0.03", "step\t1.07"),               // Art fehlt
            arrayOf(header, "scale\tzipf", "anchor_share\t0.03", "step\t1.07"), // unbekannte Art
            arrayOf(header, "scale\tlog", "anchor_share\t0.03"),               // Pflichtwert fehlt
            arrayOf(header, *log, "zipf_sum\t12"),                             // Schlüssel passt nicht zur Art
            arrayOf(header, *log, "stepp\t1.07"),                              // Tippfehler im Schlüssel
            arrayOf(header, *log, "step\t1.08"),                               // doppelt
            arrayOf(header, "scale\tlog", "anchor_share\t0,03", "step\t1.07"), // Komma statt Punkt
            arrayOf(header, "scale\tlog", "anchor_share\tNaN", "step\t1.07"),  // keine endliche Zahl
            arrayOf(header, "scale\tlog", "anchor_share\t2", "step\t1.07"),    // außerhalb des Bereichs (Prüfung der Skala)
            arrayOf(header, *log, "anchors\tder,,die"),                        // leeres Ankerwort
            arrayOf(header, *log, "step 1.07"),                                // kein Tab
            arrayOf(header, *log, "dictionary_url\thttp://example.org/a.dict"),             // kein https
            arrayOf(header, *log, "dictionary_url\thttps://example.org/a\"onclick=x.dict"), // bricht HTML auf (")
            arrayOf(header, *log, "dictionary_url\thttps://example.org/a'onclick='x.dict"),  // bricht HTML auf (', withHtmlLink: href='…')
            arrayOf(header, *log, "dictionary_url\thttps://example.org/a&amp;b.dict"),       // HTML-Zeichen
        )
        cases.forEach { lines -> assertFailsWith<IllegalArgumentException>(lines.joinToString(" | ")) { parse(*lines) } }
    }

    /** Die mitgelieferten Werte sind die aus den MBoard-Wörterbüchern nachgerechneten (README_BUILD_DICTS.md § Skala, 2026-12-27).  WHY: fängt versehentliches Ändern der Sprachdateien. */
    @Test fun shippedFilesHaveMeasuredScales() {
        assertEquals(
            mapOf(
                "de" to DictScale.Log(listOf("der", "die", "und"), anchorShare = 0.0286, step = 1.0759),
                "en" to DictScale.Log(listOf("the"), anchorShare = 0.0515, step = 1.082),
                "es" to DictScale.Log(listOf("de", "que"), anchorShare = 0.0593, step = 1.0801),
                "hu" to DictScale.Log(listOf("a", "az", "és"), anchorShare = 0.0833, step = 1.0833),
            ),
            SHIPPED_SCALES,
        )
    }

    @Test fun languageComesFromFileName() {
        assertEquals("de", LanguageFileNames.languageOf("language", "language_de.tsv"))
        assertNull(LanguageFileNames.languageOf("language", "common_words_de.tsv"))
        assertNull(LanguageFileNames.languageOf("language", "language_de.tsv.gz"))
        assertNull(LanguageFileNames.languageOf("word_pairs", "word_pairsXde.tsv"))
        assertFailsWith<IllegalArgumentException> { LanguageFileNames.requireSame("language_fr.tsv", "fr", "de") }
    }

    @Test fun languageWithoutFileUsesFallback() {
        assertEquals(DictScale.FALLBACK, DictScale.defaultOf("fr", SHIPPED_SCALES))
        assertEquals(DictScale.Rank(listOf("der", "die", "und"), 80.0, 256.0, 12.0), DictScale.templateOf(shippedScale("de"), DictScaleKind.RANK))
    }
}
