// WHAT: Neue Beugungsformen: Wort fehlt im Wörterbuch, seine Geschwister-Formen stehen drin (Messung 2026-12-22: 205 von 1.000 richtig getippten
// unbekannten Wörtern wurden geändert, 156 davon nur an der Endung).
package io.github.martin27222.mboard.core

import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.junit.Test

class InflectionTest {
    private val config: CoreConfig = TEST_CONFIG

    private fun table(vararg lines: String): EndingTable = EndingTable.parse(sequenceOf("# ${EndingTable.FORMAT} de 15 4 2 -") + lines.asSequence())

    private fun asset(language: String): EndingTable =
        EndingTable.parse(File("../app/src/main/assets/mboard/endings_$language.tsv").readLines().asSequence())

    /** Geschätzter Anteil von [word]; [known]: Anteile der Wörter im Wörterbuch, [observed]: Textmenge in Wörtern. */
    private fun share(word: String, table: EndingTable, known: Map<String, Double>, observed: Double): Double =
        InflectionModel(mapOf("de" to table), shareOf = { form, _ -> known[form] }, shareAt = { _, _ -> 1.0 / observed })
            .shares(word)["de"] ?: 0.0

    @Test fun littleTextGivesShareTimesRatioTimesExistence() {
        assertEquals(0.4 * 0.2 * 1e-9, share("Hundes", table("d\t\tes\t0.2\t0.4"), mapOf("Hund" to 1e-9), observed = 1.0), 1e-15)
    }

    @Test fun neverSeenLowersShareAndExistence() {
        // n × μ = 1: P(nie gesehen | gibt es) = 0,5; P(gibt es | nie gesehen) = 0,25 ÷ 0,75; Anteil = 1/3 × μ × 0,5
        assertEquals(1e-9 / 6, share("Hundes", table("d\t\tes\t1.0\t0.5"), mapOf("Hund" to 1e-9), observed = 1e9), 1e-15)
    }

    @Test fun severalSiblingsCountAsMeanNotSum() {
        val known: Map<String, Double> = mapOf("Hund" to 2e-9, "Hunde" to 4e-9)
        assertEquals(0.5 * 3e-9, share("Hundes", table("d\t\tes\t1.0\t0.5", "d\te\tes\t1.0\t0.5"), known, observed = 1.0), 1e-15)
    }

    /** Fehlt die Form neben einem häufigen Wort, ist sie fast sicher ein Tippfehler. */
    @Test fun missingFormOfFrequentWordIsUnlikely() {
        fun next(sibling: Double): Double = share("Hundes", table("d\t\tes\t1.0\t0.5"), mapOf("Hund" to sibling), observed = 1e8)
        assertTrue(next(1e-4) < next(1e-8) / 1000)
    }

    @Test fun lastLetterOfTheStemDecides() {
        val known: Map<String, Double> = mapOf("forschungsstark" to 1e-9, "forschungsstarke" to 1e-9)
        assertEquals(0.0, share("forschungsstarkm", table("e\t\tm\t0.2\t0.5"), known, 1.0))
        assertTrue(share("forschungsstarkem", table("e\t\tm\t0.2\t0.5"), known, 1.0) > 0.0)
    }

    @Test fun wordInTheDictionaryIsNotEstimated() {
        assertEquals(0.0, share("Hundes", table("d\t\tes\t1.0\t0.5"), mapOf("Hund" to 1e-9, "Hundes" to 1e-12), 1.0))
    }

    /** Formen von "Hund" mit der Tabelle d+"" -> d+"es"/"e". */
    private fun near(typed: String, known: List<String>, dictionary: Map<String, Double> = mapOf("Hund" to 1e-9)): List<String> =
        InflectionModel(
            mapOf("de" to table("d\t\tes\t1.0\t0.5", "d\t\te\t1.0\t0.5")),
            shareOf = { form, _ -> dictionary[form] }, shareAt = { _, _ -> 1e-9 },
        ).near(typed, known)

    @Test fun searchSwapsEndingsOfKnownWords() {
        assertEquals(listOf("Hundes"), near("Hudnes", listOf("Hund")))
        assertEquals(listOf("Hundes", "Hunde"), near("hundes", listOf("Hund")), "Schreibweise wie die bekannte Form")
    }

    @Test fun searchUsesStartsOfTheTypedWord() {
        assertEquals(listOf("Hundes"), near("Hundrs", emptyList()))
        assertEquals(listOf("Hundes", "Hunde"), near("hundes", emptyList()))
    }

    @Test fun searchFindsOnlyMissingFormsWithOneTypo() {
        assertEquals(emptyList(), near("Huxxes", listOf("Hund")))
        assertEquals(listOf("Hunde"), near("Hundes", listOf("Hund")), "das Getippte selbst ist kein Kandidat")
        assertEquals(emptyList(), near("Hudnes", listOf("Hund"), mapOf("Hund" to 1e-9, "Hundes" to 1e-9)), "steht im Wörterbuch")
        assertEquals(emptyList(), near("Hudnes", listOf("Hund"), emptyMap()), "eigenes Wort ohne Eintrag")
        listOf("", "a", "abc", "x".repeat(200)).forEach { assertEquals(emptyList(), near(it, listOf("Hund", "a", ""))) }
    }

