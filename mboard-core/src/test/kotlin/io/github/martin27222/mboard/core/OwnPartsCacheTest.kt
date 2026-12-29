// WHAT: Zwischenspeicher eigener Kompositum-Teile: Werte gelten, bis sich das Wörterbuch ändert.
package io.github.martin27222.mboard.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.Executor

class OwnPartsCacheTest {
    private val table: CompoundTable = compoundTable(
        "de", mapOf(2 to 0.1), front = mapOf("haus" to 5.0), back = mapOf("tür" to 5.0), frontTotal = 5.0 to 30, backTotal = 5.0 to 30,
    )
    private val cache = OwnPartsCache(Executor { it.run() })
    private val asked: MutableList<String> = ArrayList()

    private fun settings(vocabulary: Long, dictionary: Long) =
        OwnPartsSettings(vocabulary, dictionary, 1.0, 1.0, 30.0, DictScale.defaultOf("de", emptyMap()), 10)

    private fun ownParts(settings: OwnPartsSettings): OwnParts = cache.of(settings, table, { form -> asked.add(form); 1e-6 }) { shareOf ->
        mapOf("haus" to 1.0 + shareOf("haus"))
    }

    @Test fun formFactsLiveUntilTheDictionaryChanges() {
        ownParts(settings(vocabulary = 1, dictionary = 7))
        ownParts(settings(vocabulary = 2, dictionary = 7)) // neues Wort: gemerkter Anteil gilt weiter
        assertEquals(listOf("haus"), asked)
        // WHY: ein Wörterbuch, das beim ersten Fragen noch lud, gälte sonst bis zum Neustart als „steht nicht drin“
        ownParts(settings(vocabulary = 2, dictionary = 8))
        assertEquals(listOf("haus", "haus"), asked)
    }
}
