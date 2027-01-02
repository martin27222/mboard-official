// WHAT: Persönlicher Finger-Versatz: wo der Finger je Taste im Mittel neben der Tastenmitte aufkommt, gelernt aus bestätigten Wörtern.
// WHY: Tastatur und eigener Tipp-Ort rechnen mit der Tastenmitte; ein fester persönlicher Versatz (z.B. immer etwas
//     zu weit rechts) macht Fingerpunkte scheinbar ungenau.  Zurückgeschobener Punkt = näher an der gemeinten Taste.
// Rechnung (mit dem Nutzer abgestimmt, README_MBOARD_FINGERPUNKT.md): 3 Stufen von grob nach fein, jede nur zum Anteil w genutzt.
package io.github.martin27222.mboard.core

import kotlin.math.hypot
import kotlin.math.sqrt

/** Haltung: Hoch- und Querformat werden getrennt gelernt.  WHY: andere Handhaltung, andere Tastengröße. */
enum class Posture { PORTRAIT, LANDSCAPE }

/** Kontext eines Tipps: Haltung, Taste davor ([FingerOffsets.WORD_START] am Wortanfang) und gemeinte Taste (Buchstaben klein). */
data class FingerKey(val posture: Posture, val prev: Char, val key: Char)

/**
 * Summen der Versätze (Fingerpunkt − Tastenmitte, in Tasten) für Mittelwert und Streuung.
 * WHY Summen: Zurücknehmen = abziehen.  WHY [n] als Double: Verblassen verkleinert alle Summen anteilig.
 */
data class FingerStats(val n: Double, val sumX: Double, val sumY: Double, val sumXX: Double, val sumYY: Double) {
    operator fun plus(other: FingerStats): FingerStats =
        FingerStats(n + other.n, sumX + other.sumX, sumY + other.sumY, sumXX + other.sumXX, sumYY + other.sumYY)

    operator fun minus(other: FingerStats): FingerStats =
        FingerStats(n - other.n, sumX - other.sumX, sumY - other.sumY, sumXX - other.sumXX, sumYY - other.sumYY)

    fun scaled(factor: Double): FingerStats = FingerStats(n * factor, sumX * factor, sumY * factor, sumXX * factor, sumYY * factor)

    val meanX: Double get() = if (n > 0.0) sumX / n else 0.0
    val meanY: Double get() = if (n > 0.0) sumY / n else 0.0

    /** Streuung² um den eigenen Mittelwert; WHY ≥ 0: Rundung beim Abziehen. */
    val varX: Double get() = if (n > 0.0) (sumXX / n - meanX * meanX).coerceAtLeast(0.0) else 0.0
    val varY: Double get() = if (n > 0.0) (sumYY / n - meanY * meanY).coerceAtLeast(0.0) else 0.0

    companion object {
        val ZERO: FingerStats = FingerStats(0.0, 0.0, 0.0, 0.0, 0.0)

        fun of(dx: Double, dy: Double): FingerStats = FingerStats(1.0, dx, dy, dx * dx, dy * dy)
    }
}

data class FingerRow(val key: FingerKey, val stats: FingerStats)

interface FingerSink {
    fun upsert(row: FingerRow)
    fun delete(key: FingerKey)
    fun deleteAll()
}

/** Ein gelernter Tipp: Kontext und Versatz vom Rohpunkt zur Mitte der gemeinten Taste (in Tasten). */
data class TapSample(val key: FingerKey, val dx: Double, val dy: Double)

/**
 * Eine Stufe der Rechnung (fürs Protokoll und die ausführliche Versatz-Ansicht), je Achse: Anzahl Tipps, Mittelwert und Streuung
 * der Tipps dieser Stufe ([sdX]/[sdY]), Anteil w, Versatz danach und Streuung danach ([spreadX]/[spreadY], mit der davor aufgefüllt).
 */
data class OffsetLevel(
    val level: Int,
    val n: Double,
    val meanX: Double,
    val meanY: Double,
    val weightX: Double,
    val weightY: Double,
    val offsetX: Double,
    val offsetY: Double,
    val sdX: Double,
    val sdY: Double,
    val spreadX: Double,
    val spreadY: Double,
)

