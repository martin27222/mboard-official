// WHAT: Kompositum: Zerlegung eines Worts in Teile und Gewicht der besten Zerlegung nach der Kompositum-Tabelle (README_MBOARD_MODELL_KOMPOSITUM.md).
// WHY: ein Modul: Zerlegen und Wiegen gehören zusammen; FrequencyModel fragt nur "Gewicht als Kompositum?" (Gegenprüfung PR 40, Befund 6).
package io.github.martin27222.mboard.core

import java.util.Locale

object Compounds {
    /** Alle Zerlegungen von [word] in 1 bis [maxParts] Teile mit je mindestens [minPart] Zeichen, in Reihenfolge. */
    fun splits(word: String, maxParts: Int, minPart: Int): List<List<String>> {
        if (word.length < minPart || maxParts < 1) return emptyList()
        val whole: List<List<String>> = listOf(listOf(word))
        if (maxParts == 1) return whole
        return whole + (minPart..word.length - minPart).flatMap { cut ->
            splits(word.substring(cut), maxParts - 1, minPart).map { rest -> listOf(word.substring(0, cut)) + rest }
        }
    }

    /** Schreibweise der Tabelle: klein.  WHY: Teile stehen im Kompositum klein ("Schul|haus"); Großschreibung steckt in den Zählungen. */
    fun tableForm(word: String): String = word.lowercase(Locale.ROOT)

    /** Schreibweisen eines hinteren Teils [form] (klein) im Wörterbuch.  WHY beide: Teile stehen klein in der Tabelle, Nomen groß im Wörterbuch. */
    fun backForms(form: String): Set<String> = setOf(form, WordForms.upperFirst(form))
}

/**
 * Beste Zerlegung eines Worts als Kompositum, je Entscheidung eine Instanz (merkt sich Zerlegungen und Teile).
 * Gewicht = P(Sprache | Satz) × ν_Sprache × P(n Teile | unbekanntes Wort) × P(vorn = Teil 1) × … × P(vorn = Teil n−1) × P(hinten = Teil n) ([CompoundTable]).
 * WHY ν × P(n Teile | unbekanntes Wort): ein neues Kompositum ist ein unbekanntes Wort; ν = Anteil unbekannter Wörter ([newWordShare], wie bei der
 *     neuen Folge), der Anteil der Komposita darunter kommt aus dem Prüftext des Wörterbuch-Baus.  Verworfen: Anteil am ganzen Text (Format 5, HU 0,44)
 *     zählte bekannte Wörter mit, neue Komposita wogen rund 100-mal zu viel (HU: vergessene Leerzeichen blieben, „vallás keretén“ → „valláskeretén“).
 * WHY Teile nach Stellung statt Texthäufigkeit: "das" ist häufig, als vorderer Teil fast nie; sonst blieb "dashaus" statt "das Haus"
 *     (Gegenprüfung PR 40, Befund 1).  WHY P(Sprache | Satz) einmal aufs ganze Wort: P(Sprache) × P(Kompositum | Sprache) (Befund 4).
 * Ein Teil zählt, wenn die Tabelle ihn an dieser Stelle kennt oder [isPart] ihn als Wort belegt (Wörterbuch der Sprache, eigenes Wort);
 *     dann gilt der Glättungswert der Tabelle.  Sprache ohne Tabelle: keine Komposita.
 * Hinterer Teil, der beides nicht ist, darf eine neue Beugung eines gezählten hinteren Teils sein ("macska|eledelünkkel" neben "…|eledel"):
 *     P(hinten = Teil) = Mittel über Geschwister-Formen ([backSiblings], klein) von P(hinten = Geschwister) × Schätzung je Anteil.
 *     WHY: im Ungarischen steht ein neues Kompositum fast immer gebeugt; ohne diesen Weg wäre es nur eine neue Folge.
 *     WHY Schätzung aus dem Wörterbuch, nicht aus der Tabelle: ob es die Form gibt, zeigt der ganze Text ("leist" fehlt neben häufigem "Leiste" →
 *     Tippfehler); aus den wenigen Komposita geschätzt blieben "Ziffernleist", "Großmobilie" stehen (DE-Messung 2026-12-23: 11 schlechter).
 *     **Annahme**: Beugung des hinteren Teils verteilt sich wie beim Wort allein.
 * [languageFactor]: P(Sprache | Satz) ([LanguageContext.priorOf]; 1 ohne Satzsprache).
 * Teile mit eigenem Wortschatz angepasst ([OwnParts]).
 * [caseShare]: P(Schreibweise des Worts | Teile) ("Ordner|auswahl" groß, "weiter|schauen" klein).
 */
