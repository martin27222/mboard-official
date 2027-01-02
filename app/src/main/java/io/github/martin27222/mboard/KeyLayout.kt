// WHAT: Tastenlage der benutzten Tastatur in Tasten-Einheiten: Mitten von Buchstaben, Ziffern, Leertaste und Punkt, je Tastatur gemerkt.
// WHY: eigene Datei: die Brücke stieß an die Längengrenze; die Tastenlage hat keinen Zustand außer dem Zwischenspeicher je Tastatur.
package io.github.martin27222.mboard

import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.Keyboard
import io.github.martin27222.mboard.core.FingerOffsets
import io.github.martin27222.mboard.core.KeyPoint
import io.github.martin27222.mboard.core.Posture
import io.github.martin27222.mboard.core.TouchInput

object KeyLayout {
    /** Tastenmitten der zuletzt benutzten Tastatur.  WHY gemerkt: je Tastendruck gebraucht, ändert sich nur beim Layout-Wechsel. */
    @Volatile private var keyCentres: Pair<Keyboard, Map<Char, KeyPoint>>? = null

    /**
     * Nur die Tastenlage, jeder Fingerpunkt unbekannt.  WHY ohne Versatz, Shift, Tastenwahl, Trennzeichen und Zeiten: die gemerkten Werte je Stelle
     *     gehören zu Tastendrücken, die nicht mehr der Reihe nach zu den Zeichen passen; ohne Versatz lernt der Finger-Versatz nichts daraus.
     */
    fun keysOnly(length: Int, keyboard: Keyboard, keyWidth: Double, keyHeight: Double, posture: Posture): TouchInput {
        val choice: ChoiceKeys = choiceKeysOf(keyboard, keyWidth, keyHeight)
        val space: Map<Char, KeyPoint> = choice.centres.filterKeys { it == FingerOffsets.SPACE }
        return TouchInput(
            List(length) { null }, keyCentresOf(keyboard, keyWidth, keyHeight), posture = posture,
            otherKeys = digitCentresOf(keyboard, keyWidth, keyHeight) + space, halfSpans = choice.halfSpans,
        )
    }

    @Volatile private var digitCentres: Pair<Keyboard, Map<Char, KeyPoint>>? = null

    /**
     * Mitte jeder Ziffern-Taste von [keyboard] (Ziffernreihe), in Tasten-Einheiten; leer ohne Ziffernreihe.
     * WHY: das Fehler-Modell wiegt "3 statt e" über den Fingerpunkt (README_MBOARD_MODELL_VERTIPPEN.md "Taste statt Taste mit Fingerpunkt").
     */
    fun digitCentresOf(keyboard: Keyboard, keyWidth: Double, keyHeight: Double): Map<Char, KeyPoint> {
        digitCentres?.takeIf { it.first === keyboard }?.let { return it.second }
        val centres: Map<Char, KeyPoint> = keyboard.sortedKeys
            .filter { it.code in '0'.code..'9'.code }
            .associate { key -> key.code.toChar() to KeyPoint((key.x + key.width / 2.0) / keyWidth, (key.y + key.height / 2.0) / keyHeight) }
        digitCentres = Pair(keyboard, centres)
        return centres
    }

    /** Wählbare Tasten der Tastenwahl: Mitten (Buchstaben klein, Leertaste, Punkt) und halbe Zusatzbreite der Leertaste, in Tasten. */
    class ChoiceKeys(val centres: Map<Char, KeyPoint>, val halfSpans: Map<Char, Double>)

    @Volatile private var choiceKeys: Pair<Keyboard, ChoiceKeys>? = null

    /**
     * [keyCentresOf] plus Leertaste und Punkt.  WHY getrennt: die Buchstaben-Liste dient auch Stufe 2 des Versatzes (Nachbarn der Taste
     * davor); mit der Leertaste darin bekäme der Wortanfang ([FingerOffsets.WORD_START] = Leerzeichen) ungewollt eine Stufe 2.
     */
    fun choiceKeysOf(keyboard: Keyboard, keyWidth: Double, keyHeight: Double): ChoiceKeys {
        choiceKeys?.takeIf { it.first === keyboard }?.let { return it.second }
        val extra: List<Key> = keyboard.sortedKeys.filter { it.code == FingerOffsets.SPACE.code || it.code == FingerOffsets.PERIOD.code }
        val centres: Map<Char, KeyPoint> = keyCentresOf(keyboard, keyWidth, keyHeight) + extra.associate { key ->
            key.code.toChar() to KeyPoint((key.x + key.width / 2.0) / keyWidth, (key.y + key.height / 2.0) / keyHeight)
        }
        val halfSpans: Map<Char, Double> = extra.filter { it.code.toChar() in FingerOffsets.HORIZONTAL_UNMEASURED }
            .associate { key -> key.code.toChar() to ((key.width / keyWidth - 1.0) / 2.0).coerceAtLeast(0.0) }
        val result = ChoiceKeys(centres, halfSpans)
        choiceKeys = Pair(keyboard, result)
        return result
    }

    /** Mitte jeder Buchstaben-Taste (klein) von [keyboard], in Tasten-Einheiten. */
    fun keyCentresOf(keyboard: Keyboard, keyWidth: Double, keyHeight: Double): Map<Char, KeyPoint> {
        keyCentres?.takeIf { it.first === keyboard }?.let { return it.second }
        val centres: Map<Char, KeyPoint> = keyboard.sortedKeys
            .filter { it.code in Char.MIN_VALUE.code..Char.MAX_VALUE.code && Character.isLetter(it.code) }
            .associate { key ->
                Character.toLowerCase(key.code).toChar() to KeyPoint((key.x + key.width / 2.0) / keyWidth, (key.y + key.height / 2.0) / keyHeight)
            }
        keyCentres = Pair(keyboard, centres)
        return centres
    }

    /** Tastenmitten der zuletzt benutzten Tastatur (Tasten-Einheiten); leer, wenn seit dem Start nicht getippt wurde. */
    fun lastKeyCentres(): Map<Char, KeyPoint> = keyCentres?.second ?: emptyMap()
}
