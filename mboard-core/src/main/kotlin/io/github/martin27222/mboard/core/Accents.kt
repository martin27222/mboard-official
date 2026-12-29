// WHAT: Buchstaben mit Zusatzzeichen (ä, ß, é, ő …) und ihr Grundbuchstabe: die Taste, auf der sie liegen und lange gedrückt werden.
// WHY: eigene Quote "Zusatzzeichen vergessen" ([ErrorModel]): der Finger trifft die richtige Taste, nur das lange Drücken fehlt.  Das ist ein
//     anderer Fehler als "Nachbartaste getroffen" und viel häufiger (Gerät 2026-12-21: ü 5,2 %, Nachbartaste 0,17 %).
package io.github.martin27222.mboard.core

import java.text.Normalizer
import java.util.Locale

/**
 * Schreibweise eines gemeinten Buchstabens; je Schreibweise wird "Zusatzzeichen vergessen" eigens gelernt ([ErrorModel]).
 * WHY 3 Fälle (Vorgabe Nutzer 2026-12-23): groß braucht die Umschalttaste zusätzlich zum langen Drücken; am Satzanfang schaltet die
 *     Tastatur selbst um, dort fehlt der zusätzliche Tastendruck.  [code]: Teil des Zähler-Schlüssels ([MeantCounts.accentKey]), nie ändern.
 */
enum class LetterCase(val code: Char) {
    LOWER('k'),
    /** Groß außerhalb des ersten Buchstabens am Satzanfang: Umschalttaste selbst gedrückt (oder vergessen). */
    SHIFTED('g'),
    /** Erster Buchstabe am Satzanfang, gleich ob groß oder klein im Kandidaten: die Satzanfang-Regel bestimmt die Schreibweise. */
    SENTENCE_START('s');

    companion object {
        fun of(letter: Char, isFirstAtSentenceStart: Boolean): LetterCase = when {
            isFirstAtSentenceStart -> SENTENCE_START
            letter.isUpperCase() -> SHIFTED
            else -> LOWER
        }

        /**
         * Schreibweise je Zeichen von [word] klein ([Locale.ROOT]), also mit denselben Stellen wie [Typos.align] und [PlacedEdit.meantIndex].
         * WHY je kleingeschriebenem Zeichen: "İ" wird klein zu 2 Zeichen; die Stellen dahinter verschöben sich sonst.
         */
        fun of(word: String, atSentenceStart: Boolean): List<LetterCase> = word.withIndex().flatMap { (i, c) ->
            val case: LetterCase = of(c, i == 0 && atSentenceStart)
            List(c.toString().lowercase(Locale.ROOT).length) { case }
        }
    }
}

/** Ein gemeinter Zusatzbuchstabe [letter] (klein) in Schreibweise [case]; [forgotten]: als sein Grundbuchstabe getippt. */
data class AccentUse(val letter: Char, val case: LetterCase, val forgotten: Boolean)

object Accents {
    /** Zusatzbuchstaben der unterstützten Sprachen (Deutsch, Spanisch, Ungarisch); über sie wird die gemeinsame Quote gelernt. */
    const val LETTERS: String = "äöüßáéíóúőűñ"

    /** Grundbuchstabe von [letter] (klein) oder null.  WHY Unicode-Zerlegung: gilt für jedes Zusatzzeichen ohne Liste; nur ß zerlegt sie nicht. */
    fun baseOf(letter: Char): Char? {
        if (letter == 'ß') return 's'
        if (letter.code < FIRST_NON_ASCII) return null
        return Normalizer.normalize(letter.toString(), Normalizer.Form.NFD).first().takeIf { it != letter && it.isLetter() }
    }

    /**
     * Akzentart von [letter] (klein): die Zusatzzeichen der Unicode-Zerlegung (Umlaut ä ö ü, Akut á é ó, Doppelakut ő ű, Tilde ñ), ß eine
     *     eigene; null = kein Zusatzbuchstabe.  WHY Zerlegung statt Liste (Vorgabe Nutzer 2026-12-27): gilt für jede Sprache ohne Pflege.
     */
    fun markOf(letter: Char): String? {
        if (baseOf(letter) == null) return null
        if (letter == 'ß') return "ß"
        return Normalizer.normalize(letter.toString(), Normalizer.Form.NFD).drop(1)
    }

    /** Buchstaben derselben Akzentart wie [letter] aus [LETTERS], dazu [letter] selbst. */
    fun sameMark(letter: Char): Set<Char> = (LETTERS.filter { markOf(it) == markOf(letter) } + letter).toSet()

    /**
     * Akzentarten mit der Startquote [ProbabilityConfig.accentForgottenHard], alle übrigen [ProbabilityConfig.accentForgotten].
     * WHY Akut und Doppelakut (Vorgabe Nutzer 2026-12-27): umständlicher zu tippen als ä ö ü, werden öfter weggelassen.
     */
    val HARD_MARKS: Set<String> = setOf("\u0301", "\u030B")

    /** [typed] ist der Grundbuchstabe von [meant]: das lange Drücken fehlte ("u" statt "ü"). */
    fun isForgotten(typed: Char, meant: Char): Boolean = baseOf(meant) == typed

    /**
     * Zusatzbuchstaben von [meant] mit Schreibweise; [forgottenAt]: Stellen der vergessenen (im klein geschriebenen [meant]).
     * WHY alle Buchstaben mit Grundbuchstabe, nicht nur [LETTERS]: die Quote gilt für jeden ([ErrorModel]), [LETTERS] ist nur die gemeinsame Stufe.
     */
    fun uses(meant: String, atSentenceStart: Boolean, forgottenAt: Set<Int>): List<AccentUse> {
        val cases: List<LetterCase> = LetterCase.of(meant, atSentenceStart)
        return meant.lowercase(Locale.ROOT).withIndex().filter { (_, c) -> baseOf(c) != null }.map { (i, c) -> AccentUse(c, cases[i], i in forgottenAt) }
    }

    /** Stellen im gemeinten Wort, an denen [placed] ein vergessenes Zusatzzeichen ist. */
    fun forgottenAt(placed: List<PlacedEdit>): Set<Int> = placed.filter { step ->
        val edit: Edit = step.edit
        edit is Edit.Replaced && isForgotten(edit.typed, edit.meant)
    }.mapTo(HashSet()) { it.meantIndex }

    private const val FIRST_NON_ASCII: Int = 0x80
}
