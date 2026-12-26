// Zeitliches Verblassen eines Scores (Halbwertszeit).  Reine Rechenfunktionen.
// Exports: Decay.  Dependencies: keine.
// WHY gespeichert wird (Score, Zeitpunkt) statt laufend abzuwerten: kein Hintergrund-Job nötig, Wert ist jederzeit berechenbar.
package io.github.martin27222.mboard.core

import kotlin.math.max
import kotlin.math.pow

object Decay {
    const val MS_PER_DAY: Double = 86_400_000.0

    /** Faktor in (0,1], mit dem ein Score nach [ageMs] noch zählt. */
    fun factor(ageMs: Long, halfLifeDays: Double): Double =
        0.5.pow(max(0L, ageMs) / (halfLifeDays * MS_PER_DAY))

    /** Score von [entry] zum Zeitpunkt [nowMs]. */
    fun scoreAt(entry: WordEntry, nowMs: Long, halfLifeDays: Double): Double =
        entry.score * factor(nowMs - entry.lastMs, halfLifeDays)
}
