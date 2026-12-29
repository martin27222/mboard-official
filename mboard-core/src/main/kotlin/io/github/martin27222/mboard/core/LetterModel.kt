// WHAT: Buchstaben-Modell: Wahrscheinlichkeit einer Buchstabenfolge als neues Wort, gelernt aus den eigenen Wörtern auf dem Wörterbuch der Sprache
//     als Vorwissen (je Buchstabe nach den 2 davor).
// WHY: ein unbekanntes Getipptes wog überall gleich viel; "Sxhulvorgänger" (sx, xh fast nie) wog so viel wie ein plausibles neues Wort
//     und schlug das Kompositum "Schulvorgänger" (Gerät 2026-12-13).  Formel und Startwerte: README_MBOARD_MODELL_NEUE_WOERTER.md "Neue Folge".
package io.github.martin27222.mboard.core

import java.util.concurrent.Executor
import java.util.Locale

/**
 * P(Buchstabenfolge | neues Wort): Trigramm-Modell über Buchstaben (klein), mit Wortanfang und Wortende als eigenen Zeichen, geglättet je Stufe
 * und mit einem flachen Anteil λ ([flatShare]) gemischt:
 * P(c | ab) = (1 − λ) × (n(abc) + K × P(c | b)) ÷ (n(ab·) + K) + λ ÷ A, P(c | b) = (n(bc) + K × P(c)) ÷ (n(b·) + K), P(c) = (n(c) + 1) ÷ (n + A).
 * Summe über alle Folgen aus den A Zeichen (jeder Länge, Wortende als Zeichen) = 1: eine echte Wahrscheinlichkeit, kein Faktor.
 *     Zeichen außerhalb dieser A (z.B. Ziffern, wenn der Wortschatz schon ≥ 30 Zeichen hat) bekommen den Wert eines ungesehenen Zeichens
 *     zusätzlich; die Summe liegt dann geringfügig über 1 (vermutlich vernachlässigbar).
 * [base]: Modell des Wörterbuchs der Sprache ([LetterTable]); ersetzt die unterste Stufe P(c) durch P_Wörterbuch(c | ab) (ohne λ).
 *     Ohne eigene Wörter gilt also genau das Wörterbuch-Modell, mit vielen eigenen Wörtern deren Zählung (Vorwissen mit Gewicht K, Bayes).
 *     WHY: aus eigenen Wörtern allein war das Modell ohne eigene Wörter flach (je Zeichen 1 ÷ 30); ein richtig getipptes unbekanntes Wort
 *     verlor dann gegen erfundene Formen ("Telepathies" → "Telepathties"; EN-Messung 2026-12-23: 299 von 1.000 geändert).
 *     WHY unterste Stufe statt Zählungen addiert: addiert überdeckten 200.000 Wörterbuch-Wörter den eigenen Wortschatz, DE-Messung schlechter
 *     (21 schlechter, 12 besser von 6.065); so ändert sich bei gefülltem eigenem Wortschatz fast nichts.
 * Ohne eigene Wörter und ohne [base]: jedes Zeichen 1 ÷ A (flach), dieselbe Formel.
 * WHY flacher Anteil: Namen und Abkürzungen ("thx", "Xinner") folgen dem eigenen Wortschatz kaum; ohne ihn fiele eine einzige
 *     ungewohnte Stelle auf das Niveau eines nie gesehenen Zeichens im Trigramm (Nachbau: "thx" 4,5 × 10⁻¹⁰ statt 2,4 × 10⁻⁶).
 */
