// WHAT: Offene Entscheidungen: Zuordnung zum übernommenen Wort nach Startzeit, Grenze für die Zahl.
package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertEquals

class OpenDecisionsTest {
    @Test fun takesOnlyDecisionsStartedUntilCommit() {
        val open = OpenDecisions<Int>(8)
        open.add("fernseh", 100, 1)
        open.add("fernsehen", 200, 2)
        open.add("d", 400, 3) // nächstes Wort, nach der Übernahme um 300 gestartet
        assertEquals(listOf("fernseh", "fernsehen"), open.takeUntil(300).map { it.typed })
        assertEquals(listOf("d"), open.takeUntil(500).map { it.typed })
        assertEquals(emptyList(), open.takeUntil(600).map { it.typed })
    }

    @Test fun startAtCommitTimeBelongsToTheCommittedWord() {
        val open = OpenDecisions<Int>(8)
        open.add("wort", 300, 1)
        assertEquals(listOf(1), open.takeUntil(300).map { it.value })
    }

    @Test fun dropsOldestBeyondLimit() {
        val open = OpenDecisions<Int>(2)
        (1..3).forEach { open.add("w$it", it.toLong(), it) }
        assertEquals(listOf(2, 3), open.takeUntil(10).map { it.value })
    }
}
