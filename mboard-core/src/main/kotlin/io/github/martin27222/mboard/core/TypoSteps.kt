// WHAT: Kosten je Tippfehler-Schritt für die Suche mit mehreren Tippfehlern ([TypoSearch]): −ln einer oberen Schranke des Faktors, den das Wiegen gibt.
// WHY: eigene Datei: die Suche fragt dieselben Schritte in vielen Zellen; hier einmal je Schritt gerechnet und gemerkt, die Regel der Schranke an EINER Stelle.
package io.github.martin27222.mboard.core

import java.util.Locale
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Schranke je Schritt, gleiche Quoten wie [ErrorModel.weigh]:
 * - Buchstabe statt Buchstabe mit Fingerpunkt: das Dichte-Verhältnis selbst ([ErrorModel.keyRatio]; beim Wiegen außerhalb von F).
 * - Zusatzzeichen ohne eigene Taste gemeint: größtes Verhältnis an der Stelle, mindestens 1 ([positionRatio]).  WHY: das Wiegen rechnet q ≤ 1
 *     mal das Verhältnis zur Grundtaste; die Sprache des Kandidaten ist hier noch unbekannt.
 * - sonst: min(1, Quote × F).  WHY × F: beim Wiegen trägt jeder Schritt außer dem wahrscheinlichsten F ([ErrorModel.followUp]); welcher das ist,
 *     steht erst am Wortende fest.
 * [typed] klein wie in [Typos.align].
 */
class TypoSteps(typed: String, private val touch: TouchInput?, private val errors: ErrorModel, indelRate: Double) {
    val typed: String = typed.lowercase(Locale.ROOT)
    private val n: Int = this.typed.length
    private val followUp: Double = errors.followUp
    private val memo = LongDoubleMap()
    private val rows: HashMap<Long, DoubleArray> = HashMap()

    /**
     * Kosten eines Schritts, der die Länge ändert (Buchstabe fehlt, zu viel, umschrieben), mindestens: −ln min(1, [indelRate] × F).
     * **Annahme**: keine gelernte Quote dieser Schritte liegt über [indelRate] ([ProbabilityConfig.typoSearchIndelRate]).
     */
    val indel: Double = cost(indelRate)

    /**
     * Größtes Dichte-Verhältnis je getippter Stelle über alle Tasten, mindestens 1 (1 ohne Fingerpunkt).  Getipptes Zusatzzeichen ohne eigene
     *     Taste zählt als seine Grundtaste.  WHY: so rechnet das Wiegen "ó statt ö" ([ErrorModel.stepFactor], Zusatzzeichen).
     */
    private val positionRatio: DoubleArray = DoubleArray(n) { i ->
        val input: TouchInput = touch ?: return@DoubleArray 1.0
        val hit: Char = this.typed[i].let { c -> if (input.centreOf(c) == null) Accents.baseOf(c) ?: c else c }
        max(1.0, input.keys.keys.maxOfOrNull { key -> errors.keyRatio(input, i, hit, key) ?: 1.0 } ?: 1.0)
    }

    /**
     * [gain]`[i]` = Σ ln [positionRatio] ab Stelle i: so viel kann der Rest des Getippten höchstens gewinnen (ein gleicher Buchstabe kostet 0,
     *     jeder Schritt sonst höchstens ln Verhältnis).  WHY: macht die Schranke eines Wortanfangs zu einer sicheren Schranke für jedes Wortende.
     */
    val gain: DoubleArray = DoubleArray(n + 1).also { g -> (n - 1 downTo 0).forEach { i -> g[i] = g[i + 1] + ln(positionRatio[i]) } }

    /** Getipptes Zeichen an Stelle [i] statt [meant] ([before]: Buchstabe davor im Gemeinten). */
    fun replaced(i: Int, meant: Char, before: Char): Double = memo.getOrPut(key(REPLACED, i, meant, before)) {
        val typedChar: Char = typed[i]
        val ratio: Double? = touch?.let { errors.keyRatio(it, i, typedChar, meant) }
        when {
            ratio != null -> -ln(ratio)
            Accents.baseOf(meant) != null && touch?.centreOf(meant) == null -> -ln(positionRatio[i])
            else -> cost(errors.stepFactor(touch, Edit.Replaced(typedChar, meant, before), i))
        }
    }

    /** [replaced] für jede Stelle.  WHY Zeile: die Suche fragt je Spalte alle Stellen; eine Abfrage statt n. */
    fun replacedRow(meant: Char, before: Char): DoubleArray =
        rows.getOrPut(key(REPLACED, 0, meant, before)) { DoubleArray(n) { i -> if (typed[i] == meant) 0.0 else replaced(i, meant, before) } }

