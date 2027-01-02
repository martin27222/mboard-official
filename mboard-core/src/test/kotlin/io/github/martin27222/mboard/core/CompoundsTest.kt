// WHAT: Zerlegung in Kompositum-Teile (Compounds), Kompositum-Tabelle (CompoundTable) sowie Buchstaben-Modell (LetterModel).
package io.github.martin27222.mboard.core

import java.io.File
import kotlin.random.Random

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.junit.Test

class CompoundsTest {
    @Test fun splitsIntoTwoAndThreeParts() {
        assertEquals(listOf(listOf("abcdef"), listOf("abc", "def")), Compounds.splits("abcdef", maxParts = 2, minPart = 3))
        assertTrue(Compounds.splits("abcdefghi", maxParts = 3, minPart = 3).contains(listOf("abc", "def", "ghi")))
        assertEquals(listOf(listOf("abcdefghi")), Compounds.splits("abcdefghi", maxParts = 1, minPart = 3))
        assertEquals(emptyList(), Compounds.splits("ab", maxParts = 2, minPart = 3))
    }

    @Test fun tableSmoothsAndKnowsFormsPerPosition() {
        val table: CompoundTable = compoundTable(
            "de", mapOf(2 to 0.15), front = mapOf("schul" to 9.0), back = mapOf("haus" to 4.0),
            frontTotal = 10.0 to 90, backTotal = 10.0 to 40, frontUpper = mapOf("schul" to 4.5), backUpper = mapOf("haus" to 3.0), upperTotal = 5.0,
        )
        // Anteil aller (5 + 1) ÷ (10 + 2) = 0,5; vorn (4,5 + 0,5) ÷ (9 + 1) = 0,5; hinten (3 + 0,5) ÷ (4 + 1) = 0,7
        assertEquals(0.7, table.upperShare("schul", "haus", 0.5), 1e-12)
        assertEquals(0.9, table.upperShare("schul", "tür", 0.9), 1e-12)   // hinten nie gezählt: Erwartung
        assertEquals(0.5, table.upperShare("tür", "tür", null), 1e-12)    // nichts bekannt: Anteil aller
        // vorn N = 10, T = 1 Form, davon 1 Zählung ohne Zeile (Bau lässt Formen unter 1 weg): δ = (1 + 1) ÷ 90
        assertEquals((9.0 + 2.0 / 90) / 11, table.front("schul"), 1e-12)
        assertEquals(2.0 / 90 / 11, table.front("haus"), 1e-12)        // nie vorn
        assertEquals((4.0 + 7.0 / 80) / 11, table.back("haus", false, emptyList()), 1e-12)  // hinten zwei Zellen je Form (echt, Beugung): δ = (1 + 6) ÷ 80
        assertEquals(7.0 / 80 / 11, table.back("haus", true, emptyList()), 1e-12)
        assertTrue("schul" in table.frontForms && "haus" !in table.frontForms && "haus" in table.backForms)
        assertEquals(0.15, table.partsShare(3, 2), 0.0)
        assertEquals(0.0, table.partsShare(3, 3), 0.0)
        assertEquals("de", table.language)
    }

    @Test fun middlePartOfThreeCountsAsFront() {
        val table: CompoundTable = compoundTable(
            "de", mapOf(2 to 0.1, 3 to 0.01), front = mapOf("schul" to 9.0, "haus" to 4.0), back = mapOf("tür" to 4.0),
            frontTotal = 13.0 to 90, backTotal = 10.0 to 40,
        )
        val model = CompoundModel(TEST_CONFIG.probability.copy(compoundMaxParts = 3), mapOf("de" to table), mapOf("de" to germanEndings), { _, _ -> emptyList() }, { _, _ -> false }, { _, _ -> false }, { 1.0 }, { _, _, _ -> 1.0 }, { 1.0 }, CompoundTable::neutral)
        val match: CompoundMatch = model.best("Schulhaustür") ?: error("Kompositum erwartet")
        assertEquals(listOf("schul", "haus", "tür"), match.parts)
        assertEquals(0.01 * table.front("schul") * table.front("haus") * table.back("tür", false, emptyList()), match.value, 1e-15)   // P(3) × vorn schul × vorn haus × hinten tür
    }

