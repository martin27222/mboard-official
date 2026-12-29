// WHAT: Tipp-Ort: wo der Finger je Buchstabe aufkam und wo die Tasten liegen.
// WHY: "m statt n" (Nachbartaste, Finger nah an der Grenze) ist ein wahrscheinlicherer Tippfehler als "m statt q";
//     die reine Anzahl Tippfehler unterscheidet das nicht.
// WHY: Tasten-Einheiten statt Pixel: unabhängig von Bildschirm und Tastaturgröße; 1 = Mitte der Nachbartaste.
package io.github.martin27222.mboard.core

import kotlin.math.abs
import kotlin.math.hypot

/** Punkt auf der Tastatur: [x] in Tastenbreiten, [y] in Tastenhöhen. */
data class KeyPoint(val x: Double, val y: Double)

/** Tipp auf [key] (Leertaste oder Punkt) am Fingerpunkt [point]; [centre] = Mitte der Taste; [shifted] = nach Shift-Tipp. */
data class SeparatorTap(val key: Char, val point: KeyPoint, val centre: KeyPoint, val shifted: Boolean)

/**
 * [points]: Fingerpunkt je getipptem Zeichen, wie Tastatur und Tipp-Ort ihn sehen (nach Abzug des Finger-Versatzes);
 *     null = unbekannt (z.B. Zeichen aus dem Aufklapp-Menü einer Taste).
 * [keys]: Mitte der Taste je Buchstabe (klein); Buchstaben ohne eigene Taste fehlen.
 * [offsets]: abgezogener Versatz je Zeichen ([FingerOffsets]); [OffsetEstimate.NONE] = keiner, null/fehlend = Rohpunkt unbekannt.
 * [shifted]: je Zeichen, ob es nach einem Shift-Tipp getippt wurde ([FingerOffsets.prevKey]); fehlend = nein.
 * [separator]: Tipp auf Leertaste oder Punkt, der das Wort beendet hat; null = keiner bekannt.
 * [choices]: Tastenwahl je Zeichen ([KeyChoice]); null/fehlend = keine (Baustein aus, Aufklapp-Menü, Nicht-Buchstabe).  Nur fürs Protokoll.
 * [otherKeys]: Mitte von Ziffern und Leertaste; nur fürs Fehler-Modell ("3 statt e", "n statt Leerzeichen").
 *     WHY getrennt von [keys]: [keys] dient auch Stufe 2 des Finger-Versatzes (Nachbarn); Ziffern und Leertaste sollen dort nicht mitzählen.
 * [halfSpans]: je breiter Taste ([FingerOffsets.HORIZONTAL_UNMEASURED]) die halbe Breite über eine Normaltaste hinaus (wie [KeyChoiceInput.halfSpans]).
 * [downMs]: Zeitpunkt je Zeichen, an dem der Finger aufsetzte (Uhr seit Gerätestart); null = unbekannt, leer = nicht erhoben.  Nur fürs Protokoll.
 */
class TouchInput(
    val points: List<KeyPoint?>,
    val keys: Map<Char, KeyPoint>,
    val offsets: List<OffsetEstimate?> = emptyList(),
    val posture: Posture = Posture.PORTRAIT,
    val shifted: List<Boolean> = emptyList(),
    val separator: SeparatorTap? = null,
    val choices: List<KeyChoiceResult?> = emptyList(),
    val otherKeys: Map<Char, KeyPoint> = emptyMap(),
    val halfSpans: Map<Char, Double> = emptyMap(),
    val downMs: List<Long?> = emptyList(),
) {
    /** Mitte der Taste [key] (Buchstabe klein, Ziffer, Leertaste); null = Taste ohne bekannte Lage. */
    fun centreOf(key: Char): KeyPoint? = keys[key.lowercaseChar()] ?: otherKeys[key]

    /**
     * Abstand Punkt − Tastenmitte je Achse; bei breiter Taste ([halfSpans]) waagerecht nur der Teil außerhalb ihrer Spanne
     * (auf der Leertaste ist jede Stelle gleich nah).  null = Taste ohne bekannte Lage.
     */
    fun gapTo(point: KeyPoint, key: Char): KeyPoint? {
        val centre: KeyPoint = centreOf(key) ?: return null
        return KeyGap.of(point, centre, halfSpans[key] ?: 0.0)
    }

    /** Abstand vom Fingerpunkt des [typedIndex]-ten Zeichens zur Mitte der Taste [meant], in Tasten; null = unbekannt. */
    fun distance(typedIndex: Int, meant: Char): Double? {
        val point: KeyPoint = points.getOrNull(typedIndex) ?: return null
        val gap: KeyPoint = gapTo(point, meant) ?: return null
        return hypot(gap.x, gap.y)
    }

    /** Rohpunkt (vor Abzug des Versatzes) des [typedIndex]-ten Zeichens; null = unbekannt.  WHY: gelernt wird nur aus Rohpunkten. */
    fun raw(typedIndex: Int): KeyPoint? {
        val point: KeyPoint = points.getOrNull(typedIndex) ?: return null
        val offset: OffsetEstimate = offsets.getOrNull(typedIndex) ?: return null
        return KeyPoint(point.x + offset.x, point.y + offset.y)
    }
}

/** Abstand zu einer Taste, bei breiter Taste nur außerhalb ihrer Spanne.  WHY eine Stelle: Tastenwahl und Fehler-Modell rechnen gleich. */
object KeyGap {
    fun of(point: KeyPoint, centre: KeyPoint, halfSpan: Double): KeyPoint {
        val dx: Double = point.x - centre.x
        val outside: Double = (abs(dx) - halfSpan).coerceAtLeast(0.0)
        return KeyPoint(if (dx < 0.0) -outside else outside, point.y - centre.y)
    }
}
