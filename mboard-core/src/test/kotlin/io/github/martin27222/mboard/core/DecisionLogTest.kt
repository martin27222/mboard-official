// WHAT: Entscheidungs-Protokoll: Eintrag mit Grund und Gewichten je übernommenem Wort, auch für verpasste Entscheidungen.
package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DecisionLogTest {
    private val core: MBoardCore = newCore(config = TEST_CONFIG.copy(decisionLogEnabled = true))

    /** Tippt [typed] (letzte Entscheidung je Tastendruck) und übernimmt [committed]. */
    private fun typeAndCommit(typed: String, committed: String, original: String? = null, context: LearnContext = context()) {
        core.decide(input(typed, original = original)) { originalView(original ?: typed, hasCorrection = original != null) }
        core.commit(typed, committed, context = context)
    }

    @Test fun commitCreatesEntryWithReasonAndWeights() {
        typeAndCommit("peinzipiell", "prinzipiell", original = "prinzipiell")
        val entry: LogEntry = core.decisionLog.decided().single()
        assertEquals("peinzipiell", entry.input.typed)
        assertEquals("prinzipiell", entry.committed)
        assertEquals(listOf("prinzipiell"), checkNotNull(entry.report.details).candidates.map { it.word })
        assertEquals("prinzipiell", entry.original.suggestions.single().word)
    }

    @Test fun lastDecisionForSameTypedWordCounts() {
        core.decide(input("pei")) { originalView() }
        core.decide(input("peinzipiell", original = "prinzipiell")) { originalView("prinzipiell", hasCorrection = true) }
        core.commit("peinzipiell", "prinzipiell")
        assertEquals("peinzipiell", core.decisionLog.decided().single().input.typed)
    }

    /** WHY Eintrag statt keinem: die Rechnung fürs letzte Zeichen kam nach der Leertaste, Wort und Korrektur fehlten still (Gerät 2026-12-24). */
    @Test fun commitBeforeDecisionOfWholeWordCreatesMissedEntry() {
        core.decide(input("rechenzei")) { originalView() }
        core.commit("rechenzeit", "rechenzeit")
        val missed: MissedEntry = core.decisionLog.snapshot().single() as? MissedEntry ?: error("kein MissedEntry")
        assertEquals("rechenzeit", missed.typed)
        assertEquals("rechenzei", missed.lastDecided)
        val text: String = DecisionLogText.entryText(missed, "13:59:42")
        assertTrue(text.startsWith("13:59:42  rechenzeit → rechenzeit"), text)
        assertTrue(text.contains("Last finished calculation: for “rechenzei”"), text)
    }

    /** Nachträgliche Korrektur (App): das Wort wird erst übernommen, wenn das nächste schon entschieden wird. */
    @Test fun lateCommitKeepsItsDecisionWhileNextWordIsDecided() {
        core.decide(input("peinzipiell", original = "prinzipiell", nowMs = 1_000L)) { originalView("prinzipiell", hasCorrection = true) }
        core.decide(input("d", nowMs = 1_500L)) { originalView() } // nächstes Wort, Leertaste war um 1.200
        core.commit("peinzipiell", "prinzipiell", context = context(nowMs = 1_200L))
        core.decide(input("di", nowMs = 1_600L)) { originalView() }
        core.commit("die", "die", context = context(nowMs = 2_000L))
        assertEquals("peinzipiell", core.decisionLog.decided().single().input.typed)
        assertEquals("di", (core.decisionLog.snapshot().first() as? MissedEntry ?: error("kein MissedEntry")).lastDecided)
    }

    @Test fun openDecisionExpiresAtEveryCommit() {
        core.decide(input("hallo")) { originalView() }
        core.commit("welt", "welt")
        core.commit("hallo", "hallo")
        assertEquals(listOf(null, "hallo"), core.decisionLog.snapshot().map { (it as? MissedEntry)?.lastDecided })
        assertTrue(core.decisionLog.decided().isEmpty())
    }

    /** Gegenprüfung 2026-12-24: die Rechnung für „die“ startet vor der Leertaste und wird erst danach fertig. */
    @Test fun decisionStartedBeforeCommitDoesNotCountForNextWord() {
        core.decide(input("di", nowMs = 1_000L)) { originalView() }
        core.commit("die", "die", context = context(nowMs = 1_100L))
        core.decide(input("die", nowMs = 1_050L)) { originalView() }
        core.commit("die", "die", context = context(nowMs = 2_000L))
        assertEquals(listOf(null, "di"), core.decisionLog.snapshot().map { (it as? MissedEntry)?.lastDecided })
    }

    @Test fun pickedPredictionWithoutTypedCreatesNoEntry() {
        core.commit("", "Hallo", kind = CommitKind.PICKED)
        assertTrue(core.decisionLog.snapshot().isEmpty())
    }

    @Test fun keepsOnlyNewestEntries() {
        val limit: Int = core.config.decisionLogWords
        assertEquals(50, limit) // Vorgabe Nutzer
        (1..limit + 5).forEach { typeAndCommit("wort$it", "wort$it") }
        val entries: List<LogEntry> = core.decisionLog.decided()
        assertEquals(limit, entries.size)
        assertEquals("wort${limit + 5}", entries.first().committed)
    }

    @Test fun lengthIsConfigurableAndShorteningTrimsAtOnce() {
        core.config = TEST_CONFIG.copy(decisionLogEnabled = true, decisionLogWords = CoreConfig.MAX_DECISION_LOG_WORDS)
        (1..60).forEach { typeAndCommit("wort$it", "wort$it") }
        assertEquals(60, core.decisionLog.decided().size)
        core.config = TEST_CONFIG.copy(decisionLogEnabled = true, decisionLogWords = 3)
        assertEquals(listOf("wort60", "wort59", "wort58"), core.decisionLog.decided().map { it.committed })
    }

    @Test fun privateFieldAndNoLearnAppAreNotRecorded() {
        typeAndCommit("geheim", "geheim", context = context(privateField = true))
        typeAndCommit("geheim", "geheim", context = context(appMode = AppMode.NO_LEARN))
        assertTrue(core.decisionLog.snapshot().isEmpty())
    }

    @Test fun switchedOffRecordsNothingAndSwitchingOffClears() {
        typeAndCommit("hallo", "hallo")
        core.config = TEST_CONFIG.copy(decisionLogEnabled = false)
        assertTrue(core.decisionLog.snapshot().isEmpty())
        var originalRead = false
        core.decide(input("hallo")) { originalRead = true; originalView() }
        core.commit("hallo", "hallo")
        assertTrue(core.decisionLog.snapshot().isEmpty())
        assertEquals(false, originalRead)
    }

    @Test fun fieldChangeDropsOpenDecision() {
        core.decide(input("hallo")) { originalView() }
        core.onFieldChanged()
        core.commit("hallo", "hallo")
        assertEquals(null, (core.decisionLog.snapshot().single() as? MissedEntry ?: error("kein MissedEntry")).lastDecided)
    }

    // Ähnliche eigene Wörter zeigen den Stand zur Entscheidung, nicht den nach dem Lernen des Getippten
    @Test fun similarOwnWordsShowStateAtDecision() {
        core.words.add("prinzipiell", 1.0, 0L, TEST_CONFIG.halfLifeDays, emptyMap())
        typeAndCommit("peinzipiell", "peinzipiell")
        val entry: LogEntry = core.decisionLog.decided().single()
        assertEquals(OwnCandidateBlock.NONE, entry.ownBlock)
        val own: OwnWord = entry.similarOwn.single()
        assertEquals("prinzipiell", own.word)
        assertEquals(1, own.distance)
        assertEquals(1.0, own.score, 1e-9)
    }

    @Test fun textNamesDecisionReasonAndSimilarOwnWords() {
        core.type("prinzipiell")
        typeAndCommit("peinzipiell", "peinzipiell")
        val text: String = DecisionLogText.all(core.decisionLog.decided()) { "12:00:00" }
        assertTrue(text.startsWith("12:00:00  peinzipiell → peinzipiell"), text)
        assertTrue(text.contains("Decision: "), text)
        assertTrue(text.contains("Own similar words (highest score): allowed"), text)
        assertTrue(text.contains("  prinzipiell  Distance 1  Score 1.00 (profile none)"), text)
    }

    @Test fun entryTextMatchesAllForSingleEntry() {
        typeAndCommit("peinzipiell", "peinzipiell")
        val entries: List<LogEntry> = core.decisionLog.decided()
        assertEquals(1, entries.size)
        assertEquals(DecisionLogText.all(entries) { "12:00:00" }, DecisionLogText.entryText(entries.single(), "12:00:00"))
    }

    @Test fun entryShowsLanguageSharesPrevWordAndPairScore() {
        val languages: LanguageSource = dictionaries("de" to setOf("die", "wir"), "en" to setOf("the"))
        core.type("wir", languages = languages)
        core.type("the", prev = "wir", languages = languages)
        core.decide(input("the", original = "die", prev = "wir"), languages) { originalView("die", hasCorrection = true) }
        core.commit("the", "the", prev = "wir")
        val entry: LogEntry = core.decisionLog.decided().first()
        assertEquals(setOf("en"), entry.typedLanguages)
        val text: String = DecisionLogText.details(entry).joinToString("\n")
        // Sprach-HMM: "the" steht nur im englischen Wörterbuch -> gelernt mit Profil en ≈ 100 %; Vorhersage danach en 93 % (b nach 1 Wortpaar gelernt,
        //     Langzeit-Anteile aus 2 Wörtern + Vorab-Gewicht).  Bis 2026-12-15 (Fenster + Mindestanteil): en 59 %, Profil de 88 %.
        assertTrue(text.contains("Language: en 93 %, de 7 % | Typed word: en | Previous word: “wir”"), text)
        assertTrue(text.contains("  1. die  Score 1000000  norm. 0.100  (main)  Language de"), text)
        assertTrue(text.contains("own 1.00, dictionary en 4.80 %, new sequence 5.85e-05, pair 1.00"), text)
        // ν je Sprache, gelernt: je 1 neues Wort in de und en, Startwert (de 0,7 %, en 0,5 %) zählt wie 1.000 Wörter
        //     → de (1 + 7) ÷ (1 + 1.000), en (1 + 5) ÷ (1 + 1.000)
        assertTrue(text.contains("N 2, new words de 0.799 %, en 0.599 %"), text)
        assertTrue(text.contains("  die [original rank 1]  typo 8.67e-06 (t for d 0.170 %, h for i 0.170 %)"), text)
    }

    @Test fun entryShowsFingerOffsetPerLetter() {
        val keys: Map<Char, KeyPoint> = mapOf('a' to KeyPoint(1.0, 1.5), 's' to KeyPoint(2.0, 1.5))
        val level = OffsetLevel(3, 12.0, 0.4, 0.0, 0.57, 0.0, 0.35, -0.1, 0.2, 0.2, 0.25, 0.25)
        val touch = TouchInput(
            listOf(KeyPoint(1.0, 1.5), KeyPoint(2.0, 1.5)), keys, listOf(OffsetEstimate.NONE, OffsetEstimate(0.35, -0.1, listOf(level), capped = false)),
        )
        core.decide(input("as", touch = touch), NO_LANGUAGES) { originalView() }
        core.commit("as", "as")
        val text: String = DecisionLogText.details(core.decisionLog.decided().first()).joinToString("\n")
        assertTrue(text.contains("Finger offset (keys, x|y):"), text)
        assertTrue(text.contains("  s after a: raw 2.35|1.40 − offset +0.35|-0.10 → 2.00|1.50  (S3 n 12 w 0.57|0.00)"), text)
        assertTrue(!text.contains("  a word start"), text) // ohne Versatz keine Zeile
    }

    @Test fun entryShowsTimeBetweenTaps() {
        val touch = TouchInput(List(4) { null }, emptyMap(), downMs = listOf(1_000L, 1_143L, 1_181L, null))
        core.decide(input("eien", touch = touch), NO_LANGUAGES) { originalView() }
        core.commit("eien", "eien")
        val text: String = DecisionLogText.details(core.decisionLog.decided().first()).joinToString("\n")
        assertTrue(text.contains("Tap gap (ms): e-i 143, i-e 38\n"), text) // letzter Tipp ohne Zeit fehlt
    }

    // Stelle 1 (Tastenwahl beim Tippen) je Buchstabe im Protokoll: Kern nur gezählt, geänderte Taste mit den 3 wahrscheinlichsten
    @Test fun entryShowsKeyChoicePerLetter() {
        val keys: Map<Char, KeyPoint> = mapOf('a' to KeyPoint(1.0, 1.5), 's' to KeyPoint(2.0, 1.5))
        val choices: List<KeyChoiceResult?> = listOf(
            KeyChoiceResult('a', 'a', KeyChoiceReason.CORE, emptyMap()),
            KeyChoiceResult('d', 's', KeyChoiceReason.PROBABILITY, mapOf('s' to 0.62, 'd' to 0.35, 'f' to 0.02, 'a' to 0.01)),
        )
        val touch = TouchInput(listOf(KeyPoint(1.0, 1.5), KeyPoint(2.0, 1.5)), keys, choices = choices)
        core.decide(input("as", touch = touch), NO_LANGUAGES) { originalView() }
        core.commit("as", "as")
        val text: String = DecisionLogText.details(core.decisionLog.decided().first()).joinToString("\n")
        assertTrue(text.contains("Key choice (while typing, probability per key): 1 in core"), text)
        assertTrue(text.contains("  d → s  (rectangle d; s 62 %, d 35 %, f 2 %)"), text)
    }

    @Test fun densityRatioShowsAsFactor() {
        // Gerät 2027-01-01: "u statt i 160 %" las sich wie ein Rechenfehler; ein Dichte-Verhältnis darf über 1 liegen
        val keys: Map<Char, KeyPoint> = mapOf('h' to KeyPoint(6.0, 1.5), 'a' to KeyPoint(1.0, 1.5), 's' to KeyPoint(2.0, 1.5), 'u' to KeyPoint(7.0, 0.5))
        val touch = TouchInput(listOf(KeyPoint(6.0, 1.5), KeyPoint(1.6, 1.5), KeyPoint(7.0, 0.5), KeyPoint(2.0, 1.5)), keys, otherKeys = emptyMap())
        core.decide(input("hsus", original = "haus", touch = touch), NO_LANGUAGES) { originalView("haus", hasCorrection = true) }
        core.commit("hsus", "haus")
        val text: String = DecisionLogText.details(core.decisionLog.decided().first()).joinToString("\n")
        assertTrue(Regex("s for a × [0-9.]+ finger 0.6 keys").containsMatchIn(text), text)
    }
}
