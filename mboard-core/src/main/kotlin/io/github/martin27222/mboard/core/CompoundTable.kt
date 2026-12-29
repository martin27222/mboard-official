// WHAT: Kompositum-Tabelle einer Sprache: wie oft eine Form vorn bzw. hinten in zusammengesetzten Wörterbuch-Einträgen steht.
// WHY: eigene Datei: Format und Glättung gehören zum Bau-Werkzeug (tools/dict/compound_table.py, Branch dict-de), nicht zum Wiegen.
package io.github.martin27222.mboard.core

/**
 * P(vorn = Form) = (n(Form) + δ) ÷ (N + T), hinten genauso je Zelle (Form, Naht echt | nur Beugung); [partsShare]: P(Kompositum aus n Teilen | unbekanntes Wort der Sprache),
 *     gezählt an den unbekannten Wörtern im Prüftext des Wörterbuch-Baus, je Einstellung „bis m Teile“ (Format 6; [CompoundModel] rechnet ν × Anteil).
 * WHY je Einstellung: bei „bis 2“ zählt ein Wort mit Zerlegung in 2 und in 3 Teile ganz als 2-teilig, bei „bis 3“ anteilig.
 * Glättung nach Witten-Bell: T = Zahl gezählter Zellen (Sorten), δ = T ÷ mögliche Zellen; die Summe über alle Zellen ist 1.
 * WHY: jede Sorte war einmal neu, T von N + T Ziehungen brachten also Neues; so viel (DE 12 %, HU 18 %, EN 24 %) bekommt das Ungezählte.
 *     Verworfen: (n + 1) ÷ (N + Formen), gab ungezählten Formen 71 % (DE), gezählte Teile wogen rund 3-mal zu wenig („ziehfeature“).
 * Formen in [Compounds.tableForm]-Schreibweise, je Stelle sortiert (Binärsuche).  WHY Felder statt HashMap: DE hat 140.000 Formen;
 *     als HashMap mit Double-Objekten etwa doppelter Speicher (**Schätzung, nicht gemessen**).
 */
