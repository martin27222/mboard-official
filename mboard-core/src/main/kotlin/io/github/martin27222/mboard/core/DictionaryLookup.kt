// WHAT: Wörterbuch-Abfragen mit allen Groß/klein-Regeln an einer Stelle; auf Wunsch je genaue Schreibweise gemerkt.
// WHY: vorher fragte das Modell dieselbe Form in 6 bis 8 Fassungen mit je eigener Regel ab (Prüfung 2026-12-24, F1/F2), teils doppelt.
package io.github.martin27222.mboard.core

/**
 * Häufigkeitswert f (0..255) aus den Hauptwörterbüchern.  Grund-Abfragen: [exactOf] alle Sprachen, [exactIn] eine Sprache, je genau die
 * gegebene Schreibweise.  Alle Regeln (mit klein beginnender Form, Form + groß beginnende Form) bauen nur auf diesen zwei auf.
 * WHY eine Sprache eigene Grund-Abfrage: die Schätzung neuer Beugungen fragt Tausende Formen in genau einer Sprache; über alle Wörterbücher
 *     kostete jede vier Aufrufe der C++-Suche (README_MBOARD_RECHENZEIT.md).
 */
class DictionaryLookup private constructor(
    private val exactOf: (String) -> Map<String, Int>,
    private val exactIn: (String, String) -> Int?,
) {
    /** f je Sprache für genau [word]; leer = in keinem Hauptwörterbuch. */
    fun exact(word: String): Map<String, Int> = exactOf(word)

    /**
     * f je Sprache für [word]; [lowerFormCounts]: auch die klein beginnende Form ("The" am Satzanfang → "the"), je Sprache der größere Wert.
     * WHY nicht immer: "Und" mitten im Satz ist nicht so häufig wie "und"; wie oft es dort groß steht, sagen nur ein eigener Eintrag und eigene Punkte.
     */
    fun frequencies(word: String, lowerFormCounts: Boolean): Map<String, Int> =
        if (lowerFormCounts) withLowerForm(word, exactOf) else exactOf(word)

    /** Wie [frequencies]`(word, lowerFormCounts)[language]`, nur im Wörterbuch von [language]; null = steht dort nicht. */
    fun frequencyIn(word: String, language: String, lowerFormCounts: Boolean): Int? {
        val exact: Int? = exactIn(word, language)
        val lower: String = WordForms.lowerFirst(word)
        if (!lowerFormCounts || lower == word) return exact
        val lowered: Int? = exactIn(lower, language)
        return if (exact == null) lowered else if (lowered == null) exact else maxOf(exact, lowered)
    }

    /**
     * f von [form] und seiner groß beginnenden Form in [language], je genau diese Schreibweise ([BothCases]).
     * WHY: Kompositum-Teile stehen klein in der Tabelle, Nomen groß im Wörterbuch ("leist" neben "Leiste"); Summe und Verhältnis fragen
     *     dieselben zwei Formen.
     */
    fun bothCases(form: String, language: String): BothCases {
        val upper: String = WordForms.upperFirst(form)
        return BothCases(exactIn(form, language), exactIn(upper, language), sameForm = upper == form)
    }

    companion object {
        /** Ohne Speicher: jede Abfrage geht an [source].  WHY: für Stellen ohne Entscheidung (Protokoll, Suchen vor dem Modell), thread-sicher. */
        fun direct(source: LanguageSource): DictionaryLookup = DictionaryLookup(source.frequenciesOf, source.frequencyIn)

        /**
         * Merkt jede genaue Schreibweise einmal (auch "steht nicht drin").  Nicht thread-sicher (HashMap): je Thread eine eigene Instanz.
         * WHY gemerkt: je Entscheidung fragen Familie, Kompositum-Teile und Beugungen dieselben Formen mehrmals (3.941 Abfragen, 2.945 verschiedene).
         */
        fun memoized(source: LanguageSource): DictionaryLookup {
            val all: MutableMap<String, Map<String, Int>> = HashMap()
            val single: MutableMap<String, MutableMap<String, Found>> = HashMap()
            return DictionaryLookup(
                { word -> all.getOrPut(word) { source.frequenciesOf(word) } },
                { word, language -> single.getOrPut(language) { HashMap() }.getOrPut(word) { Found(source.frequencyIn(word, language)) }.f },
            )
        }

        /** [query] für [word] und seine klein beginnende Form; je Sprache der größere Wert. */
        fun withLowerForm(word: String, query: (String) -> Map<String, Int>): Map<String, Int> {
            val lower: String = WordForms.lowerFirst(word)
            if (lower == word) return query(word)
            val exact: Map<String, Int> = query(word)
            val lowered: Map<String, Int> = query(lower)
            return (exact.keys + lowered.keys).associateWith { maxOf(exact[it] ?: 0, lowered[it] ?: 0) }
        }
    }

    /** WHY Hülle: ein gemerktes null ("steht nicht drin") von "nicht gemerkt" unterscheiden. */
    private class Found(val f: Int?)
}

/**
 * f von [form] ([exact]) und seiner groß beginnenden Form ([upper]) in einer Sprache; null = steht nicht drin.
 * [sameForm]: beide Schreibweisen sind gleich (Form beginnt groß oder ohne Groß/klein, z.B. Ziffer), [upper] ist dann dieselbe Abfrage.
 */
class BothCases(val exact: Int?, val upper: Int?, val sameForm: Boolean)
