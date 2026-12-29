// WHAT: Satzzeichen, das direkt nach einem Leerzeichen getippt wird, gehört ans Wort davor: "Wort ␣," -> "Wort, ".
// WHY: nach einer Autokorrektur steht das Leerzeichen schon da; ohne den Tausch braucht das Komma erst die Löschtaste, und die holte das Getippte zurück.
package io.github.martin27222.mboard.core

object PunctuationSpacing {
    /** So viel Text vor dem Cursor wird für das passende öffnende Zeichen gelesen; steht es weiter vorn, bleibt das Leerzeichen. */
    const val LOOK_BEHIND_CHARS: Int = 500

    private const val SENTENCE_MARKS: String = ".,!?…"

    /** WHY erst beim nächsten Leerzeichen: ":" und ";" beginnen auch Smileys ("Hallo :)", ":D"); ob es einer wird, zeigt erst das nächste Zeichen. */
    private const val DELAYED_MARKS: String = ":;"

    /** Schließendes Zeichen -> öffnende, die es schließt.  Gleiches Zeichen auf beiden Seiten (") zählt über gerade/ungerade. */
    private val OPENING_OF: Map<Char, String> = mapOf(
        ')' to "(", ']' to "[", '}' to "{", '“' to "„", '”' to "“„", '«' to "»", '»' to "«", '"' to "\"",
    )

    /** Nach diesen Zeichen steht das Leerzeichen mit Absicht ("- ,", "( .") oder es fehlt ein Wort. */
    private const val NOT_AFTER: String = "([{„-–—/:;&"

    /** [textBeforeCursor] endet mit einem gerade getippten Leerzeichen: [mark] rückt davor. */
    fun movesBeforeSpace(mark: Char, textBeforeCursor: CharSequence): Boolean {
        if (!endsWithWordAndSpace(textBeforeCursor)) return false
        return mark in SENTENCE_MARKS || OPENING_OF[mark]?.let { opening -> isOpen(mark, opening, textBeforeCursor) } == true
    }

    /** [textBeforeCursor] endet mit "Wort :" bzw. "Wort ;", jetzt folgt ein Leerzeichen: das Zeichen rückt ans Wort ("Wort: "). */
    fun movesDelayedMark(textBeforeCursor: CharSequence): Boolean =
        textBeforeCursor.isNotEmpty() && textBeforeCursor.last() in DELAYED_MARKS && endsWithWordAndSpace(textBeforeCursor.dropLast(1))

    private fun endsWithWordAndSpace(text: CharSequence): Boolean {
        val last: Char = text.dropLast(1).lastOrNull() ?: return false
        return text.last() == ' ' && !last.isWhitespace() && last !in NOT_AFTER
    }

    /** Im Absatz ist ein Zeichen aus [opening] offen, das [closing] schließt. */
    private fun isOpen(closing: Char, opening: String, text: CharSequence): Boolean {
        val paragraph: String = text.takeLastWhile { it != '\n' }.toString()
        val opened: Int = paragraph.count { it in opening }
        return if (closing in opening) opened % 2 == 1 else opened > paragraph.count { it == closing }
    }
}
