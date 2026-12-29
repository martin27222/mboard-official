// WHAT: Tastenwahl nach Wahrscheinlichkeit: welcher Buchstabe war bei diesem Fingerpunkt am wahrscheinlichsten gemeint?
// WHY: das Original wählt allein nach dem Tasten-Rechteck; ein persönlicher Versatz (z.B. "b" immer zu tief) erzeugt so Tippfehler,
//     die erst die Autokorrektur wieder reparieren muss.  Vorgabe Nutzer: Versatz und Streuung schon bei der Tastenwahl nutzen.
// Rechnung (Satz von Bayes): P(k | Punkt) = Dichte(Punkt | k) × P(k) ÷ Σ_j Dichte(Punkt | j) × P(j).  Formeln: README_MBOARD_MODELL_VERTIPPEN.md.
package io.github.martin27222.mboard.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln

/** Warum die Taste gewählt wurde (fürs Debug-Log und für Tests). */
enum class KeyChoiceReason {
    /** Fingerpunkt im Kern der getroffenen Taste: sie gilt immer. */
    CORE,

    /** Kein anderer Buchstabe in Reichweite. */
    ONLY_KEY,

    /** Höchste Wahrscheinlichkeit unter den Buchstaben in Reichweite. */
    PROBABILITY,
}

/**
 * Ergebnis der Tastenwahl.  [hit] = Taste nach dem Rechteck des Originals, [chosen] = gewählte Taste (beide klein).
 * [posteriors]: P(Taste | Punkt) je Buchstabe in Reichweite; leer bei [KeyChoiceReason.CORE].
 */
data class KeyChoiceResult(val hit: Char, val chosen: Char, val reason: KeyChoiceReason, val posteriors: Map<Char, Double>) {
    val changed: Boolean get() = chosen != hit
}

/**
 * Ein Tipp für die Tastenwahl, in Tasten-Einheiten.
 * [point]: Fingerpunkt im Koordinaten-System der Tasten-Rechtecke; dasselbe speichert das Original je Zeichen (gelernte Versätze).
 * [hit]: Zeichen der getroffenen Taste (Buchstabe klein, [FingerOffsets.SPACE], [FingerOffsets.PERIOD]).
 * [prev]: Taste davor ([FingerOffsets.prevKey]); null = unbekannt (nur Stufe 1).
 * [keys]: Mitte jeder wählbaren Taste.  [halfSpans]: je Taste aus [FingerOffsets.HORIZONTAL_UNMEASURED] die halbe Breite über eine
 *     Normaltaste hinaus (Leertaste 5 Tasten breit → 2); waagerecht zählt dort nur der Abstand außerhalb dieser Spanne.
 */
data class KeyChoiceInput(
    val point: KeyPoint,
    val hit: Char,
    val prev: Char?,
    val keys: Map<Char, KeyPoint>,
    val halfSpans: Map<Char, Double> = emptyMap(),
)

/** Reine Entscheidung, ohne Zustand.  Daten kommen als Funktionen herein (testbar ohne Datenbank). */
object KeyChoice {
    /**
     * Nur Buchstaben, deren Mitte höchstens so weit (in Tasten) vom Fingerpunkt liegt, kommen in Frage.
     * WHY 1,5: wie [FingerOffsets.PLAUSIBLE_TAP]; weiter entfernte Tasten haben bei jeder gelernten Streuung keine nennenswerte Dichte.
     */
    const val REACH: Double = 1.5

