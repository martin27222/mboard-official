// WHAT: Gelerntes zurücknehmen: Wörter im Zeitfenster entfernen, älteren Wert genau wiederherstellen.
package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Rückmeldung Stufe 1: Gelerntes zurücknehmen, Wisch-Löschen, "gelöscht und erneut getippt = Absicht". */
class UndoAndRetypeTest {
    private val persistence = MemoryPersistence()
    private val core: MBoardCore = newCore(persistence)
    private val hourMs: Long = 3_600_000L
    private fun score(word: String, nowMs: Long = 0L): Double = core.words.scoreAt(word, nowMs, 90.0)

    // ---------------------------------------------------------------- Zurücknehmen nach Zeit

    @Test fun undoRemovesWordsLearnedInWindow() {
        val now: Long = 10 * DAY_MS
        core.type("alt", nowMs = now - 3 * hourMs)
        core.type("neu", nowMs = now - 10 * 60_000L)
        assertEquals(1, core.undoLearningSince(now - hourMs, now))
        assertNull(core.words.get("neu"))
        assertNull(persistence.savedWords["neu"])
        assertEquals(1.0, score("alt", now - 3 * hourMs), 1e-9)
    }

    @Test fun undoRestoresOlderScoreExactly() {
        val now: Long = 10 * DAY_MS
        core.type("hier", nowMs = now - 5 * DAY_MS)
        val before: Double = score("hier", now)
        core.type("hier", nowMs = now - 7 * 60_000L)
        core.type("hier", nowMs = now - 3 * 60_000L)
        core.undoLearningSince(now - hourMs, now)
        assertEquals(before, score("hier", now), 1e-9)
    }

    @Test fun undoAlsoRestoresPointsTakenBackInWindow() {
        val now: Long = 10 * DAY_MS
        core.type("hallo", nowMs = now - 5 * hourMs)
        core.type("hallo", nowMs = now - 30 * 60_000L)
        core.onUnlearned("hallo", now - 20 * 60_000L)
        core.undoLearningSince(now - hourMs, now)
        assertEquals(score("hallo", now), 1.0 * Decay.factor(5 * hourMs, 90.0), 1e-9)
    }

    @Test fun undoRecreatesWordDeletedInWindow() {
        val now: Long = 10 * DAY_MS
        val oldConfig: CoreConfig = core.config
        // Wort stammt von vor dem Fenster; im Fenster wird sein letzter Punkt zurückgenommen -> gelöscht
        core.onReverted("Ausser", { false }, context(now - 5 * hourMs))
        core.onUnlearned("Ausser", now - 30 * 60_000L)
        assertNull(core.words.get("Ausser"))
        core.undoLearningSince(now - hourMs, now)
        assertEquals(oldConfig.consciousEventPoints * Decay.factor(5 * hourMs, 90.0), score("Ausser", now), 1e-9)
    }

    @Test fun undoTwiceChangesNothingMore() {
        val now: Long = 10 * DAY_MS
        core.type("neu", nowMs = now - 60_000L)
        core.undoLearningSince(now - hourMs, now)
        assertEquals(0, core.undoLearningSince(now - hourMs, now))
        assertTrue(persistence.savedJournal.isEmpty())
    }

    @Test fun undoLeavesNoResidueWithDeleteThresholdZero() {
        val now: Long = 10 * DAY_MS
        val zeroThreshold: MBoardCore = newCore(persistence, TEST_CONFIG.copy(deleteThreshold = 0.0))
        zeroThreshold.type("neu", nowMs = now - 7 * 60_000L)
        zeroThreshold.undoLearningSince(now - hourMs, now)
        assertNull(zeroThreshold.words.get("neu"))
    }

    @Test fun deletingAfterUndoDoesNotSubtractAgain() {
        val now: Long = 10 * DAY_MS
        core.type("hier", nowMs = now - 5 * DAY_MS)
        val before: Double = score("hier", now)
        core.type("hier", nowMs = now - 60_000L)
        core.undoLearningSince(now - hourMs, now)
        core.onUnlearned("hier", now)
        assertEquals(before, score("hier", now), 1e-9)
    }

    @Test fun manualDeleteIsNotRestoredByUndo() {
        val now: Long = 10 * DAY_MS
        core.type("weg", nowMs = now - 60_000L)
        core.removeWord("weg")
        assertEquals(0, core.undoLearningSince(now - hourMs, now))
        assertNull(core.words.get("weg"))
    }

    @Test fun clearWordsAlsoClearsJournal() {
        core.type("eins")
        core.clearWords()
        assertEquals(0, core.words.size)
        assertTrue(persistence.savedJournal.isEmpty())
    }

    @Test fun journalSurvivesRestart() {
        val now: Long = 10 * DAY_MS
        core.type("neu", nowMs = now - 60_000L)
        val restarted = MBoardCore(persistence.state(), persistence, TEST_CONFIG, emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap(), SAME_THREAD)
        assertEquals(1, restarted.undoLearningSince(now - hourMs, now))
        assertNull(restarted.words.get("neu"))
    }

    @Test fun pruneDropsOldJournal() {
        val now: Long = 10 * DAY_MS
        core.type("alt", nowMs = now - 3 * DAY_MS)
        core.type("neu", nowMs = now - 60_000L)
        core.prune(now)
        assertEquals(listOf("neu"), persistence.savedJournal.map { it.word })
    }

    @Test fun bucketStartsExactlyAtLocalMidnightForQuarterHourOffsets() {
        val offsetMs: Long = (5 * 60 + 45) * 60_000L // z.B. UTC+5:45
        val localMidnight: Long = 20 * DAY_MS - offsetMs
        assertEquals(localMidnight, Journal.bucketOf(localMidnight))
    }

