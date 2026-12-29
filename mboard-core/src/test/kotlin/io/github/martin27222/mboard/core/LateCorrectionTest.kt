// WHAT: Späte Korrektur: wann ein nach dem Trennzeichen fertiges Ergebnis noch auf das übernommene Wort passt.
package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Nachträgliche Korrektur: "Die fernsehenefenrbedienung" übernommen (endet an Stelle 27), dann Leerzeichen und weitergetippt. */
class LateCorrectionTest {
    private val typed = "fernsehenefenrbedienung"
    private val end = 27

    private fun fits(text: String, cursor: Int, composing: String, hasSelection: Boolean = false): Boolean =
        LateCorrection.fits(text, cursor, hasSelection, typed, " ", end, composing)

    @Test fun onlyTheSeparatorTyped() = assertTrue(fits("Die $typed ", 28, ""))

    @Test fun nextWordStarted() = assertTrue(fits("Die $typed is", 30, "is"))

    @Test fun nextWordDiffersFromComposing() = assertFalse(fits("Die $typed ix", 30, "is"))

    @Test fun cursorMovedElsewhere() = assertFalse(fits("Die $typed ", 20, ""))

    @Test fun textBeforeTheWordChangedLength() = assertFalse(fits("Diese $typed ", 30, ""))

    @Test fun wordEdited() = assertFalse(fits("Die fernsehenefenrbedienun ", 27, ""))

    @Test fun separatorDeleted() = assertFalse(fits("Die $typed", 27, ""))

    @Test fun selection() = assertFalse(fits("Die $typed ", 28, "", hasSelection = true))

    @Test fun noText() = assertFalse(LateCorrection.fits(null, 28, false, typed, " ", end, ""))
}
