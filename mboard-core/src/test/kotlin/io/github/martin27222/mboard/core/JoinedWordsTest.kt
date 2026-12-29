// WHAT: Leertaste statt Buchstabe getroffen ([JoinedWords]): wann zwei Wörter eines werden und wann nicht.
// Häufigkeitswerte: "ich", "in", "so" u.ä. ≈ 1 %, übrige grob nach dem deutschen Wörterbuch (dict-de, Lauf 2026-12-22).
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import org.junit.Test

class JoinedWordsTest {
    private val config: CoreConfig = TEST_CONFIG

    private val dicts: LanguageSource = frequencies(
        "de" to mapOf(
            "der" to 216, "in" to 205, "die" to 215, "da" to 185, "so" to 190, "das" to 205, "dass" to 195, "ist" to 205, "es" to 200, "an" to 195,
            "irgendwie" to 150, "damit" to 185, "eine" to 205, "einen" to 195, "ein" to 205, "ei" to 100, "Ei" to 125, "er" to 200, "daher" to 165,
            "Sonnen" to 100, "nen" to 90, "Haus" to 175, "Tür" to 150, "Haustür" to 120, "heute" to 180, "it" to 60, "wie" to 200,
        ),
    )

    private val keys: Map<Char, KeyPoint> = listOf("qwertzuiopü" to 0.5, "asdfghjklöä" to 0.75, "yxcvbnm" to 1.25)
        .flatMapIndexed { row, (letters, start) -> letters.mapIndexed { i, c -> c to KeyPoint(start + i, row + 0.5) } }
        .toMap()
    private val spaceCentre = KeyPoint(5.5, 3.5)

    /** Jeder Buchstabe mitten auf seiner Taste; [space] = Tipp auf die Leertaste danach. */
    private fun touch(typed: String, space: KeyPoint? = null): TouchInput = TouchInput(
        typed.map { keys[it.lowercaseChar()] }, keys,
        separator = space?.let { SeparatorTap(FingerOffsets.SPACE, it, spaceCentre, shifted = false) },
        otherKeys = mapOf(FingerOffsets.SPACE to spaceCentre), halfSpans = mapOf(FingerOffsets.SPACE to 2.0),
    )

    private val nearN = KeyPoint(6.25, 3.05)
    private val nearM = KeyPoint(7.25, 3.05)

    private fun core(cfg: CoreConfig = config): MBoardCore = newCore(config = cfg).also {
        val vocabulary: Double = it.addOwnVocabulary(emptySet(), cfg.halfLifeDays)
        it.words.add("qqqqqqqq", 6_600.0 - vocabulary, 0L, cfg.halfLifeDays, emptyMap())
    }

    /** Übernimmt [first] mit Leertaste an [space], tippt [second] und liefert die Entscheidung.  [before]: Text vor [first]. */
    private fun MBoardCore.twoWords(
        first: String, second: String, space: KeyPoint, before: String = "das ist ", between: String = " ", committed: String = first,
        kind: CommitKind = CommitKind.DECIDED, startsSentence: Boolean = false,
    ): Decision {
        val prev: String? = before.trim().split(' ').last().ifEmpty { null }
        decide(input(first, prev = prev, touch = touch(first), textToCursor = before + first, atSentenceStart = startsSentence), dicts)
        onCommitted(first, committed, kind, startsSentence, prev, { false }, dicts, context(), touch(first, space))
        return decide(input(second, prev = committed, touch = touch(second), textToCursor = before + committed + between + second), dicts)
    }

    @Test fun spaceOnKeyBorderJoins() {
        // Protokoll 2026-12-21: "irge dwie"
        val decision: Decision.Joined = assertIs(core().twoWords("irge", "dwie", nearN))
        assertEquals("irgendwie", decision.word)
        assertEquals("irge dwie", decision.replaced)
        assertEquals("damit", assertIs<Decision.Joined>(core().twoWords("da", "it", nearM)).word)
        assertEquals("eine", assertIs<Decision.Joined>(core().twoWords("ei", "e", nearN)).word)
    }

    @Test fun pendingWordCutsWordBeforeOnlyForLaterDecisions() {
        // WHY: nach onCommitPending steht vor dem nächsten Wort das offene Wort, nicht das gespeicherte; die späte Rechnung des offenen Worts
        //     selbst (angefragt vor der Übernahme) rechnet wie rechtzeitig
        val core: MBoardCore = core()
        core.decide(input("irge", prev = "ist", touch = touch("irge"), textToCursor = "das ist irge"), dicts)
        core.onCommitted("irge", "irge", CommitKind.DECIDED, false, "ist", { false }, dicts, context(), touch("irge", nearN))
        core.onCommitPending(commitMs = 5L)
        val dwie: (Long) -> Decision = { nowMs -> core.decide(input("dwie", nowMs = nowMs, prev = "irge", touch = touch("dwie"), textToCursor = "das ist irge dwie"), dicts) }
        assertIs<Decision.Joined>(dwie(5L))
        assertFalse(dwie(6L) is Decision.Joined)
    }

    @Test fun correctedFirstWordIsReplacedAsItStandsInText() {
        val decision: Decision.Joined = assertIs(core().twoWords("irge", "dwie", nearN, committed = "Irre"))
        assertEquals("irgendwie", decision.word)
        assertEquals("Irre dwie", decision.replaced)
    }

    @Test fun sentenceStartIsCapitalized() {
        assertEquals("Irgendwie", assertIs<Decision.Joined>(core().twoWords("irge", "dwie", nearN, before = "", startsSentence = true)).word)
    }

