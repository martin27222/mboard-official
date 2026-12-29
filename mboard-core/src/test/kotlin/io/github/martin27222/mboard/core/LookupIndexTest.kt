// WHAT: Schnelles Nachschlagen (Paare nach Wort davor, Familie nach Wortanfang, Buchstaben-Zähler) muss dasselbe liefern wie das Durchsuchen von allem.
package io.github.martin27222.mboard.core

import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

class LookupIndexTest {
    private val halfLife: Double = 90.0

    /** Folgewörter durch Lesen des gespeicherten Bestands (ohne Gruppen). */
    private fun scanned(saved: Collection<WordEntry>, prev: String): Map<String, Double> =
        saved.filter { it.word.startsWith("$prev ") }.associate { it.word.substringAfter(' ') to Decay.scoreAt(it, 0L, halfLife) }

    private fun assertSameAsScan(pairs: PairStore, sink: MemoryWordSink, prevs: List<String>) {
        val found: Map<String, Map<String, Double>> = pairs.followersOf(prevs.toSet(), 0L, halfLife)
        prevs.forEach { assertEquals(scanned(sink.saved.values, it), found[it].orEmpty(), it) }
    }

    @Test fun pairsAfterWordStayCompleteAfterEveryKindOfChange() {
        val random = Random(7)
        val prevs: List<String> = listOf("ich", "du", "der", "die", "das")
        val words: List<String> = listOf("ist", "bin", "war", "hat", "Haus", "ich")
        val sink = MemoryWordSink()
        val journal = MemoryJournalSink()
        val pairs: PairStore = PairStore.of(emptyList(), sink, Journal(emptyList(), journal))
        repeat(600) { step ->
            val prev: String = prevs.random(random)
            val word: String = words.random(random)
            when (random.nextInt(20)) {
                in 0..11 -> pairs.add(prev, word, 1.0, 0L, halfLife)
                in 12..16 -> pairs.subtract(prev, word, 1.0, 0L, halfLife, 0.1)
                17 -> pairs.removeWord(word)
                18 -> pairs.undoSince(0L, 0L, halfLife, 0.1)
                else -> pairs.prune(0L, halfLife, 0.1, maxPairs = 8)
            }
            assertSameAsScan(pairs, sink, prevs)
            assertEquals(sink.saved.size, pairs.size, "Schritt $step")
        }
        // Neustart: Gruppen aus dem geladenen Bestand
        pairs.add("ich", "bin", 1.0, 0L, halfLife)
        assertSameAsScan(PairStore.of(sink.saved.values.toList(), sink, Journal(emptyList(), journal)), sink, prevs)
        pairs.clear()
        assertTrue(pairs.followersOf(prevs.toSet(), 0L, halfLife).isEmpty())
    }

    @Test fun familyIsTheSameAsComparingEveryWord() {
        val core: MBoardCore = newCore()
        core.addOwnVocabulary(emptySet(), halfLife)
        listOf("Arbeit", "arbeiten", "arbeitet", "Straße", "STRASSE", "über", "Übers", "die").forEach { core.words.add(it, 1.0, 0L, halfLife, emptyMap()) }
        val own: OwnWords = OwnWords.of(input("x"), core.scoringData(LanguageContext.NONE), core.config)
        listOf("arbeite", "Arbeiten", "straßen", "übers", "die", "schönes", "machen").forEach { word ->
            val all: Set<String> = own.scored.map { it.entry.word }.filter { WordForms.sameFamily(word, it, minStem = 4, maxEnding = 2) }.toSet()
            assertEquals(all, own.familyOf(word, minStem = 4, maxEnding = 2).map { it.entry.word }.toSet(), word)
        }
    }

    @Test fun letterModelUpdatedByDifferenceEqualsFreshlyCounted() {
        val cache = LetterModelCache(SAME_THREAD)
        val probes: List<String> = listOf("schule", "xyzzy", "thx", "übergabe")
        val states: List<List<String>> = listOf(
            COMMON_GERMAN_WORDS, COMMON_GERMAN_WORDS + listOf("Übergabe", "Haus", "haus", "x"), COMMON_GERMAN_WORDS.drop(20) + "haus", emptyList(), listOf("Neu"),
        )
        states.forEachIndexed { version, words ->
            val updated: LetterModels = cache.of(version.toLong(), prior = 5.0, flatShare = 0.05, tables = emptyMap()) { words }
            val fresh: LetterModel = LetterModel.of(words, prior = 5.0, flatShare = 0.05)
            probes.forEach { assertEquals(fresh.probability(it), updated.probability(it, shares = emptyMap()) { 1.0 }, "$it, Stand $version") }
        }
    }
}