    @Test fun shortStemAndUnknownSiblingsGiveNothing() {
        assertEquals(0.0, share("abes", table("b\t\tes\t1.0\t0.5"), mapOf("ab" to 1e-3), 1.0))
        assertEquals(0.0, share("Hundes", table("d\t\tes\t1.0\t0.5"), emptyMap(), 1.0))
        assertEquals(0.0, share("", table("d\t\tes\t1.0\t0.5"), emptyMap(), 1.0))
    }

    @Test fun brokenTableIsRejected() {
        assertFailsWith<IllegalStateException> { EndingTable.parse(emptySequence()) }
        listOf("# other 1 de 15 4 2 -", "# ${EndingTable.FORMAT} de", "# ${EndingTable.FORMAT} de 15 4 2").forEach { header ->
            assertFailsWith<IllegalArgumentException> { EndingTable.parse(sequenceOf(header, "d\t\tes\t1.0\t0.5")) }
        }
        assertFailsWith<IllegalArgumentException> { table() }
        listOf("d\tes\tes\t1.0\t0.5", "d\tes\t1.0\t0.5", "da\t\tes\t1.0\t0.5", "d\t\tesx\t1.0\t0.5", "d\t\tes\t0\t0.5", "d\t\tes\t1.0\t1.0", "d\t\tes\t1.0\t0").forEach { line ->
            assertFailsWith<IllegalArgumentException> { table(line) }
        }
    }

    @Test fun shippedTablesAreReadable() {
        assertEquals(listOf("de", "en"), listOf("de", "en").map { asset(it).language })
        assertTrue(asset("de").into("Merinoschaf", "s").isNotEmpty())
        assertTrue(asset("en").into("keyboard", "s").isNotEmpty())
    }

    /** f aus dem Wörterbuch `main_de_mboard`; die getippten Formen fehlen absichtlich. */
    private val german: Map<String, Int> = mapOf(
        "Merinoschaf" to 52, "Merinoschafe" to 53, "Merinoschafes" to 15, "Merinoschafen" to 45,
        "textverbindend" to 15, "textverbindenden" to 15, "textverbindender" to 15,
        "Exoenzym" to 15, "Exoenzyme" to 15,
    )

    private val keys: Map<Char, KeyPoint> = listOf("qwertzuiop" to 0.5, "asdfghjkl" to 1.0, "yxcvbnm" to 2.0)
        .flatMapIndexed { row, (letters, start) -> letters.mapIndexed { i, c -> c to KeyPoint(start + i, row + 0.5) } }.toMap()

    private fun decide(
        typed: String, suggestion: String, endings: Map<String, EndingTable>, own: Map<String, Double> = emptyMap(),
        languages: LanguageSource = frequencies("de" to german),
    ): Decision {
        val core: MBoardCore = newCore(config = config, endings = endings)
        val vocabulary: Double = core.addOwnVocabulary(german.keys.map { it.lowercase() }.toSet(), config.halfLifeDays)
        core.words.add("qqqqqqqq", 16_000.0 - vocabulary, 0L, config.halfLifeDays, emptyMap())
        own.forEach { (word, points) -> core.words.add(word, points, 0L, config.halfLifeDays, emptyMap()) }
        return core.decide(input(typed, suggestions = listOf(suggestion), touch = TouchInput(typed.map { keys[it.lowercaseChar()] }, keys)), languages)
    }

    private val shipped: Map<String, EndingTable> = listOf("de", "en").associateWith { asset(it) }

    @Test fun rareFormStaysAsTyped() {
        listOf("Merinoschafs" to "Merinoschafes", "textverbindende" to "textverbindenden").forEach { (typed, other) ->
            assertEquals(Decision.KeepTyped, decide(typed, other, shipped), typed)
        }
        // ohne Tabelle wie bis 2026-12-22: zur Nachbarform geändert
        assertEquals(Decision.Correct("Merinoschafe"), decide("Merinoschafs", "Merinoschafes", emptyMap()))
    }

    /** Das Gemeinte steht in keinem Wörterbuch; das Original schlägt nur andere Formen des Worts vor. */
    @Test fun typoInRareFormIsCorrected() {
        listOf(
            Triple("Exoenyzms", "Exoenzym", "Exoenzyms"), Triple("exoenzyms", "Exoenzym", "Exoenzyms"),
            Triple("Merinoscahfs", "Merinoschafes", "Merinoschafs"), Triple("textverbindenede", "textverbindenden", "textverbindende"),
        ).forEach { (typed, suggestion, meant) -> assertEquals(Decision.Correct(meant), decide(typed, suggestion, shipped), typed) }
    }

