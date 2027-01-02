// WHAT: Fehler-Tabelle: welche Tippfehler-Schritte (Buchstabe statt Buchstabe, fehlt, zu viel, vertauscht) wie oft bestätigt wurden.
// WHY: häufige eigene Vertipper ("m statt n") sollen weniger kosten als seltene; das Modell liest daraus die Fehlerquoten ([ErrorModel]).
// WHY: auf WordStore aufgesetzt (wie PairStore): Punkte, Verblassen und Lern-Tagebuch gelten ohne zweite Implementierung.
// WHY: nur Buchstaben, keine Wörter: aus der Tabelle ist kein getippter Text ablesbar (README_MBOARD_CORE.md "Datenschutz").
package io.github.martin27222.mboard.core

import java.util.Locale

/**
 * Ein Tippfehler-Schritt vom Getippten zum gemeinten Wort, Buchstaben klein.
 * [before]: Buchstabe davor im gemeinten Wort, [Typos.START] am Wortanfang.
 * [key]: Schlüssel in der Tabelle ohne den Buchstaben davor; [label]: Text fürs Entscheidungs-Protokoll.
 */
sealed interface Edit {
    val before: Char
    val key: String
    val label: String

    /** Schlüssel mit dem Buchstaben davor: derselbe Fehler an derselben Art Stelle. */
    val contextKey: String get() = "$key|$before"

    /** [typed] getippt, [meant] gemeint. */
    data class Replaced(val typed: Char, val meant: Char, override val before: Char) : Edit {
        override val key: String get() = "r:$typed$meant"
        override val label: String get() = "$typed for $meant"
    }

    /** [meant] fehlt im Getippten. */
    data class Omitted(val meant: Char, override val before: Char) : Edit {
        override val key: String get() = "o:$meant"
        override val label: String get() = "$meant missing"
    }

    /** [typed] ist zu viel.  [after]: Buchstabe danach im gemeinten Wort, [Typos.END] am Wortende. */
    data class Extra(val typed: Char, override val before: Char, val after: Char) : Edit {
        /**
         * WHY Doppeltipp mit eigenem Schlüssel: er ist viel häufiger als irgendein fremder Buchstabe ([ProbabilityConfig.extraRepeatedShare]);
         *     gemeinsam gezählt machten gelernte Doppeltipps auch ferne Buchstaben wahrscheinlicher.  Punkte von vor 2026-12-22 verblassen unter "x:".
         */
        override val key: String get() = if (isRepeated) "xx:$typed" else "x:$typed"
        val isRepeated: Boolean get() = typed == before || typed == after
        override val label: String get() = "$typed extra"
    }

    /** Gemeint war [first][second], getippt wurde [second][first]. */
    data class Swapped(val first: Char, val second: Char, override val before: Char) : Edit {
        override val key: String get() = "s:$first$second"
        override val label: String get() = "$first$second swapped"
    }

    /**
     * Umlaut oder ß ohne eigene Taste umschrieben ([typed] "ss" statt [meant] "ß", "ae" statt "ä").
     * WHY ein Schritt: "grossen" statt "großen" ist eine übliche Ersatzschreibung, kein doppelter Tippfehler ("s statt ß" + "s zu viel");
     *     als 2 Schritte gewann der gelernte Tippfehler "hrossen" (Gerät 2026-12-04).
     * WHY eigener Schlüssel: Umschreiben ist eine Gewohnheit, kein vergessenes langes Drücken; als "s statt ß" gelernt hob sie die Quote
     *     "Zusatzzeichen vergessen" für alle Umlaute ([ErrorModel]; Gegenprüfung 2026-12-22, 30-mal "grosse": 5 % -> 62 %).
     */
    data class Transcribed(val typed: String, val meant: Char, override val before: Char) : Edit {
        override val key: String get() = "t:$typed$meant"
        override val label: String get() = "$typed for $meant"
    }

    /**
     * Erster Buchstabe groß statt klein oder umgekehrt ("leben" getippt, "Leben" gemeint); nur beim Wiegen ([ErrorModel]).
     * WHY eigener Schritt: [Typos.align] vergleicht ohne Groß-/Kleinschreibung; die Variante kostete sonst nichts und gewänne schon bei doppelter Häufigkeit.
     * Quote je Wort gelernt, Startwert [ProbabilityConfig.caseChanged] (F7 P6, [ErrorModel]).
     */
    data class CaseChanged(val meant: Char) : Edit {
        override val before: Char get() = Typos.START
        override val key: String get() = "c:"
        override val label: String get() = "$meant case"
    }

