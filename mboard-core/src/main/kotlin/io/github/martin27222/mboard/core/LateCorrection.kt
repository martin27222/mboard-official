// WHAT: Prüft, ob eine erst nach dem Übernehmen fertige Korrektur das Wort im Text noch ersetzen darf (nachträgliche Korrektur).
// WHY: eigene reine Funktion: die App ändert dabei Text hinter dem Cursor; ob das sicher ist, entscheidet nur der Text, nicht der Zeitpunkt.
package io.github.martin27222.mboard.core

object LateCorrection {
    /**
     * Seit dem Übernehmen wurde nur weitergetippt: vor dem Cursor steht genau [typed] + [separator] + [composing] (Wort im Aufbau, sonst leer),
     *     der Cursor steht an [cursor] = [typedEnd] (Ende von [typed] beim Übernehmen) + beide Längen, nichts ist markiert.
     * WHY Text und Stelle: dasselbe Wort kann mehrfach im Text stehen; nur an der gemerkten Stelle ist es das übernommene.
     * Grenze nächstes Trennzeichen (Vorgabe Nutzer 2026-12-25) prüft die App: mit dem nächsten übernommenen Wort verfällt die Korrektur.
     */
    fun fits(textBeforeCursor: CharSequence?, cursor: Int, hasSelection: Boolean, typed: String, separator: String, typedEnd: Int, composing: String): Boolean {
        if (textBeforeCursor == null || hasSelection || typed.isEmpty()) return false
        val expected: String = typed + separator + composing
        return cursor == typedEnd + separator.length + composing.length && textBeforeCursor.endsWith(expected)
    }
}
