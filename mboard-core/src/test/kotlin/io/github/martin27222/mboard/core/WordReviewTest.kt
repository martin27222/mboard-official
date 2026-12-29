// WHAT: Ansicht "nur vermutliche Tippfehler" der gelernten Wörter.
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import org.junit.Test

class WordReviewTest {
    private fun entry(word: String, score: Double): WordEntry = WordEntry(word, score, 0L, emptyMap())

    @Test fun showsRareWordsOutsideTheDictionaryOnly() {
        val dictionary: Set<String> = setOf("danach", "Buch")
        val words: List<WordEntry> = listOf(
            entry("benuzterfeuenlich", 0.9), entry("ansc", 0.5), // Tippfehler
            entry("danach", 0.3), entry("buch", 0.3), // im Wörterbuch, auch nur groß
            entry("Kowalczyk", 12.0), // eigenes Wort, oft getippt
        )
        assertEquals(listOf("benuzterfeuenlich", "ansc"), WordReview.likelyTypos(words, 0L, 90.0) { it in dictionary }.map { it.word })
    }

    @Test fun fadedPointsCount() {
        val word: List<WordEntry> = listOf(entry("mzdings", 3.0))
        assertEquals(0, WordReview.likelyTypos(word, 0L, 90.0) { false }.size)
        assertEquals(1, WordReview.likelyTypos(word, 90 * DAY_MS, 90.0) { false }.size)
    }
}
