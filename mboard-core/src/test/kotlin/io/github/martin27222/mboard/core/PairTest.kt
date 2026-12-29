// WHAT: Wortpaare: gleiche Punkte wie das Wort, Wort davor ohne Groß/klein, Verblassen wie Wörter.
package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PairTest {
    private val persistence = MemoryPersistence()
    private val core: MBoardCore = newCore(persistence)
    private val halfLife: Double = TEST_CONFIG.halfLifeDays

    private fun pair(prev: String, word: String, nowMs: Long = 0L): Double = core.pairs.scoreAt(prev, word, nowMs, halfLife)

    // ---------------------------------------------------------------- Lernen

    @Test fun pairGetsSamePointsAsWord() {
        core.type("Morgen", prev = "guten")
        assertEquals(1.0, pair("guten", "Morgen"), 1e-9)
        assertEquals(setOf("guten Morgen"), persistence.savedPairs.keys)
    }

    @Test fun prevWordIgnoresCase() {
        core.type("Morgen", prev = "Guten")
        assertEquals(1.0, pair("guten", "Morgen"), 1e-9)
    }

    @Test fun pairFadesLikeWords() {
        core.type("Morgen", prev = "guten")
        assertEquals(0.5, pair("guten", "Morgen", nowMs = 90 * DAY_MS), 1e-9)
    }

    @Test fun noPairWithoutUsablePrevWord() {
        core.type("Morgen")
        core.type("Morgen", prev = "12")
        core.type("Morgen", prev = "a")
        assertEquals(0, core.pairs.size)
    }

    @Test fun noPairAcrossSentenceStart() {
        val learning: MBoardCore = newCore(config = TEST_CONFIG.copy(learnSentenceStart = true))
        learning.type("Morgen", atSentenceStart = true, prev = "guten")
        assertEquals(1, learning.words.size)
        assertEquals(0, learning.pairs.size)
    }

    @Test fun switchedOffLearnsNoPairs() {
        val off: MBoardCore = newCore(config = TEST_CONFIG.copy(pairsEnabled = false))
        off.type("Morgen", prev = "guten")
        assertEquals(0, off.pairs.size)
    }

    @Test fun deletedWordTakesPairPointBack() {
        core.type("Morgen", prev = "guten")
        core.onUnlearned("Morgen", 0L)
        assertEquals(0, core.pairs.size)
        assertTrue(persistence.savedPairs.isEmpty())
    }

    // Autokorrektur "hoer" -> "hier" nach "ich" zurückgenommen: das Paar des Getippten zählt wie das Wort, das der Korrektur verfällt
    @Test fun revertedCorrectionMovesPairPointsToTyped() {
        core.commit("hoer", "hier", prev = "ich")
        assertEquals(1.0, pair("ich", "hier"), 1e-9)
        core.onReverted("hoer", { false }, context())
        core.onUnlearned("hier", 0L)
        assertEquals(0.0, pair("ich", "hier"), 1e-9)
        assertEquals(REVERT_POINTS, pair("ich", "hoer"), 1e-9)
    }

    @Test fun retypedAfterRevertTakesPairPointsBack() {
        core.commit("hoer", "hier", prev = "ich")
        core.onReverted("hoer", { false }, context())
        core.onUnlearned("hier", 0L)
        core.type("hör", prev = "ich")
        assertEquals(0.0, pair("ich", "hoer"), 1e-9)
        assertEquals(1.0, pair("ich", "hör"), 1e-9)
    }

    // ---------------------------------------------------------------- Bewerten

    // "Morgan" öfter getippt, "Morgen" nach "guten": das Paar entscheidet (P(Wort | Wort davor))
    @Test fun frequentSuccessorWins() {
        repeat(3) { core.type("Morgan") }
        repeat(2) { core.type("Morgen", prev = "guten") }
        assertEquals(Decision.KeepTyped, core.decide(input("Morgn", original = "Morgan")))
        assertEquals(Decision.Correct("Morgen"), core.decide(input("Morgn", original = "Morgan", prev = "guten")))
        assertEquals(Decision.Correct("Morgen"), core.decide(input("Morgn", original = "Morgan", prev = "Guten")))
    }

    @Test fun pairsAreSwitchable() {
        repeat(3) { core.type("Morgan") }
        repeat(2) { core.type("Morgen", prev = "guten") }
        val input: DecisionInput = input("Morgn", original = "Morgan", prev = "guten")
        core.config = TEST_CONFIG.copy(pairsEnabled = false)
        assertEquals(Decision.KeepTyped, core.decide(input))
    }

    @Test fun pairDoesNotCountAtSentenceStart() {
        repeat(3) { core.type("Morgan") }
        repeat(2) { core.type("Morgen", prev = "guten") }
        val decision: Decision = core.decide(input("Morgn", original = "Morgan", prev = "guten", atSentenceStart = true))
        assertEquals(Decision.KeepTyped, decision)
    }

    // ---------------------------------------------------------------- Pflege

    @Test fun removingWordRemovesItsPairs() {
        core.type("Morgen", prev = "guten")
        core.type("Abend", prev = "Morgen")
        core.type("Abend", prev = "guten")
        core.removeWord("Morgen")
        assertEquals(setOf("guten Abend"), persistence.savedPairs.keys)
    }

    @Test fun clearWordsClearsPairs() {
        core.type("Morgen", prev = "guten")
        core.clearWords()
        assertEquals(0, core.pairs.size)
        assertTrue(persistence.savedPairs.isEmpty())
        assertTrue(persistence.pairJournal.saved.isEmpty())
    }

    @Test fun undoLearningAlsoUndoesPairs() {
        val now: Long = 10 * DAY_MS
        core.type("Morgen", nowMs = now - 5 * DAY_MS, prev = "guten")
        core.type("Morgen", nowMs = now - 60_000L, prev = "guten")
        core.type("Abend", nowMs = now - 60_000L, prev = "guten")
        core.undoLearningSince(now - 3_600_000L, now)
        assertEquals(setOf("guten Morgen"), persistence.savedPairs.keys)
        assertEquals(Decay.factor(5 * DAY_MS, halfLife), pair("guten", "Morgen", now), 1e-6)
    }

    @Test fun pairsSurviveRestart() {
        core.type("Morgen", prev = "guten")
        val restarted = MBoardCore(persistence.state(), persistence, TEST_CONFIG, emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap(), SAME_THREAD)
        assertEquals(1.0, restarted.pairs.scoreAt("guten", "Morgen", 0L, halfLife), 1e-9)
    }

    @Test fun pruneKeepsOnlyStrongestPairsAboveLimit() {
        val limited: MBoardCore = newCore(persistence, TEST_CONFIG.copy(maxPairs = 2))
        repeat(3) { limited.type("Morgen", prev = "guten") }
        repeat(2) { limited.type("Abend", prev = "guten") }
        limited.type("Tag", prev = "guten")
        limited.prune(0L)
        assertEquals(setOf("guten Morgen", "guten Abend"), persistence.savedPairs.keys)
    }
}
