// WHAT: Persistenz: jeder Lernschritt schreibt in genau einem Stapel.
package io.github.martin27222.mboard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Jeder Lernschritt mit vielen Schreibvorgängen läuft als ein Block ([Persistence.batch]); WHY Test: fehlt er, bleibt sonst jeder Test grün. */
class PersistenceBatchTest {
    private val persistence = MemoryPersistence()
    private val core: MBoardCore = newCore(persistence)

    @Test fun learningStepsWriteInOneBatchEach() {
        core.onCommitted("haus", "haus", CommitKind.PICKED, false, null, { false }, NO_LANGUAGES, context())
        assertEquals(1, persistence.batches)
        assertTrue(persistence.savedWords.containsKey("haus"))
        core.onReverted("haus", { false }, context())
        core.onUnlearned("haus", System.currentTimeMillis())
        core.removeWord("haus")
        core.clearWords()
        core.undoLearningSince(0L, System.currentTimeMillis())
        core.prune(System.currentTimeMillis())
        assertEquals(7, persistence.batches)
    }
}