    private val germanEndings: EndingTable = EndingTable.parse(sequenceOf("# ${EndingTable.FORMAT} de 15 4 2 -", "d\t\tem\t0.1\t0.5"))

    @Test fun inflectionAndRealSeamAreCountedApart() {
        val table: CompoundTable = compoundTable(
            "de", mapOf(2 to 0.1), front = mapOf("laufen" to 9.0, "auf" to 9.0), back = mapOf("dem" to 39.0),
            frontTotal = 18.0 to 90, backTotal = 60.0 to 40, backInflected = mapOf("dem" to 38.0),
        )
        val dictionary: Set<String> = setOf("laufend", "laufende", "de")
        val model = CompoundModel(TEST_CONFIG.probability, mapOf("de" to table), mapOf("de" to germanEndings), { _, _ -> emptyList() }, { _, _ -> false }, { form, _ -> form in dictionary }, { 1.0 }, { _, _, _ -> 1.0 }, { 1.0 }, CompoundTable::neutral)
        // "laufend" + "em": die Naht "laufen|dem" ist nur Beugung -> 38 Zählungen; "auf|dem" -> nur die 1 echte; hinten N = 60, T = 2 Zellen, δ = (2 + 21) ÷ 80
        val front: Double = table.front("laufen")
        assertEquals(0.1 * front * (38 + 23.0 / 80) / 62, (model.best("laufendem") ?: error("Zerlegung erwartet")).value, 1e-15)
        assertEquals(0.1 * front * (1 + 23.0 / 80) / 62, (model.best("aufdem") ?: error("Zerlegung erwartet")).value, 1e-15)
    }

    @Test fun tableRejectsUnknownFormat() {
        assertFailsWith<IllegalArgumentException> { CompoundTable.parse(sequenceOf("# other 1 de")) }
        assertFailsWith<IllegalArgumentException> { CompoundTable.parse(sequenceOf("# ${CompoundTable.FORMAT} de", "parts\t2\t0.1")) }
        assertFailsWith<IllegalArgumentException> { CompoundTable.parse(sequenceOf("# ${CompoundTable.FORMAT} de 3", "parts\t2\t0.1")) }   // Format 5
        assertFailsWith<IllegalStateException> { CompoundTable.parse(sequenceOf("# ${CompoundTable.FORMAT} de 3", "parts\t2\t2\t0.1")) }
    }

    @Test fun unusualLetterSequenceIsLessProbable() {
        val model: LetterModel = LetterModel.of(COMMON_GERMAN_WORDS, prior = 5.0, flatShare = 0.05)
        assertTrue(model.probability("sxhulen") < 0.01 * model.probability("schulen"), "sx, xh ungewohnt: ${model.probability("sxhulen")}")
    }

    /** Echte Wahrscheinlichkeit: Summe über alle Folgen höchstens 1 (Gegenprüfung PR 40, Befund 3: alter Faktor gab für Länge 3 Summe 330). */
    @Test fun letterProbabilitiesSumToAtMostOne() {
        val letters: String = "abcdefghijklmnopqrstuvwxyzäöü"
        val model: LetterModel = LetterModel.of(COMMON_GERMAN_WORDS, prior = 5.0, flatShare = 0.05)
        val words: List<String> = (0..3).fold(listOf(listOf(""))) { acc, _ -> acc + listOf(acc.last().flatMap { w -> letters.map { w + it } }) }
            .flatten().filter { it.isNotEmpty() }
        val sum: Double = words.sumOf { model.probability(it) }
        assertTrue(sum < 1.0, "Summe Länge 1 bis 4: $sum")
        assertTrue(sum > 0.1, "Summe Länge 1 bis 4: $sum (kurze Wörter tragen den Großteil)")
    }

    /** Ohne eigene Wörter flach: jedes Zeichen (Buchstaben + Wortende) 1 ÷ 30, dieselbe Formel wie mit Wörtern. */
    @Test fun letterProbabilityWithoutOwnWordsIsFlat() {
        assertEquals(Math.pow(1.0 / 30, 4.0), LetterModel.of(emptyList(), prior = 5.0, flatShare = 0.05).probability("xyz"), 1e-15)
    }