class CompoundTable private constructor(
    val language: String,
    /** Teil mindestens so lang (DE 3; HU kurze Teile "fa|ház", "ki|megy"). */
    val minPart: Int,
    /** Einstellung „bis m Teile“ (2, 3) → Teilzahl → Anteil. */
    private val shares: Map<Int, Map<Int, Double>>,
    private val front: Counts,
    private val back: Counts,
    /** Anteil der großgeschriebenen Komposita, geglättet (0 < P < 1). */
    private val upperShare: Double,
    private val keyed: KeyedInflections,
) {
    /** P(Kompositum aus [parts] Teilen | unbekanntes Wort) bei Einstellung „bis [maxParts] Teile“; 0 bei [parts] über [maxParts]. */
    fun partsShare(maxParts: Int, parts: Int): Double = sharesOf(maxParts)[parts] ?: 0.0

    /** P(Kompositum aus 2 bis [maxParts] Teilen | unbekanntes Wort); 0 bei [maxParts] < 2.  Rest = P(neue Folge | unbekanntes Wort) ([LetterModels]). */
    fun compoundShare(maxParts: Int): Double = sharesOf(maxParts).values.sum()

    private fun sharesOf(maxParts: Int): Map<Int, Double> = when {
        maxParts < 2 -> emptyMap()
        else -> shares[maxParts] ?: error("compound table: no parts share for up to $maxParts parts")
    }

    fun front(form: String): Double = front(form, neutral)

    /** P(vorn = [form]) mit eigenem Wortschatz ([OwnParts]). */
    fun front(form: String, own: OwnParts): Double = front.probability(form, inflected = null) * own.factor(form) / own.frontNorm

    /** Ohne eigenen Wortschatz (alle Faktoren 1). */
    val neutral: OwnParts by lazy { ownParts(emptyMap()) }

    /**
     * Anpassung an den eigenen Wortschatz: Zelle × Faktor der Form ÷ Z je Stelle, Z = Σ P(Zelle) × Faktor = 1 + Σ_eigene P(Zelle) × (Faktor − 1).
     * [factors]: Form → Faktor, nur Formen mit Faktor ≠ 1 ([FrequencyModel]).  WHY so: Z braucht nur die eigenen Formen, nicht alle 1,2 Mio.
     * P(Beugung) ohne Schlüssel = Summe der angepassten Beugungs-Spalte; darauf baut die Schlüssel-Kette ([back]), die Summe je Schlüssel bleibt 1.
     */
    fun ownParts(factors: Map<String, Double>): OwnParts = ownParts(factors, ::cells)

    /** Wie [ownParts]; [cellsOf] liefert [cells] je Form, auch gemerkt ([OwnPartsCache]).  WHY: drei Suchen je eigene Form kosten bei jedem neuen Wort sonst ≈ 20 ms. */
    fun ownParts(factors: Map<String, Double>, cellsOf: (String) -> PartCells): OwnParts {
        require(factors.values.all { it > 0.0 && it.isFinite() }) { "compound table: own part factors must be > 0" }
        val cells: List<Pair<PartCells, Double>> = factors.map { (form, f) -> cellsOf(form) to f - 1.0 }
        val inflected: Double = cells.sumOf { (c, raise) -> c.backInflected * raise }
        val backNorm: Double = 1.0 + inflected + cells.sumOf { (c, raise) -> c.backReal * raise }
        return OwnParts(factors, 1.0 + cells.sumOf { (c, raise) -> c.front * raise }, backNorm, (back.inflectedShare() + inflected) / backNorm)
    }

    /** P(Zelle) von [form] an allen drei Stellen, ohne eigenen Wortschatz. */
    fun cells(form: String): PartCells = PartCells(front.probability(form, null), back.probability(form, false), back.probability(form, true))

    /** Anteil des Ungezählten (Σ δ) an der größeren der beiden Stellen; Prüfwert der Tabelle. */
    fun unseenShare(): Double = maxOf(front.unseenShare, back.unseenShare)

    /**
     * P(hinten = [form]).  [inflected]: die Naht vor dem letzten Teil entsteht nur durch Beugung ("laufen|dem" = "laufend" + "em", [CompoundModel]).
     * WHY getrennt: "dem" steht 8.951-mal hinten, davon nur 18-mal als echter Teil; zusammen gezählt blieb "aufdem" als neues Kompositum stehen.
     * Bei [inflected] bedingt auf die Schlüssel des vorderen Teils ([keys], gröbster zuerst, [EndingTable.stemKeys]):
     *     P(hinten | Schlüssel) = (n(Schlüssel, Form) + K × P(hinten | gröber)) ÷ (N(Schlüssel) + K), unterste Stufe [back] ohne Schlüssel.
     * WHY: Endungen folgen der Vokalharmonie; ohne Schlüssel zählte „ről“ nach „otthon“ wie nach „kert“, „otthonről“ blieb statt „otthonról“
     *     (README_MBOARD_MODELL_OFFEN_MESSUNG.md „Ungarisch“ (a)).  WHY Rückfall statt fester Grenze: seltene Schlüssel („vízcsepp|ről“) haben kaum Belege.
     * Echte Naht: P(hinten, echt | Schlüssel) = P(hinten, echt) × (1 − P(Beugung | Schlüssel)) ÷ (1 − P(Beugung)), P(Beugung | Schlüssel) mit
     *     demselben Rückfall.  WHY: echte hintere Teile folgen keiner Harmonie („fa|ház“), P(hinten | echt) hängt nicht am Schlüssel; nur so ist die
     *     Summe über beide Spalten je Schlüssel 1 (Gegenprüfung Formeln 2026-12-23, B7).
     */
    fun back(form: String, inflected: Boolean, keys: List<String>): Double = back(form, inflected, keys, neutral)

    /** P(hinten = [form]) mit eigenem Wortschatz ([OwnParts]) auf der untersten Stufe, vor der Schlüssel-Kette. */
    fun back(form: String, inflected: Boolean, keys: List<String>, own: OwnParts): Double {
        val base: Double = back.probability(form, inflected) * own.factor(form) / own.backNorm
        return if (inflected) keys.fold(base) { lower, key -> keyed.probability(key, form, lower) } else base * keyed.realFactor(keys, own.inflectedShare)
    }

    /**
     * P(Kompositum groß geschrieben | erster Teil [front], letzter Teil [back]), Teile unabhängig (naiver Bayes):
     *     Chance = Chance(vorn) × Chance(hinten) ÷ Chance(alle), Chance = P ÷ (1 − P).
     * [backPrior]: Erwartung für den letzten Teil ohne Zählung (0 < P < 1); null = unbekannt, dann gilt der Anteil aller Komposita.
     * WHY gezählt statt "letzter Teil ist ein Nomen": "…tisches" ist meist ein Adjektiv ("asthmatisches"), obwohl "Tisches" allein immer groß
     *     steht.  WHY auch vorn: "…schauen" ist mal Nomen ("Moden|schauen"), mal Verb; "weiter|…" ist fast immer ein Verb.
     */
    fun upperShare(front: String, back: String, backPrior: Double?): Double {
        val byFront: Double = this.front.upperShare(front, upperShare)
        val byBack: Double = this.back.upperShare(back, backPrior ?: upperShare)
        val odds: Double = byFront / (1.0 - byFront) * byBack / (1.0 - byBack) * (1.0 - upperShare) / upperShare
        return odds / (1.0 + odds)
    }

    /**
     * [form] hat hinten eine eigene Zählung (gezählter Teil oder Beugung nach einem Schlüssel); sonst gilt für [back] der Wert jeder ungezählten Form.
     * WHY: Schranke des hinteren Teils ([CompoundModel]) rechnet ungezählte Formen einmal statt je Form.
     */
    fun backCounts(form: String): Boolean = back.contains(form) || keyed.counts(form)

    /** Formen, die vorn bzw. hinten gezählt wurden. */
    val frontForms: FormIndex get() = front
    val backForms: FormIndex get() = back

    /**
     * [upper]: davon in großgeschriebenen Einträgen, [inflected]: davon nur durch Beugung; Reihenfolge wie [counts].
     * [total]: N; [possible]: mögliche Formen; [bySeam]: je Form zwei Zellen (Naht echt | nur Beugung) statt einer.
     */
    private class Counts(
        private val forms: Array<String>, private val counts: DoubleArray, private val upper: DoubleArray, private val inflected: DoubleArray,
        total: Double, private val possible: Int, private val bySeam: Boolean,
    ) : FormIndex {
        private val cells: Int = if (bySeam) 2 * possible else possible

        /** T: Zellen mit Zählung. */
        private val seen: Int = if (bySeam) counts.indices.sumOf { i -> listOf(counts[i] - inflected[i], inflected[i]).count { it > 0.0 } } else counts.count { it > 0.0 }

        private val norm: Double = total + seen

        /**
         * δ: Zusatz je Zelle.  WHY [total] − Σ Zählungen dazu: der Bau lässt Formen unter 1 Zählung weg; ihre Masse gehört zum Ungezählten, sonst
         *     wäre die Summe unter 1.
         */
        private val extra: Double = (seen + total - counts.sum()) / cells

        init {
            require(total > 0.0 && possible > 0) { "compound table: total $total, possible forms $possible" }
            require(seen in 1..cells) { "compound table: $seen counted cells of $cells" }
            // WHY 0,1 %: Summe und Zählungen stehen gerundet in der Datei
            require(counts.sum() <= total * 1.001) { "compound table: counts ${counts.sum()} above total $total" }
            // WHY eigens: die Rundungs-Toleranz oben ließe bei wenigen gezählten Zellen δ ≤ 0 zu → ungezählte Formen mit P ≤ 0
            require(extra > 0.0) { "compound table: smoothing $extra not positive" }
        }

        val unseenShare: Double get() = extra * cells / norm

        override fun contains(form: String): Boolean = forms.binarySearch(form) >= 0

        override fun hasPrefix(prefix: String): Boolean = forms.hasPrefix(prefix)

        /** P(Zelle); [inflected]: Naht nur durch Beugung (true) oder echt (false), null = Stelle ohne Unterscheidung (vorn). */
        fun probability(form: String, inflected: Boolean?): Double {
            require((inflected != null) == bySeam) { "compound table: seam $inflected for bySeam $bySeam" }
            val index: Int = forms.binarySearch(form)
            val n: Double = when {
                index < 0 -> 0.0
                inflected == null -> counts[index]
                inflected -> this.inflected[index]
                else -> counts[index] - this.inflected[index]
            }
            return (n + extra) / norm
        }

        /** P(Naht nur durch Beugung) ohne Schlüssel: Summe der Beugungs-Spalte von [probability] über alle Formen. */
        fun inflectedShare(): Double = (inflected.sum() + extra * possible) / norm

        /** (davon groß + [prior]) ÷ (n(Form) + 1). */
        fun upperShare(form: String, prior: Double): Double {
            val index: Int = forms.binarySearch(form)
            return if (index >= 0) (upper[index] + prior) / (counts[index] + 1.0) else prior
        }
    }

    /**
     * Beugungs-Zählungen hinten je Schlüssel des vorderen Teils ([back] mit Schlüsseln); [prior] = K; [totals] je Schlüssel (alle, davon Beugung);
     * [baseShare] = P(Beugung) ohne Schlüssel, ohne eigenen Wortschatz (Prüfwert).
     */
    private class KeyedInflections(
        private val prior: Double, private val totals: Map<String, Pair<Double, Double>>, private val counts: Map<String, Double>, private val baseShare: Double,
    ) {
        init {
            require(prior > 0.0 && baseShare > 0.0 && baseShare < 1.0) { "compound table: key_prior $prior, inflected share $baseShare" }
        }

        private val forms: Set<String> = counts.keys.map { it.substringAfter(SEPARATOR) }.toHashSet()

        /** [form] hat nach irgendeinem Schlüssel eine Zählung. */
        fun counts(form: String): Boolean = form in forms

        fun probability(key: String, form: String, lower: Double): Double =
            ((counts[key + SEPARATOR + form] ?: 0.0) + prior * lower) / ((totals[key]?.first ?: 0.0) + prior)

        /** (1 − P(Beugung | [keys])) ÷ (1 − [base]), P(Beugung | Schlüssel) = (N_Beugung + K × P(gröber)) ÷ (N + K); [base] = P(Beugung) ohne Schlüssel. */
        fun realFactor(keys: List<String>, base: Double): Double {
            val share: Double = keys.fold(base) { lower, key ->
                val (all: Double, inflected: Double) = totals[key] ?: (0.0 to 0.0)
                (inflected + prior * lower) / (all + prior)
            }
            return (1.0 - share) / (1.0 - base)
        }
    }

    /** Eine Zeile "front|back" der Datei. */
    private class FormCount(val form: String, val count: Double, val upper: Double, val inflected: Double)

    companion object {
        const val FORMAT: String = "mboard-compound-table 6"
        private const val SEPARATOR: Char = '\t'
        /** Höchste Einstellung „bis m Teile“ ([ProbabilityConfig.compoundMaxParts]). */
        private const val MAX_PARTS: Int = 3

        /** Zellen am Zeilenanfang, die die Zeile benennen (Art und Schlüssel, ohne Werte); Prüfung auf doppelte Zeilen. */
        private fun keyCells(kind: String): Int = when (kind) {
            "parts", "key_inflected" -> 3
            "front", "back", "key_total" -> 2
            else -> 1
        }

        /**
         * Liest das Format von `compound_table.py`: Kopf "# FORMAT <sprache> <Teil min>", Zeilen "parts bis-m n Anteil", "front_total N Formen",
         * "back_total N Formen davon-Beugung", "upper_total davon-groß", "front Form Anzahl davon-groß", "back Form Anzahl davon-groß davon-Beugung", "key_prior K", "key_total Schlüssel N davon-Beugung",
         * "key_inflected Schlüssel Form Anzahl-Beugung".  Fehlerhafte Datei: Ausnahme (WHY fail fast: falsche Tabelle wiegt still falsch).
         */
        fun parse(lines: Sequence<String>): CompoundTable {
            val iterator: Iterator<String> = lines.iterator()
            val header: String = if (iterator.hasNext()) iterator.next() else error("compound table: empty")
            require(header.startsWith("# $FORMAT ")) { "compound table: unknown header '$header'" }
            val head: List<String> = header.removePrefix("# $FORMAT ").trim().split(' ')
            require(head.size == 2) { "compound table: bad header '$header'" }
            val minPart: Int = head[1].toInt()
            require(minPart >= 1) { "compound table: bad header '$header'" }
            val shares: MutableMap<Int, MutableMap<Int, Double>> = HashMap()
            val seen: MutableSet<String> = HashSet()
            var upperTotal: Double? = null
            val totals: MutableMap<String, Pair<Double, Int>> = HashMap()
            val forms: Map<String, MutableList<FormCount>> = mapOf("front" to ArrayList(), "back" to ArrayList())
            var keyPrior: Double? = null
            val keyTotals: MutableMap<String, Pair<Double, Double>> = HashMap()
            val keyCounts: MutableMap<String, Double> = HashMap()
            iterator.asSequence().filter { it.isNotBlank() }.forEach { line ->
                val cells: List<String> = line.split('\t')
                val expected: Int = when (cells[0]) { "back" -> 5; "parts", "front", "key_inflected", "key_total", "back_total" -> 4; "upper_total", "key_prior" -> 2; else -> 3 }
                require(cells.size == expected) { "compound table: bad line '$line'" }
                // WHY: eine doppelte Zeile überschriebe still die erste (Gegenprüfung 2026-12-24, Befund 5)
                require(seen.add(cells.take(keyCells(cells[0])).joinToString("\t"))) { "compound table: duplicate line '$line'" }
                when (val kind: String = cells[0]) {
                    "parts" -> {
                        val maxParts: Int = cells[1].toInt()
                        val parts: Int = cells[2].toInt()
                        val share: Double = cells[3].toDouble()
                        require(maxParts in 2..MAX_PARTS && parts in 2..maxParts && share > 0.0 && share < 1.0) { "compound table: bad line '$line'" }
                        shares.getOrPut(maxParts) { HashMap() }[parts] = share
                    }
                    // WHY 4. Zelle von back_total (davon Beugung) ungenutzt: der Anteil ist die Summe der Beugungs-Spalte ([Counts.inflectedShare])
                    "front_total", "back_total" -> totals[kind.removeSuffix("_total")] = cells[1].toDouble() to cells[2].toInt()
                    "upper_total" -> upperTotal = cells[1].toDouble()
                    "key_prior" -> keyPrior = cells[1].toDouble()
                    "key_total" -> {
                        val all: Double = cells[2].toDouble()
                        val inflected: Double = cells[3].toDouble()
                        require(inflected in 0.0..all) { "compound table: bad line '$line'" }  // WHY: sonst wird realFactor negativ
                        keyTotals[cells[1]] = all to inflected
                    }
                    "key_inflected" -> keyCounts[cells[1] + SEPARATOR + cells[2]] = cells[3].toDouble()
                    "front" -> forms.getValue(kind).add(FormCount(cells[1], cells[2].toDouble(), cells[3].toDouble(), inflected = 0.0))
                    "back" -> forms.getValue(kind).add(FormCount(cells[1], cells[2].toDouble(), cells[3].toDouble(), cells[4].toDouble()))
                    else -> error("compound table: unknown kind '$kind'")
                }
            }
            fun counts(kind: String): Counts {
                val (total: Double, possible: Int) = totals[kind] ?: error("compound table: ${kind}_total missing")
                // WHY sortieren: Binärsuche braucht die Ordnung von String.compareTo, die Datei ist nach Python-Ordnung sortiert
                val sorted: List<FormCount> = forms.getValue(kind).sortedBy { it.form }
                require(sorted.all { it.upper in 0.0..it.count && it.inflected in 0.0..it.count }) { "compound table: $kind part count above count" }
                return Counts(
                    sorted.map { it.form }.toTypedArray(), sorted.map { it.count }.toDoubleArray(), sorted.map { it.upper }.toDoubleArray(),
                    sorted.map { it.inflected }.toDoubleArray(), total, possible, bySeam = kind == "back",
                )
            }
            val total: Double = (totals["back"] ?: error("compound table: back_total missing")).first
            val upper: Double = upperTotal ?: error("compound table: upper_total missing")
            require(upper in 0.0..total) { "compound table: upper_total $upper of $total" }
            val back: Counts = counts("back")
            val inflectedShare: Double = back.inflectedShare()
            require((2..MAX_PARTS).all { it in shares }) { "compound table: parts share missing, has ${shares.keys}" }
            require(shares.values.all { it.values.sum() < 1.0 }) { "compound table: parts share sum not below 1: $shares" }  // WHY: Rest = neue Folge
            // WHY: ohne Summe wäre P = (n + K × P(gröber)) ÷ K, also über 1 möglich (Gegenprüfung 2026-12-24, Befund 5)
            require(keyCounts.keys.all { it.substringBefore(SEPARATOR) in keyTotals }) { "compound table: key_inflected without key_total" }
            val keyed = KeyedInflections(keyPrior ?: error("compound table: key_prior missing"), keyTotals, keyCounts, inflectedShare)
            return CompoundTable(head[0], minPart, shares, counts("front"), back, (upper + 1.0) / (total + 2.0), keyed)
        }
    }
}
