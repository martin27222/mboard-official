// WHAT: Text eines Protokoll-Eintrags, gleich für Anzeige und "Kopieren".
// WHY: hier statt in Android-Ressourcen: eine Quelle für Liste und Zwischenablage, testbar ohne Android; Debug-Text, keine Übersetzung.
// WHY Englisch + Locale.US: wie die Einstellungen (Vorgabe Nutzer 2026-12-31).
package io.github.martin27222.mboard.core

import java.util.Locale

object DecisionLogText {
    private val LOCALE: Locale = Locale.US

    /** So viele Kandidaten des Wahrscheinlichkeitsmodells je Eintrag (schwerste zuerst).  WHY: bis 20 Vorschläge + eigene Wörter machen den Eintrag sonst unlesbar. */
    private const val PROBABILITY_LINES: Int = 8

    /** So viele wahrscheinlichste Tasten zeigt [keyChoiceLines]. */
    private const val KEY_CHOICE_SHOWN: Int = 3

    /** Erste Zeile: Getipptes → Übernommenes und Art.  [time]: Uhrzeit, von der Android-Seite formatiert. */
    fun title(entry: LogItem, time: String): String =
        "$time  ${entry.typed} → ${entry.committed}  (${kindText(entry.kind)})"

    /** Alle weiteren Zeilen. */
    fun details(entry: LogItem): List<String> = when (entry) {
        is LogEntry -> decidedDetails(entry)
        is MissedEntry -> missedDetails(entry)
    }

    private fun missedDetails(entry: MissedEntry): List<String> = listOf(
        "Decision: none – no calculation for exactly this word was finished when it was accepted (too slow or not calculated)",
        "Last finished calculation: ${entry.lastDecided?.let { "for “$it”" } ?: "none"} | slowest in word ${entry.slowestMicros} µs",
    )

    private fun decidedDetails(entry: LogEntry): List<String> {
        val input: DecisionInput = entry.input
        val original: OriginalView = entry.original
        val head: List<String> = listOf(
            "Decision: ${verdictText(entry.report)}",
            "Computing time: ${entry.decideMicros} µs last key press, ${entry.slowestMicros} µs slowest in word",
            "Typed: ${yesNo(input.typedInDictionary, "in dictionary", "not in dictionary")}" +
                " | Sentence start: ${yesNo(input.atSentenceStart, "yes", "no")} | App: ${appModeText(input.appMode)}",
            "Language: ${sharesText(entry.report.languages)} | Typed word: ${languagesText(entry.typedLanguages)}" +
                " | Previous word: ${input.prevWord?.let { "“$it”" } ?: "none"}",
            "Original: corrects ${yesNo(original.hasCorrection, "yes", "no")}" +
                " | Pre-check ${yesNo(original.allowsCorrection, "allows", "forbids")}" +
                " | Threshold norm. ${original.threshold?.let { num(it.toDouble(), 3) } ?: "off"}" +
                " | Score limit ${original.scoreLimit}",
        )
        val suggestions: List<String> = original.suggestions.mapIndexed { index, s ->
            "  ${index + 1}. ${s.word}  Score ${s.score}  norm. ${num(s.normalizedScore.toDouble(), 3)}  (${s.source})" +
                "  Language ${wordLanguagesText(entry.suggestionLanguages[s.word] ?: WordLanguages(emptyList()))}"
        }
        val own: List<String> = entry.similarOwn.map { o ->
            "  ${o.word}  Distance ${o.distance}  Score ${num(o.score, 2)} (${profileText(o.profile)})"
        }
        return head + keyChoiceLines(input) + fingerLines(input) + tapGapLines(input) +
            "Original suggestions:" + suggestions.ifEmpty { listOf("  none") } +
            probabilityLines(entry.report) +
            "Own similar words (highest score): ${ownBlockText(entry.ownBlock)}" + own.ifEmpty { listOf("  none") }
    }

