// WHAT: Anzeige über Enter, solange der Finger liegt: Mikrofon, Dauer, „↑ fixieren“, „← verwerfen“; oder ein Hinweis, warum nichts aufnimmt.
// WHY: als PopupKeysPanel, denn das Original leitet jede Bewegung des Fingers an sein Popup weiter; so braucht die Geste keinen eigenen Weg im PointerTracker.
package io.github.martin27222.mboard.dictation

import android.annotation.SuppressLint
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.KeyboardActionListener
import helium314.keyboard.keyboard.MainKeyboardView
import helium314.keyboard.keyboard.PopupKeysPanel
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Colors
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.dpToPx
import io.github.martin27222.mboard.core.VoiceState

/** [hint] null = Aufnahme-Geste; sonst zeigt die Anzeige nur ihn, und das Loslassen bewirkt nichts (auch kein Enter). */
@SuppressLint("ViewConstructor")
class VoiceHoldPanel(private val keyboardView: MainKeyboardView, key: Key, hint: String?, private val gesture: Gesture) :
    LinearLayout(keyboardView.context), PopupKeysPanel {

    interface Gesture {
        /** Weg seit dem Halten in Tastenhöhen. */
        fun onMove(right: Float, up: Float)
        fun onRelease()

        /** Beendet, ohne dass der Finger losließ. */
        fun onLost()
    }

    private val pin: TextView = row(context.getString(R.string.mboard_voice_hint_pin))
    private val time: TextView = row(timeOf(LONGEST_MS))
    private val discard: TextView = row(context.getString(R.string.mboard_voice_hint_discard))
    private val stepPx: Float = key.height.toFloat()
    private var downX = 0
    private var downY = 0

    init {
        orientation = VERTICAL
        val padding: Int = PADDING_DP.dpToPx(resources)
        setPadding(padding, padding, padding, padding)
        val colors: Colors = Settings.getValues().mColors
        setBackgroundColor(colors.get(ColorType.POPUP_KEYS_BACKGROUND))
        for (row in if (hint == null) listOf(pin, time, discard) else listOf(row(hint))) addView(row)
        // WHY nicht …Relative…: ohne Eltern-Ansicht (Größe wird vorab gemessen) bleibt die Leserichtung offen, das Symbol fehlte
        time.setCompoundDrawablesWithIntrinsicBounds(R.drawable.sym_keyboard_voice_rounded, 0, 0, 0)
        time.compoundDrawables.filterNotNull().forEach { it.mutate().setTint(colors.get(ColorType.POPUP_KEY_TEXT)) }
        discard.typeface = Typeface.DEFAULT_BOLD // breiteste Fassung messen, sonst bricht sie später um
        placeAbove(key)
        discard.typeface = Typeface.DEFAULT
        time.text = timeOf(0)
    }

    /** Sichtbar nur, solange die Geste offen ist: nach dem Fixieren liegt der Finger noch, die Leiste übernimmt. */
    fun show(state: VoiceState, nowMs: Long) {
        isInvisible(state !is VoiceState.Holding)
        if (state !is VoiceState.Holding) return
        time.text = timeOf(nowMs - state.sinceMs)
        discard.typeface = if (state.discards) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        for (other in listOf(pin, time)) other.alpha = if (state.discards) FADED else 1f
    }

    private fun isInvisible(hidden: Boolean) {
        visibility = if (hidden) View.INVISIBLE else View.VISIBLE
    }

    private fun row(label: String) = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextColor(Settings.getValues().mColors.get(ColorType.POPUP_KEY_TEXT))
    }

    /** WHY Größe jetzt messen: danach ändert sich nur die Zeit, und die Anzeige soll dabei stehen bleiben. */
    private fun placeAbove(key: Key) {
        measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        layoutParams = ViewGroup.LayoutParams(measuredWidth, measuredHeight)
        val origin = IntArray(2)
        keyboardView.getLocationInWindow(origin)
        val left: Int = key.x + key.width / 2 - measuredWidth / 2
        x = origin[0] + left.coerceIn(0, maxOf(0, keyboardView.width - measuredWidth)).toFloat()
        y = maxOf(0, origin[1] + key.y - measuredHeight).toFloat()
    }

    // ---------------------------------------------------------------- PopupKeysPanel; Koordinaten bleiben die der Tastatur

    override fun onDownEvent(x: Int, y: Int, pointerId: Int, eventTime: Long) {
        downX = x
        downY = y
    }

    override fun onMoveEvent(x: Int, y: Int, pointerId: Int, eventTime: Long) = gesture.onMove((x - downX) / stepPx, (downY - y) / stepPx)

    override fun onUpEvent(x: Int, y: Int, pointerId: Int, eventTime: Long) = gesture.onRelease()

    override fun dismissPopupKeysPanel() {
        if (!isShowingInParent) return
        gesture.onLost()
        keyboardView.onDismissPopupKeysPanel()
    }

    override fun translateX(x: Int): Int = x

    override fun translateY(y: Int): Int = y

    override fun getContainerView(): View = this

    override fun showPopupKeysPanel(
        parentView: View, controller: PopupKeysPanel.Controller, pointX: Int, pointY: Int, listener: KeyboardActionListener,
    ) = keyboardView.onShowPopupKeysPanel(this)

    override fun showPopupKeysPanel(
        parentView: View, controller: PopupKeysPanel.Controller, pointX: Int, pointY: Int, onReleaseKey: (Key) -> Unit,
    ) = keyboardView.onShowPopupKeysPanel(this)

    private companion object {
        const val PADDING_DP = 12
        const val FADED = 0.4f

        /** Breiteste Anzeige der Zeit. */
        const val LONGEST_MS = 600_000L
    }
}
