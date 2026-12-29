// WHAT: Durchsicht gelernter Wörter: vermutliche Tippfehler, die vor dem Lernen nach Sicherheit (2026-12-21) volle Punkte bekamen.
// WHY: nur anzeigen, nie selbst löschen: Namen und eigene Begriffe stehen auch in keinem Wörterbuch; das entscheidet der Nutzer.
package io.github.martin27222.mboard.core

object WordReview {
    /** Bis zu so vielen Punkten vermutlich Tippfehler.  WHY 2: ein echtes eigenes Wort kommt meist öfter vor.  **Annahme**. */
    const val MAX_POINTS: Double = 2.0

    /** Wörter mit höchstens [MAX_POINTS] Punkten, die weder klein noch groß im Wörterbuch stehen ([isInDictionary]). */
    fun likelyTypos(words: List<WordEntry>, nowMs: Long, halfLifeDays: Double, isInDictionary: (String) -> Boolean): List<WordEntry> =
        words.filter { entry ->
            Decay.scoreAt(entry, nowMs, halfLifeDays) <= MAX_POINTS &&
                listOf(entry.word, WordForms.upperFirst(entry.word), WordForms.lowerFirst(entry.word)).none(isInDictionary)
        }
}
