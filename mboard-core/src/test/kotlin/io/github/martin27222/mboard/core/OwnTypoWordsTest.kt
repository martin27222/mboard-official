// WHAT: Eigene Wörter in der Suche mit mehreren Tippfehlern ([TypoSearch], [OwnTypoWords]): ohne feste Fehlerzahl, Punkte je Entscheidung, Teilbaum-Schranken.
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

class OwnTypoWordsTest {
    private val config: CoreConfig = TEST_CONFIG

    private fun candidates(core: MBoardCore, typed: String, prev: String? = null): List<String> =
        Scoring.explain(input(typed, prev = prev), core.scoringData(LanguageContext(LanguageShares(emptyMap()), NO_LANGUAGES)), config, isIntendedRetype = false)
            .details?.candidates.orEmpty().map { it.word }

    @Test fun ownWordWithMoreTyposThanTheFormerLimitIsCandidate() {
        // WHY 3 Fehler in 5 Buchstaben: die frühere Suche erlaubte 1 Fehler je 2 Buchstaben (hier 2) und fand "Kubla" nie
        val core: MBoardCore = newCore(config = config)
        core.words.add("Kubla", 5.0, 0L, config.halfLifeDays, emptyMap())
        assertTrue("Kubla" in candidates(core, "Kyvka"), candidates(core, "Kyvka").toString())
    }

    @Test fun ownPointsOfAListedWordCountInTheBound() {
        // WHY: mit f 1 allein läge "kubla" unter ε × Bezug; seine eigenen Punkte heben die Schranke (Eintrag im Baum der eigenen Wörter)
        val list: CommonWords = CommonWords.parse(sequenceOf("# ${CommonWords.FORMAT} de", "kubla\t1", "haus\t200"))
        val core: MBoardCore = newCore(config = config, commonWords = mapOf("de" to list))
        core.words.add("kubla", 5.0, 0L, config.halfLifeDays, emptyMap())
        assertTrue("kubla" in candidates(core, "kyvka"), candidates(core, "kyvka").toString())
    }

    @Test fun ownPairAfterThePreviousWordCountsInTheBound() {
        // WHY: ohne Paar läge "Marko" (10 Punkte) unter ε × Bezug von "Mark" (500); das Paar nach "Onkel" hebt H weit darüber (Gegenprüfung PR 268)
        val core: MBoardCore = newCore(config = config)
        core.words.add("Mark", 500.0, 0L, config.halfLifeDays, emptyMap())
        core.words.add("Marko", 10.0, 0L, config.halfLifeDays, emptyMap())
        core.words.add("Onkel", 10.0, 0L, config.halfLifeDays, emptyMap())
        core.pairs.add("onkel", "Marko", 10.0, 0L, config.halfLifeDays)
        assertTrue("Marko" in candidates(core, "Mark", prev = "Onkel"), candidates(core, "Mark", prev = "Onkel").toString())
    }

    @Test fun removedOwnWordIsNotFoundWithAStaleIndex() {
        // WHY: bis zum Neubau im Hintergrund gilt der alte Baum; ein weggefallenes Wort hat dort 0 Punkte
        val index: OwnTypoIndex = OwnTypoIndex.of(listOf("Kubla", "kubla", "haus"), emptyMap())
        val words: OwnTypoWords = index.withPoints(listOf(ScoredWord(WordEntry("haus", 2.0, 0L, emptyMap()), 2.0)), mapOf("Kubla" to 3.0))
        assertEquals(0.0, words.maxPointsOf(5, 0))
        assertEquals(2.0, words.maxPointsOf(4, 0))
        assertEquals(3.0, words.maxPairOf(5, 0))
        assertEquals(listOf("Kubla", "kubla"), words.spellingsOf("kubla"))
    }

    @Test fun subtreeMaxTakesTheLargestValueBelowEachNode() {
        val trie: FormTrie = FormTrie.of(arrayOf("ab", "ac", "b"), IntArray(3))
        val max: DoubleArray = trie.subtreeMax(doubleArrayOf(1.0, 3.0, 2.0))
        assertEquals(3.0, max[0])
        val (a: Int, b: Int) = trie.children(0).toList()
        assertEquals(3.0, max[a])
        assertEquals(2.0, max[b])
        assertEquals(listOf(1.0, 3.0), trie.children(a).map { max[it] })
    }
}