    @Test fun twoFrequentWordsStay() {
        listOf("so" to "dass", "in" to "die", "da" to "er", "an" to "der", "so" to "nen", "Haus" to "Tür", "ein" to "en").forEach { (first, second) ->
            val decision: Decision = core().twoWords(first, second, spaceCentre)
            assertTrue(decision !is Decision.Joined, "$first $second -> $decision")
        }
    }

    @Test fun onlyDirectlyAfterOneSpace() {
        assertTrue(core().twoWords("irge", "dwie", nearN, between = "  ") !is Decision.Joined)
        assertTrue(core().twoWords("irge", "dwie", nearN, between = " (") !is Decision.Joined)
        assertTrue(core().twoWords("irge", "dwie", nearN, before = "x") !is Decision.Joined)
    }

    @Test fun pickedWordAndSwitchedOffStay() {
        assertTrue(core().twoWords("irge", "dwie", nearN, kind = CommitKind.PICKED) !is Decision.Joined)
        assertTrue(core(config.copy(joinWordsEnabled = false)).twoWords("irge", "dwie", nearN) !is Decision.Joined)
    }

    @Test fun revertedJoinLearnsBothWordsAndStaysApart() {
        val core: MBoardCore = core()
        // WHY nicht genau auf der Tastengrenze: dort wiegt der Fingerpunkt so viel, dass es 2 bis 3 Zurücknahmen braucht (kein festes Verbot)
        val space = KeyPoint(7.25, 3.35)
        val joined: Decision.Joined = assertIs(core.twoWords("da", "it", space))
        core.join("da", joined)
        val learned: Double = core.words.scoreAt("damit", 0L, config.halfLifeDays)
        assertTrue(learned > 0.9, "damit $learned")
        core.onReverted(joined.replaced, { false }, context())
        core.onUnlearned(joined.word, 0L)
        assertEquals(0.0, core.words.scoreAt("damit", 0L, config.halfLifeDays), 1e-9)
        assertTrue(core.words.scoreAt("it", 0L, config.halfLifeDays) > 0.0)
        core.onCommitted("it", "it", CommitKind.DECIDED, false, "da", { false }, dicts, context()) // Leertaste: zurückgeholtes Wort bleibt
        assertTrue(core.twoWords("da", "it", space) !is Decision.Joined)
    }

    /** Verbinden, wie die Tastatur es meldet: Wort davor gelöscht, geht weiter, verbundenes Wort übernommen. */
    private fun MBoardCore.join(first: String, joined: Decision.Joined) {
        onUnlearned(first, 0L)
        onContinued(first)
        onCommitted(joined.replaced, joined.word, CommitKind.DECIDED, false, "ist", { true }, dicts, context())
    }

    @Test fun revertedJoinCountsLikeAnyRevertedWord() {
        fun reverted(): MBoardCore {
            val core: MBoardCore = core()
            core.join("da", assertIs(core.twoWords("da", "it", nearM)))
            core.onReverted("da it", { false }, context())
            core.onUnlearned("damit", 0L)
            return core
        }
        fun MBoardCore.points(word: String): Double = words.scoreAt(word, 0L, config.halfLifeDays)
        // unverändert übernommen: kein zweites Mal gezählt
        val same: MBoardCore = reverted()
        val once: Double = same.points("it")
        same.onCommitted("it", "it", CommitKind.DECIDED, false, "da", { false }, dicts, context())
        assertEquals(once, same.points("it"), 1e-9)
        // weiterbearbeitet: zählt nicht
        val changed: MBoardCore = reverted()
        changed.onCommitted("ita", "ita", CommitKind.DECIDED, false, "da", { false }, dicts, context())
        assertEquals(0.0, changed.points("it"), 1e-9)
        // Wort davor: gewöhnlicher Punkt, nicht bewusst
        assertEquals(0.0, changed.conscious.scoreAt("da", 0L, config.halfLifeDays), 1e-9)
        assertTrue(changed.points("da") >= config.pointsTyped)
    }

    @Test fun continuedWordIsNoRejectedCorrection() {
        // "Schuel" -> "Schule", Löschtaste, "n": die Korrektur war richtig
        val core: MBoardCore = core()
        core.commit("Schuel", "Schule")
        core.onUnlearned("Schule", 0L)
        core.onContinued("Schule")
        core.commit("Schulen", "Schulen", kind = CommitKind.PICKED)
        assertEquals(0L, core.stats.get(Stats.REVERTED))
        assertEquals(0.0, core.conscious.scoreAt("Schulen", 0L, config.halfLifeDays), 1e-9)
        assertEquals(0.0, core.corrections.pointsOf("Schuel", "Schulen", 0L, config.halfLifeDays), 1e-9)
        // "übersetzu g" -> "Übersetzung": kein Korrektur-Paar "übersetzu" -> "Übersetzung"
        core.commit("übersetzu", "übersetzu")
        core.join("übersetzu", Decision.Joined("Übersetzung", "übersetzu", "g"))
        assertEquals(0.0, core.corrections.pointsOf("übersetzu", "Übersetzung", 0L, config.halfLifeDays), 1e-9)
    }

    @Test fun logShowsWholeCalculation() {
        val core: MBoardCore = core(config.copy(decisionLogEnabled = true))
        val joined: Decision.Joined = assertIs(core.twoWords("irge", "dwie", nearN))
        core.onCommitted(joined.replaced, joined.word, CommitKind.DECIDED, false, "ist", { true }, dicts, context())
        val entry: LogEntry = core.decisionLog.decided().first()
        assertEquals("irge dwie", entry.input.typed)
        assertEquals("irgendwie", entry.committed)
        assertTrue(DecisionLogText.details(entry).any { "verbinden zu „irgendwie“" in it })
    }
}
