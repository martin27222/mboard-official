// WHAT: Setzt diktierten Text an die Schreibmarke (ersetzt eine Auswahl) und nimmt ihn auf „Rückgängig“ wieder heraus.
// WHY: der Text wird nie gelernt; deshalb nimmt die Tastatur sein letztes Wort nicht wieder auf (LatinIME.onTextInput ohne resumesWord).
package io.github.martin27222.mboard.dictation

import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.RichInputConnection
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.settings.SettingsValues
import io.github.martin27222.mboard.MBoardBridge
import io.github.martin27222.mboard.core.VoiceText

/** Merkt sich die letzte Einfügung.  Nur im Haupt-Thread. */
class VoiceInsertion {
    private class Done(val inserted: String, val replaced: String)

    private var last: Done? = null

    /** false = kein Textfeld da; nichts geändert. */
    fun insert(ime: LatinIME, text: String): Boolean {
        val connection: RichInputConnection = MBoardBridge.connection()?.takeIf { it.isConnected } ?: return false
        val replaced: String = if (connection.hasSelection()) connection.getSelectedText(0)?.toString().orEmpty() else ""
        val inserted: String = if (needsSpace(ime, connection, text)) " $text" else text
        ime.onTextInput(inserted, false)
        last = Done(inserted, replaced)
        return true
    }

    /** false = der Text vor der Schreibmarke ist nicht mehr der eingefügte; nichts geändert. */
    fun remove(ime: LatinIME): Boolean {
        val done: Done = last ?: return false
        last = null
        val connection: RichInputConnection = MBoardBridge.connection()?.takeIf { it.isConnected } ?: return false
        if (connection.hasSelection() || connection.getTextBeforeCursor(done.inserted.length, 0)?.toString() != done.inserted) return false
        connection.beginBatchEdit()
        connection.finishComposingText()
        MBoardBridge.wordComposer()?.reset() // WHY: ein wieder aufgenommenes Wort gehört zum gelöschten Text
        connection.deleteTextBeforeCursor(done.inserted.length)
        if (done.replaced.isNotEmpty()) connection.commitText(done.replaced, 1)
        connection.endBatchEdit()
        KeyboardSwitcher.getInstance().updateShiftState(ime.currentAutoCapsState, ime.currentRecapitalizeState)
        return true
    }

    private fun needsSpace(ime: LatinIME, connection: RichInputConnection, text: String): Boolean {
        if (ime.hasPhantomSpace()) return false // das Original setzt es selbst
        val settings: SettingsValues = Settings.getValues()
        if (!settings.shouldInsertSpacesAutomatically() || !settings.mSpacingAndPunctuations.mCurrentLanguageHasSpaces) return false
        return VoiceText.needsSpaceBefore(connection.codePointBeforeCursor.takeIf(Character::isValidCodePoint), text)
    }
}