/** Versatz, um den der Fingerpunkt zurückgeschoben wird (in Tasten), mit Rechenweg. */
data class OffsetEstimate(val x: Double, val y: Double, val levels: List<OffsetLevel>, val capped: Boolean) {
    companion object {
        /** Kein Versatz (Baustein aus oder keine Daten). */
        val NONE: OffsetEstimate = OffsetEstimate(0.0, 0.0, emptyList(), capped = false)
    }
}

/**
 * Glockenkurve der Tipps auf eine Taste: Mitte = Tastenmitte + [offset], Streuung [spread] (je Achse, in Tasten).
 * [base]: Gesamtstreuung der Haltung (Streuung einer Taste ohne eigene Tipps); für die waagerechte Achse der Leertaste ([FingerOffsets.SPACE]).
 */
data class TapModel(val offset: OffsetEstimate, val spread: KeySpread, val base: KeySpread)

/** Übersicht je Taste für die Einstellungen: Tipps, Glockenkurve der Stufe 1 ([model]), Streuung und je Taste davor ([prevs], meiste Tipps zuerst). */
data class FingerKeySummary(
    val key: Char,
    val n: Double,
    val model: TapModel,
    val sdX: Double,
    val sdY: Double,
    val prevs: List<FingerPrevSummary>,
)

/** Je Taste davor: eigene Tipps und Mittelwert (Stufe 3) und die Glockenkurve, die beim Tippen wirkt ([model], alle Stufen). */
data class FingerPrevSummary(val prev: Char, val n: Double, val meanX: Double, val meanY: Double, val model: TapModel)

/** Reine Rechnung (ohne Zustand), einzeln testbar. */
object FingerMath {
    /**
     * Streuung einer Stufe wird mit der Gesamtstreuung aufgefüllt, als wären es so viele Tipps.
     * WHY: 3 zufällig gleiche Tipps hätten Streuung 0 und gälten sonst als "sehr sicher".
     */
    const val PRIOR_TAPS: Double = 10.0

    /** Unter dieser Gesamtstreuung² gilt das Verhältnis der Streuungen als 1.  WHY: Division durch 0 bei fehlenden Daten. */
    private const val MIN_VARIANCE: Double = 1e-9

    /**
     * Anteil w = n ÷ (n + K × σ²_Stufe ÷ σ²_gesamt), σ²_Stufe aufgefüllt mit [PRIOR_TAPS] × σ²_gesamt.
     * [halfTaps] = K: bei normaler Streuung wird nach K Tipps die Hälfte genutzt; 0 = sofort ganz.
     */
    fun weight(n: Double, variance: Double, totalVariance: Double, halfTaps: Double): Double {
        if (n <= 0.0) return 0.0
        val pooled: Double = pooled(n, variance, totalVariance)
        val ratio: Double = if (totalVariance <= MIN_VARIANCE) 1.0 else pooled / totalVariance
        return n / (n + halfTaps * ratio)
    }

    /** Streuung² aus [n] Tipps mit [variance], aufgefüllt mit [PRIOR_TAPS] Tipps der Streuung² [prior]. */
    fun pooled(n: Double, variance: Double, prior: Double): Double = (n * variance + PRIOR_TAPS * prior) / (n + PRIOR_TAPS)

    /** Versatz dieser Stufe = Versatz darunter + w × (Mittelwert − Versatz darunter). */
    fun shrink(parent: Double, mean: Double, weight: Double): Double = parent + weight * (mean - parent)

    /** Gesamtstreuung² je Achse: Streuung jeder Taste um ihren eigenen Mittelwert, über alle Tipps gemittelt. */
    fun pooledVariance(perKey: Collection<FingerStats>): Pair<Double, Double> {
        val n: Double = perKey.sumOf { it.n }
        if (n <= 0.0) return Pair(0.0, 0.0)
        return Pair(perKey.sumOf { it.varX * it.n } / n, perKey.sumOf { it.varY * it.n } / n)
    }
}

class FingerOffsets(rows: List<FingerRow>, private val sink: FingerSink) {
    private val table: MutableMap<FingerKey, FingerStats> = rows.associate { it.key to it.stats }.toMutableMap()

