// WHAT: Kandidatensuche mit beliebig vielen Tippfehlern je Wort ("tenaquilifad" -> "tranquilidad") in Wortlisten und eigenen Wörtern, best-first nach oberer Schranke von Vertippen × H^λ; wiegt nichts.
// WHY: eigene Datei: das Original und die Suchen mit einem Fehler finden Wörter mit 3 bis 5 Fehlern nie (Messung 2027-01-01, README_MBOARD_MODELL_KANDIDATEN.md);
//     eine feste Fehlerzahl fände "sicher" (5 Fehler) nie oder lieferte Tausende Kandidaten.  Hier begrenzt nur die Wahrscheinlichkeit den Suchraum.
// INVARIANT: die Suche begrenzt nur den Suchraum, sie entscheidet nie (README.md § Rules).
package io.github.martin27222.mboard.core

import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow

/** Suchraum der Suche: Bäume je Wortlänge und Schreibweisen je Form (klein).  WHY sealed: die Schranke von H rechnet je Art anders ([TypoSearch]). */
sealed interface TypoSource {
    val tries: Map<Int, FormTrie>

    fun spellingsOf(form: String): List<String>
}

/**
 * Durchsucht die Präfixbäume der Wortlisten ([CommonWords.tries]) und der eigenen Wörter ([OwnTypoWords]) gleichzeitig: eine Suche, ein Bezug.
 * Je Wortanfang eine Spalte wie in [Typos.align]: Kosten (−ln Schranke, [TypoSteps]) je Zahl getippter Zeichen.  Schranke eines Wortanfangs = bester Weg × Rest-Gewinn ([TypoSteps.gain]) × Schranke von H
 *     im Teilbaum^λ; Schranke eines Worts = sein Weg × Schranke seines H^λ.  Immer der Eintrag mit der größten Schranke zuerst.
 * Stopp, sobald die größte Schranke unter ε × Bezug liegt (Bezug steigt mit jedem gefundenen Wort, [found]) oder nach [maxSteps] Einträgen.
 * [hBound]: obere Schranke von H aus eigenen Punkten, eigenen Paar-Punkten nach dem Wort davor und f je Sprache ([FrequencyModel.searchBound]); [languages]: Sprachen, die zu H beitragen.
 * Schranke von H: Wortlisten nur aus f (Punkte und Paare eines Listenworts deckt sein Eintrag in [own]); eigene Wörter aus größten Punkten,
 *     größten Paar-Punkten und größtem f je Sprache im Teilbaum.  Eigenes Wort ohne Punkte (seit dem Bau weggefallen) zählt nicht.
 */