class LetterModel private constructor(
    internal val counts: LetterCounts, internal val prior: Double, internal val flatShare: Double, private val base: LetterModel?,
    private val rareLengths: Map<Int, Double>,
) {
    internal val total: Double = counts.unigrams.values.sum()

    /**
     * A = Anzahl verschiedener Zeichen (mindestens 30).  WHY mindestens 30: ein ungesehener Buchstabe soll nicht wahrscheinlicher sein
     *     als einer im Alphabet; 26 Buchstaben + Umlaute + ß + Wortende.
     */
    internal val alphabet: Int = maxOf(MIN_ALPHABET, counts.unigrams.size, base?.alphabet ?: 0)

    /**
     * P([word] | neues Wort) = P(Länge | neu) × P_Modell(Folge) ÷ P_Modell(Länge) ([lengthFactor]); ohne Längen-Tabelle P_Modell(Folge).
     * Fällt mit der Länge (je Zeichen im Mittel ≈ 0,1), wie die Wahrscheinlichkeit jeder bestimmten Folge.  WHY ohne weiteren Ausgleich der
     *     Länge: ein langes Getipptes hat auch viel seltener zufällig ein bekanntes Wort in Tippfehler-Nähe; beides zusammen ist Bayes.
     * Jedes Zeichen ≥ λ ÷ A (≈ 0,0017): bis ≈ 110 Zeichen kein Unterlauf; darüber wird das Ergebnis 0 (Getipptes wiegt als neue Folge nichts).
     */
    fun probability(word: String): Double = framed(word).let { chars -> product(chars) * lengthFactor(chars.length - FRAME) }

    /** P_Modell([word]) einschließlich Wortende: Produkt der Zeichen, Länge nur über das Wortende-Zeichen. */
    internal fun sequenceProbability(word: String): Double = product(framed(word))

    private fun product(chars: String): Double = (2 until chars.length).fold(1.0) { acc, i -> acc * conditional(chars[i - 2], chars[i - 1], chars[i]) }

    /** Diese Stufe und die darunter ([base]), oben zuerst ([LetterLengths]). */
    internal fun levels(): List<LetterModel> = listOf(this) + base?.levels().orEmpty()

    /** Letzte Index-Listen dieser Stufe.  WHY gemerkt: das Wörterbuch-Modell bleibt dasselbe, nur die eigenen Wörter wechseln ([IndexedLevel]). */
    private var indexedLevel: IndexedLevel? = null

    @Synchronized
    internal fun indexed(index: LetterIndex): IndexedLevel = indexedLevel?.takeIf { it.index == index } ?: IndexedLevel(this, index).also { indexedLevel = it }

    private val rareTotal: Double = rareLengths.values.sum()

    /** n je Längen-Klasse 0 … [LetterLengths.LONG] (letzte = alle ab LONG). */
    private val rareByBucket: DoubleArray = DoubleArray(LetterLengths.LONG + 1).also { a ->
        rareLengths.forEach { (length, count) ->
            require(length >= 0 && count >= 0.0) { "rare lengths must be >= 0, was $length -> $count" }
            a[minOf(length, LetterLengths.LONG)] += count
        }
    }

    /** P_Modell(Länge); nur mit Längen-Tabelle gebraucht.  WHY lazy: Vorwärtsrechnung erst bei der ersten Abfrage. */
    private val modelLengths: LetterLengths by lazy { LetterLengths.of(this) }

    /**
     * Vorwärtsrechnung für alle Längen jetzt statt bei der ersten Abfrage ([LetterModels.prepare]).
     * WHY: sonst zahlt sie die erste Tasten-Entscheidung nach jeder Änderung der eigenen Wörter (PC ≈ 2 bis 6 ms je Sprache).
     */
    internal fun prepareLengths() {
        if (rareTotal > 0.0) modelLengths.mass(LetterLengths.LONG)
    }

    /**
     * P(Länge | neu) ÷ P_Modell(Länge), Längen ab [LetterLengths.LONG] als eine Klasse.  P(Länge | neu) = (n(Länge) + K × P_Modell(Länge)) ÷ (N + K):
     *     n = seltenste Wörterbuch-Wörter dieser Länge ([LetterTable.rareLengths], Good-Turing: neue Wörter ähneln den am seltensten gesehenen),
     *     Vorwissen = Längen des Modells mit Gewicht K.  Ohne Tabelle (N = 0) genau 1.
     *     WHY dasselbe K wie die Buchstaben-Glättung statt eigener Einstellung: es zählt nur bei Längen ohne seltenes Wort (N = 20.890 EN,
     *     502.571 DE gegen K = 5); ein eigener Wert wäre eine weitere Einstellung ohne Beleg.
     * WHY: das Modell kennt die Länge nur über das Wortende nach 2 Zeichen und hält kurze Folgen für häufig (EN: 2 Zeichen 5 %); fast alle
     *     kurzen Wörter stehen aber schon im Wörterbuch, unter den seltensten sind sie fast nie (0 von 20.890).  Kurze Tippfehler ("se" statt
     *     "she") blieben dann als neues Wort stehen (EN-Messung 2026-12-23: Alltag 12, echte Sätze 51 schlechter).
     */
    private fun lengthFactor(length: Int): Double {
        if (rareTotal == 0.0) return 1.0 // WHY eigener Zweig: Formel ergäbe ebenso 1, spart aber die Vorwärtsrechnung (Sprache ohne Tabelle)
        val bucket: Int = minOf(length, LetterLengths.LONG)
        val model: Double = modelLengths.mass(bucket)
        return (rareByBucket[bucket] + prior * model) / (rareTotal + prior) / model
    }

    private fun conditional(a: Char, b: Char, c: Char): Double = (1.0 - flatShare) * smoothed(a, b, c) + flatShare / alphabet

    /** P(c | ab) ohne flachen Anteil; unterste Stufe aus [base], sonst (n(c) + 1) ÷ (n + A). */
    private fun smoothed(a: Char, b: Char, c: Char): Double {
        val p1: Double = base?.smoothed(a, b, c) ?: (((counts.unigrams[c] ?: 0.0) + 1.0) / (total + alphabet))
        val p2: Double = ((counts.bigrams["$b$c"] ?: 0.0) + prior * p1) / ((counts.contexts1[b] ?: 0.0) + prior)
        return ((counts.trigrams["$a$b$c"] ?: 0.0) + prior * p2) / ((counts.contexts2["$a$b"] ?: 0.0) + prior)
    }

    companion object {
        /** Wortanfang (zweimal vorangestellt).  WHY Steuerzeichen: kommt in keinem Wort vor. */
        const val START: Char = '\u0002'

        /** Wortende.  WHY als Zeichen: so ist P über alle Längen normiert, lange Folgen werden seltener, wie in echter Sprache. */
        const val END: Char = '\u0003'

        /**
         * Aus den eigenen Wörtern, jedes verschiedene Wort (klein) einmal gezählt.  [prior]: K (Gewicht der kürzeren Stufe).  [flatShare]: λ.
         * WHY je Wort einmal statt nach Punkten: gefragt ist, wie ein neues Wort aussieht; neue Wörter ähneln dem Wortschatz, nicht den
         *     häufig getippten Wörtern ("der" 5.000-mal getippt sagt nichts über ein neues Wort).  Nach Punkten gewichtet war das Modell
         *     überzeichnet (Faktor 1e-25 für "xyzzy" schon bei 4 eigenen Wörtern).
         */
        fun of(words: Collection<String>, prior: Double, flatShare: Double, base: LetterModel? = null, rareLengths: Map<Int, Double> = emptyMap()): LetterModel =
            of(LetterCounts().changed(added = LetterCounts.forms(words), removed = emptySet()), prior, flatShare, base, rareLengths)

        /** [rareLengths]: Länge → Anzahl seltenster Wörter ([LetterTable.rareLengths]); leer = Länge nur aus dem Modell. */
        fun of(counts: LetterCounts, prior: Double, flatShare: Double, base: LetterModel? = null, rareLengths: Map<Int, Double> = emptyMap()): LetterModel =
            LetterModel(counts, prior, flatShare, base, rareLengths)

        private const val MIN_ALPHABET: Int = 30

        /** Zeichen in [framed] außer dem Wort: 2 × Wortanfang + Wortende. */
        private const val FRAME: Int = 3

        /** Wort klein mit zweimal Wortanfang davor und Wortende danach. */
        fun framed(word: String): String = START.toString() + START + word.lowercase(Locale.ROOT) + END
    }
}