    @Test fun vocabularyVersionChangesOnlyWhenWordsAppearOrVanish() {
        val words = WordStore(emptyList(), MemoryWordSink(), Journal(emptyList(), MemoryJournalSink()))
        val start: Long = words.vocabularyVersion
        words.add("haus", 1.0, 0L, 90.0, emptyMap())
        val afterNew: Long = words.vocabularyVersion
        words.add("haus", 1.0, 0L, 90.0, emptyMap())
        words.subtract("haus", 0.5, 0L, 90.0, deleteThreshold = 0.1)
        assertEquals(afterNew, words.vocabularyVersion, "nur Punkte geändert")
        words.subtract("haus", 5.0, 0L, 90.0, deleteThreshold = 0.1)
        assertTrue(words.vocabularyVersion > afterNew, "gelöscht")
        assertTrue(afterNew > start, "neu")
    }

    /** Ungarisch: Teile ab 2 Buchstaben, lange Endungen, hinterer Teil als neue Beugung. */
    private fun hungarian(): CompoundTable = compoundTable(
        "hu", mapOf(2 to 0.1), front = mapOf("fa" to 5.0, "macska" to 5.0, "ház" to 5.0, "almá" to 5.0),
        back = mapOf("ház" to 5.0, "eledel" to 5.0, "hoz" to 4.0, "nak" to 4.0),
        frontTotal = 20.0 to 90, backTotal = 18.0 to 40, backInflected = mapOf("hoz" to 3.0, "nak" to 3.0), minPart = 2,
    )
    private val hungarianEndings: EndingTable =
        EndingTable.parse(sequenceOf("# ${EndingTable.FORMAT} hu 15 3 6 aáeéiíoóöőuúüű", "le\t\tünkkel\t0.1\t0.5", "zá\t\thoz\t0.1\t0.5", "ma\ta\tának\t0.1\t0.5"))
    private val hungarianWords: Map<String, Double> = mapOf("fa" to 1e-6, "ház" to 1e-4, "hoz" to 1e-4, "macska" to 1e-5, "eledel" to 1e-7, "alma" to 1e-5, "nak" to 1e-4)
    private val hungarianInflections =
        InflectionModel(mapOf("hu" to hungarianEndings), shareOf = { form, _ -> hungarianWords[form] }, shareAt = { _, _ -> 1e-9 })

    private fun hungarianModel(): CompoundModel = CompoundModel(
        TEST_CONFIG.probability, mapOf("hu" to hungarian()), mapOf("hu" to hungarianEndings), hungarianInflections::siblings, hungarianInflections::hasSiblings, { form, _ -> form in hungarianWords }, { 1.0 }, { _, _, _ -> 1.0 }, { 1.0 }, CompoundTable::neutral,
    )

