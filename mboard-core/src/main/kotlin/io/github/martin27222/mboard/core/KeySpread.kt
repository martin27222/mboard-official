// WHAT: Streuung der Tipps um die Tastenmitten (je Taste und gesamt) und ihre Streckung in einer Streuungsphase ([SpreadPhase]).
// WHY: eigene Datei: Fehler-Modell, Tastenwahl und Streuungsphase nutzen dieselbe Streuung (eine Stelle für Streckung).
package io.github.martin27222.mboard.core

/** Streuung der Tipps um eine Tastenmitte, je Achse in Tasten (Standardabweichung). */
data class KeySpread(val sdX: Double, val sdY: Double) {
    fun scaled(scale: Double): KeySpread = KeySpread(sdX * scale, sdY * scale)
}

/** Streuung je Taste ([FingerOffsets.spreads]); Tasten ohne Tipps: [fallback] (Gesamtstreuung). */
class KeySpreads(private val perKey: Map<Char, KeySpread>, val fallback: KeySpread) {
    fun of(key: Char): KeySpread = perKey[key.lowercaseChar()] ?: fallback

    /** Alle Streuungen × [scale] ([PhaseReading.spreadScale]). */
    fun scaled(scale: Double): KeySpreads = KeySpreads(perKey.mapValues { it.value.scaled(scale) }, fallback.scaled(scale))
}

/**
 * Glockenkurve der Tastenwahl: Versatz nur mit Baustein Finger-Versatz ([CoreConfig.fingerOffsetEnabled]), Streuung × [scale] ([PhaseReading.spreadScale]).
 * WHY ohne Versatz Mitte = Tastenmitte, die Streuung gilt weiter.
 */
fun TapModel.forKeyChoice(config: CoreConfig, scale: Double): TapModel =
    TapModel(if (config.fingerOffsetEnabled) offset else OffsetEstimate.NONE, spread.scaled(scale), base.scaled(scale))
