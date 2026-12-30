// WHAT: Brücke zwischen Original und Sprachaufnahme (Anschlussstelle 24): je Stelle im Original eine Funktion, ausgeschaltet ohne Wirkung.
// WHY: der Schalter (R.bool.mboard_voice, an in release und beta, aus in debug) wird genau hier geprüft; ohne ihn entsteht nichts von der Sprachaufnahme.
package io.github.martin27222.mboard

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.MainKeyboardView
import helium314.keyboard.keyboard.PopupKeysPanel
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.Constants
import io.github.martin27222.mboard.dictation.VoiceController

object MBoardVoice {
    private var controller: VoiceController? = null

    @JvmStatic
    fun isEnabled(context: Context): Boolean = context.resources.getBoolean(R.bool.mboard_voice)

    /** KeyboardSwitcher: die Leiste braucht Platz, auch wenn die Vorschläge ausgeschaltet sind. */
    @JvmStatic
    val isStripShown: Boolean get() = controller?.isStripShown == true

    /** LatinIME.setInputView. */
    @JvmStatic
    fun onInputViewCreated(ime: LatinIME, inputView: View) {
        if (!isEnabled(ime)) return
        val stripContainer: ViewGroup = inputView.findViewById<View>(R.id.suggestion_strip_view).parent as? ViewGroup ?: error("Leiste ohne Rahmen")
        val voice: VoiceController = controller ?: VoiceController(ime.applicationContext).also { controller = it }
        voice.attach(ime, stripContainer)
    }

    /** LatinIME.onStartInputViewInternal, am Ende. */
    @JvmStatic
    fun onStartInputView(isNewField: Boolean) {
        controller?.onShown(isNewField)
    }

    /** LatinIME.onWindowHidden. */
    @JvmStatic
    fun onHidden() {
        controller?.onHidden()
    }

    @JvmStatic
    fun onDestroy() {
        controller?.detach()
    }

    /** PointerTracker.startLongPressTimer und MainKeyboardView.showPopupKeysKeyboard: Halten auf [key] nimmt auf, statt das Popup zu zeigen. */
    @JvmStatic
    fun takesHold(key: Key): Boolean = isEnter(key.code) && controller?.canHold() == true

    /** MainKeyboardView.showPopupKeysKeyboard, nach [takesHold]. */
    @JvmStatic
    fun showHoldPanel(key: Key, view: MainKeyboardView): PopupKeysPanel? = controller?.holdPanel(key, view)

    /** PointerTracker.onCancelEvent: das System nimmt die Berührung weg; das Original meldet danach ein Loslassen, das sonst senden würde. */
    @JvmStatic
    fun onTouchCancelled() {
        controller?.onLost()
    }

    /** MainKeyboardView.processMotionEvent: Finger neben dem, der die Anzeige hält. */
    @JvmStatic
    fun onOtherFinger(event: MotionEvent) {
        if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) controller?.onLost()
    }

    /** KeyboardActionListenerImpl.onCodeInput: true = verbraucht. */
    @JvmStatic
    fun onKeyInput(code: Int): Boolean = controller?.onKeyInput(isEnter(code)) == true

    private fun isEnter(code: Int): Boolean = code == Constants.CODE_ENTER || code == KeyCode.SHIFT_ENTER
}