/** Wie oft jede Buchstabenfolge in verschiedenen Wörtern vorkommt (Zähler für [LetterModel]); unveränderlich. */
class LetterCounts private constructor(
    val trigrams: Map<String, Double>,
    val bigrams: Map<String, Double>,
    val unigrams: Map<Char, Double>,
    val contexts2: Map<String, Double>,
    val contexts1: Map<Char, Double>,
) {
    constructor() : this(emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap())

    /**
     * Neue Zähler mit [added] dazu und ohne [removed] (beide aus [forms]).  Genau wie neu gezählt: es sind ganze Zahlen, ein Zähler 0 verschwindet.
     * WHY Kopie: ein anderer Thread kann noch mit den alten Zählern rechnen.
     */
    fun changed(added: Set<String>, removed: Set<String>): LetterCounts {
        val trigrams: MutableMap<String, Double> = HashMap(this.trigrams)
        val bigrams: MutableMap<String, Double> = HashMap(this.bigrams)
        val unigrams: MutableMap<Char, Double> = HashMap(this.unigrams)
        val contexts2: MutableMap<String, Double> = HashMap(this.contexts2)
        val contexts1: MutableMap<Char, Double> = HashMap(this.contexts1)
        fun count(word: String, step: Double) {
            val chars: String = LetterModel.framed(word)
            // WHY Index-Schleife: je Stelle werden die 2 Zeichen davor gebraucht (Projektregel "Collections")
            for (i in 2 until chars.length) {
                val a: Char = chars[i - 2]
                val b: Char = chars[i - 1]
                val c: Char = chars[i]
                bump(trigrams, "$a$b$c", step)
                bump(contexts2, "$a$b", step)
                bump(bigrams, "$b$c", step)
                bump(contexts1, b, step)
                bump(unigrams, c, step)
            }
        }
        removed.forEach { count(it, -1.0) }
        added.forEach { count(it, 1.0) }
        return LetterCounts(trigrams, bigrams, unigrams, contexts2, contexts1)
    }

    private fun <K> bump(counts: MutableMap<K, Double>, key: K, step: Double) {
        val new: Double = (counts[key] ?: 0.0) + step
        if (new == 0.0) counts.remove(key) else counts[key] = new
    }

    companion object {
        /**
         * Zähler aus Dreiergruppen ([trigrams]: abc → Anzahl); alle anderen Zähler sind deren Summen (jede Stelle eines Worts zählt genau
         *     eine Dreiergruppe, [changed]).  WHY: die Wörterbuch-Tabelle ([LetterTable]) speichert nur die Dreiergruppen.
         */
        fun ofTrigrams(trigrams: Map<String, Double>): LetterCounts {
            require(trigrams.keys.all { it.length == 3 }) { "trigram keys must have 3 chars" }
            require(trigrams.values.all { it > 0.0 }) { "trigram counts must be > 0" }
            fun sum(key: (String) -> String): Map<String, Double> = trigrams.entries.groupingBy { key(it.key) }.fold(0.0) { acc, e -> acc + e.value }
            return LetterCounts(
                trigrams = trigrams,
                bigrams = sum { it.substring(1) },
                unigrams = sum { it.substring(2) }.mapKeys { it.key[0] },
                contexts2 = sum { it.substring(0, 2) },
                contexts1 = sum { it.substring(1, 2) }.mapKeys { it.key[0] },
            )
        }

        /** Verschiedene Wörter (klein), wie sie gezählt werden. */
        fun forms(words: Collection<String>): Set<String> = words.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }.apply { remove("") }
    }
}