    /**
     * Versatz für einen Tipp auf [key] nach [prev] ([WORD_START] am Wortanfang; null = nur Stufe 1, z.B. Übersicht).
     * Stufe 1 = Taste allein, 2 = Taste nach [prev] oder einer Nachbartaste von [prev] (Umkreis [CoreConfig.fingerNeighbourRadius]),
     * 3 = Taste nach genau [prev].  Stufe 2 entfällt, wenn [prev] keine Taste hat (Wortanfang, Shift, Zeichen aus dem Aufklapp-Menü).
     */
    @Synchronized
    fun estimate(posture: Posture, prev: Char?, key: Char, keys: Map<Char, KeyPoint>, config: CoreConfig): OffsetEstimate =
        modelOf(stagesOf(posture, prev, key, keys, config), config, config.probability.defaultSpread).offset

    /**
     * Glockenkurve eines Tipps auf [key] nach [prev] für die Tastenwahl ([KeyChoice]): Mitte = Versatz aus allen Stufen ([estimate]),
     * Streuung je Achse Stufe für Stufe aufgefüllt ([FingerMath.pooled]): Gesamtstreuung mit [defaultSpread], dann jede Stufe mit der davor.
     * WHY Streuung je Stufe (Vorgabe Nutzer): nach manchen Tasten trifft der Finger ruhiger als im Mittel der Taste.
     * Stufe 1 ergibt dieselbe Streuung wie [spreads] (eine Rechnung für Tastenwahl und Fehler-Modell).
     */
    @Synchronized
    fun model(posture: Posture, prev: Char?, key: Char, keys: Map<Char, KeyPoint>, config: CoreConfig, defaultSpread: Double): TapModel =
        modelOf(stagesOf(posture, prev, key, keys, config), config, defaultSpread)

    /** Stufen 1 bis 3 eines Tipps samt Gesamtstreuung der Haltung (gemeinsame Grundlage von [estimate] und [model]). */
    private class Stages(val list: List<Pair<Int, FingerStats>>, val totalN: Double, val totalVarX: Double, val totalVarY: Double)

    private fun stagesOf(posture: Posture, prev: Char?, key: Char, keys: Map<Char, KeyPoint>, config: CoreConfig): Stages {
        val ofPosture: List<Map.Entry<FingerKey, FingerStats>> = table.entries.filter { it.key.posture == posture }
        val perKey: Collection<FingerStats> = ofPosture.filter { it.key.key !in HORIZONTAL_UNMEASURED }.groupBy({ it.key.key }, { it.value })
            .values.map { list -> list.fold(FingerStats.ZERO) { sum, s -> sum + s } }
        val (totalVarX, totalVarY) = FingerMath.pooledVariance(perKey)
        val ofKey: List<Map.Entry<FingerKey, FingerStats>> = ofPosture.filter { it.key.key == key }
        val neighbours: Set<Char>? = prev?.let { p -> neighboursOf(p, keys, config.fingerNeighbourRadius) }
        val list: List<Pair<Int, FingerStats>> = listOfNotNull(
            Pair(1, sum(ofKey) { true }),
            neighbours?.let { set -> Pair(2, sum(ofKey) { it in set }) },
            prev?.let { p -> Pair(3, sum(ofKey) { it == p }) },
        )
        return Stages(list, perKey.sumOf { it.n }, totalVarX, totalVarY)
    }

    /**
     * Versatz und Streuung Stufe für Stufe in EINER Rechnung (WHY: Protokoll, Ansicht und Tastenwahl zeigen dieselben Werte).
     * Streuung: Gesamtstreuung mit [defaultSpread] aufgefüllt, dann jede Stufe mit der davor ([FingerMath.pooled]).
     */
    private fun modelOf(stages: Stages, config: CoreConfig, defaultSpread: Double): TapModel {
        val prior: Double = defaultSpread * defaultSpread
        val baseX: Double = FingerMath.pooled(stages.totalN, stages.totalVarX, prior)
        val baseY: Double = FingerMath.pooled(stages.totalN, stages.totalVarY, prior)
        var x = 0.0
        var y = 0.0
        var varX: Double = baseX
        var varY: Double = baseY
        val levels: List<OffsetLevel> = stages.list.map { (level, stats) ->
            val weightX: Double = FingerMath.weight(stats.n, stats.varX, stages.totalVarX, config.fingerHalfTaps)
            val weightY: Double = FingerMath.weight(stats.n, stats.varY, stages.totalVarY, config.fingerHalfTaps)
            x = FingerMath.shrink(x, stats.meanX, weightX)
            y = FingerMath.shrink(y, stats.meanY, weightY)
            varX = FingerMath.pooled(stats.n, stats.varX, varX)
            varY = FingerMath.pooled(stats.n, stats.varY, varY)
            OffsetLevel(level, stats.n, stats.meanX, stats.meanY, weightX, weightY, x, y, sqrt(stats.varX), sqrt(stats.varY), sqrt(varX), sqrt(varY))
        }
        val spread = KeySpread(sqrt(varX), sqrt(varY))
        val base = KeySpread(sqrt(baseX), sqrt(baseY))
        val length: Double = hypot(x, y)
        if (length <= config.fingerMaxShift) return TapModel(OffsetEstimate(x, y, levels, capped = false), spread, base)
        val factor: Double = config.fingerMaxShift / length
        return TapModel(OffsetEstimate(x * factor, y * factor, levels, capped = true), spread, base)
    }