    /**
     * z.B. "Probability: typed H 1.20e-09 (…) weight 1.20e-09, corrects from 2.40e-09, N 20000" und je Kandidat
     * "  sondern [original rank 1]  typo 6.70e-03 (s for a 0.170 %)  H 2.70e-04 (…)  weight 1.80e-06".
     */
    private fun probabilityLines(report: DecisionReport): List<String> {
        val details: ProbabilityDetails = report.details ?: return listOf("Probability: not calculated (scoring off)")
        val prevText: String = details.prev?.let { ", after \"$it\" (pairs ${num(details.pairsAfterPrev, 2)})" } ?: ""
        val newWords: String = if (details.newWordShares.isEmpty()) "" else
            ", new words " + details.newWordShares.entries.joinToString(", ") { (language, share) -> "$language ${percent(share)}" }
        val typed: String = "Probability (weight = typo × H; H₀ = (own + α × dictionary) ÷ (N + α), " +
            "with previous word (pair − discount + (K + discounts) × H₀) ÷ (pairs + K), plus B × conscious ÷ (N + α)): " +
            "typed ${frequencyText(details.typed)} weight ${sci(details.typedWeight)}, corrects from ${sci(details.threshold)}, " +
            "N ${num(details.ownTotal, 0)}$newWords$prevText, meant as typed ${percent(details.certainty)}"
        val candidates: List<String> = details.candidates.take(PROBABILITY_LINES).map { c ->
            "  ${c.word} [${sourceText(c.source, c.rank)}]  typo ${sci(c.typo.factor)}" +
                (if (c.typo.edits.isEmpty()) "" else " (${c.typo.edits.joinToString(", ") { editText(it) }})") +
                (if (c.correctionPoints > 0.0) " correction pair ${num(c.correctionPoints, 2)}" else "") +
                "  ${frequencyText(c.frequency)}  weight ${sci(c.weight)}"
        }
        return listOf(typed) + candidates.ifEmpty { listOf("  no candidates") }
    }

    /**
     * z.B. "H 2.70e-04 (own 1.00, dictionary de 0.0270 %, pair 2.00)"; Mehrwort-Text:
     * "H 2.00e-10 = Nach H 1.00e-03 (…) × Name H 2.00e-07 (…)"; unbekanntes Wort mit "compound de Schule + Vorgänger 1.20e-09" und
     * "new inflection 2.00e-10", "new sequence 3.00e-14" (U × Buchstaben-Faktor).
     */
    private fun frequencyText(f: Frequency): String {
        if (f.parts.isNotEmpty()) return "H ${sci(f.value)} = " + f.parts.joinToString(" × ") { "${it.word} ${frequencyText(it.frequency)}" }
        val parts: List<String> = listOfNotNull(
            "own ${num(f.own, 2)}",
            if (f.family > 0.0) "family ${num(f.family, 2)}" else null,
            if (f.conscious > 0.0) "conscious ${num(f.conscious, 2)}" else null,
            f.dictionaryLanguage?.let { "dictionary $it ${percent(f.dictionary)}" + if (f.dictionaryAfterPrev) " after previous word" else "" } ?: "no dictionary",
            f.compound?.let { "compound ${it.language} ${it.parts.joinToString(" + ")} ${sci(it.value)}" },
            if (f.inflection > 0.0) "new inflection ${sci(f.inflection)}" else null,
            if (f.unknown > 0.0) "new sequence ${sci(f.unknown)}" else null,
            f.pair?.let { "pair ${num(it, 2)}" },
        )
        return "H ${sci(f.value)} (${parts.joinToString(", ")})"
    }

    private fun sci(value: Double): String = String.format(LOCALE, "%.2e", value)

    private fun percent(share: Double): String = String.format(LOCALE, "%.3g %%", share * 100.0)

    private fun verdictText(report: DecisionReport): String =
        "${decisionText(report.decision)} – ${reasonText(report.reason)}" + yesNo(report.capitalized, " – capitalized at sentence start", "")

