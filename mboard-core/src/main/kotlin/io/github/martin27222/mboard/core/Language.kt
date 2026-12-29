// WHAT: Sprache des Satzes: Anteil je Sprache für das nächste Wort ([LanguageHmm]) und Sprachen eines Worts.
// WHY: Anteile statt "die aktuelle Sprache": Deutsch und Englisch werden gemischt getippt; eine harte Umschaltung korrigiert das erste Wort der anderen Sprache weg.
// WHY: nur Wahrscheinlichkeiten je Sprache merken, keine Wörter: der Zustand liegt im Arbeitsspeicher und soll keinen Text enthalten.
package io.github.martin27222.mboard.core

/** Anteil je Sprache (z.B. "de" -> 0,8), Summe 1.  Leer = Baustein aus oder keine Sprache geladen: Sprache wirkt nicht. */
data class LanguageShares(val shares: Map<String, Double>) {
    companion object {
        val NONE: LanguageShares = LanguageShares(emptyMap())
    }
}

/** Sprachprofil eines gelernten Worts als Text für die Datenbank: "de:0.8,en:0.2"; leer = kein Profil. */
object LanguageProfile {
    fun encode(profile: Map<String, Double>): String? =
        if (profile.isEmpty()) null else profile.entries.joinToString(",") { "${it.key}:${it.value}" }

    /** WHY unlesbare Teile überspringen statt abbrechen: ein Fehler beim Laden würde die ganze Bewertungsschicht abschalten; ohne Profil ist das Wort sprachneutral. */
    fun decode(text: String?): Map<String, Double> = text.orEmpty().split(',').mapNotNull { part ->
        val language: String = part.substringBefore(':', "")
        val share: Double? = part.substringAfter(':', "").toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
        if (language.isEmpty() || share == null) null else language to share
    }.toMap()
}

/**
 * Sprachen eines Vorschlags je Wort (nur Entscheidungs-Protokoll): ein Teil je Wort; mehrere bei Mehrwort-Vorschlägen des Originals ("Bach korrekt úr").
 * [common]: Sprachen, in denen alle Wörter mit Sprache stehen (Wörter ohne Sprache, z.B. Namen, zählen nicht); leer = keine gemeinsame.
 */
data class WordLanguages(val parts: List<Set<String>>) {
    val common: Set<String> = parts.filter { it.isNotEmpty() }.reduceOrNull { a, b -> a intersect b } ?: emptySet()
}

/**
 * Sprachlage zum Entscheidungszeitpunkt: [shares] eingefroren, [source] fragt die Hauptwörterbücher des Originals
 *     (Häufigkeitswert f 0..255 je Sprache, [LanguageSource]).
 */
class LanguageContext(
    val shares: LanguageShares,
    private val source: LanguageSource,
) {
    private val ngramLookup: (String, String) -> Map<String, Int> = source.ngramFrequenciesOf

    /** Wörterbuch-Abfragen ohne Speicher ([DictionaryLookup.direct]).  Groß/klein-Regeln stehen nur dort. */
    private val dictionary: DictionaryLookup = DictionaryLookup.direct(source)

    /** Stand der Wörterbücher ([LanguageSource.dictionaryVersion]). */
    val dictionaryVersion: Long = source.dictionaryVersion

    /** Neue gemerkte Abfragen ([DictionaryLookup.memoized]), nur für einen Thread. */
    fun memoizedLookup(): DictionaryLookup = DictionaryLookup.memoized(source)

    /**
     * Sprachen, in deren Hauptwörterbuch [word] steht; auch die klein beginnende Form zählt ("The" am Satzanfang -> "the").
     * Leer bei abgeschaltetem Baustein (ohne Abfrage).
     */
    fun of(word: String): Set<String> = if (shares.shares.isEmpty()) emptySet() else frequencies(word).keys

    /**
     * Häufigkeitswert f je Sprache für [word] oder seine klein beginnende Form (der größere zählt); leer = in keinem Hauptwörterbuch.
     * WHY auch bei abgeschaltetem Baustein Sprache: das Wahrscheinlichkeitsmodell braucht die Häufigkeit unabhängig vom Sprach-Vektor.
     */
    fun frequencies(word: String): Map<String, Int> = dictionary.frequencies(word, lowerFormCounts = true)

    /** Wie [frequencies]; [lowerFormCounts] false = nur genau diese Schreibweise ([DictionaryLookup.frequencies]). */
    fun frequencies(word: String, lowerFormCounts: Boolean): Map<String, Int> = dictionary.frequencies(word, lowerFormCounts)

    /**
     * f von [word] nach [prev] je Sprache (Folgewort-Daten des Wörterbuchs), [lowerFormCounts]: auch die klein beginnende Form (der größere zählt).
     * Steht das Paar nicht im Wörterbuch, liefert das Original f des Worts allein (Rückfall ohne Abschlag, `ProbabilityUtils::backoff`).
     */
    fun ngramFrequencies(prev: String, word: String, lowerFormCounts: Boolean): Map<String, Int> =
        if (lowerFormCounts) DictionaryLookup.withLowerForm(word) { ngramLookup(prev, it) } else ngramLookup(prev, word)

    /** Sprachen je Wort von [text] (an Leerzeichen getrennt); ein einzelnes Wort ergibt genau [of]. */
    fun ofText(text: String): WordLanguages = WordLanguages(text.split(' ').filter { it.isNotEmpty() }.map { of(it) })

    /**
     * P(Sprache | Satz) für das Modell: Anteil des Satzes für das nächste Wort.
     * Null = ohne Satzsprache (Baustein aus): Sprache wirkt nicht.
     */
    fun priorOf(language: String): Double? = if (shares.shares.isEmpty()) null else shares.shares[language] ?: 0.0

    companion object {
        /** Ohne Folgewort-Daten. */
        val NO_NGRAMS: (String, String) -> Map<String, Int> = { _, _ -> emptyMap() }

        val NONE: LanguageContext = LanguageContext(LanguageShares.NONE, LanguageSource.NONE)
    }
}