    /** [extra] für jede Stelle, wie [replacedRow]. */
    fun extraRow(before: Char): DoubleArray = rows.getOrPut(key(EXTRA, 0, before, before)) { DoubleArray(n) { i -> extra(i, before) } }

    fun omitted(meant: Char, before: Char): Double = memo.getOrPut(key(OMITTED, 0, meant, before)) { learned(Edit.Omitted(meant, before)) }

    /**
     * Zeichen an Stelle [i] zu viel nach [before], für jedes Zeichen danach ([ErrorModel.extraBound]).  WHY ohne "danach": so gilt eine Spalte
     *     für alle Kinder eines Knotens; je Paar (davor, danach) gerechnet waren es die teuersten eigenen Methoden (LagTest 2027-01-01).
     */
    fun extra(i: Int, before: Char): Double =
        memo.getOrPut(key(EXTRA, 0, typed[i], before)) { cost(errors.extraBound(typed[i], before, touch)) }

    fun swapped(first: Char, second: Char, before: Char): Double =
        memo.getOrPut(key(SWAPPED, first.code, second, before)) { learned(Edit.Swapped(first, second, before)) }

    /** [meant] als [written] umschrieben ([Typos.TRANSCRIPTIONS]; [written] folgt aus [meant]). */
    fun transcribed(written: String, meant: Char, before: Char): Double =
        memo.getOrPut(key(TRANSCRIBED, 0, meant, before)) { learned(Edit.Transcribed(written, meant, before)) }

    /** WHY Stelle 0: diese Schritte hängen an keinem Fingerpunkt ([ErrorModel.stepFactor]). */
    private fun learned(edit: Edit): Double = cost(errors.stepFactor(touch, edit, 0))

    /** Schlüssel: Art (3 Bit), Zahl (16 Bit), zwei Zeichen (je 16 Bit).  WHY Zahl statt Objekt: die Suche fragt je Zelle, ohne Objekte ist sie ≈ 3-mal schneller. */
    private fun key(kind: Long, number: Int, a: Char, b: Char): Long =
        (kind shl 48) or (number.toLong() shl 32) or (a.code.toLong() shl 16) or b.code.toLong()

    private fun cost(rate: Double): Double = -ln(min(1.0, rate * followUp))

    private companion object {
        const val REPLACED: Long = 0
        const val OMITTED: Long = 1
        const val EXTRA: Long = 2
        const val SWAPPED: Long = 3
        const val TRANSCRIBED: Long = 4
    }
}

/** Long -> Double ohne Objekte je Eintrag (offene Adressierung).  WHY: [TypoSteps] fragt je Tastendruck bis zu Hunderttausende Schritte. */
private class LongDoubleMap {
    private var keys = LongArray(INITIAL)
    private var values = DoubleArray(INITIAL)
    private var used = BooleanArray(INITIAL)
    private var size = 0

    /** WHY inline: ohne Objekt je Aufruf; [compute] fragt nur das Fehler-Modell, nie diese Tabelle, der Platz bleibt also gültig. */
    inline fun getOrPut(key: Long, compute: () -> Double): Double {
        val slot: Int = find(key)
        if (used[slot]) return values[slot]
        val value: Double = compute()
        put(slot, key, value)
        if (size * 2 > keys.size) grow()
        return value
    }

    /** Platz von [key] oder der freie Platz, an den er gehört. */
    fun find(key: Long): Int {
        var slot: Int = ((key * MIX) ushr 40).toInt() and (keys.size - 1)
        while (used[slot] && keys[slot] != key) slot = (slot + 1) and (keys.size - 1)
        return slot
    }

    fun put(slot: Int, key: Long, value: Double) {
        keys[slot] = key
        values[slot] = value
        used[slot] = true
        size++
    }

    fun grow() {
        val oldKeys: LongArray = keys
        val oldValues: DoubleArray = values
        val oldUsed: BooleanArray = used
        keys = LongArray(oldKeys.size * 2)
        values = DoubleArray(oldKeys.size * 2)
        used = BooleanArray(oldKeys.size * 2)
        size = 0
        oldKeys.indices.filter { oldUsed[it] }.forEach { put(find(oldKeys[it]), oldKeys[it], oldValues[it]) }
    }

    private companion object {
        const val INITIAL: Int = 1024
        const val MIX: Long = -7046029254386353131L
    }
}
