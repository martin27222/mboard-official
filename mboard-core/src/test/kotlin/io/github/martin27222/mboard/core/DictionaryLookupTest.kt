// WHAT: Tests der Groß/klein-Regeln und des Merkens von [DictionaryLookup] sowie der abgeleiteten Anteile [CaseShares].
// WHY: eigene Datei: die Regeln stehen nur dort; die Modell-Tests prüfen sie nur mittelbar.
package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DictionaryLookupTest {
    private val words: Map<String, Map<String, Int>> = mapOf(
        "leiste" to mapOf("de" to 100),
        "Leiste" to mapOf("de" to 200),
        "the" to mapOf("en" to 250),
        "The" to mapOf("en" to 50),
        "42" to mapOf("de" to 10),
    )

    private var allCalls = 0
    private var singleCalls = 0

    private val source = LanguageSource(
        setOf("de", "en"),
        { word -> allCalls++; words[word].orEmpty() },
        { word, language -> singleCalls++; words[word]?.get(language) },
        { _, _ -> emptyMap() },
        0L,
    )

    @Test fun lowerFormCountsTakesLargerValuePerLanguage() {
        val lookup: DictionaryLookup = DictionaryLookup.direct(source)
        assertEquals(mapOf("en" to 250), lookup.frequencies("The", lowerFormCounts = true))
        assertEquals(mapOf("en" to 50), lookup.frequencies("The", lowerFormCounts = false))
        assertEquals(250, lookup.frequencyIn("The", "en", lowerFormCounts = true))
        assertEquals(50, lookup.frequencyIn("The", "en", lowerFormCounts = false))
        assertNull(lookup.frequencyIn("The", "de", lowerFormCounts = true))
    }

    @Test fun bothCasesAsksFormAndUpperForm() {
        val cases: BothCases = DictionaryLookup.direct(source).bothCases("leiste", "de")
        assertEquals(100, cases.exact)
        assertEquals(200, cases.upper)
        assertEquals(false, cases.sameForm)
        assertEquals(true, DictionaryLookup.direct(source).bothCases("42", "de").sameForm)
    }

    @Test fun memoizedAsksEachExactFormOnceAlsoWhenMissing() {
        val lookup: DictionaryLookup = DictionaryLookup.memoized(source)
        repeat(3) {
            lookup.frequencyIn("fehlt", "de", lowerFormCounts = false)
            lookup.frequencies("Fehlt", lowerFormCounts = true)
        }
        assertEquals(1, singleCalls)
        assertEquals(2, allCalls)
    }

    @Test fun memoizedGivesSameValuesAsDirect() {
        val direct: DictionaryLookup = DictionaryLookup.direct(source)
        val memoized: DictionaryLookup = DictionaryLookup.memoized(source)
        listOf("leiste", "Leiste", "The", "the", "42", "fehlt").forEach { word ->
            listOf(true, false).forEach { lower ->
                assertEquals(direct.frequencies(word, lower), memoized.frequencies(word, lower))
                listOf("de", "en").forEach { language -> assertEquals(direct.frequencyIn(word, language, lower), memoized.frequencyIn(word, language, lower)) }
            }
        }
    }

    @Test fun caseSharesSumOnceForSameFormAndRatioHalf() {
        val same = CaseShares(exact = 0.2, upper = 0.2, sameForm = true)
        assertEquals(0.2, same.sum)
        assertEquals(0.5, same.upperRatio)
        val different = CaseShares(exact = 0.1, upper = 0.3, sameForm = false)
        assertEquals(0.1 + 0.3, different.sum)
        assertEquals(0.3 / (0.3 + 0.1), different.upperRatio)
        assertNull(CaseShares(exact = 0.0, upper = 0.0, sameForm = false).upperRatio)
    }
}