class TypoSearch(
    private val steps: TypoSteps,
    private val lists: Map<String, CommonWords>,
    private val own: OwnTypoWords?,
    private val languages: Set<String>,
    private val hBound: (points: Double, pair: Double, fs: Map<String, Int>) -> Double,
    private val lambda: Double,
    private val share: Double,
    private val maxSteps: Int,
) {
    /** [steps]: bearbeitete Einträge; [complete]: Stopp nach der Schranke, nicht nach [maxSteps]. */
    class Stats(val steps: Int, val complete: Boolean)

    private val typed: String = steps.typed
    private val n: Int = typed.length

    /**
     * Eintrag: Knoten [node] im Baum [trie] der Wörter mit [length] Buchstaben von [source], Wortanfang [prefix]; [raw]: Spalte ohne die Zeichen zu
     *     viel am Ende (kommen beim Bearbeiten dazu, einmal für alle Kinder); [parent]: Spalte davor samt Zeichen zu viel (für vertauschte
     *     Nachbarn); [isWord]: das Wort [prefix] selbst.
     */
    private class Entry(
        val source: TypoSource, val trie: FormTrie, val length: Int, val node: Int, val prefix: String, val raw: DoubleArray, val parent: DoubleArray?,
        val bound: Double, val isWord: Boolean,
    )

    /** Bisher bearbeitete Einträge (auch für [search]s Rückruf lesbar). */
    var popped: Int = 0
        private set

    private val queue: PriorityQueue<Entry> = PriorityQueue(compareByDescending<Entry> { it.bound })
    private val nodeBounds: MutableMap<String, DoubleArray> = HashMap()

    /**
     * Sucht ab [reference]; [found] bekommt jede gefundene Form (klein) samt Suchraum und liefert das größte untere Gewicht ihrer Schreibweisen
     *     (0 = keins), das den Bezug hebt.
     */
    fun search(reference: Double, found: (form: String, source: TypoSource) -> Double): Stats {
        var bezug: Double = reference
        val start = DoubleArray(n + 1) { if (it == 0) 0.0 else INF }
        (lists.values + listOfNotNull(own)).forEach { source ->
            source.tries.forEach { (length, trie) -> push(Entry(source, trie, length, 0, "", start, null, 0.0, isWord = false), bezug) }
        }
        while (queue.isNotEmpty()) {
            val entry: Entry = queue.poll()
            if (entry.bound < share * bezug) return Stats(popped, complete = true)
            if (popped >= maxSteps) return Stats(popped, complete = false)
            popped++
            if (entry.isWord) bezug = maxOf(bezug, found(entry.prefix, entry.source)) else expand(entry, bezug)
        }
        return Stats(popped, complete = true)
    }

    private fun expand(entry: Entry, bezug: Double) {
        val trie: FormTrie = entry.trie
        val before: Char = entry.prefix.lastOrNull() ?: Typos.START
        val closed: DoubleArray = close(entry.raw, before)
        if (trie.isWord(entry.node)) pushWord(entry, closed[n], bezug)
        trie.children(entry.node).forEach { child ->
            val c: Char = trie.label(child)
            val raw: DoubleArray = column(closed, entry.parent, entry.prefix, c)
            push(Entry(entry.source, trie, entry.length, child, entry.prefix + c, raw, closed, 0.0, isWord = false), bezug)
        }
    }

    /**
     * Legt [draft] mit seiner Schranke ab, wenn sie ε × Bezug erreicht: beste Zelle i mit Rest-Gewinn ab i, abzüglich der Lücken-Schritte, die
     *     der Unterschied zwischen noch getippten (n − i) und noch gemeinten Zeichen (Länge − Tiefe) mindestens braucht ([TypoSteps.indel]).
     */
    private fun push(draft: Entry, bezug: Double) {
        val h: Double = subtreeBound(draft)
        if (h <= 0.0) return
        val rest: Int = draft.length - draft.prefix.length
        val best: Double = (0..n).maxOf { i -> -draft.raw[i] + steps.gain[i] - steps.indel * abs(n - i - rest) }
        val bound: Double = exp(best) * h.pow(lambda)
        if (bound >= share * bezug) queue.add(Entry(draft.source, draft.trie, draft.length, draft.node, draft.prefix, draft.raw, draft.parent, bound, isWord = false))
    }

    private fun pushWord(entry: Entry, cost: Double, bezug: Double) {
        val (points: Double, pair: Double) = when (val source: TypoSource = entry.source) {
            is CommonWords -> 0.0 to 0.0
            is OwnTypoWords -> source.pointsOf(entry.length, entry.node).also { if (it <= 0.0) return } to source.pairOf(entry.length, entry.node)
        }
        val fs: Map<String, Int> = languages.associateWith { language -> lists[language]?.let { it.fOf(entry.prefix) ?: it.cutoff } ?: FormTrie.MAX_F }
        val bound: Double = exp(-cost) * hBound(points, pair, fs).pow(lambda)
        if (bound >= share * bezug) queue.add(Entry(entry.source, entry.trie, entry.length, entry.node, entry.prefix, entry.raw, null, bound, isWord = true))
    }

    /** Schranke von H im Teilbaum des Eintrags [draft]; 0 = kein Wort darin kann gefunden werden. */
    private fun subtreeBound(draft: Entry): Double = when (val source: TypoSource = draft.source) {
        is CommonWords -> nodeBound(source, draft.trie.maxF(draft.node))
        is OwnTypoWords -> source.maxPointsOf(draft.length, draft.node).let { points ->
            if (points <= 0.0) 0.0 else
                hBound(points, source.maxPairOf(draft.length, draft.node), languages.associateWith { source.maxF(draft.length, draft.node, it) ?: FormTrie.MAX_F })
        }
    }

    /**
     * Schranke von H im Teilbaum mit größtem f [f] in der Sprache von [list]; andere Sprachen mit dem kleinsten f ihrer Liste (ein Wort außerhalb
     *     hat höchstens dieses), ohne Liste [FormTrie.MAX_F].  WHY gemerkt je f: dieselben f kommen in vielen Knoten vor.
     */
    private fun nodeBound(list: CommonWords, f: Int): Double {
        val memo: DoubleArray = nodeBounds.getOrPut(list.language) { DoubleArray(FormTrie.MAX_F + 1) { Double.NaN } }
        if (memo[f].isNaN()) {
            memo[f] = hBound(0.0, 0.0, languages.associateWith { language -> if (language == list.language) f else lists[language]?.cutoff ?: FormTrie.MAX_F })
        }
        return memo[f]
    }

    /** Zeichen zu viel am Ende der Spalte nach [before] ([Edit.Extra], [TypoSteps.extra]). */
    private fun close(raw: DoubleArray, before: Char): DoubleArray {
        val closed: DoubleArray = raw.copyOf()
        val extra: DoubleArray = steps.extraRow(before)
        // WHY Index-Schleife: jede Zelle braucht die davor (Projektregel "Collections")
        for (i in 1..n) {
            closed[i] = min(closed[i], closed[i - 1] + extra[i - 1])
        }
        return closed
    }

    /** Spalte nach dem gemeinten Zeichen [c] hinter [prefix]: Zeichen fehlt, gleich oder anders, vertauscht, umschrieben ([Typos.align]). */
    private fun column(closed: DoubleArray, parent: DoubleArray?, prefix: String, c: Char): DoubleArray {
        val before: Char = prefix.lastOrNull() ?: Typos.START
        val omit: Double = steps.omitted(c, before)
        val replaced: DoubleArray = steps.replacedRow(c, before)
        val written: String? = Typos.TRANSCRIPTIONS[c]
        val next = DoubleArray(n + 1)
        next[0] = closed[0] + omit
        for (i in 1..n) {
            val diagonal: Double = closed[i - 1] + (if (typed[i - 1] == c) 0.0 else replaced[i - 1])
            next[i] = minOf(closed[i] + omit, diagonal, swapped(parent, prefix, c, i), transcribed(closed, written, before, c, i))
        }
        return next
    }

    /** Getippt [c][davor], gemeint [davor][c]: von der Spalte vor [prefix]s letztem Zeichen. */
    private fun swapped(parent: DoubleArray?, prefix: String, c: Char, i: Int): Double {
        if (parent == null || i < 2) return INF
        val last: Char = prefix.last()
        if (typed[i - 1] != last || typed[i - 2] != c || typed[i - 1] == typed[i - 2] || parent[i - 2] >= INF) return INF
        return parent[i - 2] + steps.swapped(last, c, prefix.getOrNull(prefix.length - 2) ?: Typos.START)
    }

    private fun transcribed(closed: DoubleArray, written: String?, before: Char, c: Char, i: Int): Double {
        if (written == null || i < 2 || closed[i - 2] >= INF || typed[i - 2] != written[0] || typed[i - 1] != written[1]) return INF
        return closed[i - 2] + steps.transcribed(written, c, before)
    }

    private companion object {
        const val INF: Double = Double.POSITIVE_INFINITY
    }
}