    /**
     * Zeile der Seite "Gelernter Finger-Versatz", z.B. "s  400 taps  offset +0.19|-0.05  spread 0.30|0.25  w 0.93|0.93".
     * Versatz = Stufe 1 (Taste allein), wie er ohne Taste davor wirkt.
     */
    fun fingerSummary(summary: FingerKeySummary): String {
        val offset: OffsetEstimate = summary.model.offset
        val w: String = offset.levels.firstOrNull()?.let { "  w ${num(it.weightX, 2)}|${num(it.weightY, 2)}" } ?: ""
        return "${summary.key}  ${num(summary.n, 0)} taps  offset ${signedPair(offset.x, offset.y)}" +
            "  spread ${pair(summary.sdX, summary.sdY)}$w"
    }

    /**
     * Zeile je Taste davor unter [fingerSummary], z.B. "after a  12 taps  mean +0.40|+0.02  effective +0.30|+0.01".
     * mean = eigene Tipps (Stufe 3); effective = Versatz beim Tippen nach allen Stufen.
     */
    fun fingerPrev(prev: FingerPrevSummary): String {
        val label: String = when (prev.prev) {
            FingerOffsets.WORD_START -> "word start"
            FingerOffsets.SHIFT -> "after Shift"
            else -> "after ${prev.prev}"
        }
        val offset: OffsetEstimate = prev.model.offset
        return "$label  ${num(prev.n, 0)} taps  mean ${signedPair(prev.meanX, prev.meanY)}  effective ${signedPair(offset.x, offset.y)}" +
            yesNo(offset.capped, " (capped)", "")
    }

    /**
     * Ausführliche Ansicht (Vorgabe Nutzer): je Stufe eine Zeile, dann die wirksame Glockenkurve, z.B.
     * "S1  n 120  μ +0.12|-0.05  σ 0.21|0.18  w 0.70|0.75  → μ +0.08|-0.04  σ 0.22|0.19" und "final  μ +0.10|-0.03  σ 0.19|0.17".
     * Stufe: μ/σ = Mittel und Streuung der eigenen Tipps; nach → = Versatz und Streuung nach dieser Stufe (mit allen Stufen davor).
     * final: μ = wirksamer Versatz (ggf. begrenzt), σ = Streuung der Glockenkurve für die Tastenwahl.
     */
    fun fingerStages(model: TapModel): List<String> {
        val start: String = "Start  σ ${pair(model.base.sdX, model.base.sdY)} (total spread)"
        val stages: List<String> = model.offset.levels.map { l ->
            "S${l.level}  n ${num(l.n, 0)}  μ ${signedPair(l.meanX, l.meanY)}  σ ${pair(l.sdX, l.sdY)}  w ${num(l.weightX, 2)}|${num(l.weightY, 2)}" +
                "  → μ ${signedPair(l.offsetX, l.offsetY)}  σ ${pair(l.spreadX, l.spreadY)}"
        }
        val final: String = "final  μ ${signedPair(model.offset.x, model.offset.y)}  σ ${pair(model.spread.sdX, model.spread.sdY)}" +
            yesNo(model.offset.capped, " (capped)", "")
        return listOf(start) + stages + final
    }

    /** Ein Eintrag als Klartext (Titel + Details).  WHY eigene Funktion: Einzel- und Gesamt-Kopie nutzen dasselbe Format. */
    fun entryText(entry: LogItem, time: String): String = (listOf(title(entry, time)) + details(entry)).joinToString("\n")

    /** Ganzes Protokoll als Text, neuester Eintrag zuerst. */
    fun all(entries: List<LogItem>, timeOf: (Long) -> String): String =
        entries.joinToString("\n\n") { item -> entryText(item, timeOf(item.timeMs)) }

    private fun num(value: Double, decimals: Int): String = String.format(LOCALE, "%.${decimals}f", value)

    /**
     * z.B. "m for n 0.170 % finger 0.5 keys"; Dichte-Verhältnis als Faktor ("u for i × 1.6").
     * WHY Faktor statt %: ein Verhältnis darf über 1 liegen; "160 %" las sich wie ein Rechenfehler (Gerät 2027-01-01).
     */
    private fun editText(edit: WeighedEdit): String {
        val factor: String = if (edit.isRatio) String.format(LOCALE, "× %.2g", edit.factor) else percent(edit.factor)
        return "${edit.edit.label} $factor" + (edit.keyDistance?.let { " finger ${num(it, 1)} keys" } ?: "")
    }