    /** "otthon|ról" passt (Vokalharmonie), "otthon|ről" nicht: Beugung hinten je Schlüssel des vorderen Teils ("n", "no"), Rückfall auf gröber. */
    @Test fun inflectedBackFollowsTheKeyOfTheFront() {
        val endings: EndingTable = EndingTable.parse(sequenceOf("# ${EndingTable.FORMAT} hu 15 3 4 aáeéiíoóöőuúüű", "no\t\tról\t0.1\t0.5", "ne\t\tről\t0.1\t0.5"))
        val table: CompoundTable = compoundTable(
            "hu", mapOf(2 to 0.1), front = mapOf("otthon" to 5.0), back = mapOf("ról" to 50.0, "ről" to 50.0),
            frontTotal = 10.0 to 90, backTotal = 100.0 to 40, backInflected = mapOf("ról" to 50.0, "ről" to 50.0), minPart = 2,
            keyPrior = 20.0, keyTotals = mapOf("n" to (80.0 to 80.0), "no" to (40.0 to 40.0)), keyInflected = mapOf(("n" to "ról") to 40.0, ("n" to "ről") to 40.0, ("no" to "ról") to 40.0),
        )
        val words: Set<String> = setOf("otthon", "ról", "ről")
        val model = CompoundModel(TEST_CONFIG.probability, mapOf("hu" to table), mapOf("hu" to endings), { _, _ -> emptyList() }, { _, _ -> false }, { form, _ -> form in words }, { 1.0 }, { _, _, _ -> 1.0 }, { 1.0 }, CompoundTable::neutral)
        // Grundstufe (50 + δ) ÷ 102, T = 2 Zellen, δ = 2 ÷ 80; "n": (40 + 20 × Grund) ÷ 100; "no": ról (40 + 20 × n) ÷ 60, ről (0 + 20 × n) ÷ 60
        val extra: Double = 2.0 / 80.0
        val base: Double = (50.0 + extra) / 102.0
        val byLetter: Double = (40.0 + 20.0 * base) / 100.0
        assertEquals(0.1 * table.front("otthon") * (40.0 + 20.0 * byLetter) / 60.0, (model.best("otthonról") ?: error("Zerlegung erwartet")).value, 1e-15)
        // "ről" nach "no" kennt die Endungs-Tabelle nicht, nach "ne" schon → Rückfall auf den Buchstaben "n": Beugungs-Naht, aber selten nach "no"
        assertEquals(0.1 * table.front("otthon") * 20.0 * byLetter / 60.0, (model.best("otthonről") ?: error("Zerlegung erwartet")).value, 1e-15)
        assertTrue(endings.isEnding("otthon", "ről"))
        // echte Naht nach "no": × (1 − P(Beugung | n, no)) ÷ (1 − P(Beugung)); hier alle Nähte nach "n"/"no" Beugung → echte Spalte schrumpft
        val baseInflected: Double = (100.0 + extra * 40) / 102.0
        val letterInflected: Double = (80.0 + 20.0 * baseInflected) / 100.0
        val vowelInflected: Double = (40.0 + 20.0 * letterInflected) / 60.0
        assertEquals(extra / 102.0 * (1 - vowelInflected) / (1 - baseInflected), table.back("ról", false, listOf("n", "no")), 1e-15)
        assertEquals(listOf("n", "no"), endings.stemKeys("otthon"))
    }

    /** Σ P = 1: vorn über alle Formen, hinten über alle Formen und beide Nähte, auch je Schlüssel; ausgelieferte Tabellen. */
    @Test fun probabilitiesSumToOne() {
        val table: CompoundTable = compoundTable(
            "hu", mapOf(2 to 0.1), front = mapOf("fa" to 5.0, "ház" to 2.0), back = mapOf("ház" to 5.0, "ban" to 7.0, "hoz" to 4.0),
            frontTotal = 8.0 to 30, backTotal = 17.0 to 50, backInflected = mapOf("ban" to 7.0, "hoz" to 3.0), minPart = 2,
            keyTotals = mapOf("a" to (9.0 to 6.0), "á" to (3.0 to 0.0)), keyInflected = mapOf(("a" to "ban") to 6.0),
        )
        assertEquals(1.0, listOf("fa", "ház").sumOf { table.front(it) } + 28 * table.front("xy"), 1e-12)
        listOf(emptyList(), listOf("a"), listOf("a", "á"), listOf("unbekannt")).forEach { keys ->
            val sum: Double = listOf(true, false).sumOf { seam -> listOf("ház", "ban", "hoz").sumOf { table.back(it, seam, keys) } + 47 * table.back("xy", seam, keys) }
            assertEquals(1.0, sum, 1e-12, "Schlüssel $keys")
        }
        // eigener Wortschatz ([OwnParts]): gezählte, nur hinten gezählte und ungezählte Formen gehoben, normiert je Stelle und Schlüssel
        val own: OwnParts = table.ownParts(mapOf("fa" to 3.0, "ban" to 5.0, "xy" to 10.0))
        val ownForms: List<String> = listOf("fa", "ház", "ban", "hoz", "xy")
        assertEquals(1.0, ownForms.sumOf { table.front(it, own) } + 25 * table.front("zz", own), 1e-12)
        listOf(emptyList(), listOf("a"), listOf("a", "á")).forEach { keys ->
            val sum: Double = listOf(true, false).sumOf { seam -> ownForms.sumOf { table.back(it, seam, keys, own) } + 45 * table.back("zz", seam, keys, own) }
            assertEquals(1.0, sum, 1e-12, "eigen, Schlüssel $keys")
        }
    }

