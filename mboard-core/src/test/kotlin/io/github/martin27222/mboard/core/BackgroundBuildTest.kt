// WHAT: Neubau im Hintergrund (BackgroundBuild): alter Wert bis zum Ende des Baus, je Version ein Bau, andere Einstellungen sofort.
package io.github.martin27222.mboard.core

import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Merkt Aufträge, führt sie erst auf [runAll] aus (wie ein Thread, der noch nicht dran war). */
private class Later : Executor {
    val pending: MutableList<Runnable> = mutableListOf()
    override fun execute(command: Runnable) {
        pending.add(command)
    }
    fun runAll() {
        val now: List<Runnable> = pending.toList()
        pending.clear()
        now.forEach { it.run() }
    }
}

class BackgroundBuildTest {
    private val later = Later()
    private val cache = BackgroundBuild<String, String>(later)
    private val builds: MutableList<String> = mutableListOf()

    private fun get(stable: String, version: Long): String = cache.get(stable, version) { previous ->
        "$stable@$version<-${previous ?: "-"}".also { builds.add(it) }
    }

    @Test fun firstBuildRunsAtOnce() {
        assertEquals("a@1<--", get("a", 1))
        assertEquals(emptyList(), later.pending)
    }

    @Test fun newerVocabularyKeepsOldValueUntilBuiltInBackground() {
        get("a", 1)
        assertEquals("a@1<--", get("a", 2), "alter Wert, solange der Bau aussteht")
        assertEquals(1, later.pending.size)
        later.runAll()
        assertEquals("a@2<-a@1<--", get("a", 2), "neuer Wert, vom vorigen aus gebaut")
    }

    @Test fun oneBuildPerVersion() {
        get("a", 1)
        get("a", 2)
        get("a", 2)
        assertEquals(1, later.pending.size)
        get("a", 3)
        assertEquals(2, later.pending.size, "neuere Version: neuer Auftrag")
        later.runAll()
        assertEquals("a@3<-a@1<--", get("a", 3))
        assertEquals(listOf("a@1<--", "a@3<-a@1<--"), builds, "Auftrag für Version 2 entfällt, Version 3 steht schon an")
    }

    @Test fun olderRequestTakesNewerValue() {
        get("a", 1)
        get("a", 2)
        later.runAll()
        assertEquals("a@2<-a@1<--", get("a", 1), "neuerer Bestand gilt auch für ältere Anfrage")
        assertEquals(emptyList(), later.pending)
    }

    @Test fun otherSettingsBuildAtOnce() {
        get("a", 1)
        assertEquals("b@1<-a@1<--", get("b", 1))
        assertEquals(emptyList(), later.pending)
    }

    @Test fun backgroundBuildForOldSettingsIsDropped() {
        get("a", 1)
        get("a", 2)
        get("b", 2)
        later.runAll()
        assertEquals("b@2<-a@1<--", get("b", 2), "Bau für alte Einstellungen überschreibt den neuen Stand nicht")
        assertEquals(listOf("a@1<--", "b@2<-a@1<--"), builds, "Bau im Hintergrund entfällt, Stand passt nicht mehr")
    }

    @Test fun failedBackgroundBuildKeepsOldValueAndRetriesWithNextVersion() {
        val failing = BackgroundBuild<String, String>(later)
        var fail = true
        fun get(version: Long): String = failing.get("a", version) { previous ->
            if (fail && previous != null) error("Bau scheitert") else "a@$version<-${previous ?: "-"}"
        }
        get(1)
        get(2)
        assertFailsWith<IllegalStateException> { later.runAll() }
        assertEquals("a@1<--", get(2), "alter Wert bleibt")
        assertEquals(emptyList(), later.pending, "dieselbe Version wird nicht bei jedem Aufruf neu versucht")
        fail = false
        get(3)
        later.runAll()
        assertEquals("a@3<-a@1<--", get(3), "nächste Version baut wieder")
    }

    /** Kern mit Bau im Hintergrund: nach neuen Wörtern gilt erst das alte Modell, nach dem Bau rechnet er wie ein Kern, der sofort baut. */
    @Test fun coreMatchesImmediateBuildOnceBackgroundBuildRan() {
        val language = LanguageContext(LanguageShares(mapOf("de" to 1.0)), frequencies("de" to mapOf("Haus" to 175, "Zeit" to 180, "Reise" to 150)))
        fun core(background: Executor): MBoardCore = newCore(letterTables = SHIPPED_LETTERS.filterKeys { it == "de" },
            compounds = SHIPPED_COMPOUNDS.filterKeys { it == "de" }, background = background)
        fun weights(core: MBoardCore): List<Double> {
            val details: ProbabilityDetails = ProbabilityModel.explain(input("Zeitreisw", suggestions = listOf("Zeitreise", "Reise")),
                core.scoringData(language), TEST_CONFIG, false).details ?: error("Rechnung erwartet")
            return listOf(details.typedWeight) + details.candidates.map { it.weight }
        }
        val queued = Later()
        val later: MBoardCore = core(queued)
        val now: MBoardCore = core(SAME_THREAD)
        weights(later)
        weights(now)
        listOf(later, now).forEach { core -> repeat(3) { core.commit("Zeitreisw", "Zeitreise") } }
        val stale: List<Double> = weights(later)
        assertTrue(queued.pending.isNotEmpty(), "Neubau wartet im Hintergrund")
        queued.runAll()
        val built: List<Double> = weights(later)
        assertEquals(weights(now), built, "nach dem Bau gleich wie sofort gebaut")
        assertTrue(stale != built, "vor dem Bau rechnet das alte Modell (sonst prüft der Test nichts)")
    }
}