/** Zustand des Sprach-HMM: P(Sprache | Wörter bisher) nach dem letzten übernommenen Wort (nur Arbeitsspeicher, kein Text).  Leer = noch kein Wort. */
class LanguageTracker {
    private var posterior: Map<String, Double> = emptyMap()

    @Synchronized
    fun posterior(): Map<String, Double> = posterior

    @Synchronized
    fun set(next: Map<String, Double>) {
        posterior = next
    }
}

/**
 * Wörterbuch-Anteil je Sprache ([DictScale]) mit Anker-f je Sprache, einmal je Anfrage erhoben.
 * WHY eigene Stelle: Wahrscheinlichkeitsmodell und Sprach-HMM rechnen f in denselben Anteil um.
 */
class DictionaryShares(language: LanguageContext, private val p: ProbabilityConfig) {
    /**
     * Gemerkte Wörterbuch-Abfragen dieser Instanz ([DictionaryLookup.memoized]).
     * WHY je Instanz: eine Instanz gehört einer Entscheidung bzw. einem Bau im Hintergrund; so teilen zwei Threads nie einen Speicher.
     */
    val lookup: DictionaryLookup = language.memoizedLookup()

    private val anchorF: MutableMap<String, Int> = HashMap()

    fun shareOf(dictionary: String, f: Int): Double = p.scaleOf(dictionary).share(f, anchorOf(dictionary))

    /** Anteil von [word] je Sprache, in deren Wörterbuch es steht (ohne Wort davor). */
    fun plain(word: String): Map<String, Double> = lookup.frequencies(word, lowerFormCounts = true).mapValues { (dictionary, f) -> shareOf(dictionary, f) }

    /**
     * Anteile von [form] und seiner groß beginnenden Form in [language] ([DictionaryLookup.bothCases]); fehlt eine, deren Anteil 0.
     * [sum]: beide zusammen (gleiche Schreibweise einmal); [upperRatio]: Anteil der Großform daran, null = keine steht drin.
     */
    fun bothCases(form: String, language: String): CaseShares {
        val cases: BothCases = lookup.bothCases(form, language)
        fun share(f: Int?): Double = f?.let { shareOf(language, it) } ?: 0.0
        return CaseShares(share(cases.exact), share(cases.upper), cases.sameForm)
    }

    /**
     * P(Wort | Sprache) fürs Sprach-HMM über [available]: Wörterbuch-Anteil, mindestens [CoreConfig.languageAbsentShare]; fehlt das Wort im
     * Wörterbuch der Sprache, genau dieser Wert.  Leer = Wort in keinem Wörterbuch (kein Hinweis auf eine Sprache).
     * WHY Mindestwert statt 0: Wörterbücher sind unvollständig; mit 0 schlösse ein einziges fehlendes Wort die Sprache für dieses Wort aus.
     */
    fun likelihood(word: String, available: Set<String>, config: CoreConfig): Map<String, Double> {
        val shares: Map<String, Double> = plain(word)
        if (shares.isEmpty()) return emptyMap()
        return available.associateWith { maxOf(shares[it] ?: 0.0, config.languageAbsentShare) }
    }

    /** f des stärksten Ankerworts im Wörterbuch von [dictionary]; keins gefunden: [DictScale.TOP_F]. */
    private fun anchorOf(dictionary: String): Int = anchorF.getOrPut(dictionary) {
        p.scaleOf(dictionary).anchors.mapNotNull { lookup.frequencies(it, lowerFormCounts = true)[dictionary] }.maxOrNull() ?: DictScale.TOP_F
    }
}

/** Anteile von Form ([exact]) und groß beginnender Form ([upper]) in einer Sprache ([DictionaryShares.bothCases]). */
class CaseShares(val exact: Double, val upper: Double, private val sameForm: Boolean) {
    /** WHY gleiche Schreibweise einmal: sonst zählte eine groß beginnende oder Ziffern-Form doppelt. */
    val sum: Double = if (sameForm) exact else exact + upper

    /** WHY ohne [sameForm]: so rechnete das Verhältnis schon vorher (gleiche Form = 0,5); Ergebnis unverändert. */
    val upperRatio: Double? = if (upper + exact > 0.0) upper / (upper + exact) else null
}