    /** Zeilen knapp über der Summe (Rundungs-Toleranz) bei wenigen Sorten gäben δ ≤ 0, also P < 0 für Ungezähltes: Tabelle abgelehnt. */
    @Test fun smoothingMustStayPositive() {
        assertFailsWith<IllegalArgumentException> {
            compoundTable("de", mapOf(2 to 0.1), front = mapOf("a1" to 5005.0, "b1" to 5005.0), back = mapOf("tür" to 4.0),
                frontTotal = 10_000.0 to 90, backTotal = 4.0 to 40, upperTotal = 0.0).front("zzz") // WHY Abfrage: die Zählungen entstehen erst beim ersten Lesen
        }
    }

    /** Der Anteil fürs Ungezählte ist gezählt (T ÷ (N + T)), nicht je möglicher Form pauschal: ausgelieferte Tabellen 10 bis 30 % statt bis 71 %. */
    @Test fun shippedTablesKeepCountedMassForCountedForms() {
        SHIPPED_COMPOUNDS.forEach { (language, table) ->
            val unseen: Double = table.unseenShare()
            assertTrue(unseen in 0.1..0.3, "$language $unseen")
        }
    }

    /** Gewicht = ν × P(n Teile | unbekanntes Wort) × Teile. */
    @Test fun compoundWeighsNewWordShare() {
        val table: CompoundTable = compoundTable("de", mapOf(2 to 0.4, 3 to 0.05), front = mapOf("haus" to 4.0), back = mapOf("tür" to 4.0),
            frontTotal = 10.0 to 40, backTotal = 10.0 to 40, twoParts = 0.42)
        val model = CompoundModel(TEST_CONFIG.probability, mapOf("de" to table), emptyMap(), { _, _ -> emptyList() }, { _, _ -> false }, { _, _ -> false }, { 1.0 }, { _, _, _ -> 1.0 }, { 0.01 }, CompoundTable::neutral)
        // Standard „bis 2 Teile“: Anteil dieser Einstellung (0,42), nicht der aus „bis 3“ (0,4)
        assertEquals(0.01 * 0.42 * table.front("haus") * table.back("tür", false, emptyList()), (model.best("haustür") ?: error("Kompositum erwartet")).value, 1e-15)
        assertEquals(0.42, table.compoundShare(2), 1e-12)
        assertEquals(0.45, table.compoundShare(3), 1e-12)
        assertEquals(0.0, table.compoundShare(1), 1e-12)
    }

    @Test fun shortPartsFromTheTable() {
        val match: CompoundMatch = hungarianModel().best("faház") ?: error("Kompositum erwartet")
        assertEquals(listOf("fa", "ház"), match.parts)
        // echte Naht: "ház" ist nach "fa" keine Endung (Gegenprüfung 2026-12-23) → 5 echte Zählungen, nicht die Beugungs-Spalte
        val table: CompoundTable = hungarian()
        assertEquals(0.1 * table.front("fa") * table.back("ház", false, emptyList()), match.value, 1e-15)
        assertTrue(table.back("ház", false, emptyList()) > 5.0 / 24)   // 5 ÷ (18 + 6 Zellen)
    }

    @Test fun endingAsLongAsTheBackIsOnlyInflection() {
        // "ház|hoz" = "ház" + Endung "-hoz": nur die 3 Zählungen durch Beugung
        assertEquals(0.1 * hungarian().front("ház") * hungarian().back("hoz", true, emptyList()), (hungarianModel().best("házhoz") ?: error("Zerlegung erwartet")).value, 1e-15)
    }

    /** Ausgelieferte Tabellen sind lesbar (Format passt zum Kern).  WHY: MBoardLanguageTables lädt bei Fehler still keine (Gegenprüfung 2026-12-24, Befund 1). */
    @Test fun shippedCompoundAndEndingTablesParse() {
        val files: List<File> = requireNotNull(File("../app/src/main/assets/mboard").listFiles()) { "no assets" }.toList()
        val compounds: List<File> = files.filter { it.name.startsWith("compounds_") }
        val endings: List<File> = files.filter { it.name.startsWith("endings_") }
        assertTrue(compounds.isNotEmpty() && endings.isNotEmpty())
        compounds.forEach { file -> file.useLines { assertEquals(file.name.removePrefix("compounds_").removeSuffix(".tsv"), CompoundTable.parse(it).language) } }
        endings.forEach { file -> file.useLines { EndingTable.parse(it) } }
    }