    /**
     * [model]: Glockenkurve je Buchstabe nach [KeyChoiceInput.prev] ([FingerOffsets.model]).
     * [prior]: P(Buchstabe) für die Buchstaben in Reichweite ([KeyPrior.of]); muss für jeden Buchstaben in Reichweite einen Wert > 0 haben.
     */
    fun choose(input: KeyChoiceInput, model: (Char) -> TapModel, prior: (Char) -> Double, config: CoreConfig): KeyChoiceResult {
        val hit: KeyPoint = gap(input, input.hit)
        val core: Double = config.keyChoiceCore
        if (abs(hit.x) <= core && abs(hit.y) <= core) {
            return KeyChoiceResult(input.hit, input.hit, KeyChoiceReason.CORE, emptyMap())
        }
        val inReach: List<Char> = input.keys.keys.filter { key ->
            val gap: KeyPoint = gap(input, key)
            key == input.hit || hypot(gap.x, gap.y) <= REACH
        }.sorted()
        if (inReach.size == 1) return KeyChoiceResult(input.hit, input.hit, KeyChoiceReason.ONLY_KEY, mapOf(input.hit to 1.0))
        // WHY Logarithmus: weit entfernte Punkte unterlaufen sonst zu 0 ÷ 0
        val logWeights: Map<Char, Double> = inReach.associateWith { key ->
            val tap: TapModel = model(key)
            val p: Double = prior(key)
            require(p > 0.0) { "prior of '$key' must be > 0, was $p" }
            logLikelihood(input, key, tap) + ln(p)
        }
        val max: Double = logWeights.values.max()
        val unnormalized: Map<Char, Double> = logWeights.mapValues { (_, w) -> exp(w - max) }
        val total: Double = unnormalized.values.sum()
        val posteriors: Map<Char, Double> = unnormalized.mapValues { (_, w) -> w / total }
        // WHY Gleichstand -> getroffene Taste: am wenigsten Änderung gegenüber dem Original
        val best: Char = posteriors.entries.maxWith(compareBy<Map.Entry<Char, Double>> { it.value }.thenBy { if (it.key == input.hit) 1 else 0 }).key
        return KeyChoiceResult(input.hit, best, KeyChoiceReason.PROBABILITY, posteriors)
    }

    /**
     * Abstand Fingerpunkt − Tastenmitte je Achse; bei breiten Tasten ([KeyChoiceInput.halfSpans]) waagerecht nur der Teil außerhalb der Spanne.
     * WHY: auf der Leertaste ist jeder Punkt gleich gut; erst neben ihr fällt die Wahrscheinlichkeit ab.
     */
    private fun gap(input: KeyChoiceInput, key: Char): KeyPoint {
        val centre: KeyPoint = input.keys[key] ?: error("key '$key' has no centre")
        return KeyGap.of(input.point, centre, input.halfSpans[key] ?: 0.0)
    }

    /**
     * Logarithmus der Dichte (ohne den gemeinsamen Faktor 1 ÷ 2π, wie [ErrorModel.logDensity]).
     * Breite Taste waagerecht: gleich verteilt über die Spanne, daneben Glockenkurve mit der Gesamtstreuung ([TapModel.base]), ohne Versatz;
     * normiert auf ihre Fläche: Dichte = exp(−½ (Abstand außerhalb ÷ σ)²) ÷ (2 × Spanne + √(2π) σ).
     * WHY normiert: Tipps auf die Leertaste verteilen sich auf ihre ganze Breite, je Stelle ist die Dichte kleiner (sonst bevorzugt).
     * WHY ohne Versatz: waagerecht wird nicht gelernt ([FingerOffsets.HORIZONTAL_UNMEASURED]).  Gleichverteilung über die Spanne: **Annahme**.
     */
    private fun logLikelihood(input: KeyChoiceInput, key: Char, tap: TapModel): Double {
        val gap: KeyPoint = gap(input, key)
        val span: Double = input.halfSpans[key] ?: return ErrorModel.logDensity(gap, KeyPoint(tap.offset.x, tap.offset.y), tap.spread)
        return ErrorModel.logDensitySpanned(KeyPoint(gap.x, gap.y - tap.offset.y), span, KeySpread(tap.base.sdX, tap.spread.sdY))
    }
}

/**
 * P(Buchstabe) für die Tastenwahl, Vorgabe Nutzer: halb gemessene Häufigkeit nach dem Buchstaben davor, halb Gleichverteilung.
 * WHY halb gleichverteilt: Unterschiede zwischen Sprachen (und Lücken der eigenen Zählung) wiegen weniger.
 * Gemessene Häufigkeit = (gemeint nach davor + [CoreConfig.keyChoicePriorSmoothing] × Anteil allein) ÷ (Summe nach davor + Glättung);
 * Anteil allein = (gemeint + 1) ÷ (Summe + Anzahl Buchstaben).  WHY Glättung: nach seltenem Buchstaben davor fast keine Daten.
 * Taste davor unbekannt: gemessene Häufigkeit = Anteil allein.
 */