class CompoundModel(
    private val config: ProbabilityConfig,
    private val tables: Map<String, CompoundTable>,
    private val endings: Map<String, EndingTable>,
    private val backSiblings: (form: String, language: String) -> List<SiblingEstimate>,
    /** [backSiblings] nicht leer, ohne zu schätzen ([InflectionModel.hasSiblings]). */
    private val hasBackSiblings: (form: String, language: String) -> Boolean,
    private val isPart: (form: String, language: String) -> Boolean,
    private val languageFactor: (String) -> Double,
    private val caseShare: (word: String, parts: List<String>, table: CompoundTable) -> Double,
    /** ν je Sprache ([ProbabilityConfig.newWordMode]); erst beim ersten Kompositum erhoben. */
    private val newWordShare: (language: String) -> Double,
    /** Eigener Wortschatz in den Teilen ([OwnParts]); erst beim ersten Kompositum der Sprache erhoben. */
    private val ownPartsOf: (CompoundTable) -> OwnParts,
) {
    private val own: MutableMap<String, OwnParts> = HashMap()

    private fun ownOf(table: CompoundTable): OwnParts = own.getOrPut(table.language) { ownPartsOf(table) }

    private val search = CompoundSearch(config, tables, ::isPartAt)

    /** Je "Sprache|Wort": Untergrenze, mit der gerechnet wurde, und beste Zerlegung ([matchIn]). */
    private val matches: MutableMap<String, Pair<Double, CompoundMatch?>> = HashMap()
    private val parts: MutableMap<String, Boolean> = HashMap()
    private val inflectedBacks: MutableMap<String, Double?> = HashMap()

    /**
     * Beste Zerlegung in 2 bis [ProbabilityConfig.compoundMaxParts] Teile, alle Teile in einer Sprache; null = keine.
     * [floor]: Zerlegungen, die höchstens so viel wiegen können, entfallen ([matchOf]); 0 = alle.
     * [CompoundMatch.value] = Σ_Sprache beste Zerlegung der Sprache, [CompoundMatch.language]/[CompoundMatch.parts] = größter Beitrag.
     * WHY Summe über Sprachen: das Wort kann in jeder Sprache gemeint sein (wie beim Wörterbuch, F7 P1); je Sprache nur die beste Zerlegung
     *     (Näherung: die Summe aller Zerlegungen kostet Rechenzeit, die beste trägt fast alles).
     */
    fun best(word: String, floor: Double): CompoundMatch? {
        val perLanguage: List<CompoundMatch> = tables.keys.mapNotNull { matchIn(word, it, floor) }
        return perLanguage.maxByOrNull { it.value }?.copy(value = perLanguage.sumOf { it.value })
    }

    /**
     * [word] lässt sich in irgendeiner Sprache zerlegen ([best] mit Untergrenze 0 nicht null): dieselben Bedingungen wie [matchOf], ohne zu wiegen.
     * WHY ohne Gewicht: gefragt ist nur ja/nein (Tasten-Varianten, [FrequencyModel.isKnown]); Gewicht, Naht-Regel und alle Geschwister-Formen
     *     kosteten je Variante Hunderte Wörterbuch-Abfragen, ein Drittel aller je Tastendruck (README_MBOARD_RECHENZEIT.md).
     *     Test: CompoundsTest.isCompoundAgreesWithBest.
     * WHY wahrscheinlichste Sprache zuerst: meist zerlegt sie schon, die anderen bleiben ungerechnet.
     */
    fun isCompound(word: String): Boolean = byPrior.any { language ->
        val table: CompoundTable = tables.getValue(language)
        splitsOf(word, table).any { split ->
            shareOf(split, language, table) > 0.0 && hasFronts(split, table) && (isPartAt(split.last(), true, table) || hasBackSiblings(split.last(), language))
        }
    }

    private val byPrior: List<String> by lazy { tables.keys.sortedByDescending { languageFactor(it) } }

    /**
     * Beste Zerlegung von [word] in [language] mit Untergrenze [floor], je Entscheidung gemerkt; null = keine.
     * WHY gemerkt mit Untergrenze: ein mit kleinerer Grenze gerechnetes Ergebnis gilt auch für eine größere, umgekehrt wird neu gerechnet.
     */
    private fun matchIn(word: String, language: String, floor: Double): CompoundMatch? {
        val key = "$language|$word"
        matches[key]?.takeIf { (computedWith, _) -> computedWith <= floor }?.let { return it.second }
        val table: CompoundTable = tables[language] ?: return null
        val match: CompoundMatch? = splitsOf(word, table).mapNotNull { split -> matchOf(word, split, language, table, floor) }.maxByOrNull { it.value }
        matches[key] = floor to match
        return match
    }

    /** Zerlegungen von [word] in 2 bis [ProbabilityConfig.compoundMaxParts] Teile nach den Teil-Längen von [table]. */
    private fun splitsOf(word: String, table: CompoundTable): List<List<String>> = if (config.compoundMaxParts < 2) emptyList() else
        Compounds.splits(Compounds.tableForm(word), config.compoundMaxParts, table.minPart).filter { it.size >= 2 }

    /** ν × P(n Teile) der Zerlegung [split] in [language]. */
    private fun shareOf(split: List<String>, language: String, table: CompoundTable): Double =
        newWordShare(language) * table.partsShare(config.compoundMaxParts, split.size)

    /** Alle vorderen Teile von [split] sind Teile ([isPartAt]). */
    private fun hasFronts(split: List<String>, table: CompoundTable): Boolean = split.dropLast(1).all { isPartAt(it, false, table) }

    /** Zusammensetzungen (klein) mit höchstens einem Tippfehler je Teil zu [typed] ([CompoundSearch.near]). */
    fun near(typed: String, nearKeys: List<Set<Char>>): Set<String> = search.near(typed, nearKeys)

    /**
     * Gewicht der Zerlegung [split]; null = keine oder höchstens [floor] möglich ([upperBound]).
     * WHY Schranke: Naht-Regel und Geschwister-Suche kosteten in einer Sprache mit winzigem Satzanteil die meisten Wörterbuch-Abfragen je
     *     Tastendruck, für Beiträge unter 10⁻⁶ des Gewichts (README_MBOARD_RECHENZEIT.md).
     * WHY Schranke vor den vorderen Teilen: sie braucht nur die Tabellen; vordere Teile, Naht-Regel und Geschwister-Suche fragen das Wörterbuch.
     * WHY erst die grobe Schranke ([coarseBackBound]): die genaue braucht alle Geschwister-Formen des hinteren Teils, je Tastendruck ≈ 250 neue
     *     Teile (17 % der Rechenzeit, README_MBOARD_RECHENZEIT.md); in Sprachen mit kleinem Satzanteil entscheidet meist schon die grobe.
     */
    private fun matchOf(word: String, split: List<String>, language: String, table: CompoundTable, floor: Double): CompoundMatch? {
        val share: Double = shareOf(split, language, table)
        if (share <= 0.0) return null
        val back: String = split.last()
        val keys: List<String> = endings[language]?.stemKeys(split.dropLast(1).joinToString("")).orEmpty()
        val fronts: Double = frontsBound(language, share, split, table)
        if (config.isNegligible(fronts * coarseBackBound(back, keys, table), floor)) return null
        if (config.isNegligible(fronts * backBound(back, keys, table), floor)) return null
        if (!hasFronts(split, table)) return null
        val inflected: Boolean = isInflectionSeam(split, table)
        val backWeight: Double = backWeight(back, inflected, keys, table) ?: return null
        val product: Double = split.dropLast(1).fold(backWeight) { acc, form -> acc * table.front(form, ownOf(table)) }
        return CompoundMatch(language, split, languageFactor(language) * share * product * caseShare(word, split, table))
    }

    /**
     * Obere Schranke des Gewichts von [split] in [language] ([matchOf]), nur aus den Tabellen: P(Sprache | Satz) × [share] × vordere Teile ×
     *     [backBound]; [share] = ν × P(n Teile), [keys] = Schlüssel der vorderen Teile.
     * WHY gilt: die Schreibweise ist eine Wahrscheinlichkeit (≤ 1); ein vorderer Teil zählt mit [CompoundTable.front], ob gezählt oder nur im
     *     Wörterbuch.  Test: CompoundsTest.boundCoversEveryShippedSplit.
     */
    fun upperBound(language: String, share: Double, split: List<String>, keys: List<String>, table: CompoundTable): Double =
        frontsBound(language, share, split, table) * backBound(split.last(), keys, table)

    /** P(Sprache | Satz) × [share] × vordere Teile: der Teil von [upperBound] ohne hinteren Teil. */
    private fun frontsBound(language: String, share: Double, split: List<String>, table: CompoundTable): Double =
        languageFactor(language) * share * split.dropLast(1).fold(1.0) { acc, form -> acc * table.front(form, ownOf(table)) }

    /**
     * Grobe Schranke von [backBound] ohne Geschwister-Formen: größeres von P(hinten = [back]) und größtem Verhältnis seiner Geschwister
     *     ([EndingTable.maxRatio], beide Schreibweisen).  WHY gilt: jede Zelle ist eine Wahrscheinlichkeit (≤ 1), auch mit eigenem Wortschatz
     *     und Schlüssel (Summe je Schlüssel 1, [CompoundTable.back]).  Test: CompoundsTest.coarseBoundCoversBound (WHY internal: dieser Test).
     */
    internal fun coarseBackBound(back: String, keys: List<String>, table: CompoundTable): Double =
        maxOf(backCell(back, keys, table), endings[table.language]?.let { e -> Compounds.backForms(back).maxOf { e.maxRatio(it) } } ?: 0.0)

    /** Je "Sprache|Schlüssel|Teil" ([backBound]). */
    private val backBounds: MutableMap<String, Double> = HashMap()

    /**
     * Obere Schranke von [backWeight] ohne Wörterbuch: größtes P(hinten) (beide Naht-Spalten) von [back] selbst und, × Verhältnis des Paars
     *     ([EndingPair.ratio]), jeder seiner Geschwister-Formen ([EndingTable.siblingForms]).
     * WHY gilt: als Teil zählt [back] selbst; als neue Beugung das Mittel über Geschwister im Wörterbuch von P(hinten = Geschwister) × Schätzung je
     *     Anteil, und die ist höchstens das Verhältnis ([InflectionModel.siblings]: P(gibt es | nie gesehen) ≤ 1, P(nie gesehen) ≤ 1).
     *     Geschwister beider Schreibweisen ([Compounds.backForms]) wie in [backSiblings]; WHY nicht nur klein: "ß" wird groß zu "SS", deren
     *     Geschwister haben eine andere Tabellen-Form (Gegenprüfung PR 157).
     * WHY statt fester Schranke (≤ 1 × größtes Verhältnis): ein hinterer Teil, den die Tabelle nicht kennt (HU „re|chen“), wiegt den Glättungswert;
     *     mit 1 blieb die Schranke 10⁵-mal zu hoch, die Geschwister-Suche lief für fast jede Zerlegung.
     */
    internal fun backBound(back: String, keys: List<String>, table: CompoundTable): Double = backBounds.getOrPut("${table.language}|$keys|$back") {
        val siblings: BackSiblingRatios = siblingRatios(back, table)
        maxOf(backCell(back, keys, table), siblings.counted.maxOfOrNull { (form, ratio) -> backCell(form, keys, table) * ratio } ?: 0.0,
            backCell(UNCOUNTED, keys, table) * siblings.uncountedRatio)
    }

    /** Größere der beiden Naht-Spalten von P(hinten = [form]). */
    private fun backCell(form: String, keys: List<String>, table: CompoundTable): Double =
        maxOf(table.back(form, true, keys, ownOf(table)), table.back(form, false, keys, ownOf(table)))

    /**
     * Geschwister-Formen eines hinteren Teils für [backBound]: gezählte oder eigene (Tabellen-Form, größtes Verhältnis) und größtes Verhältnis der
     *     übrigen.  WHY getrennt: alle übrigen wiegen hinten gleich viel ([UNCOUNTED]); HU hat ≈ 200 Geschwister-Formen je Teil, fast alle ungezählt.
     */
    private class BackSiblingRatios(val counted: Map<String, Double>, val uncountedRatio: Double)

    /** Je "Sprache|Teil" ([siblingRatios]). */
    private val siblingRatioCache: MutableMap<String, BackSiblingRatios> = HashMap()

    private fun siblingRatios(back: String, table: CompoundTable): BackSiblingRatios = siblingRatioCache.getOrPut("${table.language}|$back") {
        val own: OwnParts = ownOf(table)
        val (counted: List<Pair<String, Double>>, uncounted: List<Pair<String, Double>>) = Compounds.backForms(back).flatMap { endings[table.language]?.siblingForms(it).orEmpty() }
            .map { Compounds.tableForm(it.form) to it.pair.ratio }
            .partition { (form, _) -> table.backCounts(form) || own.adjusts(form) }
        BackSiblingRatios(counted.groupBy({ it.first }, { it.second }).mapValues { (_, ratios) -> ratios.max() }, uncounted.maxOfOrNull { it.second } ?: 0.0)
    }

    /**
     * P(hinten = [back]): gezählt oder bekanntes Wort → Tabelle; sonst neue Beugung eines Worts aus dem Wörterbuch; null = kein Teil
     *     (gleiche Bedingung wie in [isCompound]).
     * [keys]: Schlüssel des vorderen Teils ([CompoundTable.back]); leer ohne Endungs-Tabelle.
     * WHY jede Geschwister-Form aus dem Wörterbuch, auch ungezählt (dann Glättungswert): wie ein ungebeugter Teil ([isPartAt]); sonst wäre die
     *     gebeugte Form unmöglich, die Grundform nicht (Gegenprüfung 2026-12-23).
     * WHY je Teil gemerkt: bei 3 Teilen steht derselbe hintere Teil in vielen Zerlegungen.
     */
    private fun backWeight(back: String, inflected: Boolean, keys: List<String>, table: CompoundTable): Double? {
        if (isPartAt(back, true, table)) return table.back(back, inflected, keys, ownOf(table))
        return inflectedBacks.getOrPut("${table.language}|$inflected|$keys|$back") {
            val weights: List<Double> = backSiblings(back, table.language).map { table.back(it.sibling, inflected, keys, ownOf(table)) * it.perShare }
            if (weights.isEmpty()) null else weights.average()
        }
    }

    /**
     * Naht vor dem letzten Teil nur durch Beugung: ein Grundwort hat dort keine ("laufen|dem": "laufend" = "laufen|d"; "ház|hoz" = "ház" + Endung
     *     "hoz").  Grundwort = Form im Wörterbuch, aus der das Wort durch eine Endung entsteht: das Wort ohne eine Endung, die die Tabelle nach
     *     diesem Stamm kennt ([EndingTable.isEnding]), oder, wenn die Endung vor der Naht beginnt, Stamm + Endung eines Geschwisters
     *     ([EndingTable.siblingForms], "alma" -> "almá|nak").  Gleiche Prüfung wie beim Bau der Tabelle (`keeps_seam` in `compound_table.py`, dort die WHYs).
     */
    private fun isInflectionSeam(split: List<String>, table: CompoundTable): Boolean {
        val word: String = split.joinToString("")
        val language: String = table.language
        // WHY ohne Endungs-Tabelle keine Beugungs-Naht statt Abbruch: Tests mit eigenen Komposita; ausgelieferte Tabellen gehören zusammen
        //     (Test CompoundsTest.shippedCompoundTablesHaveEndings, Gegenprüfung 2026-12-23 B3)
        val endingTable: EndingTable = endings[language] ?: return false
        val cut: Int = word.length - split.last().length
        val stems: List<String> = (1..minOf(endingTable.maxEnding, word.length - endingTable.minStem))
            .filter { ending -> endingTable.isEnding(word.dropLast(ending), word.takeLast(ending)) }.map { word.dropLast(it) }
        val changed: List<String> = endingTable.siblingForms(word).filter { it.endingLength >= 1 && word.length - it.endingLength < cut }.map { it.form }
        return (stems + changed).any { base -> knownPart(base, language) && (base.length - cut < 2 || !knownPart(base.drop(cut), language)) }
    }

    private fun isPartAt(form: String, isBack: Boolean, table: CompoundTable): Boolean =
        form in (if (isBack) table.backForms else table.frontForms) || knownPart(form, table.language)

    private fun knownPart(form: String, language: String): Boolean = parts.getOrPut("$language|$form") { isPart(form, language) }

    private companion object {
        /** Steht in keiner Tabelle und in keinem Wortschatz: wiegt hinten wie jede ungezählte Form ([backBound]). */
        const val UNCOUNTED: String = "\u0000"
    }
}
