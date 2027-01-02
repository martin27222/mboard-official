// WHAT: Versionsschranke der Modellarten: Cohere erst ab der Laufzeit, die Nano lädt; Vergleich nach Zahlen; falsches Format bricht ab.
package io.github.martin27222.mboard.voice.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModelKindTest {
    @Test
    fun `Cohere needs a runtime after 2_0_4, Parakeet runs on both`() {
        assertFalse(ModelKind.COHERE.runsOn("2.0.4"))
        assertTrue(ModelKind.COHERE.runsOn("2.0.5"))
        assertTrue(ModelKind.COHERE.runsOn("2.1.0"))
        assertTrue(ModelKind.PARAKEET.runsOn("2.0.4"))
        assertTrue(ModelKind.PARAKEET.runsOn("1.12.36"))
    }

    @Test
    fun `versions compare as numbers, not as text`() {
        assertTrue(ModelKind.COHERE.runsOn("2.0.10"))
        assertTrue(ModelKind.COHERE.runsOn("10.0.0"))
        assertFalse(ModelKind.PARAKEET.runsOn("1.12.9"))
    }

    @Test
    fun `other version formats fail fast`() {
        listOf("2.0", "2.0.5.1", "2.0.x", "", "v2.0.5").forEach { bad ->
            assertFailsWith<IllegalArgumentException>(bad) { ModelKind.COHERE.runsOn(bad) }
        }
    }

    @Test
    fun `keys stay as stored`() {
        assertEquals(listOf("parakeet", "cohere"), ModelKind.entries.map { it.key })
        ModelKind.entries.forEach { assertEquals(it, ModelKind.ofKey(it.key)) }
    }
}
