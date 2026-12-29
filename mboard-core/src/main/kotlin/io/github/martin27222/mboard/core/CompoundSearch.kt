// WHAT: Suche nach zusammengesetzten Wörtern mit höchstens einem Tippfehler je Teil ("abuchhaltungstool" -> "buchhaltungstool"); liefert nur Kandidaten.
// WHY: eigene Suche: neue Zusammensetzungen stehen in keinem Wörterbuch, das Original schlägt sie nie vor; ohne Kandidat kann das Modell nicht wählen.
package io.github.martin27222.mboard.core

/**
 * WHY je Teil statt alle Varianten des ganzen Worts: jeder Teil wird für sich berichtigt.  Das spart fast alle Abfragen (17 Buchstaben: rund 600
 *     Varianten mit je bis zu 66 Zerlegungen) und findet auch zwei Fehler ("fersehfernbedienunh" -> "fernsehfernbedienung", Gerät 2026-12-24).
 * [isPart]: Form ist an dieser Stelle (vorn/hinten) ein Teil, wie beim Wiegen ([CompoundModel]).
 * WHY der berichtigte Teil nur aus der Tabelle: ein nie als Teil gezähltes Wort wöge höchstens den Glättungswert.
 */
class CompoundSearch(
    private val config: ProbabilityConfig,
    private val tables: Map<String, CompoundTable>,
    private val isPart: (form: String, isBack: Boolean, table: CompoundTable) -> Boolean,
) {
    /**
     * Zusammensetzungen (klein) zu [typed] mit genau einem Fehler in einem Teil oder in zwei
     * ([ProbabilityConfig.twoTypoMinPart]) Teilen: Buchstabe fehlt, zu viel, Nachbarn vertauscht,
     * Zusatzzeichen vergessen, andere Taste aus [nearKeys] (je Stelle, [Candidates.nearKeys]).
     */
    fun near(typed: String, nearKeys: List<Set<Char>>): Set<String> {
        val word: String = Compounds.tableForm(typed)
        if (config.compoundMaxParts < 2) return emptySet()
        return tables.values.flatMap { table ->
            // WHY + 1: ein fehlender Buchstabe kann den Teil unter die Mindestlänge gebracht haben
            if (word.length + 1 < 2 * table.minPart) return@flatMap emptyList()
            // WHY Teile ab Mindestlänge − 1: ein Teil mit fehlendem Buchstaben ist getippt einen kürzer
            val splits: List<List<String>> = Compounds.splits(word, config.compoundMaxParts, maxOf(1, table.minPart - 1)).filter { it.size >= 2 }
            nearIn(splits, table, nearKeys) + swappedAcrossParts(word, splits, table)
        }.toSet() - word // WHY: zwei Fehler an der Fuge heben sich auf ("ordne|rauswahl" -> "ordner|auswahl")
    }

    private fun nearIn(splits: List<List<String>>, table: CompoundTable, nearKeys: List<Set<Char>>): List<String> {
        val known: MutableMap<Pair<String, Boolean>, Boolean> = HashMap()
        val repaired: MutableMap<Pair<Int, Int>, List<String>> = HashMap()
        return splits.flatMap { split ->
            val wrong: List<Int> = split.indices.filter { i ->
                val isBack: Boolean = i == split.lastIndex
                !known.getOrPut(split[i] to isBack) { split[i].length >= table.minPart && isPart(split[i], isBack, table) }
            }
            val isSearched: Boolean = wrong.size == 1 || wrong.size == 2 && wrong.all { split[it].length >= config.twoTypoMinPart }
            if (!isSearched) return@flatMap emptyList()
            val starts: List<Int> = split.runningFold(0) { start, part -> start + part.length }
            val choices: List<List<String>> = split.mapIndexed { i, part ->
                if (i !in wrong) listOf(part) else repaired.getOrPut(starts[i] to starts[i + 1]) {
                    repairs(part, i == split.lastIndex, table) { at, key -> key in nearKeys.getOrElse(starts[i] + at) { emptySet() } }
                }
            }
            choices.fold(listOf("")) { words, parts -> words.flatMap { word -> parts.map { word + it } } }
        }
    }

    /** Teile der Tabelle, die mit genau einem Fehler als [part] getippt werden. */
    private fun repairs(part: String, isBack: Boolean, table: CompoundTable, replaced: (index: Int, meant: Char) -> Boolean): List<String> =
        OneTypo.repairs(part, if (isBack) table.backForms else table.frontForms, replaced).filter { it.length >= table.minPart }

    /** Letzter Buchstabe eines Teils mit dem ersten des nächsten vertauscht ("schuhlaus" -> "schulhaus"). */
    private fun swappedAcrossParts(word: String, splits: List<List<String>>, table: CompoundTable): List<String> =
        splits.filter { it.size == 2 }.map { it[0].length }.mapNotNull { cut ->
            val front: String = word.substring(0, cut - 1) + word[cut]
            val back: String = word[cut - 1] + word.substring(cut + 1)
            if (front + back != word && isKnownPart(front, false, table) && isKnownPart(back, true, table)) front + back else null
        }

    private fun isKnownPart(part: String, isBack: Boolean, table: CompoundTable): Boolean = part.length >= table.minPart && isPart(part, isBack, table)
}