    /** Lernt [samples]; übersteigt eine Taste [CoreConfig.fingerMaxTapsPerKey] um mehr als 10 %, werden ihre Tipps anteilig auf die Grenze verkleinert. */
    @Synchronized
    fun add(samples: List<TapSample>, config: CoreConfig) {
        samples.forEach { sample -> put(sample.key, (table[sample.key] ?: FingerStats.ZERO) + FingerStats.of(sample.dx, sample.dy)) }
        samples.map { Pair(it.key.posture, it.key.key) }.distinct().forEach { (posture, key) ->
            val entries: List<Map.Entry<FingerKey, FingerStats>> = table.entries.filter { it.key.posture == posture && it.key.key == key }.toList()
            val n: Double = entries.sumOf { it.value.n }
            // WHY Spielraum: sonst würden ab der Grenze bei jedem Wort alle Einträge der Taste neu geschrieben
            if (n > config.fingerMaxTapsPerKey * (1.0 + FADE_HEADROOM)) {
                val factor: Double = config.fingerMaxTapsPerKey / n
                entries.forEach { put(it.key, it.value.scaled(factor)) }
            }
        }
    }

    /**
     * Umkehrung von [add] (Wort gelöscht oder Korrektur zurückgenommen).
     * Nach dem Verblassen bleibt ein kleiner Rest ungenau; Einträge unter [MIN_TAPS] Tipps werden gelöscht.
     */
    @Synchronized
    fun subtract(samples: List<TapSample>) {
        samples.forEach { sample ->
            val current: FingerStats = table[sample.key] ?: return@forEach
            val next: FingerStats = current - FingerStats.of(sample.dx, sample.dy)
            if (next.n < MIN_TAPS) {
                table.remove(sample.key)
                sink.delete(sample.key)
            } else {
                put(sample.key, next)
            }
        }
    }

    @Synchronized
    fun clear() {
        table.clear()
        sink.deleteAll()
    }

    /**
     * Je Taste der [posture]: Anzahl Tipps, Versatz der Stufe 1, Streuung und je Taste davor; nach Taste sortiert.
     * [keys] leer = Stufe 2 fehlt im wirksamen Versatz je Taste davor (Tastenlage unbekannt).
     */
    @Synchronized
    fun summary(posture: Posture, keys: Map<Char, KeyPoint>, config: CoreConfig): List<FingerKeySummary> =
        table.entries.filter { it.key.posture == posture }.groupBy { it.key.key }
            .map { (key, entries) ->
                val stats: FingerStats = entries.fold(FingerStats.ZERO) { sum, e -> sum + e.value }
                val prevs: List<FingerPrevSummary> = entries.sortedByDescending { it.value.n }.map { e ->
                    FingerPrevSummary(e.key.prev, e.value.n, e.value.meanX, e.value.meanY, model(posture, e.key.prev, key, keys, config, config.probability.defaultSpread))
                }
                FingerKeySummary(key, stats.n, model(posture, null, key, keys, config, config.probability.defaultSpread), sqrt(stats.varX), sqrt(stats.varY), prevs)
            }
            .sortedBy { it.key }

