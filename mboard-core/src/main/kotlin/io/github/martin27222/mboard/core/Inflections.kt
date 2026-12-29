// WHAT: Neue Beugungsform eines bekannten Worts ("Merinoschafs" neben "Merinoschafes"): Wahrscheinlichkeit aus Geschwister-Formen und Endungs-Tabelle.
// WHY: eigener Weg neben "neue Folge" ([LetterModel]): Buchstaben allein machen jedes lange unbekannte Wort winzig; seltene, aber regelmäßige
//     Formen wurden zur Nachbarform "korrigiert" (Messung 2026-12-22: 156 von 205 falschen Änderungen).  Formel: README_MBOARD_MODELL_NEUE_WOERTER.md "Neue Beugung".
package io.github.martin27222.mboard.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Wie häufig die gesuchte Form im Mittel ist, gemessen an ihrer Geschwister-Form mit Endung [from] ([ratio] = 1: gleich häufig), wenn es sie gibt; [exists]: P(es gibt sie).
 */
class EndingPair(val from: String, val ratio: Double, val exists: Double)

/** Geschwister-Form [form] eines Worts, das aus ihr durch das Paar [pair] entsteht; [endingLength]: Länge der Endung des Worts. */
class SiblingForm(val form: String, val endingLength: Int, val pair: EndingPair)

/**
 * Endungspaare einer Sprache, nach Schlüssel des Stamms und Endung der gesuchten Form (Bau: `tools/dict/endings_table.py`, Branch `dict-de`).
 * [lowestF]: kleinster Häufigkeitswert des Wörterbuchs, aus dem die Tabelle gebaut ist; was fehlt, ist seltener.
 * [minStem], [maxEnding]: Stamm mindestens, Endung höchstens so lang (je Sprache: DE 4/2, HU lange gestapelte Endungen "házainkban").
 * Schlüssel = letzter Buchstabe des Stamms, bei [vowels] zusätzlich sein letzter Vokal.
 * WHY letzter Buchstabe: "m" folgt auf "e" ("starke|m"), fast nie auf "k"; ohne ihn galt der Tippfehler "forschungsstarkm" als Beugung.
 * WHY Vokal: Vokalharmonie (HU "-ban"/"-ben"); eine Geschwister-Endung ohne Harmonie ("-ig") sagt sonst nicht, welche folgt.
 */
