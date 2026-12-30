// WHAT: Diktat im echten LatinIME: Leerzeichen davor, Auswahl ersetzen, Rückgängig, letztes Wort wird nicht wieder aufgenommen (nie gelernt).
package io.github.martin27222.mboard.dictation

import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.core.content.edit
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.ShadowFacilitator2
import helium314.keyboard.latin.ShadowKeyboardSwitcher
import helium314.keyboard.latin.suggestions.SuggestedWordInfo
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.ToolbarMode
import helium314.keyboard.latin.utils.prefs
import io.github.martin27222.mboard.MBoardBridge
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [
    ShadowLocaleManagerCompat::class, ShadowInputMethodManager2::class, ShadowInputMethodService::class, ShadowKeyboardSwitcher::class,
    ShadowFacilitator2::class,
])
class VoiceInsertionTest {
    private val ime = Robolectric.setupService(LatinIME::class.java)
    private val insertion = VoiceInsertion()
    private val field = ShadowInputMethodService

    /** WHY EXPANDABLE: in der Voreinstellung TOOLBAR_KEYS gibt es keine Vorschläge, dann nimmt das Original nie ein Wort wieder auf. */
    @BeforeTest
    fun reset() {
        field.reset()
        ime.prefs().edit { putString(Settings.PREF_TOOLBAR_MODE, ToolbarMode.EXPANDABLE.name) }
    }

    private fun open(text: String, selectionStart: Int = text.length, type: Int = InputType.TYPE_CLASS_TEXT) {
        field.text = text
        field.selectionStart = selectionStart
        field.selectionEnd = text.length
        field.currentInputType = type
        val info = EditorInfo().apply { inputType = type; initialSelStart = selectionStart; initialSelEnd = text.length }
        ime.onStartInput(info, false)
        ime.onStartInputView(info, false)
    }

    @Test
    fun `space only where a word would stick to the text`() {
        for ((before, after) in mapOf("" to "Hallo", "Ja." to "Ja. Hallo", "Ja " to "Ja Hallo", "(" to "(Hallo")) {
            open(before)
            assertTrue(insertion.insert(ime, "Hallo"))
            assertEquals(after, field.text)
        }
    }

    @Test
    fun `no space in an address field`() {
        open("a.", type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        insertion.insert(ime, "b")
        assertEquals("a.b", field.text)
    }

    @Test
    fun `one space after a picked suggestion, where the original adds one itself`() {
        open("")
        ime.pickSuggestionManually(SuggestedWordInfo("Hallo", "", 0, 0, Dictionary.DICTIONARY_USER_TYPED, 0, 0))
        assertEquals("Hallo", field.text)
        insertion.insert(ime, "Welt")
        assertEquals("Hallo Welt", field.text)
    }

    @Test
    fun `undo restores a replaced selection, only once`() {
        open("Ja nein", selectionStart = 3)
        insertion.insert(ime, "vielleicht")
        assertEquals("Ja vielleicht", field.text)
        assertTrue(insertion.remove(ime))
        assertEquals("Ja nein", field.text)
        assertFalse(insertion.remove(ime))
    }

    @Test
    fun `undo leaves a changed text alone`() {
        open("Ja.")
        insertion.insert(ime, "Hallo")
        field.text = "Ja. Hallo!"
        field.selectionStart = field.text.length
        field.selectionEnd = field.text.length
        ime.onUpdateSelection(9, 9, 10, 10, -1, -1) // die App meldet die Änderung
        assertFalse(insertion.remove(ime))
        assertEquals("Ja. Hallo!", field.text)
    }

    /** WHY: ein wieder aufgenommenes Wort würde mit dem nächsten Leerzeichen als getippt gelernt. */
    @Test
    fun `last word is not taken up again`() {
        open("")
        insertion.insert(ime, "Hallo Welt")
        assertEquals(false, MBoardBridge.wordComposer()?.isComposingWord)
        ime.onTextInput(" und Mond")
        assertEquals(true, MBoardBridge.wordComposer()?.isComposingWord) // Gegenprobe: gewöhnlicher Text wird aufgenommen
    }
}