    /**
     * Streuung je Taste der [posture] für die Glockenkurve des Wahrscheinlichkeitsmodells ([ErrorModel]).
     * Zweistufig aufgefüllt wie beim Versatz ([FingerMath.PRIOR_TAPS]): Gesamtstreuung mit [defaultSpread], Taste mit der Gesamtstreuung.
     * WHY auffüllen: 3 zufällig gleiche Tipps hätten Streuung 0 -> Glockenkurve beliebig schmal.
     */
    @Synchronized
    fun spreads(posture: Posture, defaultSpread: Double): KeySpreads {
        val perKey: Map<Char, FingerStats> = table.entries.filter { it.key.posture == posture && it.key.key !in HORIZONTAL_UNMEASURED }
            .groupBy({ it.key.key }, { it.value })
            .mapValues { (_, list) -> list.fold(FingerStats.ZERO) { sum, s -> sum + s } }
        val totalN: Double = perKey.values.sumOf { it.n }
        val (totalVarX, totalVarY) = FingerMath.pooledVariance(perKey.values)
        val prior: Double = defaultSpread * defaultSpread
        val baseX: Double = FingerMath.pooled(totalN, totalVarX, prior)
        val baseY: Double = FingerMath.pooled(totalN, totalVarY, prior)
        val spreads: Map<Char, KeySpread> = perKey.mapValues { (_, s) ->
            KeySpread(sqrt(FingerMath.pooled(s.n, s.varX, baseX)), sqrt(FingerMath.pooled(s.n, s.varY, baseY)))
        }
        return KeySpreads(spreads, KeySpread(sqrt(baseX), sqrt(baseY)))
    }

    /** Anzahl gelernter Tipps je Haltung (gerundet). */
    @Synchronized
    fun taps(posture: Posture): Double = table.entries.filter { it.key.posture == posture }.sumOf { it.value.n }

    private fun put(key: FingerKey, stats: FingerStats) {
        table[key] = stats
        sink.upsert(FingerRow(key, stats))
    }

    private fun sum(entries: List<Map.Entry<FingerKey, FingerStats>>, prevMatches: (Char) -> Boolean): FingerStats =
        entries.filter { prevMatches(it.key.prev) }.fold(FingerStats.ZERO) { total, entry -> total + entry.value }

