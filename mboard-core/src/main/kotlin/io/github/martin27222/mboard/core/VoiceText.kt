// WHAT: Übergang vom Text im Feld zum diktierten Text: Leerzeichen davor oder nicht.
// WHY: zwei Diktate nacheinander klebten sonst aneinander („fertig.Danach“); der Anbieter kennt den Text im Feld nicht (er bekommt ihn nie).
package io.github.martin27222.mboard.core

object VoiceText {
    private const val ENDS_WORD = ".,;:!?…)]}%"

    /** [before]: Zeichen vor der Schreibmarke, null = Feld leer oder unbekannt. */
    fun needsSpaceBefore(before: Int?, text: String): Boolean {
        if (before == null || text.isEmpty() || !Character.isLetterOrDigit(text.codePointAt(0))) return false
        return Character.isLetterOrDigit(before) || (Character.isBmpCodePoint(before) && before.toChar() in ENDS_WORD)
    }
}
