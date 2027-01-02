// WHAT: Shift 1 s halten öffnet die Einstellungen direkt beim Entscheidungs-Protokoll (Anschlussstelle 25); Schalter in Diagnose und Export.
// WHY: Protokoll schnell kopieren, gleich nachdem eine Entscheidung falsch war.  Ersetzt im Original „Shift halten = Feststelltaste“; Doppeltipp stellt weiter fest.
package io.github.martin27222.mboard

import android.content.Context
import android.os.SystemClock
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import io.github.martin27222.mboard.settings.MBoardDestination

object MBoardShiftHold {
    /** WHY 1 s (Vorgabe Nutzer 2026-12-31): das Original stellt nach 1,5 × Long-Press ≈ 0,3 s fest; so kurz öffnete langsames Großschreiben aus Versehen. */
    const val HOLD_MS: Int = 1000

    /** WHY Frist: startet die Einstellungs-Seite nie, springt ein späteres normales Öffnen nicht zum Protokoll. */
    private const val REQUEST_VALID_MS: Long = 10_000

    @Volatile private var enabled: Boolean = MBoardPrefs.DECISION_LOG_SHIFT_DEFAULT

    @Volatile private var requestedAtMs: Long? = null

    /** LatinIME.onStartInputViewInternal: Schalter übernehmen, bei jedem Zeigen der Tastatur.  @JvmStatic: Aufruf aus Java. */
    @JvmStatic
    fun refresh(context: Context) {
        enabled = context.prefs().getBoolean(MBoardPrefs.DECISION_LOG_SHIFT, MBoardPrefs.DECISION_LOG_SHIFT_DEFAULT)
    }

    /**
     * PointerTracker: Halte-Timer auch für Shift starten, dann mit [HOLD_MS].
     * WHY nicht bei gesperrtem Gerät: das Protokoll zeigt Getipptes; Einstellungen öffnen dort nicht.
     * WHY nur im Alphabet: auf den Symbol-Seiten trägt der Umschalter (=\<, ?123) ebenfalls den Code SHIFT (Gegenprüfung 2026-12-31).
     */
    @JvmStatic
    fun takesHold(key: Key, keyboard: Keyboard?): Boolean =
        key.code == KeyCode.SHIFT && keyboard?.mId?.element?.isAlphabet == true && enabled && !Settings.getValues().mIsLocked

    /** KeyboardActionListenerImpl, kurz vor dem Öffnen der Einstellungen: nächster Start der Einstellungen zeigt das Protokoll. */
    fun requestDecisionLog() {
        requestedAtMs = SystemClock.elapsedRealtime()
    }

    /**
     * SettingsActivity, einmal beim ersten Aufbau: Startseite, null = Hauptseite.  Nimmt die Anfrage weg.
     * WHY Merker im selben Prozess statt Intent-Extra: die Einstellungs-Seite ist exportiert; ein Extra könnte jede App setzen.
     */
    @JvmStatic
    fun takeStartDestination(): String? {
        val at: Long = requestedAtMs ?: return null
        requestedAtMs = null
        return if (SystemClock.elapsedRealtime() - at <= REQUEST_VALID_MS) MBoardDestination.DecisionLog else null
    }
}