    /**
     * Je Buchstabe mit Finger-Versatz eine Zeile, z.B.
     * "  n after a: raw 6.85|2.40 − offset +0.35|−0.10 → 6.50|2.50  (S1 n 400 w 0.98|0.97, S2 n 60 w 0.87|0.85, S3 n 12 w 0.57|0.55)".
     * Werte in Tasten, x|y.  Leer, wenn kein Buchstabe verschoben wurde.
     */
    private fun fingerLines(input: DecisionInput): List<String> {
        val touch: TouchInput = input.touch ?: return emptyList()
        val lines: List<String> = input.typed.indices.mapNotNull { index ->
            val offset: OffsetEstimate = touch.offsets.getOrNull(index)?.takeIf { it.levels.isNotEmpty() } ?: return@mapNotNull null
            val point: KeyPoint = touch.points.getOrNull(index) ?: return@mapNotNull null
            val raw: KeyPoint = touch.raw(index) ?: return@mapNotNull null
            val prev: String = if (index == 0) "word start" else "after ${input.typed[index - 1].lowercaseChar()}"
            val levels: String = offset.levels.joinToString(", ") { l ->
                "S${l.level} n ${num(l.n, 0)} w ${num(l.weightX, 2)}|${num(l.weightY, 2)}"
            }
            "  ${input.typed[index].lowercaseChar()} $prev: raw ${pair(raw.x, raw.y)} − offset ${signedPair(offset.x, offset.y)}" +
                " → ${pair(point.x, point.y)}${yesNo(offset.capped, " (capped)", "")}  ($levels)"
        }
        return if (lines.isEmpty()) emptyList() else listOf("Finger offset (keys, x|y):") + lines
    }

    /**
     * Zeit zwischen zwei Tipps, z.B. "Tap gap (ms): e-i 143, i-e 38".  Leer ohne Zeiten.
     * WHY: Messung, ob fast gleichzeitige Tipps für einen Verdreher sprechen; das Modell nutzt die Zeit noch nicht.
     */
    private fun tapGapLines(input: DecisionInput): List<String> {
        val times: List<Long?> = input.touch?.downMs ?: return emptyList()
        val gaps: List<String> = input.typed.toList().zip(times).zipWithNext().mapNotNull { (a, b) ->
            val from: Long = a.second ?: return@mapNotNull null
            val to: Long = b.second ?: return@mapNotNull null
            "${a.first}-${b.first} ${to - from}"
        }
        return if (gaps.isEmpty()) emptyList() else listOf("Tap gap (ms): ${gaps.joinToString(", ")}")
    }

    /**
     * Tastenwahl je Buchstabe (Stelle 1, beim Tippen), z.B. "  b → v  (rectangle b; v 62 %, b 35 %, n 3 %)" oder "  b kept  (b 70 %, v 28 %)".
     * Buchstaben im Kern der getroffenen Taste nur gezählt (WHY: häufigster Fall, ohne Rechnung).  Leer ohne Tastenwahl.
     */
    private fun keyChoiceLines(input: DecisionInput): List<String> {
        val choices: List<KeyChoiceResult?> = input.touch?.choices ?: return emptyList()
        val results: List<KeyChoiceResult> = input.typed.indices.mapNotNull { choices.getOrNull(it) }
        if (results.isEmpty()) return emptyList()
        val core: Int = results.count { it.reason == KeyChoiceReason.CORE }
        val lines: List<String> = results.filter { it.reason != KeyChoiceReason.CORE }.map { r ->
            when (r.reason) {
                KeyChoiceReason.ONLY_KEY -> "  ${keyLabel(r.hit)}: only key in reach"
                else -> {
                    val top: String = r.posteriors.entries.sortedByDescending { it.value }.take(KEY_CHOICE_SHOWN)
                        .joinToString(", ") { "${keyLabel(it.key)} ${num(it.value * 100.0, 0)} %" }
                    if (r.changed) "  ${keyLabel(r.hit)} → ${keyLabel(r.chosen)}  (rectangle ${keyLabel(r.hit)}; $top)"
                    else "  ${keyLabel(r.hit)} kept  ($top)"
                }
            }
        }
        return listOf("Key choice (while typing, probability per key): $core in core") + lines
    }

