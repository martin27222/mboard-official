// WHAT: P_Modell(Länge): wie viel Wahrscheinlichkeit das Buchstaben-Modell ([LetterModel]) allen Folgen einer Länge gibt, per Vorwärtsrechnung.
// WHY: nötig, um die Länge eines neuen Worts getrennt zu schätzen (P(Folge | Länge) = P_Modell(Folge) ÷ P_Modell(Länge)); eigene Datei, weil
//     die Rechnung über alle Zustände (2 Zeichen davor) ein eigenes Verfahren ist, das Modell selbst rechnet nur einzelne Folgen.
package io.github.martin27222.mboard.core

/**
 * Vorwärtsrechnung über Zustände (a, b) = die 2 Zeichen davor: Masse je Zustand, je Schritt ein Zeichen weiter, Wortende beendet.
 * Zeichen: alle, die eine Stufe des Modells kennt, und die übrigen ([LetterModel.alphabet] minus bekannte) als eine Klasse mit ihrer Anzahl
 *     (sie verhalten sich alle gleich: keine Zähler).  Ergebnis = Σ [LetterModel.sequenceProbability] über alle Folgen dieser Zeichen
 *     je Länge, ohne sie aufzuzählen.
 * WHY dünn statt voller Übergangs-Tabelle (Zustände × Zeichen ≈ 60³): je Stufe nur ihre gezählten Dreier- und Zweiergruppen einzeln,
 *     der Rest der Glättung ist je Zustand ein gemeinsamer Faktor; so je Schritt ≈ (Anzahl Dreiergruppen + 60²) statt 60³ Rechnungen.
 */
internal class LetterLengths private constructor(private val top: LetterModel) {
    private val index = LetterIndex(
        chars = top.levels().flatMap { it.counts.unigrams.keys }.filter { it != LetterModel.END }.distinct().sorted().joinToString(""),
        alphabet = top.alphabet,
    )
    private val n: Int = index.n
    private val width: Int = index.width
    private val levels: List<IndexedLevel> = top.levels().map { it.indexed(index) }

    /**
     * Σ_a [mass](a, b) × geglättet(a, b, c) je (b, c) ab Stufe [level], wie `LetterModel.smoothed`:
     * (n(abc) + K × p2) ÷ (n(ab) + K), p2 = (n(bc) + K × p1) ÷ (n(b) + K), p1 = nächste Stufe bzw. Einzelzeichen.
     */
    private fun push(mass: DoubleArray, level: Int): DoubleArray {
        val l: IndexedLevel = levels[level]
        val k: Double = l.prior
        val scaled = DoubleArray(n * n) { mass[it] / k }
        l.ctx2.indices.forEach { i -> scaled[l.ctx2[i]] = mass[l.ctx2[i]] / (l.ctx2Count[i] + k) }
        val out = DoubleArray(n * width)
        l.triFrom.indices.forEach { i -> out[l.triTo[i]] += scaled[l.triFrom[i]] * l.triCount[i] }
        val byB = DoubleArray(n) { b -> (0 until n).sumOf { a -> scaled[a * n + b] } }
        val beta = DoubleArray(n) { b -> 1.0 / (l.ctx1[b] + k) }
        l.biFrom.indices.forEach { i -> out[l.biTo[i]] += k * byB[l.biFrom[i]] * beta[l.biFrom[i]] * l.biCount[i] }
        val lower = DoubleArray(n * n) { scaled[it] * k * k * beta[it % n] }
        if (level + 1 < levels.size) {
            push(lower, level + 1).forEachIndexed { i, v -> out[i] += v }
        } else {
            (0 until n).forEach { b ->
                val sum: Double = (0 until n).sumOf { a -> lower[a * n + b] }
                (0 until width).forEach { column -> out[b * width + column] += sum * l.unigram[column] }
            }
        }
        return out
    }

    private val flat: Double = top.flatShare / top.alphabet

    /** Masse je Zustand nach [steps] Zeichen; [found] = P_Modell(Länge) für Länge < [steps].  WHY schrittweise: meist reichen kurze Längen. */
    private var alive: DoubleArray = DoubleArray(n * n).also { it[0] = 1.0 }
    private var steps: Int = 0
    private val found = DoubleArray(LONG)

    /**
     * P_Modell(Länge [length]), ab [LONG] P_Modell(Länge ≥ LONG).  Rechnet nur so viele Schritte wie nötig und merkt sie.
     * WHY gemerkt und synchronisiert: das Modell ist unveränderlich und wird von mehreren Threads gelesen; jeder Schritt hängt vom vorigen ab.
     */
    @Synchronized
    fun mass(length: Int): Double {
        require(length >= 0) { "length must be >= 0, was $length" }
        val bucket: Int = minOf(length, LONG)
        while (steps <= bucket && steps < LONG) step()
        return if (bucket < LONG) found[bucket] else alive.sum()
    }

