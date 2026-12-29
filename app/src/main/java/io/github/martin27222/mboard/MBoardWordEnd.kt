// WHAT: Text am Wortende: Satzzeichen ans Wort rücken, Löschtaste nach einer Autokorrektur in zwei Schritten.
// WHY: eigene Datei: beides betrifft nur den Text zwischen Wort und Cursor, nicht die Entscheidung über das Wort (MBoardBridge).
package io.github.martin27222.mboard

import helium314.keyboard.latin.LastComposedWord
import helium314.keyboard.latin.RichInputConnection
import helium314.keyboard.latin.settings.SettingsValues
import helium314.keyboard.latin.utils.InputTypeUtils
import io.github.martin27222.mboard.core.PunctuationSpacing

/** WHY ohne Sperre: alle Aufrufe kommen vom UI-Thread. */
object MBoardWordEnd {
    /** Autokorrektur [word], deren Leerzeichen gelöscht wurde; der Cursor stand danach an [cursor] = Wortende. */
    private class Kept(val word: LastComposedWord, val cursor: Int)

    private var kept: Kept? = null

    /** InputLogic.tryStripSpaceAndReturnWhetherShouldSwapInstead: [codePoint] folgt auf ein gerade getipptes Leerzeichen und rückt davor. */
    @JvmStatic
    fun movesBeforeSpace(codePoint: Int, connection: RichInputConnection, settings: SettingsValues): Boolean {
        // WHY isUsuallyPrecededBySpace: im Französischen gehört das Leerzeichen vor "!" und "?"
        if (!isAllowed(connection, settings) || !Character.isBmpCodePoint(codePoint) || settings.isUsuallyPrecededBySpace(codePoint)) return false
        return PunctuationSpacing.movesBeforeSpace(codePoint.toChar(), textBefore(connection))
    }

    /** InputLogic.handleSeparatorEvent, vor einem Leerzeichen: "Wort :" wird zu "Wort:". */
    @JvmStatic
    fun attachDelayedMark(connection: RichInputConnection, settings: SettingsValues) {
        if (!isAllowed(connection, settings)) return
        val text: CharSequence = textBefore(connection)
        if (!PunctuationSpacing.movesDelayedMark(text) || settings.isUsuallyPrecededBySpace(text.last().code)) return
        connection.deleteTextBeforeCursor(2)
        connection.commitText(text.last().toString(), 1)
    }

    /**
     * InputLogic.handleBackspaceEvent: hinter der rücknehmbaren Übernahme [word] steht genau ihr Trennzeichen (Leerzeichen, Komma, Punkt, …)
     * -> nur das Trennzeichen löschen (true = erledigt).  Die Korrektur bleibt, nichts wird umgelernt; erst das nächste Löschen,
     * das einen Buchstaben des Worts träfe, holt das Getippte zurück ([takeKept]).
     * WHY: meist soll nur ein Satzzeichen ans Wort, ein Satzzeichen ersetzt werden oder das Wort weitergehen (Vorgabe Nutzer 2026-12-22,
     * jedes Trennzeichen 2026-12-25: „erst Korrektur rückgängig, wenn ich einen Buchstaben vom Wort lösche“).
     */
    @JvmStatic
    fun deleteOnlySeparator(word: LastComposedWord, connection: RichInputConnection): Boolean {
        kept = null
        val separator: String = word.mSeparatorString
        if (!word.canRevertCommit() || separator == LastComposedWord.NOT_A_SEPARATOR) return false
        if (connection.hasSelection() || !connection.isCursorPositionKnown) return false
        if (!connection.sameAsTextBeforeCursor(word.mCommittedWord.toString() + separator)) return false
        connection.deleteTextBeforeCursor(separator.length)
        MBoardBridge.rememberRevertible(word, connection)
        kept = Kept(MBoardBridge.reactivated(word, LastComposedWord.NOT_A_SEPARATOR), connection.expectedSelectionStart)
        return true
    }

    /**
     * Steht der Cursor noch am Wortende nach [deleteOnlySeparator], liefert das die Übernahme (ohne Trennzeichen), sonst null.
     * Nur einmal: danach ist sie zurückgenommen (Löschtaste) oder wird weiterbearbeitet (Buchstabe).
     */
    @JvmStatic
    fun takeKept(connection: RichInputConnection): LastComposedWord? {
        val current: Kept = kept ?: return null
        kept = null
        val isThere: Boolean = !connection.hasSelection() && connection.expectedSelectionStart == current.cursor &&
            connection.sameAsTextBeforeCursor(current.word.mCommittedWord.toString())
        return if (isThere) current.word else null
    }

    /** Feldwechsel: Textstelle gilt nur im alten Feld. */
    fun clear() {
        kept = null
    }

    /** WHY: in Web-Adresse, E-Mail und Passwort ist ein Punkt nach dem Leerzeichen kein Satzzeichen (Bedingungen des Originals fürs automatische Leerzeichen). */
    private fun isAllowed(connection: RichInputConnection, settings: SettingsValues): Boolean =
        settings.mInputAttributes.mShouldInsertSpacesAutomatically && settings.mSpacingAndPunctuations.mCurrentLanguageHasSpaces &&
            !InputTypeUtils.isUriOrEmailType(settings.mInputAttributes.mInputType) && !connection.hasSelection()

    private fun textBefore(connection: RichInputConnection): CharSequence =
        connection.getTextBeforeCursor(PunctuationSpacing.LOOK_BEHIND_CHARS, 0) ?: ""
}