    @Test fun parseRejectsBrokenRows() {
        fun table(keyTotals: Map<String, Pair<Double, Double>>, keyInflected: Map<Pair<String, String>, Double> = emptyMap()): CompoundTable =
            compoundTable("hu", mapOf(2 to 0.1), front = mapOf("fa" to 5.0), back = mapOf("ház" to 5.0), frontTotal = 10.0 to 40,
                backTotal = 10.0 to 40, backInflected = mapOf("ház" to 1.0), minPart = 2, keyTotals = keyTotals, keyInflected = keyInflected)
        table(mapOf("a" to (5.0 to 1.0)), mapOf(("a" to "ház") to 1.0))
        assertFailsWith<IllegalArgumentException> { table(mapOf("a" to (5.0 to 6.0))) }                          // Beugung über alle
        assertFailsWith<IllegalArgumentException> { table(emptyMap(), mapOf(("a" to "ház") to 1.0)) }            // Zählung ohne Summe
        val duplicate: List<String> = listOf("# ${CompoundTable.FORMAT} de 3", "parts\t2\t2\t0.1", "parts\t2\t2\t0.2")
        assertFailsWith<IllegalArgumentException> { CompoundTable.parse(duplicate.asSequence()) }                // doppelte Zeile
    }

    /** Kompositum-Tabelle zählt Beugung nach der Endungs-Tabelle derselben Sprache: jede ausgelieferte braucht ihre (Gegenprüfung 2026-12-23, B3). */
    @Test fun shippedCompoundTablesHaveEndings() {
        val names: List<String> = requireNotNull(File("../app/src/main/assets/mboard").list()) { "no assets" }.toList()
        val compounds: List<String> = names.filter { it.startsWith("compounds_") }.map { it.removePrefix("compounds_").removeSuffix(".tsv") }
        assertTrue(compounds.isNotEmpty())
        compounds.forEach { language -> assertTrue("endings_$language.tsv" in names, language) }
    }

    /** Fallliste HU (Gegenprüfung 2026-12-23, B1): Naht-Regel mit der ausgelieferten Endungs-Tabelle, nicht nur mit selbst gebauten Zeilen. */
    @Test fun shippedHungarianEndingsFindTheInflectionSeam() {
        val shipped: EndingTable = EndingTable.parse(File("../app/src/main/assets/mboard/endings_hu.tsv").readLines().asSequence())
        val model = CompoundModel(TEST_CONFIG.probability, mapOf("hu" to hungarian()), mapOf("hu" to shipped), hungarianInflections::siblings, hungarianInflections::hasSiblings,
            { form, _ -> form in hungarianWords }, { 1.0 }, { _, _, _ -> 1.0 }, { 1.0 }, CompoundTable::neutral)
        val table: CompoundTable = hungarian()
        assertEquals(0.1 * table.front("ház") * table.back("hoz", true, emptyList()), (model.best("házhoz") ?: error("Zerlegung erwartet")).value, 1e-15)
        assertEquals(0.1 * table.front("fa") * table.back("ház", false, emptyList()), (model.best("faház") ?: error("Kompositum erwartet")).value, 1e-15)
    }

    /** "almá|nak" = "alma" + Endung "-ának" (Stamm ändert sich, Endung beginnt vor der Naht): Beugungs-Spalte, obwohl "almá" kein Wort ist. */
    @Test fun endingThatChangesTheStemIsOnlyInflection() {
        val table: CompoundTable = hungarian()
        val match: CompoundMatch = hungarianModel().best("almának") ?: error("Zerlegung erwartet")
        assertEquals(listOf("almá", "nak"), match.parts)
        assertEquals(0.1 * table.front("almá") * table.back("nak", true, emptyList()), match.value, 1e-15)
    }

    /** P(hinten = "eledelünkkel") = P(hinten = "eledel") × geschätzter Anteil von "eledelünkkel" je Anteil von "eledel" im Wörterbuch. */
    @Test fun backPartMayBeANewInflection() {
        val table: CompoundTable = hungarian()
        val perShare: Double = (hungarianInflections.shares("eledelünkkel")["hu"] ?: error("Schätzung erwartet")) / 1e-7
        val match: CompoundMatch = hungarianModel().best("macskaeledelünkkel") ?: error("Kompositum erwartet")
        assertEquals(listOf("macska", "eledelünkkel"), match.parts)
        assertEquals(0.1 * table.front("macska") * table.back("eledel", false, emptyList()) * perShare, match.value, 1e-18)
        assertEquals(null, hungarianModel().best("macskaeledelünkkol"), "Endung unbekannt")
    }