    /** Ein Zeichen weiter: was auf Wortende geht, ist P_Modell(Länge = [steps]), der Rest lebt weiter. */
    private fun step() {
        val pushed: DoubleArray = push(alive, 0)
        val next = DoubleArray(n * n)
        (0 until n).forEach { b ->
            val from: Double = (0 until n).sumOf { a -> alive[a * n + b] }
            (1 until width).forEach { column ->
                val p: Double = (1.0 - top.flatShare) * pushed[b * width + column] + flat * from
                when (column) {
                    index.end -> found[steps] += p
                    index.other -> next[b * n + column] = index.others * p
                    else -> next[b * n + column] = p
                }
            }
        }
        alive = next
        steps++
    }

    companion object {
        /**
         * Längen ab hier zusammen (eine Klasse).  WHY 30: seltene Wörter darüber fast nie (EN 0 von 20.890, DE 1.167 von 502.571 = 0,23 %); innerhalb der Klasse
         *     verteilt das Modell selbst; mehr Schritte kosten je Schritt die ganze Rechnung.
         */
        const val LONG: Int = 30

        fun of(top: LetterModel): LetterLengths = LetterLengths(top)
    }
}

/**
 * Zeichen-Index der Vorwärtsrechnung: 0 = Wortanfang, 1 … = [chars] (sortiert, ohne Wortende), danach die übrigen als eine Klasse
 *     ([others] = [alphabet] − Wortende − [chars], nur wenn > 0), Ziel-Spalte [end] = Wortende.
 * WHY gleich ⇔ gleiche Zeichen: so nutzt ein Wörterbuch-Modell seine Index-Listen ([IndexedLevel]) wieder, solange die eigenen Wörter
 *     keine neuen Zeichen bringen.
 */
internal class LetterIndex(val chars: String, alphabet: Int) {
    val others: Int = alphabet - 1 - chars.length
    val n: Int = chars.length + 1 + (if (this.others > 0) 1 else 0)
    val end: Int = n
    val width: Int = n + 1
    val other: Int = if (this.others > 0) n - 1 else -1

    /** WHY Suche im sortierten Text statt Map<Char, Int>: die Map verpackt jedes Zeichen. */
    fun slot(c: Char): Int = when (c) {
        LetterModel.START -> 0
        LetterModel.END -> end
        else -> chars.binarySearchChar(c).let { i -> if (i >= 0) i + 1 else other.also { check(it >= 0) { "letters: char outside the alphabet" } } }
    }

    fun state(a: Char, b: Char): Int = slot(a) * n + slot(b)
    fun target(b: Char, c: Char): Int = slot(b) * width + slot(c)
    fun charAt(column: Int): Char = if (column == end) LetterModel.END else chars[column - 1]

    override fun equals(other: Any?): Boolean = other is LetterIndex && other.chars == chars && other.others == others
    override fun hashCode(): Int = chars.hashCode() * 31 + others

    private fun String.binarySearchChar(c: Char): Int {
        var low = 0
        var high = length - 1
        // WHY eigene Schleife: String hat kein binarySearch; toCharArray je Aufruf kostete eine Kopie
        while (low <= high) {
            val mid: Int = (low + high) ushr 1
            when {
                this[mid] < c -> low = mid + 1
                this[mid] > c -> high = mid - 1
                else -> return mid
            }
        }
        return -1
    }
}

/**
 * Eine Stufe des Modells mit Zählern als Index-Listen für [LetterLengths].
 * WHY vorab: Zeichen-Index je Schritt nachzuschlagen kostete je Schritt alle Zähler erneut; Bau einer DE-Wörterbuch-Stufe ≈ 2,5 ms (PC),
 *     daher merkt sich jedes Modell seine ([LetterModel.indexed]).
 */
internal class IndexedLevel(model: LetterModel, val index: LetterIndex) {
    val prior: Double = model.prior
    private val c: LetterCounts = model.counts
    val triFrom = IntArray(c.trigrams.size)
    val triTo = IntArray(c.trigrams.size)
    val triCount = DoubleArray(c.trigrams.size)
    val ctx2 = IntArray(c.contexts2.size)
    val ctx2Count = DoubleArray(c.contexts2.size)
    val biFrom = IntArray(c.bigrams.size)
    val biTo = IntArray(c.bigrams.size)
    val biCount = DoubleArray(c.bigrams.size)
    val ctx1 = DoubleArray(index.n)

    init {
        c.trigrams.entries.forEachIndexed { i, (key, count) ->
            triFrom[i] = index.state(key[0], key[1]); triTo[i] = index.target(key[1], key[2]); triCount[i] = count
        }
        c.contexts2.entries.forEachIndexed { i, (key, count) -> ctx2[i] = index.state(key[0], key[1]); ctx2Count[i] = count }
        c.bigrams.entries.forEachIndexed { i, (key, count) -> biFrom[i] = index.slot(key[0]); biTo[i] = index.target(key[0], key[1]); biCount[i] = count }
        c.contexts1.forEach { (ch, count) -> ctx1[index.slot(ch)] = count }
    }

    /** Unterste Stufe ohne Wörterbuch: P(c) = (n(c) + 1) ÷ (n + A) je Ziel-Spalte (Wortanfang nie Ziel). */
    val unigram: DoubleArray = DoubleArray(index.width) { column ->
        when (column) {
            0 -> 0.0
            index.other -> 1.0 / (model.total + model.alphabet)
            else -> ((c.unigrams[index.charAt(column)] ?: 0.0) + 1.0) / (model.total + model.alphabet)
        }
    }
}