object KeyPrior {
    /**
     * [letters]: Buchstaben der Tastatur (klein, Nenner der Gleichverteilung).  [prev]: Taste davor; [FingerOffsets.WORD_START] und
     * [FingerOffsets.SHIFT] zählen als Wortanfang ([Typos.START]); null = unbekannt.  [points]: Punkte eines Schlüssels von [MeantCounts].
     */
    fun of(letters: Set<Char>, prev: Char?, points: (String) -> Double, config: CoreConfig): Map<Char, Double> {
        if (letters.isEmpty()) return emptyMap()
        val alone: Map<Char, Double> = letters.associateWith { points(MeantCounts.letterKey(it)) }
        val aloneTotal: Double = alone.values.sum()
        val before: Char? = when (prev) {
            null -> null
            FingerOffsets.WORD_START, FingerOffsets.SHIFT -> Typos.START
            else -> prev.lowercaseChar()
        }
        val afterBefore: Map<Char, Double> = letters.associateWith { letter -> before?.let { points(MeantCounts.contextKey(letter, it)) } ?: 0.0 }
        val afterTotal: Double = afterBefore.values.sum()
        // WHY Glättung 1 bei unbekannter Taste davor: mit leerer Zählung ergibt die Formel genau den Anteil allein
        val smoothing: Double = if (before == null) 1.0 else config.keyChoicePriorSmoothing
        val uniformShare: Double = config.keyChoicePriorUniform
        return letters.associateWith { letter ->
            val aloneShare: Double = (alone.getValue(letter) + 1.0) / (aloneTotal + letters.size)
            val measured: Double = (afterBefore.getValue(letter) + smoothing * aloneShare) / (afterTotal + smoothing)
            (1.0 - uniformShare) * measured + uniformShare / letters.size
        }
    }
}

/**
 * Ergebnis-Zähler der Tastenwahl (Einstellungen): wie oft sie anders wählte als das Rechteck und ob das stimmte.
 * WHY: Nutzen ist unbelegt (README_MBOARD_CORE.md); ohne Zähler ist der Schalter nicht bewertbar.
 */
object KeyChoiceOutcome {
    /** Gewählt, Buchstabe stand im übernommenen Wort an derselben Stelle. */
    const val KEPT: String = "key_choice_kept"

    /** Gewählt, übernommen wurde stattdessen der Buchstabe der getroffenen Taste (Korrektur oder von Hand neu getippt). */
    const val UNDONE: String = "key_choice_undone"

    /** Anders gewählt als das Rechteck, je getipptem Buchstaben (auch ohne späteres Urteil). */
    const val CHANGED: String = "key_choice_changed"

    /**
     * Urteil je geänderter Stelle eines übernommenen Worts; [marks] je Zeichen-Index des Getippten die Wahl (null = unverändert).
     * Nur bei gleicher Länge von [typed] und [committed] (sonst ist die Stelle nicht zuordenbar) und nur, solange das Getippte an der
     * Stelle noch den gewählten Buchstaben zeigt.
     */
    fun judge(typed: String, committed: String, marks: List<KeyChoiceResult?>): List<String> {
        if (typed.length != committed.length) return emptyList()
        return marks.withIndex().mapNotNull { (index, mark) ->
            if (mark == null || !mark.changed || index >= typed.length) return@mapNotNull null
            if (typed[index].lowercaseChar() != mark.chosen) return@mapNotNull null
            when (committed[index].lowercaseChar()) {
                mark.chosen -> KEPT
                mark.hit -> UNDONE
                else -> null
            }
        }
    }

    /** Gewählter Buchstabe gelöscht und an derselben Stelle der Buchstabe der getroffenen Taste getippt: Wahl war falsch. */
    fun retypedAsHit(mark: KeyChoiceResult?, newLetter: Char): Boolean =
        mark != null && mark.changed && newLetter.lowercaseChar() == mark.hit
}
