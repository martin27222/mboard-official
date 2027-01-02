// WHAT: Kandidatensuche "Leerzeichen fehlt": zerlegt das Getippte in zwei Wörter, jedes mit höchstens einem Tippfehler; wiegt nichts.
// WHY: eigene Datei: linker und rechter Teil werden gleich gesucht (bekannt, eigenes Wort, häufiges Wort); [Candidates] sammelt nur ein.
package io.github.martin27222.mboard.core

/** Berichtigter linker Teil [word] und die Wörter [rights], die rechts davon gemeint sein können. */
class RepairedLeft(val word: String, val rights: List<String>)

class SplitSearch(private val input: DecisionInput, private val data: ScoringData, private val config: CoreConfig) {
    private val typed: String = input.typed

    /** Mögliche Trennstellen: Teile mit mindestens [ProbabilityConfig.splitMinPart] Buchstaben, der linke als Wort davor nutzbar. */
    private val cuts: List<Int> = config.probability.splitMinPart.let { minPart ->
        // WHY Formsperre schon hier: Zahlen, Adressen und zu kurze Wörter werden nicht getrennt ([Candidates.shapeBlock])
        if (typed.length < 2 * minPart || Candidates.shapeBlock(typed, config) != OwnCandidateBlock.NONE) emptyList() else
            (minPart..typed.length - minPart).filter { PairStore.usablePrev(typed.substring(0, it), atSentenceStart = false, config) != null }
    }

    private val exact: MutableMap<String, List<String>> = HashMap()

    /**
     * Schreibweisen von [part] (wie getippt, klein, groß), die im Wörterbuch oder unter den eigenen Wörtern stehen.
     * WHY alle: welche gemeint ist, wiegt das Modell ("demWeg" -> "dem Weg", nicht nur das kleine "weg").
     */
    private fun exactForms(part: String): List<String> = exact.getOrPut(part) {
        listOf(part, WordForms.lowerFirst(part), WordForms.upperFirst(part)).distinct().filter { form ->
            data.language.frequencies(form, lowerFormCounts = false).isNotEmpty() ||
                Scoring.personal(form, atSentenceStart = false, input.nowMs, data.words, config).score > 0.0
        }
    }

    /**
     * Eigene und häufige Wörter mit genau einem Tippfehler zu [part]; eigene auch ohne Fehler.
     * WHY auch 2 Buchstaben (Gerät 2027-01-01: "unzwar" -> "und zwar"): die Mindestlänge der Einzelwort-Suche ([Similarity.maxDistanceFor]) gilt
     *     gegen Zufallstreffer allein; hier wiegt das Paar mit dem anderen Teil, die Zahl der Fehler ist dieselbe.
     */
    private fun near(part: String, own: WordsByLength): List<String> {
        val reach: Int = minOf(config.probability.splitMaxTypos, maxOf(1, Similarity.maxDistanceFor(part.length, config.lettersPerTypo)))
        if (reach < 1) return emptyList()
        return Scoring.nearAmong(part, own.of(part.length - reach..part.length + reach), reach, minScore = 0.0).map { it.entry.word } +
            data.commonWords.values.flatMap { it.near(part) }
    }

    /**
     * Linke Teile mit einem Tippfehler, deren rechter Teil ein bekanntes Wort ist ("bitet|noch" -> "bitte noch") oder, wenn beide Teile unbekannt
     * sind, auch einen Tippfehler hat ("fernsehene|fenrbedienung" -> "fernsehen Fernbedienung", Gerät 2026-12-24).
     * WHY zwei Fehler nur, wenn beide Teile unbekannt sind: ist einer bekannt, gibt es schon ein Paar mit nur einem Fehler; das spart Rechenzeit.
     *     Mindestlänge: [ProbabilityConfig.twoTypoMinPart].
     * WHY vor allem anderen erhoben: ihre eigenen Folgewörter müssen in [OwnWords] stehen, bevor gewogen wird.
     */
    fun repairedLefts(own: WordsByLength): List<RepairedLeft> =
        cuts.flatMap { cut ->
            val left: String = typed.substring(0, cut)
            val rest: String = typed.substring(cut)
            val exactRights: List<String> = exactForms(rest)
            val twoTypos: Boolean = exactRights.isEmpty()
            if (twoTypos && (minOf(left.length, rest.length) < config.probability.twoTypoMinPart || exactForms(left).isNotEmpty())) return@flatMap emptyList()
            val lefts: List<String> = near(left, own).map { Scoring.candidateForm(it, typed) }.filter { PairStore.usablePrev(it, atSentenceStart = false, config) != null }
            val rights: List<String> = if (lefts.isEmpty()) emptyList() else exactRights.ifEmpty { near(rest, own) }
            if (rights.isEmpty()) emptyList() else lefts.map { RepairedLeft(it, rights) }
        }

    /**
     * Alle Wortpaare: beide Teile bekannt, oder mit höchstens einem Tippfehler je Teil ([ProbabilityConfig.splitMaxTypos], [repairedLefts]); eigene Folgewörter des
     * linken Teils im vollen erlaubten Abstand.  Gewogen wie Mehrwort-Vorschläge des Originals (Leerzeichen fehlt je Lücke).
     * WHY auch ohne bekanntes Wortpaar: ob getrennt oder zusammen gemeint ist, wiegt das Modell (Zusammensetzung gegen Wortfolge).
     *     Bis 2026-12-22 war ein eigenes Wortpaar Bedingung; "muss nicht" kam ohne Paar nie in Frage, auch wenn es am wahrscheinlichsten war.
     * WHY Folgewörter weiter gesucht: nach dem linken Teil schon getippt = viel wahrscheinlicher, mehr Tippfehler können noch aufgewogen werden.
     * WHY selbst gesucht: das Original bietet eine Trennung mit zusätzlichem Tippfehler nicht an (2 Fehler), eigene Wörter nie.
     */
    fun pairs(own: OwnWords, frequencies: FrequencyModel): List<String> {
        val knownLeft: List<String> = cuts.flatMap { cut ->
            val left: String = typed.substring(0, cut)
            val rest: String = typed.substring(cut)
            val lefts: List<String> = (exactForms(left).map { Scoring.candidateForm(it, typed) } + listOf(left).filter { frequencies.isKnown(it) }).distinct()
            if (lefts.isEmpty()) emptyList() else {
                val rights: List<String> = exactForms(rest) + near(rest, own.byLength)
                lefts.flatMap { word -> (rights + followers(word, rest, own)).map { "$word $it" } }
            }
        }
        val repairedLeft: List<String> = own.repairedLefts.flatMap { left -> left.rights.map { "${left.word} $it" } }
        return (knownLeft + repairedLeft).distinct()
    }

    /** Eigene Folgewörter von [left] im erlaubten Abstand zu [rest]. */
    private fun followers(left: String, rest: String, own: OwnWords): List<String> {
        val words: Sequence<ScoredWord> = own.followersOf(left).asSequence()
            .filter { (_, pairScore) -> pairScore > 0.0 }
            .mapNotNull { (word, _) -> data.words.get(word)?.let { ScoredWord(it, Decay.scoreAt(it, input.nowMs, config.halfLifeDays)) } }
        return Scoring.nearAmong(rest, words, Similarity.maxDistanceFor(rest.length, config.lettersPerTypo), minScore = 0.0).map { it.entry.word }
    }
}
