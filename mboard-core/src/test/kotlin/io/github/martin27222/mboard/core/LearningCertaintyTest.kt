// WHAT: Lernen nach Sicherheit in den Fällen, in denen der Anteil "so gemeint" bis 2026-12-21 fehlte und ein Tippfehler voll lernte.
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class LearningCertaintyTest {
    private val halfLife: Double = TEST_CONFIG.halfLifeDays
    private val dicts: LanguageSource = frequencies("de" to mapOf("der" to 216, "bringt" to 165, "einen" to 190, "haus" to 160))

    /** WHY Wortschatz: mit wenigen Wörtern ist jede Buchstabenfolge als neues Wort wahrscheinlich ([addOwnVocabulary]). */
    private fun core(config: CoreConfig = TEST_CONFIG): MBoardCore =
        newCore(config = config).also { it.addOwnVocabulary(setOf("bringt", "einen"), halfLife) }

    private fun MBoardCore.points(word: String): Double = words.scoreAt(word, 0L, halfLife)

    @Test fun typoInResumedWordHardlyLearns() {
        // Gerät 2026-12-21: "benuzterfeuenlich" entstand beim Weiterbearbeiten eines alten Worts (keine Autokorrektur erlaubt) und lernte voll
        val core: MBoardCore = core()
        assertEquals(Decision.UseOriginal, core.decide(input("beingt", suggestions = listOf("bringt"), correctionAllowed = false), dicts))
        core.type("beingt", languages = dicts, decided = true)
        assertTrue(core.points("beingt") < 0.1, "beingt ${core.points("beingt")}")
    }

    @Test fun typoKeptBecauseCorrectionCameTooLateHardlyLearns() {
        // Gerät 2026-12-21: "beingt" blieb stehen, obwohl die Entscheidung "bringt" hieß
        val core: MBoardCore = core()
        assertEquals(Decision.Correct("bringt"), core.decide(input("beingt", original = "bringt"), dicts))
        core.type("beingt", languages = dicts, decided = true)
        assertTrue(core.points("beingt") < 0.1, "beingt ${core.points("beingt")}")
    }

    @Test fun lateCommitUsesItsOwnDecisionWhileNextWordIsDecided() {
        // Nachträgliche Korrektur (App): "haus" wird erst gelernt, wenn das nächste Wort "d" schon entschieden ist (Leertaste um 1.200)
        val core: MBoardCore = core()
        core.decide(input("haus", nowMs = 1_000L, typedInDictionary = true), dicts)
        core.decide(input("d", nowMs = 1_500L), dicts)
        core.onCommitted("haus", "haus", CommitKind.DECIDED, false, null, { it == "haus" }, dicts, context(1_200L))
        assertTrue(core.points("haus") > 0.5, "haus ${core.points("haus")}")
    }

    @Test fun wordWithoutDecisionLearnsNothing() {
        // Rechnung nicht fertig oder Feld ohne Vorschläge: ob "beingt" so gemeint war, ist unbekannt ("bringt" steht hier nur im Wörterbuch)
        val core: MBoardCore = core()
        core.type("beingt", languages = dicts, decided = true)
        assertFalse(core.words.contains("beingt"))
    }

    @Test fun deletingWordWithoutDecisionKeepsEarlierPoints() {
        val core: MBoardCore = core()
        core.type("Zxqvw", languages = dicts)
        val before: Double = core.points("Zxqvw")
        core.type("Zxqvw", languages = dicts, decided = true)
        core.onUnlearned("Zxqvw", 0L)
        assertEquals(before, core.points("Zxqvw"), 1e-9)
    }

    @Test fun acceptedCorrectionAndKnownWordStillLearnFully() {
        val core: MBoardCore = core()
        core.decide(input("beingt", original = "bringt"), dicts)
        core.commit("beingt", "bringt")
        assertEquals(1.0, core.points("bringt"), 1e-9)
        val before: Double = core.points("haus")
        core.decide(input("haus", typedInDictionary = true), dicts)
        core.type("haus", known = setOf("haus"), languages = dicts, decided = true)
        assertTrue(core.points("haus") - before > 0.9, "haus ${core.points("haus") - before}")
    }

    @Test fun pickedWordAndSwitchedOffScoringLearnFully() {
        val picked: MBoardCore = core()
        picked.decide(input("beingt", original = "bringt"), dicts)
        picked.commit("beingt", "beingt", CommitKind.PICKED)
        assertEquals(TEST_CONFIG.pointsPicked, picked.points("beingt"), 1e-9)
        val off: MBoardCore = core(TEST_CONFIG.copy(scoringEnabled = false))
        off.decide(input("beingt", original = "bringt"), dicts)
        off.type("beingt", languages = dicts, decided = true)
        assertEquals(1.0, off.points("beingt"), 1e-9)
    }

    @Test fun certaintyOfAnOtherWordIsNotUsed() {
        val core: MBoardCore = core()
        core.decide(input("haus", typedInDictionary = true), dicts)
        core.type("Zxqvw", languages = dicts, decided = true)
        assertFalse(core.words.contains("Zxqvw"))
    }
}