    // ---------------------------------------------------------------- Wisch-Löschen (mehrere Wörter auf einmal)

    @Test fun deletingSeveralWordsAtOnceTakesBackEachPoint() {
        core.type("eins")
        core.type("zwei")
        core.type("drei")
        core.onUnlearned("zwei drei", 0L)
        assertEquals(1.0, score("eins"), 1e-9)
        assertNull(core.words.get("zwei"))
        assertNull(core.words.get("drei"))
    }

    @Test fun deletedSelectionKeepsHyphenAndApostropheWords() {
        core.type("E-Mail")
        core.type("geht's")
        core.onUnlearned("E-Mail, geht's.", 0L)
        assertEquals(0, core.words.size)
    }

    @Test fun partlySelectedWordIsNotTouched() {
        core.type("eins")
        core.type("zwei")
        core.onUnlearned("ns zwei", 0L)
        assertEquals(1.0, score("eins"), 1e-9)
        assertNull(core.words.get("zwei"))
    }

    /** Grund der Entscheidung (über das Protokoll), danach übernommen wie getippt. */
    private fun reasonOf(input: DecisionInput): DecisionReason {
        core.config = core.config.copy(decisionLogEnabled = true)
        core.decide(input) { originalView() }
        core.commit(input.typed, input.typed)
        return core.decisionLog.decided().first().report.reason
    }

    // ---------------------------------------------------------------- gelöscht und erneut getippt = Absicht

    @Test fun retypeAfterDeletedCorrectionIsKeptAndCountsRevertPoints() {
        core.commit("Kowalczyk", "Kowalski")
        core.type("kommt")
        core.type("morgen")
        core.onUnlearned("kommt morgen", 0L)
        core.onUnlearned("Kowalski", 0L)
        assertEquals(Decision.KeepTyped, core.decide(input("Kowalczyk", original = "Kowalski")))
        core.type("Kowalczyk")
        assertEquals(REVERT_POINTS, score("Kowalczyk"), 1e-9)
        assertNull(core.words.get("Kowalski"))
        assertEquals(1L, core.stats.get(Stats.REVERTED))
    }

    @Test fun retypeWithoutDeletingCorrectionIsCorrectedAgain() {
        core.commit("dei", "die")
        core.type("Katze")
        assertEquals(Decision.Correct("die"), core.decide(input("dei", original = "die")))
    }

    @Test fun intentOnlyHoldsForFirstWordAfterDeleting() {
        core.commit("hoer", "hör")
        core.onUnlearned("hör", 0L)
        core.type("hier")
        // nicht mehr "Absicht" (sonst KeepTyped); seit Stufe 3 gilt "hier" als das gemeinte Wort ("o statt i" bestätigt)
        assertEquals(Decision.Correct("hier"), core.decide(input("hoer", original = "hör")))
    }

    @Test fun intentExpiresAfterWindow() {
        core.commit("hoer", "hör")
        repeat(9) { core.type("und") }
        core.onUnlearned("hör", 0L)
        assertEquals(DecisionReason.TYPED_PROBABLE, reasonOf(input("hoer", original = "hör")))
    }

    @Test fun otherWordAfterDeletedCorrectionIsNoRetype() {
        core.commit("hoer", "hör")
        core.onUnlearned("hör", 0L)
        assertEquals(DecisionReason.TYPED_PROBABLE, reasonOf(input("hsllo", original = "hallo")))
    }

    @Test fun revertByBackspaceIsNotCountedTwice() {
        core.autoCorrectRevertAndContinue(typed = "Ausser", corrected = "Außer", finalWord = "Ausser")
        assertEquals(REVERT_POINTS, score("Ausser"), 1e-9)
        assertEquals(1L, core.stats.get(Stats.REVERTED))
    }

    @Test fun retypeIsKeptEvenWhereLearningIsOff() {
        val noLearn: LearnContext = context(appMode = AppMode.NO_LEARN)
        core.commit("Kowalczyk", "Kowalski", context = noLearn)
        core.onUnlearned("Kowalski", 0L)
        assertEquals(Decision.KeepTyped, core.decide(input("Kowalczyk", original = "Kowalski")))
        core.commit("Kowalczyk", "Kowalczyk", context = noLearn)
        assertEquals(0, core.words.size)
    }

    // ---------------------------------------------------------------- zurückgeholtes Wort danach ersetzt

    @Test fun revertedWordReplacedByOtherWordIsZero() {
        core.autoCorrectAndRevert(typed = "hoer", corrected = "hör")
        core.type("hier") // "hoer" Buchstabe für Buchstabe gelöscht (kein Lösch-Ereignis), dann "hier" getippt
        assertNull(core.words.get("hoer"))
        // seit Stufe 3: ähnliches drittes Wort = von Hand berichtigt -> Punkte wie Zurücknehmen
        assertEquals(REVERT_POINTS, score("hier"), 1e-9)
    }

    @Test fun revertedWordDeletedAndTypedAgainKeepsRevertPoints() {
        core.autoCorrectAndRevert(typed = "Ausser", corrected = "Außer")
        core.type("Ausser")
        assertEquals(REVERT_POINTS, score("Ausser"), 1e-9)
    }

    @Test fun revertedWordKeepsPointsAcrossFieldChange() {
        core.autoCorrectAndRevert(typed = "Ausser", corrected = "Außer")
        core.onFieldChanged() // z.B. direkt gesendet
        core.type("dem")
        assertEquals(REVERT_POINTS, score("Ausser"), 1e-9)
    }

    @Test fun fieldChangeForgetsDeletedCorrection() {
        core.commit("hoer", "hör")
        core.onUnlearned("hör", 0L)
        core.onFieldChanged()
        assertEquals(DecisionReason.TYPED_PROBABLE, reasonOf(input("hoer", original = "hör")))
    }
}
