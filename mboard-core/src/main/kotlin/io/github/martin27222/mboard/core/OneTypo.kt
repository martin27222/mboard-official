// WHAT: Alle Formen einer Wortliste, die mit genau einem Tippfehler als das Getippte getippt werden.
// WHY: eigene Datei: gleiche Suche für Teile von Zusammensetzungen ([CompoundSearch]) und für häufige Wörter ([CommonWords]).
package io.github.martin27222.mboard.core

/** Sortierte Wortliste (klein). */
interface FormIndex {
    operator fun contains(form: String): Boolean

    /** Mindestens eine Form beginnt mit [prefix]. */
    fun hasPrefix(prefix: String): Boolean
}

/** Sortierte Formen: mindestens eine beginnt mit [prefix]. */
fun Array<String>.hasPrefix(prefix: String): Boolean {
    val index: Int = binarySearch(prefix)
    // WHY: ohne Treffer liefert die Suche −(Einfügestelle) − 1; dort steht die kleinste Form ≥ [prefix]
    return index >= 0 || getOrNull(-index - 1)?.startsWith(prefix) == true
}

object OneTypo {
    /** Buchstaben, die gefehlt haben oder gemeint sein können: Grundbuchstaben und Zusatzzeichen. */
    private val LETTERS: List<Char> = ('a'..'z').toList() + Accents.LETTERS.toList()

    /**
     * Formen aus [index] mit genau einem Fehler zu [typed] (klein), ohne [typed]: Buchstabe fehlt, zu viel, Nachbarn vertauscht, Zusatzzeichen
     * vergessen; dazu ein anderer Buchstabe an einer Stelle, wo [replaced] (Stelle in [typed], gemeinter Buchstabe) ihn zulässt.
     * WHY nur bis zum ersten Anfang, mit dem keine Form beginnt: ein Fehler dahinter kann das Wort nicht mehr retten.
     */
    fun repairs(typed: String, index: FormIndex, replaced: (index: Int, meant: Char) -> Boolean): List<String> {
        val lastStart: Int = (0..typed.length).takeWhile { index.hasPrefix(typed.substring(0, it)) }.lastOrNull() ?: return emptyList()
        return (0..lastStart).flatMap { i ->
            val before: String = typed.substring(0, i)
            val rest: String = typed.substring(i)
            val next: List<Char> = LETTERS.filter { index.hasPrefix(before + it) }
            val missing: List<String> = next.map { before + it + rest }
            val extra: String? = if (rest.isEmpty()) null else before + rest.drop(1)
            val swapped: String? = if (rest.length < 2) null else before + rest[1] + rest[0] + rest.drop(2)
            val other: List<String> = if (rest.isEmpty()) emptyList() else
                next.filter { replaced(i, it) || Accents.baseOf(it) == rest[0] }.map { before + it + rest.drop(1) }
            missing + listOfNotNull(extra, swapped) + other
        }.filter { it != typed && it in index }.distinct()
    }
}