    /**
     * [count] Buchstaben nach dem ersten anders in Groß-/Kleinschreibung ("LeerEichen" getippt, "Leerzeichen" gemeint); nur beim
     * Wiegen ([ErrorModel]), Quote Groß/klein je Buchstabe (wie [CaseChanged] gelernt).  WHY eigener Schritt: wie [CaseChanged].
     */
    data class InnerCaseChanged(val count: Int) : Edit {
        override val before: Char get() = Typos.START
        override val key: String get() = "ci:"
        override val label: String get() = "$count× case in word"
    }
}

/**
 * Schritt samt Stelle: [typedIndex] = Index des betroffenen getippten Zeichens (bei [Edit.Omitted]: des folgenden); [meantIndex] ebenso im
 * gemeinten Wort (klein geschrieben), bei [Edit.Extra]: des folgenden.  WHY [meantIndex]: Groß/klein des gemeinten Zeichens ([LetterCase]).
 */
class PlacedEdit(val edit: Edit, val typedIndex: Int, val meantIndex: Int)

/** Günstigste Zerlegung in Schritte; [cost]: Summe der Kosten. */
class Alignment(val placed: List<PlacedEdit>, val cost: Double) {
    val edits: List<Edit> get() = placed.map { it.edit }
}

/** Schritt mit seinem Faktor; [keyDistance]: Abstand Fingerpunkt -> gemeinte Taste in Tasten, null = nicht verwendet. */
/** [isRatio]: [factor] ist ein Dichte-Verhältnis am Fingerpunkt ([ErrorModel.keyRatio]), keine Quote; darf über 1 liegen. */
class WeighedEdit(val edit: Edit, val factor: Double, val keyDistance: Double?, val isRatio: Boolean = false)

/** [factor]: Anteil, mit dem die Tippfehler das Gewicht eines Kandidaten mindern (1 = kein Tippfehler). */
class TypoWeight(val factor: Double, val edits: List<WeighedEdit>)

object Typos {
    const val START: Char = '^'
    const val END: Char = '$'

    /** Vorgänger einer Zelle der Matrix; [edit] null = Buchstaben gleich. */
    private class Step(val edit: PlacedEdit?, val fromTyped: Int, val fromMeant: Int, val cost: Double)

    private fun before(meant: String, index: Int): Char = if (index > 0) meant[index - 1] else START

    /** Stellen, deren Fingerpunkt zum Buchstaben derselben Stelle in [committed] gehört: gleich lang, nur gleiche und ersetzte Buchstaben ([Typos.align]); ein
     *  vertauschtes Paar fällt heraus, "zu viel"/"fehlt" das ganze Wort.  WHY: bei "odre" → "oder" träfe sonst der Punkt auf "r" das "e" (Gegenprüfung PR 273, Fund 1). */
    fun letterForLetter(typed: String, committed: String): Set<Int> {
        val placed: List<PlacedEdit> = if (typed.length == committed.length) align(typed, committed) { 1.0 }.placed else return emptySet()
        if (placed.any { it.edit !is Edit.Replaced && it.edit !is Edit.Swapped }) return emptySet()
        return typed.indices.toSet() - placed.filter { it.edit is Edit.Swapped }.flatMap { listOf(it.typedIndex, it.typedIndex + 1) }.toSet()
    }

    /**
     * Zerlegt den Weg von [typed] zu [meant] in Schritte mit der kleinsten Kostensumme ([cost] je Schritt und Stelle, > 0).
     * Ohne Groß-/Kleinschreibung, wie [Similarity.distance].
     */
    fun align(typed: String, meant: String, cost: (PlacedEdit) -> Double): Alignment {
        val s: String = typed.lowercase(Locale.ROOT)
        val t: String = meant.lowercase(Locale.ROOT)
        val origin = Step(null, 0, 0, 0.0)
        val cells: Array<Array<Step>> = Array(s.length + 1) { Array(t.length + 1) { origin } }
        // WHY Index-Schleifen: Matrix, jede Zelle braucht ihre Nachbarn (Projektregel "Collections").
        for (i in 0..s.length) {
            for (j in 0..t.length) {
                if (i == 0 && j == 0) continue
                cells[i][j] = stepsInto(s, t, i, j).map { (edit, fromI, fromJ) ->
                    // WHY fromI: erstes getipptes Zeichen, das der Schritt verbraucht
                    val placed: PlacedEdit? = edit?.let { PlacedEdit(it, fromI, fromJ) }
                    Step(placed, fromI, fromJ, cells[fromI][fromJ].cost + (placed?.let(cost) ?: 0.0))
                }.minBy { it.cost }
            }
        }
        val path: List<Step> = generateSequence(cells[s.length][t.length]) { step ->
            if (step.fromTyped == 0 && step.fromMeant == 0) null else cells[step.fromTyped][step.fromMeant]
        }.toList()
        return Alignment(path.mapNotNull { it.edit }.reversed(), cells[s.length][t.length].cost)
    }

