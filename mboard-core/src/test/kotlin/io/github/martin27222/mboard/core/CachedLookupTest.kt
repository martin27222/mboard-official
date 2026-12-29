// WHAT: Zwischenspeicher der Wörterbuch-Abfragen (CachedLookup).
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import org.junit.Test

class CachedLookupTest {
    @Test fun asksOnceAndDropsLeastRecentlyUsed() {
        val asked: MutableList<String> = mutableListOf()
        val cache = CachedLookup<String, Int>(capacity = 2) { asked.add(it); it.length }
        assertEquals(3, cache.get("abc"))
        assertEquals(3, cache.get("abc"))
        cache.get("de")
        cache.get("abc") // abc zuletzt benutzt -> de fällt als nächstes heraus
        cache.get("fgh")
        cache.get("abc")
        cache.get("de")
        assertEquals(listOf("abc", "de", "fgh", "de"), asked)
    }
}
