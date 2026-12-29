// WHAT: Häufige Wörter einer Sprache: Suchraum für "Leerzeichen fehlt und dazu ein Tippfehler" ([SplitSearch]); wiegt nichts.
// WHY: eigene Liste neben dem Wörterbuch: das Wörterbuch des Originals beantwortet nur "wie häufig ist genau dieses Wort?".  Jede Schreibweise mit
//     einem Fehler einzeln zu fragen wären je Tastendruck Tausende Abfragen; diese Liste liegt im Speicher und bricht nach dem Wortanfang ab.
package io.github.martin27222.mboard.core

/** [forms]: klein, sortiert.  [otherSpellings]: Schreibweisen je Form, nur wo es andere als die kleine gibt (WHY: spart je Wort eine Liste). */
class CommonWords private constructor(val language: String, private val forms: Array<String>, private val otherSpellings: Map<String, List<String>>) : FormIndex {
    override fun contains(form: String): Boolean = forms.binarySearch(form) >= 0

    override fun hasPrefix(prefix: String): Boolean = forms.hasPrefix(prefix)

    /** Wörter der Liste, in jeder ihrer Schreibweisen, die mit genau einem Tippfehler als [typed] getippt werden (ohne Groß/klein). */
    fun near(typed: String): List<String> =
        OneTypo.repairs(Compounds.tableForm(typed), this, replaced = { _, _ -> true }).flatMap { otherSpellings[it] ?: listOf(it) }

    companion object {
        const val FORMAT: String = "mboard-common-words 1"

        /** Kopf "# FORMAT <sprache>", dann ein Wort je Zeile.  Fehlerhafte Datei: Ausnahme (WHY fail fast: wie [CompoundTable.parse]). */
        fun parse(lines: Sequence<String>): CommonWords {
            val iterator: Iterator<String> = lines.iterator()
            val header: String = if (iterator.hasNext()) iterator.next() else error("common words: empty")
            require(header.startsWith("# $FORMAT ")) { "common words: unknown header '$header'" }
            val words: List<String> = iterator.asSequence().filter { it.isNotBlank() }.toList()
            require(words.all { word -> word.all { it.isLetter() } }) { "common words: only letters allowed" }
            val spellings: Map<String, List<String>> = words.groupBy { Compounds.tableForm(it) }
            return CommonWords(header.removePrefix("# $FORMAT ").trim(), spellings.keys.sorted().toTypedArray(),
                spellings.filter { (form, written) -> written != listOf(form) })
        }
    }
}
