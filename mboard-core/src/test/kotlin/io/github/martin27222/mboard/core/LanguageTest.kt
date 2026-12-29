// WHAT: Sprache im Satz: kleine Form zählt für die Sprache, englisches Wort im deutschen Satz, keine Korrektur ins Englische.
package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LanguageTest {
    private val de: Set<String> = setOf("de")
    private val en: Set<String> = setOf("en")

    // ---------------------------------------------------------------- Sprachen eines Worts

    @Test fun lowercaseFormCountsForLanguage() {
        val context = LanguageContext(LanguageShares(mapOf("de" to 0.5, "en" to 0.5)), lookupSource({ if (it == "the") en.associateWith { ANY_F } else emptyMap() }))
        assertEquals(en, context.of("The"))
        assertTrue(LanguageContext(LanguageShares.NONE, lookupSource({ en.associateWith { ANY_F } })).of("the").isEmpty())
    }

    // ---------------------------------------------------------------- Entscheidung

    private val dictionaries: LanguageSource = dictionaries(
        "de" to setOf("das", "ist", "ein", "sehr", "gutes", "die", "sie", "wir", "dei"),
        "en" to setOf("the", "sue", "meeting", "this", "is", "a", "very", "good"),
    )

    private fun germanCore(config: CoreConfig = TEST_CONFIG): MBoardCore = newCore(config = config).also { core ->
        listOf("das", "ist", "ein", "sehr", "gutes").forEach { core.type(it, atSentenceStart = true, languages = dictionaries) }
    }

    @Test fun englishWordInGermanSentenceStaysInProbabilityModel() {
        assertEquals(Decision.KeepTyped, germanCore(TEST_CONFIG).decide(input("the", original = "die", typedInDictionary = true), dictionaries))
    }

    @Test fun germanWordIsNotCorrectedToEnglish() {
        val core: MBoardCore = germanCore()
        repeat(10) { core.type("the") }
        assertEquals(Decision.KeepTyped, core.decide(input("die", original = "the", typedInDictionary = true), dictionaries))
    }

    private val english: List<String> = listOf("this", "is", "a", "very", "good")
    private val german: List<String> = listOf("das", "ist", "ein", "sehr", "gutes")

    private fun MBoardCore.typeSentence(words: List<String>) {
        words.forEach { type(it, atSentenceStart = true, languages = dictionaries) }
    }

    // ---------------------------------------------------------------- Sprachprofil je gelerntem Wort

    private fun profile(core: MBoardCore, word: String): Map<String, Double> = core.words.get(word)?.profile ?: error("$word not learned")

    // Wort in keinem Wörterbuch: seine Sprache = Vorhersage nach dem deutschen Satz (Sprach-HMM), Summe 1
    @Test fun pointIsSplitByLanguageOfTheWord() {
        val core: MBoardCore = germanCore()
        core.type("Standup", languages = dictionaries)
        val standup: Map<String, Double> = profile(core, "Standup")
        assertTrue(standup.getValue("de") > 0.95, standup.toString())
        assertEquals(1.0, standup.values.sum(), 1e-9)
    }

    @Test fun profileIsAveragedOverPoints() {
        val core: MBoardCore = germanCore()
        core.type("Standup", languages = dictionaries)
        core.typeSentence(english)
        core.type("Standup", languages = dictionaries)
        // je ein Punkt im deutschen und im englischen Satz -> etwa halb und halb
        assertEquals(0.5, profile(core, "Standup").getValue("de"), 0.05)
        assertEquals(2.0, core.words.get("Standup")?.score)
    }

    // "Kowalczyk" ohne Sprache gelernt (alt), dann 1 Punkt im deutschen Satz: die Hälfte der Punkte bleibt sprachneutral
    @Test fun pointsLearnedWithoutLanguageStayNeutral() {
        val core: MBoardCore = germanCore()
        core.type("Kowalczyk")
        core.type("Kowalczyk", languages = dictionaries)
        val kowalczyk: Map<String, Double> = profile(core, "Kowalczyk")
        assertEquals(0.5, kowalczyk.values.sum(), 1e-9)
    }

    @Test fun revertedWordGetsProfileOfItsSentence() {
        val core: MBoardCore = germanCore()
        core.onCommitted("hoer", "hier", CommitKind.DECIDED, false, null, { false }, dictionaries, context())
        core.onReverted("hoer", { false }, context())
        assertTrue(profile(core, "hoer").getValue("de") > 0.95)
    }

    @Test fun protectionIgnoresSentenceLanguage() {
        val core: MBoardCore = newCore()
        core.typeSentence(english)
        repeat(2) { core.type("the", languages = dictionaries) }
        core.typeSentence(german)
        assertEquals(Decision.KeepTyped, core.decide(input("the", original = "die", typedInDictionary = true), dictionaries))
    }

    @Test fun profileTextRoundTrip() {
        val stored: Map<String, Double> = mapOf("de" to 0.8, "en" to 0.2)
        assertEquals(stored, LanguageProfile.decode(LanguageProfile.encode(stored)))
        assertEquals(null, LanguageProfile.encode(emptyMap()))
        assertTrue(LanguageProfile.decode(null).isEmpty())
        assertTrue(LanguageProfile.decode("de").isEmpty()) // alter Wert (Tastatursprache) ist kein Profil
    }

    @Test fun ownWordInNoDictionaryIsLanguageNeutral() {
        val core: MBoardCore = germanCore()
        repeat(2) { core.type("Kowalczyk") }
        assertEquals(Decision.Correct("Kowalczyk"), core.decide(input("kowalcyk"), dictionaries))
    }
}