/**
 * P(Buchstabenfolge | neues Wort) je Sprache: [own] = nur eigene Wörter, [byLanguage] = eigene Wörter auf dem Wörterbuch der Sprache.
 * WHY je Sprache gemischt statt ein Modell aus allen Wörterbüchern: ein Wort gehört zu einer Sprache; "th" ist im Englischen häufig, im
 *     Deutschen selten, gemischte Zähler machten beides mittelmäßig.
 */
class LetterModels(private val own: LetterModel, private val byLanguage: Map<String, LetterModel>) {
    /** Vorwärtsrechnungen aller Sprachen vorab ([LetterModel.prepareLengths]); für den Bau im Hintergrund ([LetterModelCache]). */
    fun prepare() {
        byLanguage.values.forEach { it.prepareLengths() }
    }

    /**
     * Σ_Sprache P(Sprache | Satz) × [weight] × P_Sprache([word]) über [shares] (Summe 1, [LanguageShares]); Sprache ohne Tabelle: nur eigene Wörter.
     * [weight]: P(neue Folge) je Sprache, null = ohne Satzsprache ([FrequencyModel]).
     * Ohne Satzsprache ([shares] leer): nur eigene Wörter.  WHY: ohne Sprache gibt es kein passendes Wörterbuch; gleich verteilt wäre eine
     *     Annahme ohne Beleg.
     */
    fun probability(word: String, shares: Map<String, Double>, weight: (language: String?) -> Double): Double =
        if (shares.isEmpty()) weight(null) * own.probability(word) else shares.entries.sumOf { (language, share) -> share * weight(language) * (byLanguage[language] ?: own).probability(word) }
}

