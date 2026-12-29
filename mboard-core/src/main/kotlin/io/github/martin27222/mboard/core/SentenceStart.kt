// WHAT: Erkennt am Text vor dem Cursor, ob das aktuelle Wort einen Satz beginnt.
// WHY: eigene Erkennung statt Umschalt-Automatik des Originals: die ist aus (Vorgabe Nutzer) und liefert dann nie "Satzanfang".
// WHY: Heuristik ohne Sprachmodell: nur das Zeichen vor dem Wort zählt; Abkürzungen/Ordnungszahlen grob über Form und kurze Liste.
package io.github.martin27222.mboard.core

import java.util.Locale

object SentenceStart {
    /** So viel Text vor dem Cursor reicht für Wort + Lücke + Wort davor. */
    const val LOOK_BEHIND_CHARS: Int = 100

    private const val SENTENCE_END_MARKS: String = "!?‽"
    private const val OPENING_MARKS: String = "\"'„‚«»(["
    private const val OPENING_BRACKETS: String = "(["
    private const val CLOSING_MARKS: String = "\"'“”‘’»«)]"
    private val WORD_INNER: Set<Char> = setOf('\'', '’', '-')

    /**
     * Abkürzungen, nach denen der Satz fast nie endet (Vergleich klein, ohne Punkt).
     * WHY feste Liste: ohne Sprachmodell nicht ableitbar; nur eindeutige Fälle, "usw."/"etc." enden oft einen Satz -> nicht drin.
     */
    private val ABBREVIATIONS: Set<String> = setOf(
        "bzw", "ca", "vgl", "inkl", "exkl", "evtl", "ggf", "bspw", "sog", "nr", "dr", "prof", "hr", "fr", "str", "tel", "vs", "mr", "mrs", "ms",
    )

    /**
     * [textBeforeCursor]: Text vor dem Cursor, endet mit dem (Teil-)Wort, um das es geht.
     * [complete]: der Text reicht bis zum Feldanfang (kürzer als angefragt).
     * Satzanfang = Feldanfang, neue Zeile oder Wort davor endet mit . ! ?
     * Kein Satzanfang nach ".." oder "…" (Vorgabe Nutzer), Ordnungszahl ("3."), Initiale/Abkürzung ("z. B.", "d.h.", "bzw.").
     * Kein Satzanfang, wenn das Wort an Ziffern klebt ("1x").
     */
    fun isAt(textBeforeCursor: CharSequence, complete: Boolean): Boolean = positionOf(textBeforeCursor, complete) != Position.INSIDE

    /**
     * Das Wort soll automatisch groß beginnen: Feldanfang, neue Zeile oder nach einem einzelnen Punkt, nicht nach öffnender Klammer
     * (Vorgabe Nutzer 2026-12-22).  Sonst wie [isAt].
     * WHY getrennt von [isAt]: nach "!", "?" oder "(" ist die Schreibweise offen; das Modell darf Großschreibung dort nicht als Vertipper
     *     werten, erzwungen wird sie aber auch nicht.
     */
    fun capitalizesAt(textBeforeCursor: CharSequence, complete: Boolean): Boolean = positionOf(textBeforeCursor, complete) == Position.CAPITALIZED

    private enum class Position { INSIDE, OPEN_CASE, CAPITALIZED }

    private fun positionOf(textBeforeCursor: CharSequence, complete: Boolean): Position {
        val text: String = textBeforeCursor.toString()
        val token: String = text.takeLastWhile { it.isLetterOrDigit() || it in WORD_INNER }
        // WHY: Ziffern beginnen beim Original kein Wort (SpacingAndPunctuations.isWordCodePoint) -> beginnt das Zeichen-Stück
        // mit einer Ziffer, startet das getippte Wort mitten darin ("1x": Wort "x") und klebt an der Zahl wie "Ende.weiter".
        if (token.firstOrNull()?.isDigit() == true) return Position.INSIDE
        val beforeToken: String = text.dropLast(token.length)
        val beforeWord: String = beforeToken.dropLastWhile { it in OPENING_MARKS }
        val start: Position = if (beforeToken.drop(beforeWord.length).any { it in OPENING_BRACKETS }) Position.OPEN_CASE else Position.CAPITALIZED
        val fieldStart: Position = if (complete) start else Position.INSIDE
        if (beforeWord.isEmpty()) return fieldStart
        if (!beforeWord.last().isWhitespace()) return Position.INSIDE // "Ende.weiter", Wort klebt am Zeichen davor
        val gap: String = beforeWord.takeLastWhile { it.isWhitespace() }
        if ('\n' in gap) return start
        val before: String = beforeWord.dropLast(gap.length)
        if (before.isEmpty()) return fieldStart
        val lastToken: String = before.takeLastWhile { !it.isWhitespace() }.dropLastWhile { it in CLOSING_MARKS }
        return when {
            !endsSentence(lastToken) -> Position.INSIDE
            lastToken.last() in SENTENCE_END_MARKS -> Position.OPEN_CASE
            else -> start
        }
    }

    private fun endsSentence(token: String): Boolean {
        if (token.isEmpty()) return false
        val last: Char = token.last()
        if (last in SENTENCE_END_MARKS) return true
        if (last != '.' || token.endsWith("..")) return false
        val stem: String = token.dropLast(1).dropWhile { it in OPENING_MARKS }
        return when {
            stem.isEmpty() -> true // allein stehender Punkt
            '.' in stem -> false // "z.B.", "d.h."
            stem.all { it.isDigit() } -> false // Ordnungszahl "am 3. Mai"
            stem.length == 1 -> false // Initiale/Abkürzung "M. Xinner", "z. B."
            else -> stem.lowercase(Locale.ROOT) !in ABBREVIATIONS
        }
    }
}
