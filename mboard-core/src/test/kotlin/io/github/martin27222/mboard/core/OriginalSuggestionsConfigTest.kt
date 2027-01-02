// WHAT: Tests der Einstellung „mitbewertete Vorschläge des Originals“: Standard 18 und Obergrenze 18 wie die Liste des Originals.
package io.github.martin27222.mboard.core

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class OriginalSuggestionsConfigTest {
    @Test
    fun defaultIsWhatTheOriginalDelivers() {
        assertEquals(18, CoreConfig().originalSuggestionsConsidered)
    }

    @Test
    fun moreThanTheOriginalDeliversIsRejected() {
        assertEquals(18, CoreConfig(originalSuggestionsConsidered = 18).originalSuggestionsConsidered)
        assertFailsWith<IllegalArgumentException> { CoreConfig(originalSuggestionsConsidered = 19) }
    }

    @Test
    fun formerMaximumIsReadAsAll() {
        assertEquals(listOf(1, 17, 18, 18, 18, 21), listOf(1, 17, 18, 19, 20, 21).map(CoreConfig::storedOriginalSuggestions))
    }
}