    /** Gegenprüfung 2026-12-22, Befund 4: der Eintrag in einer Sprache darf die Schätzung für eine andere nicht abschalten. */
    @Test fun entryInAnotherLanguageDoesNotSwitchItOff() {
        val languages: LanguageSource = frequencies("de" to german, "hu" to mapOf("Merinoschafs" to 15))
        assertEquals(Decision.KeepTyped, decide("Merinoschafs", "Merinoschafes", shipped, languages = languages))
    }

    /** Gegenprüfung 2026-12-22, Befund 1 und 2: Tippfehler an Namen und an Wörtern anderer Sprachen bekommen keine Endung geschenkt. */
    @Test fun ownWordsGiveNoInflections() {
        listOf("leventen", "leventer", "leventem", "leventes").forEach { typed ->
            assertEquals(Decision.Correct("levente"), decide(typed, "levente", shipped, own = mapOf("levente" to 50.0)), typed)
        }
    }

    /** Ungarisch: lange Endungen, Schlüssel mit letztem Vokal (Vokalharmonie). */
    private fun hungarian(vararg lines: String): EndingTable =
        EndingTable.parse(sequenceOf("# ${EndingTable.FORMAT} hu 15 3 6 aáeéiíoóöőuúüű") + lines.asSequence())

    @Test fun longEndingsAndVowelHarmony() {
        val table: EndingTable = hungarian("zá\tban\taimban\t0.1\t0.5", "ze\tben\teimben\t0.1\t0.5")
        val known: Map<String, Double> = mapOf("házban" to 1e-7, "kezben" to 1e-7)
        val model = InflectionModel(mapOf("hu" to table), shareOf = { form, _ -> known[form] }, shareAt = { _, _ -> 1.0 })
        assertEquals(0.5 * 0.1 * 1e-7, model.shares("házaimban")["hu"] ?: 0.0, 1e-15)
        assertEquals(emptyMap(), model.shares("házeimben"), "hinterer Vokal, vordere Endung")
        assertEquals(listOf("házaimban"), model.near("házaimbna", listOf("házban")))
    }

    /** Fallliste HU (Thread „Ungarische Komposita“, 2026-12-23): mitgelieferte Tabelle kennt Vokalharmonie und Stammwechsel ("alma" -> "almának"). */
    @Test fun shippedHungarianTable() {
        val known: Map<String, Double> = mapOf("ház" to 1e-5, "kert" to 1e-5, "alma" to 1e-5)
        val model = InflectionModel(mapOf("hu" to asset("hu")), shareOf = { form, _ -> known[form] }, shareAt = { _, _ -> 1.0 })
        fun share(word: String): Double = model.shares(word)["hu"] ?: 0.0
        // WHY wenig Text (shareAt 1): sonst wäre die fehlende Form neben einem häufigen Wort fast sicher ein Tippfehler (missingFormOfFrequentWordIsUnlikely)
        listOf("házban" to "házben", "kertben" to "kertban", "almának" to "almanak", "háznak" to "háznek").forEach { (right, wrong) ->
            assertTrue(share(right) > 1e-8, right)
            // WHY 20 statt 100 (2026-12-27): mit der nachgerechneten Skala hat die Tabelle eine Zeile „a + nak“ ohne Längung (Anteil 0,3 %, knapp über MIN_RATIO); „almának“ 25 × „almanak“
            assertTrue(share(right) > 20 * share(wrong), "$right vor $wrong")
        }
    }

    @Test fun vowelKeyOfStemWithoutVowel() {
        val table: EndingTable = hungarian("r-\t\tt\t0.5\t0.5")
        assertEquals(1, table.into("str", "t").size)
        assertEquals(0, table.into("stor", "t").size)
    }

    /**
     * Obere Schranken der Schätzung ([InflectionModel.maxShare], je Wort × [InflectionModel.existsBound]) gelten mit den ausgelieferten Tabellen
     *     für jeden Anteil der Geschwister, auch unter dem kleinsten f der Tabelle (anderes Wörterbuch).
     */
    @Test fun everyEstimateStaysBelowMaxShare() {
        val words: Map<String, List<String>> = mapOf(
            "de" to listOf("Häusern", "Merinoschafs", "gelaufenen"), "hu" to listOf("házainkban", "almának", "kertekben"),
            "es" to listOf("casitas", "hablaríamos"), "en" to listOf("walked", "houses"),
        )
        words.forEach { (language, list) ->
            list.forEach { word ->
                listOf(1e-9, 1e-7, 1e-5, 1e-3).forEach { share ->
                    val model = InflectionModel(mapOf(language to asset(language)), shareOf = { form, _ -> if (form != word) share else null },
                        shareAt = { _, f -> 1e-10 * (f + 1) })
                    val estimate: Double = model.shares(word)[language] ?: 0.0
                    assertTrue(estimate <= model.maxShare(language), "$language $word bei Anteil $share: $estimate > ${model.maxShare(language)}")
                    val bound: Double = model.maxShare(language) * model.existsBound(word, language)
                    assertTrue(estimate <= bound, "$language $word bei Anteil $share: $estimate > Schranke je Wort $bound")
                }
            }
        }
    }
}
