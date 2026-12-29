// WHAT: Kennzeichen der Test-App auf der Leertaste („beta“), damit sofort sichtbar ist, welche App tippt (Anschlussstelle 21).
// WHY: Text aus Ressource statt Abfrage der Paket-ID: Release hat einen leeren Text, nur app/src/beta füllt ihn; ein Code-Weg für beide.
package io.github.martin27222.mboard

import android.graphics.Canvas
import android.graphics.Paint

object MBoardBuildMarker {
    /** Größe relativ zum Sprachnamen auf der Leertaste.  WHY kleiner: halb auffällig; unten links überdeckt es weder den Sprachnamen in der Mitte noch den Hinweis „…“ unten rechts. */
    private const val TEXT_SIZE_RATIO: Float = 0.6f

    /** Abstand der Schrift zur Unterkante, Anteil der Tastenhöhe. */
    private const val BOTTOM_GAP_RATIO: Float = 0.08f

    // WHY eigener Pinsel: der Pinsel des Originals bleibt unverändert für die folgenden Zeichenschritte.
    private val paint: Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.LEFT }

    /** Zeichnet [marker] unten links in die Leertaste (Koordinaten der Taste); leerer Text (Release) zeichnet nichts. */
    fun draw(canvas: Canvas, marker: String, keyHeight: Int, color: Int, baseTextSize: Float, margin: Int) {
        if (marker.isEmpty()) return
        paint.color = color
        paint.textSize = baseTextSize * TEXT_SIZE_RATIO
        val baseline: Float = keyHeight * (1f - BOTTOM_GAP_RATIO) - paint.descent()
        canvas.drawText(marker, margin.toFloat(), baseline, paint)
    }
}
