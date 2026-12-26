// Ähnlichkeit zweier Wörter als Anzahl Tippfehler-Schritte (ersetzen, einfügen, auslassen, Nachbarn vertauschen).
// Exports: Similarity.  Dependencies: keine.
// WHY ohne Groß-/Kleinschreibung: "kowalczyk" soll "Kowalczyk" mit Abstand 0 finden.
// WHY Abbruch bei max: läuft je Tastendruck über viele Wörter; weit entfernte Wörter kosten so kaum Zeit.
package io.github.martin27222.mboard.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

object Similarity {
    /** Größter Abstand, der noch unterschieden wird.  WHY 4: darüber ist ein Wort kein Tippfehler des anderen mehr. */
    const val MAX_DISTANCE: Int = 4

    /** Kürzere Wörter bekommen keine Kandidaten (zu viele Zufallstreffer). */
    private const val MIN_LENGTH: Int = 3

    /** Kürzere Wörter werden auch beim Lernen nicht als Tippfehler gedeutet (1 Buchstabe: "a" -> "an" wäre Zufall). */
    private const val MIN_LEARN_LENGTH: Int = 2

    /**
     * Erlaubter Abstand: 1 Tippfehler je [lettersPerTypo] Buchstaben, mindestens 1, höchstens [MAX_DISTANCE]; -1 = Wort zu kurz.
     * Beispiel 3: bis 5 Buchstaben 1, 6-8: 2, 9-11: 3, ab 12: 4.
     * WHY wächst mit der Länge (Vorgabe Nutzer): lange Wörter haben mehr Tippfehler; ob korrigiert wird, entscheidet das Gewicht.
     */
    fun maxDistanceFor(length: Int, lettersPerTypo: Int): Int =
        if (length < MIN_LENGTH) -1 else (length / lettersPerTypo).coerceIn(1, MAX_DISTANCE)

    /**
     * Erlaubter Abstand beim Lernen aus einer Korrektur ([Typos.learnable]): wie [maxDistanceFor], aber schon ab [MIN_LEARN_LENGTH] Buchstaben 1.
     * WHY kürzer als bei Kandidaten: eine Korrektur von Hand ("is" -> "ist") ist ein eindeutiges Signal, keine Zufallssuche (E11).
     */
    fun maxLearnDistanceFor(length: Int, lettersPerTypo: Int): Int =
        if (length < MIN_LEARN_LENGTH) -1 else maxOf(1, maxDistanceFor(length, lettersPerTypo))

    /** Abstand zwischen [a] und [b]; größer als [max] -> [max] + 1. */
    fun distance(a: String, b: String, max: Int): Int {
        if (abs(a.length - b.length) > max || !mayBeWithin(a, b, max)) return max + 1
        val s: String = a.lowercase(Locale.ROOT)
        val t: String = b.lowercase(Locale.ROOT)
        if (s == t) return 0
        // WHY Index-Schleifen: Tastendruck-Pfad, drei wiederverwendete Zeilen statt Matrix (Projektregel "Collections").
        var prev2 = IntArray(t.length + 1)
        var prev = IntArray(t.length + 1) { it }
        var cur = IntArray(t.length + 1)
        for (i in 1..s.length) {
            cur[0] = i
            var rowMin: Int = cur[0]
            for (j in 1..t.length) {
                val cost: Int = if (s[i - 1] == t[j - 1]) 0 else 1
                var best: Int = min(min(prev[j] + 1, cur[j - 1] + 1), prev[j - 1] + cost)
                if (i > 1 && j > 1 && s[i - 1] == t[j - 2] && s[i - 2] == t[j - 1]) {
                    best = min(best, prev2[j - 2] + 1)
                }
                cur[j] = best
                rowMin = min(rowMin, best)
            }
            if (rowMin > max) return max + 1
            val swap: IntArray = prev2
            prev2 = prev
            prev = cur
            cur = swap
        }
        return min(prev[t.length], max + 1)
    }

    /**
     * false = [a] und [b] liegen sicher mehr als [max] Schritte auseinander.
     * Ein Schritt ändert höchstens 2 der vorkommenden Buchstaben (einer weg, einer dazu); bei höchstens 1 Schritt s. [mayBeOneStep].
     * WHY: sortiert fast alle Wörter ohne Matrix und ohne neue Zeichenketten aus (vorher ein Viertel der Rechenzeit, 2026-12-22).
     */
    private fun mayBeWithin(a: String, b: String, max: Int): Boolean =
        if (max <= 1) mayBeOneStep(a, b) else (letterSet(a) xor letterSet(b)).countOneBits() <= 2 * max

    // WHY kein Unterschied zu lowercase(): nur griechisches Sigma am Wortende weicht ab, keine unterstützte Sprache

    /** Vorkommende Buchstaben als Bitmenge, ohne Groß/klein.  WHY 6 Bit je Zeichen: Zusammenfallen zweier Zeichen lässt höchstens ein Wort zu viel durch. */
    private fun letterSet(word: String): Long = word.fold(0L) { set, c -> set or (1L shl (c.lowercaseChar().code and 63)) }

    /** false = mehr als 1 Schritt: vor und nach einem einzigen Schritt (höchstens 2 Buchstaben, vertauscht) sind die Wörter gleich. */
    private fun mayBeOneStep(a: String, b: String): Boolean {
        val shorter: Int = min(a.length, b.length)
        var front = 0
        while (front < shorter && a[front].lowercaseChar() == b[front].lowercaseChar()) front++
        var back = 0
        while (back < shorter - front && a[a.length - 1 - back].lowercaseChar() == b[b.length - 1 - back].lowercaseChar()) back++
        return front + back >= maxOf(a.length, b.length) - 2
    }
}
