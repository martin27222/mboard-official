// WHAT: Eigene Wörter als Suchraum der Suche mit mehreren Tippfehlern ([TypoSearch]): Bäume je Länge, je Teilbaum größtes f je Sprache und größte eigene Punkte.
// WHY: eigene Datei: eigene Wörter ändern sich (Bau je Wortbestand im Hintergrund, Punkte je Entscheidung), die Wortlisten ([CommonWords]) nicht.
package io.github.martin27222.mboard.core

import java.util.concurrent.Executor

/**
 * Eigene Wörter eines Wortbestands: Formen (klein, [Compounds.tableForm]) je Länge, sortiert, mit Bäumen ([FormTrie]), Schreibweisen je Form
 *     und je Knoten das größte f des Teilbaums je Sprache der Listen (ein Wort außerhalb einer Liste mit ihrem kleinsten f, [CommonWords.cutoff]).
 * WHY f im Bau: hängt nur an Wortbestand und Listen; WHY Punkte nicht: sie wachsen ohne neuen Wortbestand ([WordStore.vocabularyVersion]).
 */
class OwnTypoIndex private constructor(
    private val forms: Map<Int, Array<String>>,
    val tries: Map<Int, FormTrie>,
    private val spellings: Map<String, List<String>>,
    private val maxFs: Map<Int, Map<String, IntArray>>,
) {
    /**
     * Mit den Punkten einer Entscheidung [scored] und den eigenen Paar-Punkten nach dem Wort davor [pairs] (je Folgewort; je Form die größten
     *     über ihre Schreibweisen).  Wort, das erst nach dem Bau dazukam: fehlt bis zum nächsten Bau; Wort, das seitdem wegfiel: 0 Punkte, wird
     *     nicht gefunden.  WHY Paare: ein eigenes Paar hebt H über das 1.000-Fache (Gegenprüfung PR 268, „Onkel Marko“).
     */
    fun withPoints(scored: List<ScoredWord>, pairs: Map<String, Double>): OwnTypoWords {
        val points: Map<Int, DoubleArray> = perForm(scored.map { it.entry.word to it.score })
        val pairPoints: Map<Int, DoubleArray> = perForm(pairs.toList())
        return OwnTypoWords(this, points, pairPoints, tries.mapValues { (length, trie) -> trie.subtreeMax(points.getValue(length)) },
            tries.mapValues { (length, trie) -> trie.subtreeMax(pairPoints.getValue(length)) })
    }

    /** Größter Wert je Form (klein) aus [values] (Wort, Wert), je Länge; Wörter außerhalb des Baums fallen weg. */
    private fun perForm(values: List<Pair<String, Double>>): Map<Int, DoubleArray> {
        val byForm: Map<Int, DoubleArray> = forms.mapValues { (_, at) -> DoubleArray(at.size) }
        values.forEach { (word, value) ->
            val form: String = Compounds.tableForm(word)
            val at: Int = forms[form.length]?.binarySearch(form) ?: -1
            if (at >= 0) byForm.getValue(form.length).let { it[at] = maxOf(it[at], value) }
        }
        return byForm
    }

    fun spellingsOf(form: String): List<String> = spellings[form] ?: listOf(form)

    /** Größtes f im Teilbaum [node] des Baums der Länge [length] in der Liste [language]; null = keine Liste der Sprache. */
    fun maxF(length: Int, node: Int, language: String): Int? = maxFs[length]?.get(language)?.get(node)

    companion object {
        fun of(words: Collection<String>, lists: Map<String, CommonWords>): OwnTypoIndex {
            val spellings: Map<String, List<String>> = words.groupBy { Compounds.tableForm(it) }
            val forms: Map<Int, Array<String>> = spellings.keys.groupBy { it.length }.mapValues { (_, at) -> at.sorted().toTypedArray() }
            val tries: Map<Int, FormTrie> = forms.mapValues { (_, at) -> FormTrie.of(at, IntArray(at.size)) }
            val maxFs: Map<Int, Map<String, IntArray>> = tries.mapValues { (length, trie) ->
                val at: Array<String> = forms.getValue(length)
                lists.mapValues { (_, list) ->
                    val fs = DoubleArray(at.size) { (list.fOf(at[it]) ?: list.cutoff).toDouble() }
                    trie.subtreeMax(fs).let { max -> IntArray(max.size) { max[it].toInt() } }
                }
            }
            return OwnTypoIndex(forms, tries, spellings.filter { (form, written) -> written != listOf(form) }, maxFs)
        }
    }
}

/**
 * [OwnTypoIndex] mit den Punkten einer Entscheidung: [points] und [pairs] (Paar-Punkte nach dem Wort davor) je Form, [maxPoints] und
 *     [maxPairs] je Knoten (größte im Teilbaum), je Länge.
 */
class OwnTypoWords internal constructor(
    private val index: OwnTypoIndex,
    private val points: Map<Int, DoubleArray>,
    private val pairs: Map<Int, DoubleArray>,
    private val maxPoints: Map<Int, DoubleArray>,
    private val maxPairs: Map<Int, DoubleArray>,
) : TypoSource {
    override val tries: Map<Int, FormTrie> get() = index.tries

    override fun spellingsOf(form: String): List<String> = index.spellingsOf(form)

    /** Punkte der Form, die am Knoten [node] des Baums der Länge [length] endet (0 = keine Form oder keine Punkte). */
    fun pointsOf(length: Int, node: Int): Double = valueAt(points, length, node)

    /** Paar-Punkte nach dem Wort davor der Form am Knoten [node] (0 = keine). */
    fun pairOf(length: Int, node: Int): Double = valueAt(pairs, length, node)

    /** Größte Paar-Punkte nach dem Wort davor im Teilbaum [node]. */
    fun maxPairOf(length: Int, node: Int): Double = maxPairs.getValue(length)[node]

    private fun valueAt(values: Map<Int, DoubleArray>, length: Int, node: Int): Double =
        tries.getValue(length).formIndex(node).let { if (it < 0) 0.0 else values.getValue(length)[it] }

    /** Größte Punkte im Teilbaum [node] des Baums der Länge [length]. */
    fun maxPointsOf(length: Int, node: Int): Double = maxPoints.getValue(length)[node]

    fun maxF(length: Int, node: Int, language: String): Int? = index.maxF(length, node, language)
}

/**
 * Merkt [OwnTypoIndex] je Wortlisten, neu gebaut nach jeder Änderung am Wortbestand, bis dahin der vorige ([BackgroundBuild]).
 * WHY im Hintergrund: der Bau sortiert alle eigenen Wörter; nach jedem neuen Wort im nächsten Tastendruck verzögerte er ihn (wie [LetterModelCache]).
 */
class OwnTypoCache(background: Executor) {
    private val built: BackgroundBuild<Map<String, CommonWords>, OwnTypoIndex> = BackgroundBuild(background)

    /** [words]: Wörter des Bestands [version], unveränderlich (läuft womöglich später im Hintergrund). */
    fun of(version: Long, lists: Map<String, CommonWords>, words: () -> Collection<String>): OwnTypoIndex =
        built.get(lists, version) { OwnTypoIndex.of(words(), lists) }
}
