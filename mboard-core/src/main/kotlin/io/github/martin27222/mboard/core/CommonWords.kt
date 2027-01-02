// WHAT: Häufige Wörter einer Sprache mit Häufigkeitswert f: Suchraum für "Leerzeichen fehlt + Tippfehler" ([SplitSearch]) und mehrere Tippfehler ([TypoSearch]).
// WHY: eigene Liste neben dem Wörterbuch: das Wörterbuch des Originals beantwortet nur "wie häufig ist genau dieses Wort?".  Jede Schreibweise mit
//     Fehlern einzeln zu fragen wären je Tastendruck Tausende Abfragen; diese Liste liegt im Speicher und bricht nach dem Wortanfang ab.
package io.github.martin27222.mboard.core

/**
 * [forms]: klein, sortiert; [fs]: größtes f je Form über ihre Schreibweisen.  [otherSpellings]: Schreibweisen je Form, nur wo es andere als die
 *     kleine gibt (WHY: spart je Wort eine Liste).  [cutoff]: kleinstes f der Liste; ein Wort außerhalb der Liste hat im Wörterbuch höchstens dieses f.
 */
class CommonWords private constructor(
    val language: String,
    private val forms: Array<String>,
    private val fs: IntArray,
    private val otherSpellings: Map<String, List<String>>,
) : FormIndex, TypoSource {
    val cutoff: Int = fs.minOrNull() ?: error("common words: empty list")

    /**
     * Präfixbäume der Formen je Länge mit größtem f je Teilbaum ([TypoSearch]).  WHY je Länge: die Suche kennt dann, wie viele Buchstaben noch
     *     fehlen oder zu viel sind, und schätzt deren Kosten mit.  WHY beim Laden gebaut: einmal je Start, nie auf dem UI-Thread.
     */
    override val tries: Map<Int, FormTrie> = forms.indices.groupBy { forms[it].length }
        .mapValues { (_, at) -> FormTrie.of(Array(at.size) { forms[at[it]] }, IntArray(at.size) { fs[at[it]] }) }

    override fun contains(form: String): Boolean = forms.binarySearch(form) >= 0

    override fun hasPrefix(prefix: String): Boolean = forms.hasPrefix(prefix)

    /** f der Form [form] (klein); null = nicht in der Liste. */
    fun fOf(form: String): Int? = forms.binarySearch(form).takeIf { it >= 0 }?.let { fs[it] }

    /** Schreibweisen der Form [form] (klein) aus der Liste. */
    override fun spellingsOf(form: String): List<String> = otherSpellings[form] ?: listOf(form)

    /** Wörter der Liste, in jeder ihrer Schreibweisen, die mit genau einem Tippfehler als [typed] getippt werden (ohne Groß/klein). */
    fun near(typed: String): List<String> =
        OneTypo.repairs(Compounds.tableForm(typed), this, replaced = { _, _ -> true }).flatMap { spellingsOf(it) }

    companion object {
        const val FORMAT: String = "mboard-common-words 2"

        /** Kopf "# FORMAT <sprache>", dann je Zeile "Wort<TAB>f" (f 0..255).  Fehlerhafte Datei: Ausnahme (WHY fail fast: wie [CompoundTable.parse]). */
        fun parse(lines: Sequence<String>): CommonWords {
            val iterator: Iterator<String> = lines.iterator()
            val header: String = if (iterator.hasNext()) iterator.next() else error("common words: empty")
            require(header.startsWith("# $FORMAT ")) { "common words: unknown header '$header'" }
            val rows: List<Pair<String, Int>> = iterator.asSequence().filter { it.isNotBlank() }.map(::parseRow).toList()
            val spellings: Map<String, List<Pair<String, Int>>> = rows.groupBy { Compounds.tableForm(it.first) }
            val forms: Array<String> = spellings.keys.sorted().toTypedArray()
            return CommonWords(header.removePrefix("# $FORMAT ").trim(), forms, IntArray(forms.size) { i -> spellings.getValue(forms[i]).maxOf { it.second } },
                spellings.mapValues { (_, written) -> written.map { it.first } }.filter { (form, written) -> written != listOf(form) })
        }

        private fun parseRow(line: String): Pair<String, Int> {
            val parts: List<String> = line.split('\t')
            require(parts.size == 2) { "common words: expected word<TAB>f" }
            val f: Int = requireNotNull(parts[1].toIntOrNull()?.takeIf { it in 0..FormTrie.MAX_F }) { "common words: f must be 0..${FormTrie.MAX_F}" }
            require(parts[0].isNotEmpty() && parts[0].all { it.isLetter() }) { "common words: only letters allowed" }
            return parts[0] to f
        }
    }
}