    /** Umschreibungen ohne eigene Taste ([Edit.Transcribed]): gemeinter Buchstabe -> getippte Ersatzschreibung. */
    val TRANSCRIPTIONS: Map<Char, String> = mapOf('ß' to "ss", 'ä' to "ae", 'ö' to "oe", 'ü' to "ue")

    /**
     * Mögliche letzte Schritte in die Zelle ([i] Buchstaben getippt, [j] gemeint): Schritt und Vorgänger-Zelle. */
    private fun stepsInto(s: String, t: String, i: Int, j: Int): List<Triple<Edit?, Int, Int>> = listOfNotNull(
        if (i > 0 && j > 0 && s[i - 1] == t[j - 1]) Triple(null, i - 1, j - 1) else null,
        if (i > 0 && j > 0 && s[i - 1] != t[j - 1]) Triple(Edit.Replaced(s[i - 1], t[j - 1], before(t, j - 1)), i - 1, j - 1) else null,
        if (i > 0) Triple(Edit.Extra(s[i - 1], before(t, j), t.getOrNull(j) ?: END), i - 1, j) else null,
        if (j > 0) Triple(Edit.Omitted(t[j - 1], before(t, j - 1)), i, j - 1) else null,
        if (i > 1 && j > 1 && s[i - 1] != s[i - 2] && s[i - 1] == t[j - 2] && s[i - 2] == t[j - 1])
            Triple(Edit.Swapped(t[j - 2], t[j - 1], before(t, j - 2)), i - 2, j - 2) else null,
        if (i > 1 && j > 0) transcribed(s, t, i, j)?.let { Triple(it, i - 2, j - 1) } else null,
    )

    /** Schritt "die letzten 2 getippten Buchstaben umschreiben den gemeinten Buchstaben j − 1", sonst null. */
    private fun transcribed(s: String, t: String, i: Int, j: Int): Edit.Transcribed? {
        val replacement: String = TRANSCRIPTIONS[t[j - 1]] ?: return null
        return if (s.substring(i - 2, i) == replacement) Edit.Transcribed(replacement, t[j - 1], before(t, j - 1)) else null
    }

    /**
     * Schritte, die aus "[typed] getippt, [meant] gemeint" gelernt werden; leer, wenn das kein plausibler Tippfehler ist
     * (Baustein aus, keine Wortform [WordForms.isWordShaped], mehr Fehler als für die Wortlänge erlaubt).
     * WHY gleiche Kosten je Schritt: beim Lernen zählt die Zerlegung mit den wenigsten Schritten, unabhängig vom bisher Gelernten.
     */
    fun learnable(typed: String, meant: String, config: CoreConfig): List<Edit> = learnableSteps(typed, meant, config).map { it.edit }

    /** Wie [learnable], mit Stellen.  WHY: vergessene Zusatzzeichen werden je Groß/klein des gemeinten Buchstabens gezählt ([Accents.uses]). */
    fun learnableSteps(typed: String, meant: String, config: CoreConfig): List<PlacedEdit> {
        if (!config.typosEnabled || !WordForms.isWordShaped(typed) || !WordForms.isWordShaped(meant)) return emptyList()
        val max: Int = Similarity.maxLearnDistanceFor(typed.length, config.lettersPerTypo)
        if (max < 0 || Similarity.distance(typed, meant, max) > max) return emptyList()
        return align(typed, meant) { 1.0 }.placed
    }
}

class TypoTable(private val store: WordStore) {
    val size: Int get() = store.size

    /** Jeder Schritt zählt unter seinem Schlüssel und unter dem Schlüssel mit Buchstabe davor. */
    fun add(edits: List<Edit>, points: Double, nowMs: Long, halfLifeDays: Double) {
        keys(edits).forEach { store.add(it, points, nowMs, halfLifeDays, parts = emptyMap()) }
    }

    fun subtract(edits: List<Edit>, points: Double, nowMs: Long, halfLifeDays: Double, deleteThreshold: Double) {
        keys(edits).forEach { store.subtract(it, points, nowMs, halfLifeDays, deleteThreshold) }
    }

    private fun keys(edits: List<Edit>): List<String> = edits.flatMap { listOf(it.key, it.contextKey) }

    /** Punkte genau eines Schlüssels ([Edit.key] oder [Edit.contextKey]), gelesen von [ErrorModel]. */
    fun pointsOf(key: String, nowMs: Long, halfLifeDays: Double): Double = store.scoreAt(key, nowMs, halfLifeDays)

    fun undoSince(sinceMs: Long, nowMs: Long, halfLifeDays: Double, deleteThreshold: Double): Int =
        store.undoSince(sinceMs, nowMs, halfLifeDays, deleteThreshold)

    fun prune(nowMs: Long, halfLifeDays: Double, deleteThreshold: Double): Int = store.prune(nowMs, halfLifeDays, deleteThreshold)

    fun clear() {
        store.clear()
    }
}