    /** Fehlt die Form neben einem häufigen Wort, ist sie als hinterer Teil so unwahrscheinlich wie allein (DE "Ziffern|leist" neben "Leiste"). */
    @Test fun missingFormOfFrequentBackIsUnlikely() {
        fun weight(share: Double): Double {
            val words: Map<String, Double> = hungarianWords + ("eledel" to share)
            val inflections = InflectionModel(mapOf("hu" to hungarianEndings), shareOf = { form, _ -> words[form] }, shareAt = { _, _ -> 1e-9 })
            val model = CompoundModel(TEST_CONFIG.probability, mapOf("hu" to hungarian()), mapOf("hu" to hungarianEndings), inflections::siblings, inflections::hasSiblings, { form, _ -> form in words }, { 1.0 }, { _, _, _ -> 1.0 }, { 1.0 }, CompoundTable::neutral)
            return model.best("macskaeledelünkkel")?.value ?: 0.0
        }
        assertTrue(weight(1e-3) < weight(1e-8) / 1000)
    }

    /**
     * Schranke vor Naht-Regel und hinterem Teil ([CompoundModel.upperBound]) mit den ausgelieferten HU-Tabellen: jede Untergrenze unter dem Gewicht der
     *     besten Zerlegung lässt sie stehen.
     */
    @Test fun boundCoversEveryShippedSplit() {
        val table: CompoundTable = SHIPPED_COMPOUNDS.getValue("hu")
        val endings: EndingTable = SHIPPED_ENDINGS.getValue("hu")
        val inflections = InflectionModel(mapOf("hu" to endings), shareOf = { form, _ -> hungarianWords[form] }, shareAt = { _, _ -> 1e-9 })
        fun model(): CompoundModel = CompoundModel(TEST_CONFIG.probability, mapOf("hu" to table), mapOf("hu" to endings), inflections::siblings, inflections::hasSiblings,
            { form, _ -> form in hungarianWords }, { 1.0 }, { _, _, _ -> 1.0 }, { 1.0 }, CompoundTable::neutral)
        val found: List<Pair<String, Double>> = listOf("házhoz", "faház", "almának", "macskaeledelünkkel", "macskaház", "almafa", "házfa")
            .mapNotNull { word -> model().best(word, floor = 0.0)?.let { word to it.value } }
        assertTrue(found.size >= 4, "Zerlegungen: $found")
        found.forEach { (word, exact) ->
            listOf(0.5, 0.99, 0.999999).forEach { k -> assertEquals(exact, model().best(word, floor = exact * k)?.value, "$word bei Untergrenze $k × Gewicht") }
        }
    }

    /**
     * Grobe Schranke des hinteren Teils ([CompoundModel.coarseBackBound]) liegt nie unter der genauen ([CompoundModel.backBound]): ausgelieferte
     *     DE- und HU-Tabellen, hintere Teile aus häufigen Wörtern (ganz, Wortende, mit Tippfehler), alle Schlüssel, mit und ohne eigenen Wortschatz.
     * WHY: sonst fielen Zerlegungen weg, die zählen (Paket A: keine Änderung der Ergebnisse).
     */
    @Test fun coarseBoundCoversBound() {
        listOf("de", "hu").forEach { language ->
            val table: CompoundTable = SHIPPED_COMPOUNDS.getValue(language)
            val endings: EndingTable = SHIPPED_ENDINGS.getValue(language)
            val words: List<String> = File("../app/src/main/assets/mboard/common_words_$language.tsv").readLines().drop(1)
                .map { it.substringBefore('\t') }.filter { it.length >= 4 }.map { Compounds.tableForm(it) }.take(300)
            val random = Random(11)
            val backs: List<String> = words.flatMap { w -> listOf(w, w.drop(w.length / 2), w.dropLast(1) + ('a' + random.nextInt(26))) }.filter { it.length >= table.minPart }
            val own: (CompoundTable) -> OwnParts = { t -> t.ownParts(words.take(40).associateWith { 30.0 }) }
            listOf(CompoundTable::neutral, own).forEach { ownParts ->
                val model = CompoundModel(TEST_CONFIG.probability, mapOf(language to table), mapOf(language to endings), { _, _ -> emptyList() }, { _, _ -> false },
                    { _, _ -> false }, { 1.0 }, { _, _, _ -> 1.0 }, { 1.0 }, ownParts)
                backs.forEach { back ->
                    words.take(20).map { endings.stemKeys(it) }.plus(listOf(emptyList())).forEach { keys ->
                        val fine: Double = model.backBound(back, keys, table)
                        val coarse: Double = model.coarseBackBound(back, keys, table)
                        assertTrue(coarse >= fine, "$language $back $keys: grob $coarse < genau $fine")
                    }
                }
            }
        }
    }

