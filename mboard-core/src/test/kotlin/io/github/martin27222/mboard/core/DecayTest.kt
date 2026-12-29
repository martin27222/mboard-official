// WHAT: Verblassen der Punkte: halber Wert nach einer Halbwertszeit, kein Verblassen bei Alter null oder negativ.
package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertEquals

class DecayTest {
    @Test fun halfAfterHalfLife() {
        assertEquals(0.5, Decay.factor(90 * DAY_MS, 90.0), 1e-9)
        assertEquals(0.25, Decay.factor(180 * DAY_MS, 90.0), 1e-9)
    }

    @Test fun noDecayAtZeroOrNegativeAge() {
        assertEquals(1.0, Decay.factor(0, 90.0), 1e-9)
        assertEquals(1.0, Decay.factor(-5 * DAY_MS, 90.0), 1e-9)
    }

}
