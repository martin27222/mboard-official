// WHAT: Ansicht "nur vermutliche Tippfehler" der gelernten Wörter: ohne eigene Punkte neu entschieden, "so gemeint" unter 50 %.
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import org.junit.Test

class WordReviewTest {
    private val config: CoreConfig = TEST_CONFIG

    /** f aus dem Wörterbuch `main_de_mboard`. */
    private val german: Map<String, Int> = mapOf("Tisch" to 172, "danach" to 210, "benutzerfreundlich" to 150, "und" to 250, "die" to 254)
    private val languages: LanguageSource = frequencies("de" to german)
    private val common: CommonWords = CommonWords.parse(sequenceOf("# ${CommonWords.FORMAT} de") + german.entries.asSequence().map { (word, f) -> "$word\t$f" })

    private fun review(vararg learned: Pair<String, Double>): List<LikelyTypo> {
        val core: MBoardCore = newCore(config = config, commonWords = mapOf("de" to common))
        learned.forEach { (word, points) -> core.words.add(word, points, 0L, config.halfLifeDays, mapOf("de" to 1.0)) }
        // WHY Füllwort ohne ähnliche Wörter: macht N realistisch, ohne Kandidat zu sein
        core.words.add("qqqqqqqq", 16_000.0, 0L, config.halfLifeDays, emptyMap())
        val all: List<WordEntry> = core.words.snapshot()
        return WordReview.likelyTypos(core, all, all.filter { it.word != "qqqqqqqq" }, languages, 0L)
    }

    @Test fun typoWithManyPointsIsShownWithTheMeantWord() {
        // WHY viele Punkte: früher (Regel "höchstens 2 Punkte") nie gezeigt; nach Wahrscheinlichkeit zählen die eigenen Punkte nicht
        val found: List<LikelyTypo> = review("Tisvh" to 12.0, "benuzterfeuenlich" to 0.9)
        assertEquals(mapOf("Tisvh" to "Tisch", "benuzterfeuenlich" to "benutzerfreundlich"), found.associate { it.entry.word to it.meant })
        found.forEach { assertEquals(true, it.typedShare < WordReview.MAX_TYPED_SHARE, it.toString()) }
    }

    @Test fun dictionaryWordsAndNamesStay() {
        assertEquals(emptyList(), review("danach" to 0.3, "Kowalczyk" to 0.5).map { it.entry.word })
    }

    @Test fun checkedWordIsPutBackBeforeTheNext() {
        // WHY Reihenfolge: "Kowalczyk" wird zuerst geprüft (fehlt dabei); "Kowalcyzk" findet es danach nur, wenn es zurückgelegt wurde
        val core: MBoardCore = newCore(config = config, commonWords = mapOf("de" to common))
        core.words.add("Kowalczyk", 10.0, 0L, config.halfLifeDays, mapOf("de" to 1.0))
        core.words.add("Kowalcyzk", 0.5, 0L, config.halfLifeDays, mapOf("de" to 1.0))
        core.words.add("qqqqqqqq", 16_000.0, 0L, config.halfLifeDays, emptyMap())
        val all: List<WordEntry> = core.words.snapshot()
        val checked: List<WordEntry> = listOf("Kowalczyk", "Kowalcyzk").map { word -> all.first { it.word == word } }
        val found: List<LikelyTypo> = WordReview.likelyTypos(core, all, checked, languages, 0L)
        assertEquals("Kowalczyk", found.firstOrNull { it.entry.word == "Kowalcyzk" }?.meant, found.toString())
        assertEquals(10.0, core.words.scoreAt("Kowalczyk", 0L, config.halfLifeDays), 1e-9)
    }
}