    /** Taste lesbar: Leertaste als „space“. */
    private fun keyLabel(key: Char): String = if (key == FingerOffsets.SPACE) "space" else key.toString()

    private fun pair(x: Double, y: Double): String = "${num(x, 2)}|${num(y, 2)}"

    private fun signedPair(x: Double, y: Double): String = "${String.format(LOCALE, "%+.2f", x)}|${String.format(LOCALE, "%+.2f", y)}"

    private fun yesNo(value: Boolean, yes: String, no: String): String = if (value) yes else no

    /** Anteile absteigend, z.B. "de 80 %, en 20 %". */
    private fun sharesText(languages: LanguageShares): String = percentText(languages.shares).ifEmpty { "off" }

    /** Sprachprofil der gelernten Punkte, z.B. "profile de 80 %, en 20 %". */
    private fun profileText(profile: Map<String, Double>): String = percentText(profile).ifEmpty { "none" }.let { "profile $it" }

    private fun percentText(parts: Map<String, Double>): String =
        parts.entries.sortedByDescending { it.value }.joinToString(", ") { "${it.key} ${num(it.value * 100.0, 0)} %" }

    private fun languagesText(languages: Set<String>): String = languages.sorted().joinToString("+").ifEmpty { "–" }

    /** Ein Wort wie [languagesText]; Mehrwort-Vorschlag je Wort, z.B. "de / de+hu / hu". */
    private fun wordLanguagesText(languages: WordLanguages): String =
        if (languages.parts.size <= 1) languagesText(languages.common) else languages.parts.joinToString(" / ") { languagesText(it) }

    private fun sourceText(source: CandidateSource, rank: Int): String = when (source) {
        CandidateSource.ORIGINAL -> "original rank ${rank + 1}"
        CandidateSource.OWN -> "own"
    }

    private fun kindText(kind: CommitKind): String = when (kind) {
        CommitKind.TYPED -> "typed"
        CommitKind.PICKED -> "suggestion tapped"
        CommitKind.DECIDED -> "decided by the keyboard"
    }

    private fun decisionText(decision: Decision): String = when (decision) {
        Decision.KeepTyped -> "keep typed word"
        Decision.UseOriginal -> "original decides"
        is Decision.Correct -> "correct to “${decision.word}”"
        is Decision.Joined -> "join to “${decision.word}”"
    }

    private fun reasonText(reason: DecisionReason): String = when (reason) {
        DecisionReason.SCORING_OFF -> "scoring off"
        DecisionReason.APP_BLOCKS_CORRECTION -> "app exception “do not correct”"
        DecisionReason.CORRECTION_NOT_ALLOWED -> "field or state allows no autocorrect"
        DecisionReason.INTENDED_RETYPE -> "correction deleted and retyped = intended"
        DecisionReason.JUST_REVERTED -> "restored with backspace = intended"
        DecisionReason.RESUMED_WORD -> "word resumed, setting “Correct resumed words” off"
        DecisionReason.NO_CANDIDATE -> "no candidate"
        DecisionReason.PROBABLE_CORRECTION -> "a candidate weighs at least X times the typed word"
        DecisionReason.TYPED_PROBABLE -> "no candidate weighs X times the typed word"
        DecisionReason.SPACE_FOR_LETTER -> "space instead of letter: one word weighs at least X times the two separate words"
    }

    private fun appModeText(mode: AppMode): String = when (mode) {
        AppMode.NORMAL -> "normal"
        AppMode.NO_LEARN -> "do not learn"
        AppMode.NO_CORRECT -> "do not correct"
        AppMode.NO_LEARN_NO_CORRECT -> "do not learn, do not correct"
    }

    private fun ownBlockText(block: OwnCandidateBlock): String = when (block) {
        OwnCandidateBlock.NONE -> "allowed"
        OwnCandidateBlock.TOO_SHORT -> "blocked (typed word too short)"
        OwnCandidateBlock.NOT_WORD_SHAPED -> "blocked (not word-shaped: letters only, inside also ' and -)"
    }
}