    /**
     * „Gibt es?“ ohne Gewicht ([CompoundModel.isCompound], [InflectionModel.hasSiblings]) sagt dasselbe wie die volle Rechnung ([CompoundModel.best]
     *     mit Untergrenze 0, [InflectionModel.siblings]): ausgelieferte HU-Tabellen, häufige Wörter als Wörterbuch; Komposita, Tippfehler, Beugungen.
     * WHY: „bekannt?“ entscheidet, ob eine Tasten-Variante Kandidat wird; eine abweichende Antwort änderte Ergebnisse (Paket A: keine Änderung).
     */
    @Test fun isCompoundAgreesWithBest() {
        val table: CompoundTable = SHIPPED_COMPOUNDS.getValue("hu")
        val endings: EndingTable = SHIPPED_ENDINGS.getValue("hu")
        val dictionary: Set<String> = File("../app/src/main/assets/mboard/common_words_hu.tsv").readLines().drop(1).filter { it.isNotEmpty() }.map { it.substringBefore('\t') }.toSet()
        fun inflections(): InflectionModel = InflectionModel(mapOf("hu" to endings), shareOf = { form, _ -> if (form in dictionary) 1e-6 else null }, shareAt = { _, _ -> 1e-9 })
        fun model(inflections: InflectionModel): CompoundModel = CompoundModel(TEST_CONFIG.probability, mapOf("hu" to table), mapOf("hu" to endings),
            inflections::siblings, inflections::hasSiblings, { form, _ -> form in dictionary || WordForms.upperFirst(form) in dictionary },
            { 1.0 }, { _, _, _ -> 1.0 }, { 1.0 }, CompoundTable::neutral)
        val random = Random(7)
        val words: List<String> = dictionary.filter { it.length >= 3 }.take(400)
        fun any(): String = words[random.nextInt(words.size)]
        fun typo(word: String): String = random.nextInt(word.length).let { i -> word.replaceRange(i, i + 1, "${'a' + random.nextInt(26)}") }
        val texts: List<String> = words.flatMap { word ->
            val compound: String = word + any()
            listOf(compound, typo(compound), word + any() + any(), compound + listOf("ban", "nak", "ünkkel", "ról").random(random), typo(word))
        }.distinct()
        val quick = model(inflections())
        val full = model(inflections())
        val disagree: List<String> = texts.filter { quick.isCompound(it) != (full.best(it, floor = 0.0) != null) }
        // Schranken ([CompoundModel.upperBound]): knapp unter dem Gewicht bleibt jede Zerlegung stehen
        texts.mapNotNull { text -> full.best(text, floor = 0.0)?.let { text to it.value } }.forEach { (text, exact) ->
            assertEquals(exact, model(inflections()).best(text, floor = exact * 0.999999)?.value, "$text bei Untergrenze knapp unter dem Gewicht")
        }
        assertEquals(emptyList(), disagree, "isCompound ≠ best")
        assertTrue(texts.count { quick.isCompound(it) } in 200 until texts.size - 200, "beide Antworten vorkommend")
        val quickInflections = inflections()
        val fullInflections = inflections()
        val estimable: List<String> = texts + words.map { it + "ban" } + words.map { it.dropLast(1) }
        assertEquals(emptyList(), estimable.filter { quickInflections.hasSiblings(it, "hu") != fullInflections.siblings(it, "hu").isNotEmpty() }, "hasSiblings ≠ siblings")
        assertTrue(estimable.count { quickInflections.hasSiblings(it, "hu") } > 50, "Beugungen vorkommend")
    }
}
