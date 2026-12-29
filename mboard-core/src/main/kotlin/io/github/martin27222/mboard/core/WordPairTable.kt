// WHAT: Wortpaar-Tabelle einer Sprache: P(Wort | Wort davor) aus gezählten Texten, für die Häufigkeit nach dem Wort davor ([FrequencyModel]).
// WHY: eigene Tabelle neben den Folgewort-Daten des Wörterbuchs: das Wörterbuch ist voll (Grenze 16 MiB) und speichert P nur in 16 groben Stufen
//     (Messung und Bau: README_WORTPAARE.md).
package io.github.martin27222.mboard.core

import kotlin.math.pow

/**
 * [prevs]: Wörter davor, sortiert.  Folgewörter von prevs[i] liegen in [words] von [starts][i] bis [starts][i + 1] (je Wort davor sortiert),
 * ihr q in [steps] (ohne Vorzeichen, 0..255).
 * WHY flache Felder statt Liste je Wort davor: 200.000 Paare; ein Objekt je Wort davor kostete mehr Speicher als die Paare selbst.
 */
class WordPairTable private constructor(
    val language: String,
    private val prevs: Array<String>,
    private val starts: IntArray,
    private val words: Array<String>,
    private val steps: ByteArray,
) {
    val size: Int get() = words.size

    /**
     * P([word] | [prev]); null = Paar nicht in der Tabelle.  [word] genau so geschrieben, [prev] wie getippt, wenn es als Wort davor in der
     * Tabelle steht, sonst klein.  WHY: am Satzanfang gezählte Wörter liegen unter der kleinen Form ("Das", "Ich" fehlen als Wort davor,
     *     "Sie" hat eigene Folgewörter).
     */
    fun shareAfter(prev: String, word: String): Double? {
        val row: Int = rowOf(prev).takeIf { it >= 0 } ?: rowOf(prev.lowercase()).takeIf { it >= 0 } ?: return null
        val index: Int = words.binarySearch(word, starts[row], starts[row + 1])
        return if (index < 0) null else STEP.pow(-(steps[index].toInt() and 0xFF))
    }

    private fun rowOf(prev: String): Int = prevs.binarySearch(prev)

    companion object {
        const val FORMAT: String = "mboard-word-pairs 1"

        /** P(Wort | davor) = STEP^−q.  WHY q statt f: f hängt am geladenen Wörterbuch (Anker-f), die Tabelle muss mit jedem stimmen. */
        const val STEP: Double = 1.07

        private const val MAX_Q: Int = 255

        /**
         * Kopf "# FORMAT <sprache>", dann je Zeile: Wort davor, danach abwechselnd Folgewort und q (Tab getrennt).
         * Fehlerhafte Datei: Ausnahme (WHY fail fast: wie [CommonWords.parse]; die App lädt dann keine Tabelle, [MBoardLanguageTables]).
         */
        fun parse(lines: Sequence<String>): WordPairTable {
            val iterator: Iterator<String> = lines.iterator()
            val header: String = if (iterator.hasNext()) iterator.next() else error("word pairs: empty")
            require(header.startsWith("# $FORMAT ")) { "word pairs: unknown header '$header'" }
            val language: String = header.removePrefix("# $FORMAT ").trim()
            require(language.isNotEmpty()) { "word pairs: no language in header" }
            // WHY gleiche Wörter teilen: rund 40.000 verschiedene Wörter in 200.000 Paaren
            val shared: HashMap<String, String> = HashMap()
            val rows: List<Row> = iterator.asSequence().filter { it.isNotBlank() }.map { parseRow(it) { word -> shared.getOrPut(word) { word } } }
                .sortedBy { it.prev }.toList()
            require(rows.zipWithNext().none { (a, b) -> a.prev == b.prev }) { "word pairs: word before listed twice" }
            val starts: IntArray = rows.runningFold(0) { start, row -> start + row.follows.size }.toIntArray()
            val follows: List<Pair<String, Int>> = rows.flatMap { it.follows }
            return WordPairTable(language, rows.map { it.prev }.toTypedArray(), starts, follows.map { it.first }.toTypedArray(),
                follows.map { it.second.toByte() }.toByteArray())
        }

        private class Row(val prev: String, val follows: List<Pair<String, Int>>)

        private fun parseRow(line: String, share: (String) -> String): Row {
            val parts: List<String> = line.split('\t')
            require(parts.size >= 3 && parts.size % 2 == 1) { "word pairs: line needs word before, then word and q pairs: '$line'" }
            require(parts.none { part -> part.isEmpty() || part.any { it.isWhitespace() } }) { "word pairs: empty field or space in '$line'" }
            val follows: List<Pair<String, Int>> = parts.drop(1).chunked(2).map { (word, q) ->
                val step: Int = requireNotNull(q.toIntOrNull()?.takeIf { it in 0..MAX_Q }) { "word pairs: q '$q' not in 0..$MAX_Q" }
                share(word) to step
            }.sortedBy { it.first }
            require(follows.zipWithNext().none { (a, b) -> a.first == b.first }) { "word pairs: word listed twice after '${parts[0]}'" }
            return Row(share(parts[0]), follows)
        }
    }
}
