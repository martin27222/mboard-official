// WHAT: Präfixbaum einer sortierten Wortliste mit größtem f je Teilbaum: Suchraum der Suche mit mehreren Tippfehlern ([TypoSearch]).
// WHY: eigene Datei: die Suche geht Buchstabe für Buchstabe und braucht je Wortanfang eine obere Schranke der Häufigkeit; flache Felder statt
//     Objekte je Knoten (20.000 Wörter ≈ 50.000 Knoten je Sprache).
package io.github.martin27222.mboard.core

/**
 * Knoten 0 = Wurzel.  Kinder eines Knotens liegen hintereinander ab [firstChild], [childCount] Stück, nach Buchstabe sortiert.
 * [maxF]: größtes f im Teilbaum; [formAt]: Index der Form, die an diesem Knoten endet, −1 = keine.
 */
class FormTrie private constructor(
    private val labels: CharArray,
    private val firstChild: IntArray,
    private val childCount: IntArray,
    private val maxF: IntArray,
    private val formAt: IntArray,
) {
    val size: Int get() = labels.size

    fun label(node: Int): Char = labels[node]

    fun maxF(node: Int): Int = maxF[node]

    fun isWord(node: Int): Boolean = formAt[node] >= 0

    /** Kinder von [node] als Bereich der Knotennummern. */
    fun children(node: Int): IntRange = firstChild[node] until firstChild[node] + childCount[node]

    /** Index der Form, die an [node] endet (Reihenfolge wie beim Bau, [of]); −1 = keine. */
    fun formIndex(node: Int): Int = formAt[node]

    /**
     * Größter Wert je Teilbaum aus [values] (je Form, Reihenfolge wie beim Bau, Werte ≥ 0).
     * WHY rückwärts: Kinder liegen hinter ihren Eltern (Breitensuche), ihr Wert steht also schon fest.
     */
    fun subtreeMax(values: DoubleArray): DoubleArray {
        require(values.size == formAt.count { it >= 0 }) { "one value per form" }
        val max = DoubleArray(size) { node -> if (formAt[node] >= 0) values[formAt[node]] else 0.0 }
        (size - 1 downTo 0).forEach { node -> children(node).forEach { child -> if (max[child] > max[node]) max[node] = max[child] } }
        return max
    }

    companion object {
        /** Größtes f eines Hauptwörterbuchs. */
        const val MAX_F: Int = 255

        /**
         * Baut den Baum aus sortierten, verschiedenen Formen [forms] mit f [fs], Knoten in Breitensuche (WHY: Kinder liegen so hintereinander).
         * Je Knoten der Bereich der Formen mit diesem Anfang; dort endet die kürzeste, die Kinder sind die Läufe gleichen Buchstabens dahinter.
         */
        fun of(forms: Array<String>, fs: IntArray): FormTrie {
            require(forms.size == fs.size) { "forms and f differ in size" }
            val capacity: Int = forms.sumOf { it.length } + 1
            val b = Builder(capacity)
            b.add(0, forms.size, depth = 0, label = Typos.START)
            var node = 0
            // WHY Index-Schleife: neue Knoten entstehen während des Durchlaufs (Warteschlange = die Felder selbst)
            while (node < b.count) {
                b.expand(node, forms, fs)
                node++
            }
            return FormTrie(b.labels.copyOf(b.count), b.firstChild.copyOf(b.count), b.childCount.copyOf(b.count), b.maxF.copyOf(b.count), b.formAt.copyOf(b.count))
        }
    }

    private class Builder(capacity: Int) {
        val labels = CharArray(capacity)
        val firstChild = IntArray(capacity)
        val childCount = IntArray(capacity)
        val maxF = IntArray(capacity)
        val formAt = IntArray(capacity) { -1 }
        private val from = IntArray(capacity)
        private val until = IntArray(capacity)
        private val depths = IntArray(capacity)
        var count = 0

        fun add(lo: Int, hi: Int, depth: Int, label: Char) {
            labels[count] = label
            from[count] = lo
            until[count] = hi
            depths[count] = depth
            count++
        }

        fun expand(node: Int, forms: Array<String>, fs: IntArray) {
            val depth: Int = depths[node]
            var i: Int = from[node]
            val hi: Int = until[node]
            maxF[node] = (i until hi).maxOf { fs[it] }
            if (forms[i].length == depth) formAt[node] = i++
            firstChild[node] = count
            while (i < hi) {
                val c: Char = forms[i][depth]
                var j: Int = i + 1
                while (j < hi && forms[j][depth] == c) j++
                add(i, j, depth + 1, c)
                i = j
            }
            childCount[node] = count - firstChild[node]
        }
    }
}
