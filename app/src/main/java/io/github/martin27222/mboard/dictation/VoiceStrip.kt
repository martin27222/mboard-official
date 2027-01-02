// WHAT: Leiste über den Tasten für eine Aufnahme (statt der Vorschläge): Stand, Dauer und Pegel, Prompt-Knöpfe, Knöpfe je Zustand.
// WHY: zeigt nur, was VoiceFlow und actionsOf vorgeben; hier steht keine Entscheidung.
package io.github.martin27222.mboard.dictation

import android.annotation.SuppressLint
import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.dpToPx
import io.github.martin27222.mboard.core.VoiceAction
import io.github.martin27222.mboard.core.VoiceFailure
import io.github.martin27222.mboard.core.VoicePrompt
import io.github.martin27222.mboard.core.VoiceState
import io.github.martin27222.mboard.core.actionsOf

@SuppressLint("ViewConstructor")
class VoiceStrip(context: Context, private val taps: Taps) : LinearLayout(context) {
    interface Taps {
        fun onAction(action: VoiceAction)
        fun onPrompt(promptId: String)
    }

    private val label = TextView(context).apply {
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER_VERTICAL
        setPadding(GAP_DP.dpToPx(resources), 0, GAP_DP.dpToPx(resources), 0)
        setOnClickListener { Toast.makeText(context, text, Toast.LENGTH_LONG).show() }
    }
    private val level = View(context)
    private var shown: Pair<VoiceState, List<VoicePrompt>>? = null

    init {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        gravity = Gravity.CENTER_VERTICAL
        isClickable = true // WHY: ein Tipp neben die Knöpfe träfe sonst die verdeckten Vorschläge
        visibility = GONE
    }

    /** [levelNow] 0 bis 1.  Baut die Knöpfe nur bei neuem Zustand neu; ein Tipp während der Aufnahme träfe sonst einen gerade ersetzten. */
    fun show(state: VoiceState, prompts: List<VoicePrompt>, nowMs: Long, levelNow: Float) {
        if (shown != state to prompts) {
            shown = state to prompts
            build(state, prompts)
        }
        if (state is VoiceState.Pinned) {
            label.text = timeOf((state.endedMs ?: nowMs) - state.sinceMs)
            level.scaleY = levelNow.coerceIn(MIN_LEVEL, 1f)
        }
    }

    fun hide() {
        if (shown == null) return
        shown = null
        removeAllViews()
        visibility = GONE
    }

    private fun build(state: VoiceState, prompts: List<VoicePrompt>) {
        removeAllViews()
        val colors = Settings.getValues().mColors
        setBackgroundColor(colors.get(ColorType.STRIP_BACKGROUND) or OPAQUE) // WHY deckend: darunter liegen die Vorschläge
        label.setTextColor(colors.get(ColorType.KEY_TEXT))
        level.setBackgroundColor(colors.get(ColorType.KEY_TEXT))
        visibility = VISIBLE
        if (state is VoiceState.Pinned) return buildPinned(prompts)
        label.text = textOf(state)
        label.isClickable = state is VoiceState.Failed // WHY: neben drei Knöpfen passt ein langer Grund nicht ganz; Tipp zeigt ihn
        addView(label, LayoutParams(0, MATCH, 1f))
        for (action in actionsOf(state)) addView(button(iconOf(action, state) ?: context.getString(nameOf(action)), nameOf(action)) { taps.onAction(action) })
    }