class EndingTable private constructor(
    val language: String, val lowestF: Int, val minStem: Int, val maxEnding: Int, private val vowels: String,
    private val byTarget: Map<String, List<EndingPair>>, private val targetsBySource: Map<String, List<String>>,
) {
    /** Paare, deren gesuchte Form aus [stem] und [ending] besteht. */
    fun into(stem: String, ending: String): List<EndingPair> = byTarget[stemKey(stem, vowels) + ending].orEmpty()

    /**
     * Kennt die Tabelle [ending] als Endung nach [stem] (als Ziel eines Paars, gleich welche Quelle), oder nach irgendeinem Schlüssel mit demselben
     *     letzten Buchstaben?  Gleiche Regel wie `EndingIndex.knows` im Bau (dort das WHY des Rückfalls: seltene Vokal-Schlüssel, „vízcsepp|ről“).
     */
    fun isEnding(stem: String, ending: String): Boolean = stemKey(stem, vowels) + ending in byTarget || stemKey(stem, "") + ending in letterTargets

    /** Schlüssel von [stem] vom gröbsten zum feinsten: letzter Buchstabe, bei [vowels] dazu Buchstabe + letzter Vokal.  Gleiche Regel wie `stem_keys` im Bau. */
    fun stemKeys(stem: String): List<String> = listOf(stemKey(stem, "")) + if (vowels.isEmpty()) emptyList() else listOf(stemKey(stem, vowels))

    /** Größtes "gibt es" der Paare je Schlüssel + Endung der gesuchten Form ([maxExists]). */
    private val maxExistsByTarget: Map<String, Double> = byTarget.mapValues { (_, pairs) -> pairs.maxOf { it.exists } }

    /**
     * Größtes [EndingPair.exists] aller Geschwister-Formen von [word] ([siblingForms]); 0 = keine.
     * WHY ohne neue Objekte: je Kandidat und Sprache gefragt (Rechenzeit).
     */
    fun maxExists(word: String): Double = maxOverSiblings(word, maxExistsByTarget)

    /** Größtes Verhältnis der Paare je Schlüssel + Endung der gesuchten Form ([maxRatio]). */
    private val maxRatioByTarget: Map<String, Double> = byTarget.mapValues { (_, pairs) -> pairs.maxOf { it.ratio } }

    /**
     * Größtes [EndingPair.ratio] aller Geschwister-Formen von [word] ([siblingForms]); 0 = keine.
     * WHY ohne neue Formen: grobe Schranke des hinteren Kompositum-Teils vor der Geschwister-Suche ([CompoundModel]).
     */
    fun maxRatio(word: String): Double = maxOverSiblings(word, maxRatioByTarget)

    /** Größter Wert von [byTarget] über die Endungen von [word], wie [siblingForms] sie durchgeht; 0 = keiner. */
    private fun maxOverSiblings(word: String, byTarget: Map<String, Double>): Double = (0..minOf(maxEnding, word.length - minStem)).maxOfOrNull { length ->
        byTarget[stemKey(word.dropLast(length), vowels) + word.takeLast(length)] ?: 0.0
    } ?: 0.0

    /** Letzter Buchstabe des Schlüssels + Endung aller Paare ([isEnding]). */
    private val letterTargets: Set<String> = byTarget.keys.map { it.take(1) + it.drop(if (vowels.isEmpty()) 1 else 2) }.toHashSet()

    /**
     * Geschwister-Formen von [word]: Stamm + Quell-Endung je Endung von [word] (0 … [maxEnding] Buchstaben, Stamm ab [minStem]); ob die Form im
     *     Wörterbuch steht, prüft der Aufrufer.  Gleiche Regel wie `EndingIndex.sibling_forms` im Bau (Naht-Regel der Kompositum-Tabelle).
     */
    fun siblingForms(word: String): List<SiblingForm> = (0..minOf(maxEnding, word.length - minStem)).flatMap { length ->
        val stem: String = word.dropLast(length)
        into(stem, word.takeLast(length)).map { pair -> SiblingForm(stem + pair.from, length, pair) }
    }

    /** Endungen, die [stem] statt [ending] haben kann (Gegenrichtung zu [into], für die Suche). */
    fun outOf(stem: String, ending: String): List<String> = targetsBySource[stemKey(stem, vowels) + ending].orEmpty()

    companion object {
        const val FORMAT: String = "mboard-endings 2"
        private const val NO_VOWELS: String = "-"

        /**
         * Kopf "# FORMAT <sprache> <kleinstes f> <Stamm min> <Endung max> <Vokale|->", Zeilen "Schlüssel von nach Verhältnis gibt-es" (Tabulator).
         * Fehlerhafte Datei: Ausnahme (WHY fail fast: wie [CompoundTable.parse]).
         */
        fun parse(lines: Sequence<String>): EndingTable {
            val iterator: Iterator<String> = lines.iterator()
            val header: String = if (iterator.hasNext()) iterator.next() else error("endings: empty")
            require(header.startsWith("# $FORMAT ")) { "endings: unknown header '$header'" }
            val head: List<String> = header.removePrefix("# $FORMAT ").split(' ')
            require(head.size == 5) { "endings: bad header '$header'" }
            val minStem: Int = head[2].toInt()
            val maxEnding: Int = head[3].toInt()
            val vowels: String = if (head[4] == NO_VOWELS) "" else head[4]
            require(minStem >= 1 && maxEnding >= 1) { "endings: bad header '$header'" }
            val keyLength: Int = if (vowels.isEmpty()) 1 else 2
            val pairs: List<Triple<String, String, EndingPair>> = iterator.asSequence().filter { it.isNotEmpty() }.map { line ->
                val cells: List<String> = line.split('\t')
                require(cells.size == 5 && cells[0].length == keyLength && cells[1] != cells[2] && maxOf(cells[1].length, cells[2].length) <= maxEnding) {
                    "endings: bad line '$line'"
                }
                val ratio: Double = cells[3].toDouble()
                val exists: Double = cells[4].toDouble()
                require(ratio > 0.0 && exists > 0.0 && exists < 1.0) { "endings: bad values in '$line'" }
                Triple(cells[0], cells[2], EndingPair(cells[1], ratio, exists))
            }.toList()
            require(pairs.isNotEmpty()) { "endings: no pairs" }
            return EndingTable(head[0], head[1].toInt(), minStem, maxEnding, vowels,
                byTarget = pairs.groupBy({ (key, to, _) -> key + to }, { it.third }),
                targetsBySource = pairs.groupBy({ (key, _, pair) -> key + pair.from }, { it.second }))
        }

        /** Letzter Buchstabe von [stem] (klein), bei [vowels] dazu der letzte Vokal oder [NO_VOWELS].  Gleiche Regel wie `stem_key` im Bau. */
        private fun stemKey(stem: String, vowels: String): String {
            val lower: String = stem.lowercase(Locale.ROOT)
            if (vowels.isEmpty()) return lower.takeLast(1)
            return lower.takeLast(1) + (lower.lastOrNull { it in vowels }?.toString() ?: NO_VOWELS)
        }
    }
}