/**
 * Buchstaben-Modell, erneuert nur, wenn ein eigenes Wort dazukam oder wegfiel ([WordStore.vocabularyVersion]), K / λ oder die Tabellen sich änderten.
 * WHY nur der Unterschied gezählt: alle eigenen Wörter neu zu zählen lief nach jedem neuen Wort und kostete mehr als der Rest der
 *     Entscheidung (PC: 24 ms bei 7.000 Wörtern); die Korrektur kam dann zu spät (Gerät 2026-12-21, "eien" 223 ms).
 * Verblassen zwischen zwei Änderungen bleibt unberücksichtigt (Gewichte vom Bauzeitpunkt).
 */
class LetterModelCache(background: Executor) {
    /** WHY [tables] im Schlüssel: Tabellen nur geladener Sprachen ([MBoardCore]); ein neu geladenes Wörterbuch ändert sie. */
    private data class Key(val prior: Double, val flatShare: Double, val tables: Map<String, LetterTable>)
    private class Built(val forms: Set<String>, val counts: LetterCounts, val models: LetterModels)

    private val built: BackgroundBuild<Key, Built> = BackgroundBuild(background)

    /** WHY Wörterbuch-Modelle gemerkt: sie hängen nur von Tabelle und K ab, nicht von den eigenen Wörtern.  Nur in Bauten benutzt (nacheinander). */
    private val bases: MutableMap<Pair<LetterTable, Double>, LetterModel> = HashMap()

    /**
     * Modell zum Bestand [version]; nach einer Änderung am Bestand bis zum Ende des Neubaus im Hintergrund das vorige ([BackgroundBuild]).
     * [words]: Wörter des Bestands, unveränderlich (läuft womöglich später im Hintergrund).
     */
    fun of(version: Long, prior: Double, flatShare: Double, tables: Map<String, LetterTable>, words: () -> Collection<String>): LetterModels =
        built.get(Key(prior, flatShare, tables), version) { old -> build(old, prior, flatShare, tables, words()) }.models

    private fun build(old: Built?, prior: Double, flatShare: Double, tables: Map<String, LetterTable>, words: Collection<String>): Built {
        val forms: Set<String> = LetterCounts.forms(words)
        val before: Set<String> = old?.forms.orEmpty()
        val counts: LetterCounts = (old?.counts ?: LetterCounts())
            .changed(added = forms.filterTo(HashSet()) { it !in before }, removed = before.filterTo(HashSet()) { it !in forms })
        val byLanguage: Map<String, LetterModel> = tables.mapValues { (_, table) ->
            val base: LetterModel = bases.getOrPut(table to prior) { LetterModel.of(table.counts, prior, flatShare) }
            LetterModel.of(counts, prior, flatShare, base, table.rareLengths)
        }
        // WHY vorab: die Vorwärtsrechnung der Längen kostete sonst die erste Entscheidung mit dem neuen Modell (PC ≈ 70 ms bei 4 Sprachen)
        val models = LetterModels(LetterModel.of(counts, prior, flatShare), byLanguage).also { it.prepare() }
        return Built(forms, counts, models)
    }

    companion object {
        /** Wörter, aus denen das Modell lernt: alle mit Punkten. */
        fun vocabulary(entries: List<WordEntry>): List<String> = entries.filter { it.score > 0.0 }.map { it.word }
    }
}