    /** ✕ | Pegel, Dauer | Style: Prompts | ➤ (Rohtext).  WHY „Style:“: zeigt, dass diese Knöpfe formen und ➤ nicht (Nutzer 2026-12-30). */
    private fun buildPinned(prompts: List<VoicePrompt>) {
        label.isClickable = false
        addView(button(DISCARD_ICON, R.string.mboard_voice_discard) { taps.onAction(VoiceAction.DISCARD) })
        addView(level, LayoutParams(LEVEL_WIDTH_DP.dpToPx(resources), LEVEL_HEIGHT_DP.dpToPx(resources)))
        addView(label, LayoutParams(WRAP, MATCH))
        if (prompts.isNotEmpty()) addView(TextView(context).apply {
            text = context.getString(R.string.mboard_voice_style)
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            setPadding(GAP_DP.dpToPx(resources), 0, 0, 0)
            setTextColor(Settings.getValues().mColors.get(ColorType.KEY_TEXT))
        }, LayoutParams(WRAP, MATCH))
        val row = LinearLayout(context)
        for (prompt in prompts) row.addView(button(prompt.name, null) { taps.onPrompt(prompt.id) })
        addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(row) }, LayoutParams(0, MATCH, 1f))
        addView(button(SEND_ICON, R.string.mboard_voice_send_raw) { taps.onAction(VoiceAction.SEND) })
    }

    private fun button(face: String, @StringRes description: Int?, onClick: () -> Unit) = TextView(context).apply {
        text = face
        if (description != null) contentDescription = context.getString(description)
        gravity = Gravity.CENTER
        maxLines = 1
        minWidth = BUTTON_WIDTH_DP.dpToPx(resources)
        setPadding(GAP_DP.dpToPx(resources), 0, GAP_DP.dpToPx(resources), 0)
        setTextColor(Settings.getValues().mColors.get(ColorType.KEY_TEXT))
        layoutParams = LayoutParams(WRAP, MATCH)
        setOnClickListener { onClick() }
    }

    /** „Verwerfen“ steht nur neben „Senden“ als Wort, sonst reicht ✕. */
    private fun iconOf(action: VoiceAction, state: VoiceState): String? =
        if (action == VoiceAction.STOP || (action == VoiceAction.DISCARD && state != VoiceState.Waiting)) DISCARD_ICON else null

    private fun textOf(state: VoiceState): String = when (state) {
        VoiceState.Waiting -> context.getString(R.string.mboard_voice_waiting)
        is VoiceState.Converting -> context.getString(R.string.mboard_voice_converting)
        is VoiceState.Failed -> context.getString(R.string.mboard_voice_failed, state.detail.ifEmpty { context.getString(reasonOf(state.why)) })
        is VoiceState.Ready -> context.getString(R.string.mboard_voice_ready)
        is VoiceState.Inserted -> context.getString(R.string.mboard_voice_inserted)
        VoiceState.Checking, VoiceState.Idle, is VoiceState.Holding, is VoiceState.Pinned -> "" // ohne Leiste bzw. eigene Anzeige
    }

    private companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        const val OPAQUE = 0xFF000000.toInt()
        const val DISCARD_ICON = "✕"
        const val SEND_ICON = "➤"
        const val GAP_DP = 12
        const val BUTTON_WIDTH_DP = 48
        const val LEVEL_WIDTH_DP = 4
        const val LEVEL_HEIGHT_DP = 24
        const val MIN_LEVEL = 0.05f
    }
}

/** z.B. 3:07 */
fun timeOf(ms: Long): String = "%d:%02d".format(ms / 60_000, ms / 1_000 % 60)

@StringRes
private fun reasonOf(why: VoiceFailure): Int = when (why) {
    VoiceFailure.SILENCE -> R.string.mboard_voice_failed_silence
    VoiceFailure.BUSY -> R.string.mboard_voice_failed_busy
    VoiceFailure.PROMPT_GONE -> R.string.mboard_voice_failed_prompt
    VoiceFailure.NOT_SET_UP -> R.string.mboard_voice_failed_setup
    VoiceFailure.OUTDATED -> R.string.mboard_voice_failed_outdated
    VoiceFailure.PROVIDER -> R.string.mboard_voice_failed_provider // nur ohne Grund, z.B. ältere Zusatz-App
    VoiceFailure.CONNECTION -> R.string.mboard_voice_failed_connection
    VoiceFailure.PERMISSION -> R.string.mboard_voice_failed_permission
    VoiceFailure.MICROPHONE -> R.string.mboard_voice_failed_microphone
    VoiceFailure.NO_SOUND -> R.string.mboard_voice_failed_no_sound
    VoiceFailure.UNREADABLE -> R.string.mboard_voice_failed_unreadable
}

@StringRes
private fun nameOf(action: VoiceAction): Int = when (action) {
    VoiceAction.SEND -> R.string.mboard_voice_send_raw
    VoiceAction.DISCARD -> R.string.mboard_voice_discard
    VoiceAction.STOP -> R.string.mboard_voice_stop
    VoiceAction.RETRY -> R.string.mboard_voice_retry
    VoiceAction.INSERT -> R.string.mboard_voice_insert
    VoiceAction.INSERT_RAW -> R.string.mboard_voice_insert_raw
    VoiceAction.UNDO -> R.string.mboard_voice_undo
    VoiceAction.OPEN_APP -> R.string.mboard_voice_open_app
    VoiceAction.GET_APP -> R.string.mboard_voice_get_app
}
