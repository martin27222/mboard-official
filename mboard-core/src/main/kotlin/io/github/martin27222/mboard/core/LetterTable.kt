// WHAT: Buchstaben-Tabelle einer Sprache: wie oft jede Dreiergruppe in den verschiedenen Wörtern ihres Wörterbuchs steht und wie lang die seltensten
//     Wörter sind (Vorwissen für [LetterModel]).
// WHY: eigene Datei: Format und Einlesen gehören zum Bau-Werkzeug (tools/nachbau/letters_table.py), nicht zum Rechnen.
package io.github.martin27222.mboard.core

/**
 * [counts]: Zähler wie aus [LetterCounts.changed] über alle Wörterbuch-Wörter (klein, jedes einmal).
 * [rareLengths]: Länge → Anzahl der seltensten Wörterbuch-Wörter (klein, jedes einmal; Auswahl im Bau-Werkzeug); Länge eines neuen Worts ([LetterModel]).
 * Format: Kopf `# mboard-letters 2 <sprache>`, je Zeile `tri⇥abc⇥Anzahl` (Dreiergruppe; `^` = Wortanfang, `$` = Wortende,
 *     [LetterModel.START], [LetterModel.END]) oder `len⇥Länge⇥Anzahl`.
 * WHY `^`/`$` statt Steuerzeichen: lesbar; kommen in keinem Wörterbuch-Wort vor (das Bau-Werkzeug prüft es).
 * WHY Art in eigener Spalte: Dreiergruppe und Länge sind sonst nicht sicher zu unterscheiden ("len" ist auch eine Dreiergruppe).
 */
class LetterTable private constructor(val language: String, val counts: LetterCounts, val rareLengths: Map<Int, Double>) {
    /**
     * Ohne [words] (je Form klein einmal abgezogen; jede muss im Wörterbuch der Tabelle stehen); [rare] ⊆ [words] sind dort als selten gezählt
     *     und fehlen auch in [rareLengths].
     * WHY: Messung mit versteckten Wörtern (RealTest im Projektordner); ein verstecktes Wort darf auch im Vorwissen nicht mitzählen.
     */
    fun without(words: Collection<String>, rare: Collection<String>): LetterTable {
        val forms: Set<String> = LetterCounts.forms(words)
        val rareForms: Set<String> = LetterCounts.forms(rare)
        require(forms.containsAll(rareForms)) { "letters: rare words must be among the removed words" }
        val lengths: MutableMap<Int, Double> = HashMap(rareLengths)
        rareForms.forEach { form ->
            val left: Double = (lengths[form.length] ?: 0.0) - 1.0
            require(left >= 0.0) { "letters: '$form' not counted as rare" }
            if (left == 0.0) lengths.remove(form.length) else lengths[form.length] = left
        }
        return LetterTable(language, counts.changed(added = emptySet(), removed = forms), lengths)
    }

    companion object {
        private const val FORMAT: String = "mboard-letters 2"

        fun parse(lines: Sequence<String>): LetterTable {
            val iterator: Iterator<String> = lines.iterator()
            val header: String = if (iterator.hasNext()) iterator.next() else error("letters: empty")
            require(header.startsWith("# $FORMAT ")) { "letters: unknown header '$header'" }
            val language: String = header.removePrefix("# $FORMAT ").trim()
            require(language.isNotEmpty()) { "letters: language missing" }
            val trigrams: MutableMap<String, Double> = HashMap()
            val lengths: MutableMap<Int, Double> = HashMap()
            iterator.asSequence().filter { it.isNotBlank() }.forEach { line ->
                val parts: List<String> = line.split('\t')
                require(parts.size == 3) { "letters: bad line '$line'" }
                val count: Double = parts[2].toDoubleOrNull() ?: error("letters: bad count '$line'")
                require(count > 0.0) { "letters: count must be > 0 '$line'" }
                when (parts[0]) {
                    "tri" -> {
                        require(parts[1].length == 3) { "letters: bad trigram '$line'" }
                        require(trigrams.put(decode(parts[1]), count) == null) { "letters: duplicate trigram '$line'" }
                    }
                    "len" -> {
                        val length: Int = parts[1].toIntOrNull()?.takeIf { it > 0 } ?: error("letters: bad length '$line'")
                        require(lengths.put(length, count) == null) { "letters: duplicate length '$line'" }
                    }
                    else -> error("letters: unknown kind '$line'")
                }
            }
            require(trigrams.isNotEmpty()) { "letters: no trigrams" }
            require(lengths.isNotEmpty()) { "letters: no lengths" }
            return LetterTable(language, LetterCounts.ofTrigrams(trigrams), lengths)
        }

        private fun decode(trigram: String): String = trigram.map { c ->
            when (c) {
                '^' -> LetterModel.START
                '$' -> LetterModel.END
                else -> c
            }
        }.joinToString("")
    }
}