    companion object {
        /** Kontext "Wortanfang": Finger kommt meist von der Leertaste. */
        const val WORD_START: Char = ' '

        /** Leertaste als gemeinte Taste (Tastenwahl).  Gleiches Zeichen wie [WORD_START]: als Taste davor bedeutet es "kam von der Leertaste". */
        const val SPACE: Char = ' '

        /** Punkt als gemeinte Taste (Tastenwahl). */
        const val PERIOD: Char = '.'

        /**
         * Wählbare Tasten außer Buchstaben (Tastenwahl).  Für die Nachbarn der Taste davor (Stufe 2) zählen nur Buchstaben.
         * WHY: mit der Leertaste in der Tastenliste bekäme der Wortanfang ([WORD_START] = Leerzeichen) eine Stufe 2, und
         *     Wortanfangs-Tipps zählten als Nachbar-Daten von c/v/b/n; Korrektur und Lernen rechnen ohne sie.
         */
        val SEPARATOR_KEYS: Set<Char> = setOf(SPACE, PERIOD)

        /**
         * Tasten ohne gemessene Waagerechte: gelernt wird nur der senkrechte Versatz (x = 0).
         * WHY: die Leertaste ist mehrere Tasten breit, ein Versatz zur Mitte sagt nichts; jeder Punkt auf ihr ist gleich gut.
         * WHY aus der Gesamtstreuung ausgeschlossen: x = 0 würde sie künstlich verkleinern.
         */
        val HORIZONTAL_UNMEASURED: Set<Char> = setOf(SPACE)

        /** Kontext "nach Shift": Buchstabe von Hand großgeschrieben, der Finger kommt von der Shift-Taste (Vorgabe Nutzer). */
        const val SHIFT: Char = '\u21E7'

        /**
         * Taste davor für das [index]-te Zeichen von [typed]: [SHIFT], wenn es nach einem Shift-Tipp getippt wurde ([shifted], beim
         * Tippen erhoben, [prevKeyAtTap]); sonst Zeichen davor bzw. [WORD_START].
         * WHY Shift beim Tippen erhoben statt aus dem Großbuchstaben geschlossen: Umschalt-Automatik und Feststelltaste sind kein
         *     Shift-Tipp; nur die Tastatur weiß das, und Lernen, Versatz und Tastenwahl nutzen so denselben Wert.
         */
        fun prevKey(typed: CharSequence, index: Int, shifted: Boolean): Char = when {
            shifted -> SHIFT
            index == 0 -> WORD_START
            else -> typed[index - 1].lowercaseChar()
        }

        /** Verblassen erst ab Grenze + 10 %. */
        const val FADE_HEADROOM: Double = 0.1

        /** Reste unter einem Zehntel Tipp werden gelöscht. */
        const val MIN_TAPS: Double = 0.1

        /**
         * Tipp weiter als so viele Tasten von der gemeinten Taste: kein Zielfehler, sondern anderer Fehler (z.B. vertauschte
         * Buchstaben "teh" → "the") → nicht lernen.  WHY 1,5: die Nachbartaste liegt 1 Taste entfernt; ein Fehltipp auf sie bleibt drin.
         */
        const val PLAUSIBLE_TAP: Double = 1.5

        /**
         * Taste davor beim Tippen (vor dem Zeichen, [KeyChoice]): [SHIFT] bei von Hand umgeschalteter Tastatur ([manualShift], ohne
         * Feststelltaste), sonst letztes Zeichen von [typedSoFar] bzw. [WORD_START]; null = unbekannt (Cursor im Wort, wieder aufgenommen,
         * Feld ohne Wort-Zusammensetzung).
         * WHY gleiche Regel wie [prevKey]: gelernt und angewendet werden dieselben Stufen.
         */
        fun prevKeyAtTap(typedSoFar: CharSequence?, manualShift: Boolean): Char? = when {
            typedSoFar == null -> null
            manualShift -> SHIFT
            typedSoFar.isEmpty() -> WORD_START
            else -> typedSoFar.last().lowercaseChar()
        }

        /** [prev] und alle Tasten, deren Mitte höchstens [radius] Tasten von der Mitte von [prev] liegt; null, wenn [prev] keine Taste hat. */
        fun neighboursOf(prev: Char, keys: Map<Char, KeyPoint>, radius: Double): Set<Char>? {
            val centre: KeyPoint = keys[prev] ?: return null
            return keys.filter { (_, p) -> hypot(p.x - centre.x, p.y - centre.y) <= radius }.keys
        }

        /**
         * Lernbare Tipps aus einem bestätigten Wort: [typed] und [committed] gleich lang, Buchstaben nur an [Typos.letterForLetter],
         * gemeinte Taste = Buchstabe in [committed], Kontext = Taste davor im Getippten (dort kam der Finger her).
         * WHY auch Fehltipps einer bestätigten Korrektur: nur Treffer zu zählen unterschätzt den Versatz (Tipps über die Grenze fehlten).
         */
        fun samples(typed: String, committed: String, touch: TouchInput): List<TapSample> {
            if (typed.length != committed.length || touch.points.size != typed.length) return emptyList()
            return letterSamples(typed, committed, touch) + listOfNotNull(touch.separator?.let { separatorSample(typed, it, touch.posture) })
        }

        /**
         * Tipp auf Leertaste oder Punkt hinter dem Wort; gelernt zusammen mit dem Wort (bestätigt = Wort bleibt stehen).
         * Taste davor = letzter getippter Buchstabe.  Leertaste: nur senkrecht ([HORIZONTAL_UNMEASURED]).
         */
        private fun separatorSample(typed: String, tap: SeparatorTap, posture: Posture): TapSample? {
            val dx: Double = if (tap.key in HORIZONTAL_UNMEASURED) 0.0 else tap.point.x - tap.centre.x
            val dy: Double = tap.point.y - tap.centre.y
            if (hypot(dx, dy) > PLAUSIBLE_TAP || typed.isEmpty()) return null
            val prev: Char = if (tap.shifted) SHIFT else typed.last().lowercaseChar()
            return TapSample(FingerKey(posture, prev, tap.key), dx, dy)
        }

        private fun letterSamples(typed: String, committed: String, touch: TouchInput): List<TapSample> {
            return Typos.letterForLetter(typed, committed).sorted().mapNotNull { index ->
                val meant: Char = committed[index].lowercaseChar()
                val centre: KeyPoint = touch.keys[meant] ?: return@mapNotNull null
                val raw: KeyPoint = touch.raw(index) ?: return@mapNotNull null
                val dx: Double = raw.x - centre.x
                val dy: Double = raw.y - centre.y
                if (hypot(dx, dy) > PLAUSIBLE_TAP) return@mapNotNull null
                val prev: Char = prevKey(typed, index, touch.shifted.getOrElse(index) { false })
                TapSample(FingerKey(touch.posture, prev, meant), dx, dy)
            }
        }
    }
}
