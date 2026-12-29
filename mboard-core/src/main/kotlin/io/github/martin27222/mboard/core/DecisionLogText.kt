// WHAT: Text eines Protokoll-Eintrags, gleich für Anzeige und "Kopieren".
// WHY: hier statt in Android-Ressourcen: eine Quelle für Liste und Zwischenablage, testbar ohne Android; Debug-Text, keine Übersetzung.
package io.github.martin27222.mboard.core

import java.util.Locale

object DecisionLogText {
    private val LOCALE: Locale = Locale.GERMANY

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
        "Entscheidung: keine – beim Übernehmen war keine Rechnung für genau dieses Wort fertig (zu langsam oder nicht gerechnet)",
        "Letzte fertige Rechnung: ${entry.lastDecided?.let { "für „$it“" } ?: "keine"} | langsamste im Wort ${entry.slowestMicros} µs",
    )

    private fun decidedDetails(entry: LogEntry): List<String> {
        val input: DecisionInput = entry.input
        val original: OriginalView = entry.original
        val head: List<String> = listOf(
            "Entscheidung: ${verdictText(entry.report)}",
            "Rechenzeit: ${entry.decideMicros} µs letzter Tastendruck, ${entry.slowestMicros} µs langsamster im Wort",
            "Getippt: ${yesNo(input.typedInDictionary, "im Wörterbuch", "nicht im Wörterbuch")}" +
                " | Satzanfang: ${yesNo(input.atSentenceStart, "ja", "nein")} | App: ${appModeText(input.appMode)}",
            "Sprache: ${sharesText(entry.report.languages)} | Getipptes: ${languagesText(entry.typedLanguages)}" +
                " | Wort davor: ${input.prevWord?.let { "„$it“" } ?: "keins"}",
            "Original: korrigiert ${yesNo(original.hasCorrection, "ja", "nein")}" +
                " | Vorprüfung ${yesNo(original.allowsCorrection, "erlaubt", "verbietet")}" +
                " | Schwelle norm. ${original.threshold?.let { num(it.toDouble(), 3) } ?: "aus"}" +
                " | Score-Grenze ${original.scoreLimit}",
        )
        val suggestions: List<String> = original.suggestions.mapIndexed { index, s ->
            "  ${index + 1}. ${s.word}  Score ${s.score}  norm. ${num(s.normalizedScore.toDouble(), 3)}  (${s.source})" +
                "  Sprache ${wordLanguagesText(entry.suggestionLanguages[s.word] ?: WordLanguages(emptyList()))}"
        }
        val own: List<String> = entry.similarOwn.map { o ->
            "  ${o.word}  Abstand ${o.distance}  Score ${num(o.score, 2)} (${profileText(o.profile)})"
        }
        return head + keyChoiceLines(input) + fingerLines(input) + tapGapLines(input) +
            "Vorschläge Original:" + suggestions.ifEmpty { listOf("  keine") } +
            probabilityLines(entry.report) +
            "Eigene ähnliche Wörter (höchster Score): ${ownBlockText(entry.ownBlock)}" + own.ifEmpty { listOf("  keine") }
    }

    /**
     * z.B. "Wahrscheinlichkeit: Getipptes H 1,2e-09 (…) Gewicht 1,2e-09, korrigiert ab 2,4e-09, N 20000" und je Kandidat
     * "  sondern [Original Platz 1]  Vertippen 6,7e-03 (s statt a 0,17 %)  H 2,7e-04 (…)  Gewicht 1,8e-06".
     */
    private fun probabilityLines(report: DecisionReport): List<String> {
        val details: ProbabilityDetails = report.details ?: return listOf("Wahrscheinlichkeit: nicht gerechnet (Bewertung ausgeschaltet)")
        val prevText: String = details.prev?.let { ", nach \"$it\" (Paare ${num(details.pairsAfterPrev, 2)})" } ?: ""
        val newWords: String = if (details.newWordShares.isEmpty()) "" else
            ", neue Wörter " + details.newWordShares.entries.joinToString(", ") { (language, share) -> "$language ${percent(share)}" }
        val typed: String = "Wahrscheinlichkeit (Gewicht = Vertippen × H; H₀ = (eigen + α × Wörterbuch) ÷ (N + α), " +
            "mit Wort davor (Paar − Abschlag + (K + Abschläge) × H₀) ÷ (Paare + K), dazu B × bewusst ÷ (N + α)): " +
            "Getipptes ${frequencyText(details.typed)} Gewicht ${sci(details.typedWeight)}, korrigiert ab ${sci(details.threshold)}, " +
            "N ${num(details.ownTotal, 0)}$newWords$prevText, so gemeint ${percent(details.certainty)}"
        val candidates: List<String> = details.candidates.take(PROBABILITY_LINES).map { c ->
            "  ${c.word} [${sourceText(c.source, c.rank)}]  Vertippen ${sci(c.typo.factor)}" +
                (if (c.typo.edits.isEmpty()) "" else " (${c.typo.edits.joinToString(", ") { editText(it) }})") +
                (if (c.correctionPoints > 0.0) " Korrektur-Paar ${num(c.correctionPoints, 2)}" else "") +
                "  ${frequencyText(c.frequency)}  Gewicht ${sci(c.weight)}"
        }
        return listOf(typed) + candidates.ifEmpty { listOf("  keine Kandidaten") }
    }

    /**
     * z.B. "H 2,7e-04 (eigen 1,00, Wörterbuch de 0,027 %, Paar 2,00)"; Mehrwort-Text:
     * "H 2,0e-10 = Nach H 1,0e-03 (…) × Name H 2,0e-07 (…)"; unbekanntes Wort mit "Kompositum de Schule + Vorgänger 1,2e-09" und
     * "neue Beugung 2,0e-10", "neue Folge 3,0e-14" (U × Buchstaben-Faktor).
     */
    private fun frequencyText(f: Frequency): String {
        if (f.parts.isNotEmpty()) return "H ${sci(f.value)} = " + f.parts.joinToString(" × ") { "${it.word} ${frequencyText(it.frequency)}" }
        val parts: List<String> = listOfNotNull(
            "eigen ${num(f.own, 2)}",
            if (f.family > 0.0) "Familie ${num(f.family, 2)}" else null,
            if (f.conscious > 0.0) "bewusst ${num(f.conscious, 2)}" else null,
            f.dictionaryLanguage?.let { "Wörterbuch $it ${percent(f.dictionary)}" + if (f.dictionaryAfterPrev) " nach Wort davor" else "" } ?: "kein Wörterbuch",
            f.compound?.let { "Kompositum ${it.language} ${it.parts.joinToString(" + ")} ${sci(it.value)}" },
            if (f.inflection > 0.0) "neue Beugung ${sci(f.inflection)}" else null,
            if (f.unknown > 0.0) "neue Folge ${sci(f.unknown)}" else null,
            f.pair?.let { "Paar ${num(it, 2)}" },
        )
        return "H ${sci(f.value)} (${parts.joinToString(", ")})"
    }

    private fun sci(value: Double): String = String.format(LOCALE, "%.2e", value)

    private fun percent(share: Double): String = String.format(LOCALE, "%.3g %%", share * 100.0)

    private fun verdictText(report: DecisionReport): String =
        "${decisionText(report.decision)} – ${reasonText(report.reason)}" + yesNo(report.capitalized, " – am Satzanfang großgeschrieben", "")

    /**
     * Zeile der Seite "Gelernter Finger-Versatz", z.B. "s  400 Tipps  Versatz +0,19|-0,05  Streuung 0,30|0,25  w 0,93|0,93".
     * Versatz = Stufe 1 (Taste allein), wie er ohne Taste davor wirkt.
     */
    fun fingerSummary(summary: FingerKeySummary): String {
        val offset: OffsetEstimate = summary.model.offset
        val w: String = offset.levels.firstOrNull()?.let { "  w ${num(it.weightX, 2)}|${num(it.weightY, 2)}" } ?: ""
        return "${summary.key}  ${num(summary.n, 0)} Tipps  Versatz ${signedPair(offset.x, offset.y)}" +
            "  Streuung ${pair(summary.sdX, summary.sdY)}$w"
    }

    /**
     * Zeile je Taste davor unter [fingerSummary], z.B. "nach a  12 Tipps  Mittel +0,40|+0,02  wirkt +0,30|+0,01".
     * Mittel = eigene Tipps (Stufe 3); wirkt = Versatz beim Tippen nach allen Stufen.
     */
    fun fingerPrev(prev: FingerPrevSummary): String {
        val label: String = when (prev.prev) {
            FingerOffsets.WORD_START -> "Wortanfang"
            FingerOffsets.SHIFT -> "nach Shift"
            else -> "nach ${prev.prev}"
        }
        val offset: OffsetEstimate = prev.model.offset
        return "$label  ${num(prev.n, 0)} Tipps  Mittel ${signedPair(prev.meanX, prev.meanY)}  wirkt ${signedPair(offset.x, offset.y)}" +
            yesNo(offset.capped, " (begrenzt)", "")
    }

    /**
     * Ausführliche Ansicht (Vorgabe Nutzer): je Stufe eine Zeile, dann die wirksame Glockenkurve, z.B.
     * "S1  n 120  μ +0,12|-0,05  σ 0,21|0,18  w 0,70|0,75  → μ +0,08|-0,04  σ 0,22|0,19" und "final  μ +0,10|-0,03  σ 0,19|0,17".
     * Stufe: μ/σ = Mittel und Streuung der eigenen Tipps; nach → = Versatz und Streuung nach dieser Stufe (mit allen Stufen davor).
     * final: μ = wirksamer Versatz (ggf. begrenzt), σ = Streuung der Glockenkurve für die Tastenwahl.
     */
    fun fingerStages(model: TapModel): List<String> {
        val start: String = "Start  σ ${pair(model.base.sdX, model.base.sdY)} (Gesamtstreuung)"
        val stages: List<String> = model.offset.levels.map { l ->
            "S${l.level}  n ${num(l.n, 0)}  μ ${signedPair(l.meanX, l.meanY)}  σ ${pair(l.sdX, l.sdY)}  w ${num(l.weightX, 2)}|${num(l.weightY, 2)}" +
                "  → μ ${signedPair(l.offsetX, l.offsetY)}  σ ${pair(l.spreadX, l.spreadY)}"
        }
        val final: String = "final  μ ${signedPair(model.offset.x, model.offset.y)}  σ ${pair(model.spread.sdX, model.spread.sdY)}" +
            yesNo(model.offset.capped, " (begrenzt)", "")
        return listOf(start) + stages + final
    }

    /** Ein Eintrag als Klartext (Titel + Details).  WHY eigene Funktion: Einzel- und Gesamt-Kopie nutzen dasselbe Format. */
    fun entryText(entry: LogItem, time: String): String = (listOf(title(entry, time)) + details(entry)).joinToString("\n")

    /** Ganzes Protokoll als Text, neuester Eintrag zuerst. */
    fun all(entries: List<LogItem>, timeOf: (Long) -> String): String =
        entries.joinToString("\n\n") { item -> entryText(item, timeOf(item.timeMs)) }

    private fun num(value: Double, decimals: Int): String = String.format(LOCALE, "%.${decimals}f", value)

    /** z.B. "m statt n 0,17 % Finger 0,5 Tasten". */
    private fun editText(edit: WeighedEdit): String =
        "${edit.edit.label} ${percent(edit.factor)}" + (edit.keyDistance?.let { " Finger ${num(it, 1)} Tasten" } ?: "")

    /**
     * Je Buchstabe mit Finger-Versatz eine Zeile, z.B.
     * "  n nach a: roh 6,85|2,40 − Versatz +0,35|−0,10 → 6,50|2,50  (S1 n 400 w 0,98|0,97, S2 n 60 w 0,87|0,85, S3 n 12 w 0,57|0,55)".
     * Werte in Tasten, x|y.  Leer, wenn kein Buchstabe verschoben wurde.
     */
    private fun fingerLines(input: DecisionInput): List<String> {
        val touch: TouchInput = input.touch ?: return emptyList()
        val lines: List<String> = input.typed.indices.mapNotNull { index ->
            val offset: OffsetEstimate = touch.offsets.getOrNull(index)?.takeIf { it.levels.isNotEmpty() } ?: return@mapNotNull null
            val point: KeyPoint = touch.points.getOrNull(index) ?: return@mapNotNull null
            val raw: KeyPoint = touch.raw(index) ?: return@mapNotNull null
            val prev: String = if (index == 0) "Wortanfang" else "nach ${input.typed[index - 1].lowercaseChar()}"
            val levels: String = offset.levels.joinToString(", ") { l ->
                "S${l.level} n ${num(l.n, 0)} w ${num(l.weightX, 2)}|${num(l.weightY, 2)}"
            }
            "  ${input.typed[index].lowercaseChar()} $prev: roh ${pair(raw.x, raw.y)} − Versatz ${signedPair(offset.x, offset.y)}" +
                " → ${pair(point.x, point.y)}${yesNo(offset.capped, " (begrenzt)", "")}  ($levels)"
        }
        return if (lines.isEmpty()) emptyList() else listOf("Finger-Versatz (Tasten, x|y):") + lines
    }

    /**
     * Zeit zwischen zwei Tipps, z.B. "Tipp-Abstand (ms): e-i 143, i-e 38".  Leer ohne Zeiten.
     * WHY: Messung, ob fast gleichzeitige Tipps für einen Verdreher sprechen; das Modell nutzt die Zeit noch nicht.
     */
    private fun tapGapLines(input: DecisionInput): List<String> {
        val times: List<Long?> = input.touch?.downMs ?: return emptyList()
        val gaps: List<String> = input.typed.toList().zip(times).zipWithNext().mapNotNull { (a, b) ->
            val from: Long = a.second ?: return@mapNotNull null
            val to: Long = b.second ?: return@mapNotNull null
            "${a.first}-${b.first} ${to - from}"
        }
        return if (gaps.isEmpty()) emptyList() else listOf("Tipp-Abstand (ms): ${gaps.joinToString(", ")}")
    }

    /**
     * Tastenwahl je Buchstabe (Stelle 1, beim Tippen), z.B. "  b → v  (Rechteck b; v 62 %, b 35 %, n 3 %)" oder "  b bleibt  (b 70 %, v 28 %)".
     * Buchstaben im Kern der getroffenen Taste nur gezählt (WHY: häufigster Fall, ohne Rechnung).  Leer ohne Tastenwahl.
     */
    private fun keyChoiceLines(input: DecisionInput): List<String> {
        val choices: List<KeyChoiceResult?> = input.touch?.choices ?: return emptyList()
        val results: List<KeyChoiceResult> = input.typed.indices.mapNotNull { choices.getOrNull(it) }
        if (results.isEmpty()) return emptyList()
        val core: Int = results.count { it.reason == KeyChoiceReason.CORE }
        val lines: List<String> = results.filter { it.reason != KeyChoiceReason.CORE }.map { r ->
            when (r.reason) {
                KeyChoiceReason.ONLY_KEY -> "  ${keyLabel(r.hit)}: einzige Taste in Reichweite"
                else -> {
                    val top: String = r.posteriors.entries.sortedByDescending { it.value }.take(KEY_CHOICE_SHOWN)
                        .joinToString(", ") { "${keyLabel(it.key)} ${num(it.value * 100.0, 0)} %" }
                    if (r.changed) "  ${keyLabel(r.hit)} → ${keyLabel(r.chosen)}  (Rechteck ${keyLabel(r.hit)}; $top)"
                    else "  ${keyLabel(r.hit)} bleibt  ($top)"
                }
            }
        }
        return listOf("Tastenwahl (beim Tippen, Wahrscheinlichkeit je Taste): $core im Kern") + lines
    }

    /** Taste lesbar: Leertaste als „Leertaste“. */
    private fun keyLabel(key: Char): String = if (key == FingerOffsets.SPACE) "Leertaste" else key.toString()

    private fun pair(x: Double, y: Double): String = "${num(x, 2)}|${num(y, 2)}"

    private fun signedPair(x: Double, y: Double): String = "${String.format(LOCALE, "%+.2f", x)}|${String.format(LOCALE, "%+.2f", y)}"

    private fun yesNo(value: Boolean, yes: String, no: String): String = if (value) yes else no

    /** Anteile absteigend, z.B. "de 80 %, en 20 %". */
    private fun sharesText(languages: LanguageShares): String = percentText(languages.shares).ifEmpty { "aus" }

    /** Sprachprofil der gelernten Punkte, z.B. "Profil de 80 %, en 20 %". */
    private fun profileText(profile: Map<String, Double>): String = percentText(profile).ifEmpty { "ohne" }.let { "Profil $it" }

    private fun percentText(parts: Map<String, Double>): String =
        parts.entries.sortedByDescending { it.value }.joinToString(", ") { "${it.key} ${num(it.value * 100.0, 0)} %" }

    private fun languagesText(languages: Set<String>): String = languages.sorted().joinToString("+").ifEmpty { "–" }

    /** Ein Wort wie [languagesText]; Mehrwort-Vorschlag je Wort, z.B. "de / de+hu / hu". */
    private fun wordLanguagesText(languages: WordLanguages): String =
        if (languages.parts.size <= 1) languagesText(languages.common) else languages.parts.joinToString(" / ") { languagesText(it) }

    private fun sourceText(source: CandidateSource, rank: Int): String = when (source) {
        CandidateSource.ORIGINAL -> "Original Platz ${rank + 1}"
        CandidateSource.OWN -> "eigen"
    }

    private fun kindText(kind: CommitKind): String = when (kind) {
        CommitKind.TYPED -> "getippt"
        CommitKind.PICKED -> "Vorschlag angetippt"
        CommitKind.DECIDED -> "von der Tastatur entschieden"
    }

    private fun decisionText(decision: Decision): String = when (decision) {
        Decision.KeepTyped -> "Getipptes bleibt"
        Decision.UseOriginal -> "Original entscheidet"
        is Decision.Correct -> "korrigieren auf „${decision.word}“"
        is Decision.Joined -> "verbinden zu „${decision.word}“"
    }

    private fun reasonText(reason: DecisionReason): String = when (reason) {
        DecisionReason.SCORING_OFF -> "Bewertung ausgeschaltet"
        DecisionReason.APP_BLOCKS_CORRECTION -> "App-Ausnahme „nicht korrigieren“"
        DecisionReason.CORRECTION_NOT_ALLOWED -> "Feld/Zustand erlaubt keine Autokorrektur"
        DecisionReason.INTENDED_RETYPE -> "Korrektur gelöscht und neu getippt = Absicht"
        DecisionReason.JUST_REVERTED -> "per Löschtaste zurückgeholt = Absicht"
        DecisionReason.RESUMED_WORD -> "Wort wieder aufgenommen, Einstellung „Wieder aufgenommene Wörter korrigieren“ aus"
        DecisionReason.NO_CANDIDATE -> "kein Kandidat"
        DecisionReason.PROBABLE_CORRECTION -> "Kandidat wiegt mindestens X-mal so viel wie das Getippte"
        DecisionReason.TYPED_PROBABLE -> "kein Kandidat wiegt X-mal so viel wie das Getippte"
        DecisionReason.SPACE_FOR_LETTER -> "Leertaste statt Buchstabe: ein Wort wiegt mindestens X-mal so viel wie die zwei getrennt"
    }

    private fun appModeText(mode: AppMode): String = when (mode) {
        AppMode.NORMAL -> "normal"
        AppMode.NO_LEARN -> "nicht lernen"
        AppMode.NO_CORRECT -> "nicht korrigieren"
        AppMode.NO_LEARN_NO_CORRECT -> "nicht lernen, nicht korrigieren"
    }

    private fun ownBlockText(block: OwnCandidateBlock): String = when (block) {
        OwnCandidateBlock.NONE -> "zugelassen"
        OwnCandidateBlock.TOO_SHORT -> "gesperrt (Getipptes zu kurz)"
        OwnCandidateBlock.NOT_WORD_SHAPED -> "gesperrt (keine Wortform: nur Buchstaben, innen auch ' und -)"
    }
}