/** Geschwister-Form [sibling] mit Anteil [share]; [perShare]: erwarteter Anteil der gesuchten Form je Anteil der Geschwister-Form. */
class SiblingEstimate(val sibling: String, val share: Double, val perShare: Double)

/**
 * Schätzt den Anteil am Text für Formen, die im Wörterbuch fehlen.
 * [shareOf]: Anteil am Text einer Form im Wörterbuch der Sprache, null = steht nicht drin; [shareAt]: Anteil bei Häufigkeitswert f.
 */
class InflectionModel(
    private val tables: Map<String, EndingTable>,
    private val shareOf: (form: String, language: String) -> Double?,
    private val shareAt: (language: String, f: Int) -> Double,
) {
    /** Geschwister je "Sprache|Wort", je Entscheidung gemerkt.  WHY: Kandidaten, Kompositum-Teile und Suche fragen dieselben Formen mehrfach ab. */
    private val known: MutableMap<String, List<SiblingEstimate>> = HashMap()

    /**
     * Erwarteter Anteil von [word] je Sprache aus [languages], in deren Wörterbuch es fehlt: Mittel der Schätzungen über alle Geschwister-Formen
     *     ([siblings]).
     * WHY Mittel: jede Geschwister-Form schätzt denselben Anteil; eine Summe zählte ihn mehrfach.
     */
    fun shares(word: String, languages: Set<String>): Map<String, Double> = tables.keys.filter { it in languages }.mapNotNull { language ->
        val estimates: List<SiblingEstimate> = siblings(word, language)
        if (estimates.isEmpty()) null else language to estimates.map { it.share * it.perShare }.average()
    }.toMap()

    /** [word] hat in einer Sprache aus [languages] eine Schätzung ([shares] nicht leer). */
    fun isEstimable(word: String, languages: Set<String>): Boolean = tables.keys.filter { it in languages }.any { hasSiblings(word, it) }

    /**
     * Obere Schranke jeder Schätzung in [language] ([shares]): Anteil beim kleinsten f, 0 ohne Tabelle.
     * WHY: E = P(gibt es | nie gesehen) × μ ÷ (1 + n × μ) < 1 ÷ n ([estimate]); eine nie gesehene Form ist seltener als die seltenste gesehene.
     */
    fun maxShare(language: String): Double = tables[language]?.let { shareAt(language, it.lowestF) } ?: 0.0

    /**
     * Faktor ≤ 1 auf [maxShare] für [word]: [estimateCap] des größten "gibt es" seiner Geschwister-Paare ([EndingTable.maxExists]); 0 = keine
     *     Schätzung möglich.  WHY gilt: das Mittel über die Geschwister liegt unter der größten, [estimateCap] steigt mit "gibt es".
     * Verworfen: u ≤ 1 ÷ (1 + Verhältnis) (enger), weil es voraussetzt, dass jede Geschwister-Form mindestens das kleinste f der Tabelle hat;
     *     ein anderes Wörterbuch derselben Sprache (README.md § Pitfalls) hat kleinere.  Test: InflectionTest.everyEstimateStaysBelowMaxShare.
     */
    fun existsBound(word: String, language: String): Double = tables[language]?.maxExists(word)?.let { estimateCap(it) } ?: 0.0


    /**
     * Geschwister-Formen von [word] im Wörterbuch von [language] (gleicher Stamm, andere Endung aus der Tabelle) mit der Schätzung je Anteil;
     *     leer, wenn [word] dort steht oder die Sprache keine Tabelle hat.
     * WHY nur Geschwister aus dem Wörterbuch: Verhältnis und "fehlt" gelten nur für dessen Wörter; mit eigenen Wörtern blieben Tippfehler an
     *     Namen stehen ("leventen" statt "levente", Gegenprüfung 2026-12-22).
     * WHY öffentlich: der hintere Teil eines Kompositums darf eine neue Beugung sein ([CompoundModel]); er übernimmt die Schätzung je Anteil.
     */
    fun siblings(word: String, language: String): List<SiblingEstimate> = known.getOrPut("$language|$word") {
        val table: EndingTable = tables[language] ?: return@getOrPut emptyList()
        val observed: Double = 1.0 / shareAt(language, table.lowestF)
        inDictionary(word, language, table).map { (sibling, share) ->
            SiblingEstimate(sibling.form, share, estimate(share * sibling.pair.ratio, sibling.pair.exists, observed) / share)
        }.toList()
    }

    /** "Gibt es?" je "Sprache|Wort" ([hasSiblings]), je Entscheidung gemerkt. */
    private val exists: MutableMap<String, Boolean> = HashMap()

    /**
     * [siblings] ist nicht leer; bricht bei der ersten Geschwister-Form im Wörterbuch ab.
     * WHY eigene Prüfung: Suchen ([near], Kompositum-Teile bei "bekannt?") fragen nur ja/nein; alle ≈ 200 Geschwister-Formen (HU) je Wort
     *     nachzuschlagen kostete dort die meisten Wörterbuch-Abfragen je Tastendruck (README_MBOARD_RECHENZEIT.md).  Gleiche Bedingung über [inDictionary].
     */
    fun hasSiblings(word: String, language: String): Boolean = known["$language|$word"]?.isNotEmpty() ?: exists.getOrPut("$language|$word") {
        val table: EndingTable = tables[language] ?: return@getOrPut false
        inDictionary(word, language, table).any()
    }

    /** Geschwister-Formen von [word] im Wörterbuch von [language] mit ihrem Anteil, der Reihe nach; leer, wenn [word] selbst dort steht. */
    private fun inDictionary(word: String, language: String, table: EndingTable): Sequence<Pair<SiblingForm, Double>> =
        if (shareOf(word, language) != null) emptySequence() else
            table.siblingForms(word).asSequence().mapNotNull { sibling -> shareOf(sibling.form, language)?.let { sibling to it } }

    /**
     * Neue Beugungsformen (nur Kandidaten, wiegt nichts), die höchstens einen Tippfehler von [typed] entfernt sind ("Exoenyzms" -> "Exoenzyms");
     * Schreibweise wie die bekannte Form.  [known]: Wörter in der Nähe des Getippten (Vorschläge des Originals), deren Endung getauscht wird;
     * dazu die Anfänge des Getippten (Fehler in der Endung, "Detmoldrrs" -> "Detmolders").  [keeps]: Form hat eine Schätzung ([isEstimable];
     * beim Wiegen nur in Sprachen über der Untergrenze, [Weighing.keys]).
     * WHY vom bekannten Wort aus: alle Schreibweisen mit einem Fehler zu prüfen wären je Tastendruck Tausende Wörterbuch-Abfragen.  Das Original
     *     schlägt trotz Tippfehler Wörter mit anderer Endung vor (gemessen mit seiner echten Suche, README_MBOARD_MODELL_PRUEFUNG.md).
     * WHY ein Fehler: wie bei der Suche nach Zusammensetzungen ([CompoundSearch]).
     */
    fun near(typed: String, known: List<String>, keeps: (String) -> Boolean): List<String> = tables.values.flatMap { table ->
        val starts: List<String> = (1..table.maxEnding + 1).map { typed.dropLast(it) }.flatMap { listOf(it, WordForms.upperFirst(it)) }
        (known + starts).distinct().flatMap { form -> otherForms(form, typed.length, table) }
    }.distinct().filter { it != typed && Similarity.distance(typed, it, 1) <= 1 && keeps(it) }

    /**
     * [form] mit jeder anderen Endung, die [table] für ihren Stamm kennt, höchstens 1 Zeichen länger oder kürzer als [length].
     * WHY Länge vorab: mit langen Endungen (HU) kennt ein Stamm Hunderte; nur diese können einen Fehler vom Getippten entfernt sein.
     */
    private fun otherForms(form: String, length: Int, table: EndingTable): List<String> =
        (0..minOf(table.maxEnding, form.length - table.minStem)).flatMap { ending ->
            val stem: String = form.dropLast(ending)
            table.outOf(stem, form.takeLast(ending)).filter { abs(stem.length + it.length - length) <= 1 }.map { stem + it }
        }

    private companion object {
        /**
         * E(Anteil | in [observed] Wörtern Text nie gesehen) = P(Form gibt es | nie gesehen) × μ ÷ (1 + n × μ), μ = [mean], n = [observed].
         * Gibt es die Form (vorab [exists]), streut ihr Anteil um μ wie eine Exponentialverteilung (**Annahme**), die Treffer im Text sind Poisson:
         *     P(nie gesehen | gibt es) = 1 ÷ (1 + n × μ); gibt es sie nicht, ist "nie gesehen" sicher.
         * WHY: neben einem häufigen Wort fehlt eine echte Form fast nie, die fehlende ist dann ein Tippfehler; neben einem seltenen fehlt sie oft.
         */
        fun estimate(mean: Double, exists: Double, observed: Double): Double {
            val unseen: Double = 1.0 / (1.0 + observed * mean)
            val existsUnseen: Double = exists * unseen / (exists * unseen + 1.0 - exists)
            return existsUnseen * mean * unseen
        }

        /**
         * Größtes [estimate] ÷ (1 ÷ n) über alle μ ≥ 0, für "gibt es" = e: e ÷ (1 + √(1 − e))².
         * WHY gilt für jedes Wörterbuch: mit x = n × μ ist [estimate] × n = e × x ÷ ((1 + x) × (1 + (1 − e) × x)), am größten bei
         *     x = 1 ÷ √(1 − e); hängt nicht vom Anteil der Geschwister-Form ab.  Bis zu 4-mal enger als e (kleines e), gleich bei e = 1.
         */
        fun estimateCap(exists: Double): Double = exists / ((1.0 + sqrt(1.0 - exists)) * (1.0 + sqrt(1.0 - exists)))
    }
}
