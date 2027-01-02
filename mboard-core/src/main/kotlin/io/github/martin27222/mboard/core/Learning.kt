// WHAT: Lernen: übersetzt Ereignisse der Tastatur in Punkte für die Wort-Datenbank.
// WHY: Wortpaare hier mitgeführt: ein Paar bekommt und verliert seine Punkte immer zusammen mit dem Wort (eine Stelle, gleiche Regeln).
// WHY: Tippfehler-Schritte, Zähler "gemeint" und Korrektur-Paare hier mitgeführt: sie gehören zum Wort und werden mit ihm zurückgenommen.
// WHY: Merkliste der letzten Lernschritte: "Wort getippt, danach selbst geändert" zählt 0 -> der Punkt wird zurückgenommen,
//     sobald das Original meldet, dass das Wort gelöscht oder zurückgenommen wurde.
package io.github.martin27222.mboard.core

import java.util.ArrayDeque

enum class CommitKind {
    /** Getipptes unverändert übernommen (ohne Zutun der Tastatur). */
    TYPED,

    /** Vorschlag in der Leiste angetippt. */
    PICKED,

    /** Tastatur hat entschieden: Getipptes oder Autokorrektur. */
    DECIDED,
}

/** Zustand des Felds beim Ereignis, einmal erhoben. */
data class LearnContext(
    val appMode: AppMode,
    /** INVARIANT: Feld verbietet Lernen: Inkognito, Passwort, Feld ohne Vorschläge, träge Verbindung zur App. */
    val fieldBlocksLearning: Boolean,
    val nowMs: Long,
    /** INVARIANT: Inkognito, Passwort oder App verbietet Lernen: nichts protokollieren ([DecisionLog]). */
    val privateField: Boolean,
)

class Learner(
    private val words: WordStore,
    private val pairs: PairStore,
    private val typos: TypoTable,
    private val conscious: WordStore,
    private val meant: MeantCounts,
    private val correctionPairs: CorrectionPairs,
    private val fingers: FingerOffsets,
    private val shortcuts: ShortcutTable,
    private val stats: Stats,
) {
    /**
     * Übernommenes Wort [typed] -> [committed] als [seq]-tes Wort; [deleted], sobald [committed] wieder aus dem Text entfernt wurde.
     * [autocorrected]: Autokorrektur; false = Getipptes übernommen (Korrektur von Hand möglich, E11).
     * [prev], [parts]: Wort davor fürs Paar und Sprach-Aufteilung, falls [typed] zurückgeholt wird (dann nicht mehr bekannt).
     * [continued]: gelöscht, aber im nächsten Wort weitergetippt ([onContinued]); kein "drittes Wort", wohl aber Neu-Tippen des Getippten.
     * [kept]: ausdrücklich gegen eine Korrektur behalten (Neu-Tippen, Zurückholen); wird es wieder aufgenommen, gilt das weiter.
     */
    private data class Correction(
        val typed: String,
        val committed: String,
        val seq: Long,
        val prev: String?,
        val parts: Map<String, Double>,
        val autocorrected: Boolean,
        val deleted: Boolean = false,
        val continued: Boolean = false,
        val kept: Boolean = false,
    )

    private val recent: ArrayDeque<Recent> = ArrayDeque()
    private val corrections: MutableList<Correction> = ArrayList()

    /**
     * WHY eigene Liste mit der Reichweite von [recent] (Gegenprüfung F7, Befund 7a): [corrections] verfällt nach [CORRECTION_WINDOW] Wörtern;
     *     ein später gelöschtes "auf dem" bliebe sonst gezählt.
     */
    private val spaceLearns: ArrayDeque<SpaceLearn> = ArrayDeque()
    private val phase: TypingPhase = TypingPhase()
    private val spread: SpreadPhase = SpreadPhase()
    private var commitCount: Long = 0L

    /**
     * Eben per Löschtaste zurückgeholtes Wort, bis zum nächsten Übernehmen oder Feldwechsel ([isJustReverted]); null = keins.
     * WHY getrennt von [Recent.pendingRevert]: die Sperre gilt auch, wo nichts gelernt wird (ein Buchstabe, Inkognito, Lernen aus).  Gerät
     *     2026-12-29: "U" -> "Zu" zurückgeholt, Leertaste -> wieder "Zu", endlos.
     */
    private var reverted: String? = null

    /** Offenes Zurückholen beim Bearbeiten ([onComposing]). */
    private val revertEditing: RevertEditing = RevertEditing()

    /**
     * "Korrektur gelöscht und dasselbe nochmal getippt = Absicht": [typed] wurde vor höchstens [CORRECTION_WINDOW]
     * Wörtern korrigiert, die Korrektur seitdem gelöscht und seither kein anderes Wort übernommen.
     */
    @Synchronized
    fun isIntendedRetype(typed: String): Boolean =
        // WHY ohne Groß/klein nur bei weitergetippter Korrektur: sie übernimmt deren Schreibweise ("hundd" -> "Hund" + "d"); ganz neu Getipptes
        //     gilt in genau dieser Form ("ebay" statt "Ebay")
        corrections.any { it.deleted && (it.autocorrected || it.kept) && it.typed.equals(typed, ignoreCase = it.continued) }

    /** Wort im Aufbau ist [typed]: Punkte des Zurückholens (Wort, Paar, bewusster Punkt) fallen oder kommen wieder ([RevertEditing]). */
    @Synchronized
    fun onComposing(typed: String, textToCursor: String, nowMs: Long, config: CoreConfig) {
        when (val step: RevertEditing.Step = revertEditing.composing(recent.firstOrNull()?.takeIf { it.pendingRevert }, typed, textToCursor)) {
            RevertEditing.Step.None -> Unit
            is RevertEditing.Step.Withdraw -> {
                recent.removeFirst()
                unlearn(step.entry, nowMs, config)
            }
            is RevertEditing.Step.Restore -> learn(step.entry, nowMs, config)
        }
    }

    /** [typed] ist das eben per Löschtaste zurückgeholte Wort, unverändert und noch nicht wieder übernommen ([reverted]). */
    @Synchronized
    fun isJustReverted(typed: String): Boolean = reverted == typed

    /**
     * Ein Wort wurde ins Textfeld übernommen.  [prevWord]: Wort direkt davor, null ohne ([DecisionInput.prevWord]).
     * [parts]: Aufteilung der Punkte auf Sprachen nach den Wörtern davor, leer = ohne Sprache.
     * [certainty]: Lernen nach Sicherheit (E10), Anteil "so gemeint" für genau dieses stehen gelassene Wort; null = voller Punkt (Korrektur, angetippt, Bewertung aus).
     */
    @Synchronized
    fun onCommitted(
        typed: String,
        committed: String,
        kind: CommitKind,
        atSentenceStart: Boolean,
        prevWord: String?,
        parts: Map<String, Double>,
        isInDictionary: (String) -> Boolean,
        context: LearnContext,
        config: CoreConfig,
        touch: TouchInput? = null,
        certainty: Double? = null,
    ) {
        // WHY vor allem anderen gelesen und gelöscht: mit diesem Übernehmen ist das Zurückholen abgeschlossen, auch bei Kürzeln.
        //     Gegenprüfung 2026-12-29, Befund 1: Leerzeichen nochmal gelöscht und neu übernommen ("dicts" + ",") -> sonst wieder korrigiert
        val keptReverted: Boolean = committed == typed && isJustReverted(typed)
        reverted = null
        if (isShortcutKey(typed) || shortcuts.isStemOfSeparatorKey(typed, committed)) return
        observePhase(typed, committed, kind, context, config, touch) // WHY nach Kürzeln: ihr Ziel ist kein Tippfehler
        val wasCorrected: Boolean = kind == CommitKind.DECIDED && committed != typed
        val intendedRetype: Boolean = committed == typed && isIntendedRetype(typed)
        val kept: Boolean = intendedRetype || keptReverted
        commitCount++
        // "Drittes Wort": Wort gelöscht, jetzt folgt weder das Getippte noch das Übernommene.  WHY vor dem Verfall lesen: gilt nur für dieses Wort
        val replacedCorrection: Correction? = corrections.lastOrNull { it.deleted && !it.continued && it.typed != committed && it.committed != committed }
        // WHY gelöschte Korrekturen verfallen: die Absicht gilt nur für das erste Wort nach dem Löschen
        corrections.removeAll { it.deleted || commitCount - it.seq > CORRECTION_WINDOW }
        val prev: String? = PairStore.usablePrev(prevWord, atSentenceStart, config)
        // WHY vor der Lernbarkeit des Worts: ein Mehrwort-Vorschlag ("auf dem") ist kein lernbares Wort, das Leerzeichen zählt trotzdem (F7 P6).
        //     Nur Autokorrektur: von Hand getrennte Wörter kommen als zwei Übernahmen an.
        val learnedSpaces: Int = if (wasCorrected && mayLearn(context, config)) ErrorModel.missingSpaces(typed, committed) else 0
        // WHY auch stehen gelassene Wörter: "is" übernommen, gelöscht, "ist" getippt = Korrektur von Hand (E11)
        if (wasCorrected || committed == typed) corrections.add(Correction(typed, committed, commitCount, prev, parts, autocorrected = wasCorrected, kept = kept))
        if (learnedSpaces > 0) {
            meant.addMissingSpaces(learnedSpaces, config.pointsTyped, context.nowMs, config.halfLifeDays)
            spaceLearns.addFirst(SpaceLearn(typed, committed, learnedSpaces))
            while (spaceLearns.size > config.unlearnReachWords) spaceLearns.removeLast()
        }
        if (!mayLearn(context, config)) return
        val settled: Settled = settlePendingRevert(committed, context, config)
        // Getipptes, das von der Tastatur falsch korrigiert und jetzt von Hand durch [committed] ersetzt wurde ("hoer" -> "hör" -> "hier")
        val replacedTyped: String? = when (settled) {
            Settled.Same -> return
            is Settled.Replaced -> settled.typed
            Settled.None -> replacedCorrection?.typed
        }
        // WHY nur bei ähnlichem Wort: sonst wurde nicht der Tippfehler berichtigt, sondern etwas anderes geschrieben
        val thirdWordSteps: List<PlacedEdit> = replacedTyped?.let { Typos.learnableSteps(it, committed, config) }.orEmpty()
        val thirdWordEdits: List<Edit> = thirdWordSteps.map { it.edit }
        val thirdWord: Boolean = thirdWordEdits.isNotEmpty()
        // WHY getrennt: ein von Hand ersetztes, nicht autokorrigiertes Wort ist kein zurückgenommenes Eingreifen der Tastatur
        val replacedAutocorrection: Boolean = thirdWord && (settled is Settled.Replaced || replacedCorrection?.autocorrected == true)
        if (wasCorrected) stats.increment(Stats.AUTO_CORRECTED)
        // WHY nicht bei Settled.Replaced: das Zurücknehmen per Löschtaste wurde schon in onReverted gezählt
        if (intendedRetype || (replacedAutocorrection && settled == Settled.None)) stats.increment(Stats.REVERTED)
        // WHY behaltenes Wort wie zurückgeholtes (Gegenprüfung 2026-12-29, Befund 1): sonst verlöre "U" seinen Punkt, wenn es wieder aufgenommen wird
        if (!WordForms.isLearnableCommitted(committed, kept)) return
        if (atSentenceStart && !config.learnSentenceStart) return
        val stored: String = WordForms.storedForm(typed, committed, atSentenceStart) { lower ->
            words.contains(lower) || isInDictionary(lower)
        }
        val points: Double = when {
            intendedRetype || thirdWord -> config.consciousEventPoints
            kind == CommitKind.PICKED -> config.pointsPicked
            // WHY Anteil (E10): stehen gelassene Tippfehler lernen kaum, eindeutig gemeinte Wörter voll
            else -> config.pointsTyped * (certainty ?: 1.0)
        }
        val ownSteps: List<PlacedEdit> = if (wasCorrected) Typos.learnableSteps(typed, committed, config) else emptyList()
        val ownEdits: List<Edit> = ownSteps.map { it.edit }
        // WHY vergessen, wenn in einer der beiden Quellen: je gemeintem Buchstaben höchstens 1 Treffer, die Quote bleibt eine Wahrscheinlichkeit
        val accents: List<AccentUse> = Accents.uses(committed, atSentenceStart, Accents.forgottenAt(ownSteps + thirdWordSteps))
        val nowScore: Double = words.scoreAt(stored, context.nowMs, config.halfLifeDays)
        // WHY vor dem Lernen geprüft: ein Wort gilt erst als bestätigt, wenn es schon vorher bekannt war
        val verified: Boolean = kind != CommitKind.PICKED && !intendedRetype && !thirdWord &&
            (wasCorrected || isInDictionary(committed) || isInDictionary(stored) || nowScore >= config.candidateMinScore)
        // WHY "neu" = weder im Wörterbuch noch mit eigenen Punkten, nicht korrigiert: Beobachtung für ν (README_MBOARD_MODELL_NEUE_WOERTER.md "Neue Folge").
        //     Später ersetzt oder gelöscht -> mit dem Wort zurückgenommen (unlearn).
        val isNew: Boolean = !wasCorrected && !isInDictionary(committed) && !isInDictionary(stored) && nowScore <= 0.0
        // WHY Quelle = das Berichtigte (Getipptes bzw. von Hand ersetztes Wort); erster Buchstabe nicht am Satzanfang (dort bestimmt die Satzanfang-Regel)
        // WHY auch "nur Groß/klein ersetzt" ("leben" gelöscht, "Leben" getippt; Gegenprüfung F7, Befund 5): [Typos.learnable] vergleicht ohne Groß/klein
        val firstTyped: String = replacedTyped?.takeIf { thirdWord || it.equals(committed, ignoreCase = true) } ?: typed
        val shift: ShiftUse = when {
            // WHY nicht bei angetipptem Vorschlag: das Getippte ist oft nur der Wortanfang, seine Schreibweise kein Versehen
            atSentenceStart || kind == CommitKind.PICKED || !WordForms.startsUppercase(committed) -> ShiftUse.NOT_NEEDED
            ErrorModel.caseDiffers(firstTyped, committed) -> ShiftUse.MISSED
            else -> ShiftUse.USED
        }
        val taps: List<TapSample> = if (verified && touch != null) FingerOffsets.samples(typed, committed, touch) else emptyList()
        // WHY bewusst nur bei Neu-Tippen und drittem Wort nach Autokorrektur: nur dort wurde das Wort ausdrücklich gegen eine Korrektur gesetzt
        val consciousPoint: Double = if (intendedRetype || replacedAutocorrection) CONSCIOUS_POINT else 0.0
        // WHY bei jeder Korrektur von Hand (auch nach Autokorrektur): Signal "dieses Getippte meint bei mir jenes Wort" (E11)
        val pairChange: PairChange? = if (thirdWord && replacedTyped != null) PairChange(replacedTyped, stored, CORRECTION_PAIR_POINT) else null
        // WHY nur Wörter mit 2 lernbaren Fehlern: s. [MeantObservation.errorWords]
        val errorWords: List<Int> = listOf(typed to ownEdits, (replacedTyped ?: "") to thirdWordEdits)
            .filter { (source, edits) -> edits.isNotEmpty() && Similarity.maxLearnDistanceFor(source.length, config.lettersPerTypo) >= 2 }
            .map { it.second.size }
        learn(
            Recent(committed, stored, points, prev, parts, ownEdits + thirdWordEdits, taps = taps, conscious = consciousPoint, correctionPair = pairChange,
                isNew = isNew, shift = shift, errorWords = errorWords, accents = accents),
            context.nowMs, config,
        )
    }

    /** Eine Autokorrektur wurde per Löschtaste zurückgenommen: [typed] steht wieder im Feld. */
    @Synchronized
    fun onReverted(typed: String, isInDictionary: (String) -> Boolean, context: LearnContext, config: CoreConfig) {
        // WHY letztes Wort (Befund 2): von "da it" bleibt "it" offen im Feld, wie bei [learnApart]
        reverted = typed.substringAfterLast(' ')
        revertEditing.clear()
        // WHY: dieses Zurücknehmen zählt hier; das anschließend gemeldete Löschen der Korrektur darf nicht nochmal als Absicht gelten
        val correction: Correction? = corrections.lastOrNull { it.autocorrected && it.typed == typed }
        corrections.removeAll { it.autocorrected && it.typed == typed }
        // WHY vor mayLearn: das Leerzeichen wurde beim Übernehmen gelernt.  Nur der letzte Eintrag (Befund 7b): zurückgeholt wird genau eine Korrektur;
        //     schon gelöschte stehen nicht mehr in der Liste ([unlearnWord])
        spaceLearns.firstOrNull { it.typed == typed }?.let { unlearnSpaces(it, context.nowMs, config) }
        if (!mayLearn(context, config)) return
        // WHY Wortteil ohne Zieltext-Prüfung: beim Zurückholen von "mz." steht nur "mz" wieder im Feld
        if (isShortcutKey(typed) || shortcuts.isStemOfSeparatorKey(typed)) return
        phase.onReverted(typed, config.probability) // WHY nach mayLearn und Kürzeln: dort zählt die Phase auch beim Übernehmen nicht (Fund 2)
        spread.onReverted(typed)
        stats.increment(Stats.REVERTED)
        if (' ' in typed) return learnApart(typed.split(' '), correction, context, config)
        if (!WordForms.isLearnableReverted(typed)) return
        // WHY wie in onCommitted (Gegenprüfung F7, Befund 2): gerade ein zurückgeholtes unbekanntes Wort ist ein neues Wort; ohne zählte es nur im Nenner von ν
        val isNew: Boolean = !isInDictionary(typed) && words.scoreAt(typed, context.nowMs, config.halfLifeDays) <= 0.0
        learn(
            Recent(typed, typed, config.consciousEventPoints, correction?.prev, correction?.parts ?: emptyMap(), edits = emptyList(), pendingRevert = true,
                conscious = CONSCIOUS_POINT, isNew = isNew,
                // WHY: die Autokorrektur war falsch -> ein Korrektur-Paar, das sie ausgelöst haben kann, verliert Punkte (E11)
                correctionPair = correction?.let { PairChange(typed, it.committed, -CORRECTION_PAIR_POINT) }),
            context.nowMs, config,
        )
    }

    /**
     * Verbundene Wörter ([JoinedWords]) wieder getrennt.  Die ersten bekommen den Punkt ihrer früheren Übernahme zurück (beim Verbinden
     * abgezogen); das letzte gilt wie jedes zurückgeholte Wort als bewusst und offen ([Recent.pendingRevert]), jedes nach dem davor.
     * WHY das Paar: "da it" bleibt beim nächsten Mal eher stehen, weil "it" jetzt nach "da" vorkommt; keine eigene Sperre.
     */
    private fun learnApart(words: List<String>, correction: Correction?, context: LearnContext, config: CoreConfig) {
        val parts: Map<String, Double> = correction?.parts ?: emptyMap()
        words.forEachIndexed { index, word ->
            if (!WordForms.isLearnable(word)) return@forEachIndexed
            val prev: String? = if (index == 0) correction?.prev else PairStore.usablePrev(words[index - 1], atSentenceStart = false, config)
            val entry: Recent = if (index < words.lastIndex) Recent(word, word, config.pointsTyped, prev, parts, edits = emptyList()) else
                Recent(word, word, config.consciousEventPoints, prev, parts, edits = emptyList(), pendingRevert = true, conscious = CONSCIOUS_POINT)
            learn(entry, context.nowMs, config)
        }
    }

    /** Punkte für Wort, ggf. Paar und Tippfehler-Schritte vergeben und für ein späteres Zurücknehmen merken. */
    private fun learn(entry: Recent, nowMs: Long, config: CoreConfig) {
        // WHY 0 Punkte trotzdem merken: wird das Wort gelöscht, träfe das Zurücknehmen sonst eine frühere Übernahme desselben Worts
        if (entry.points > 0.0) {
            words.add(entry.stored, entry.points, nowMs, config.halfLifeDays, entry.parts)
            if (entry.prev != null) pairs.add(entry.prev, entry.stored, entry.points, nowMs, config.halfLifeDays)
            typos.add(entry.edits, entry.points, nowMs, config.halfLifeDays)
            meant.add(entry.stored, entry.points, entry.observation, nowMs, config.halfLifeDays)
        }
        fingers.add(entry.taps, config)
        if (entry.conscious > 0.0) conscious.add(entry.stored, entry.conscious, nowMs, config.halfLifeDays, parts = emptyMap())
        val applied: PairChange? = entry.correctionPair?.let { applyPairChange(it, nowMs, config) }
        recent.addFirst(entry.copy(correctionPair = applied))
        while (recent.size > config.unlearnReachWords) recent.removeLast()
    }

    /** Liefert die tatsächlich angewandte Änderung (Form des vorhandenen Paars) oder null, wenn es nichts abzuziehen gab. */
    private fun applyPairChange(change: PairChange, nowMs: Long, config: CoreConfig): PairChange? =
        if (change.points > 0.0) {
            correctionPairs.add(change.typed, change.meant, change.points, nowMs, config.halfLifeDays)
            change
        } else {
            correctionPairs.subtract(change.typed, change.meant, -change.points, nowMs, config.halfLifeDays, config.deleteThreshold)
                ?.let { form -> change.copy(meant = form) }
        }

    /** Umkehrung von [learn]: Punkte von Wort, ggf. Paar und Tippfehler-Schritten zurücknehmen. */
    private fun unlearn(entry: Recent, nowMs: Long, config: CoreConfig) {
        if (entry.points > 0.0) {
            words.subtract(entry.stored, entry.points, nowMs, config.halfLifeDays, config.deleteThreshold)
            if (entry.prev != null) pairs.subtract(entry.prev, entry.stored, entry.points, nowMs, config.halfLifeDays, config.deleteThreshold)
            typos.subtract(entry.edits, entry.points, nowMs, config.halfLifeDays, config.deleteThreshold)
            meant.subtract(entry.stored, entry.points, entry.observation, nowMs, config.halfLifeDays, config.deleteThreshold)
        }
        fingers.subtract(entry.taps)
        entry.correctionPair?.let { change ->
            if (change.points > 0.0) correctionPairs.subtract(change.typed, change.meant, change.points, nowMs, config.halfLifeDays, config.deleteThreshold)
            else correctionPairs.add(change.typed, change.meant, -change.points, nowMs, config.halfLifeDays)
        }
        if (entry.conscious > 0.0) conscious.subtract(entry.stored, entry.conscious, nowMs, config.halfLifeDays, config.deleteThreshold)
    }

    /**
     * Schließt ein offenes Zurücknehmen ab.  [Settled.Same], wenn [committed] genau das zurückgenommene Wort ist
     * (schon mit pointsReverted gezählt -> kein zweiter Punkt).  Folgt stattdessen ein anderes Wort, wurde das
     * zurückgeholte weiterbearbeitet ("Mei" -> "Meier") oder ganz gelöscht und ersetzt ("hoer" -> "hier"):
     * "getippt, danach selbst geändert" -> Punkte des Zurücknehmens zurück.
     * WHY ohne Blick auf isResumed: wird das zurückgeholte Wort Buchstabe für Buchstabe gelöscht, meldet das Original
     *     kein Löschen; das nächste Wort ist dann ein frisches.  Sonst bliebe ein Tippfehler mit 2,0 geschützt.
     */
    private fun settlePendingRevert(committed: String, context: LearnContext, config: CoreConfig): Settled {
        val settling: RevertEditing.Settling = revertEditing.settle()
        val withdrawn: Recent? = settling.withdrawn
        // WHY zurück zur gleichen Form, ohne dass es im Aufbau gemeldet wurde: wie in [onComposing] gilt das Zurückholen wieder
        if (withdrawn != null && committed == withdrawn.committed) learn(withdrawn, context.nowMs, config)
        else if (withdrawn != null) return Settled.Replaced(withdrawn.committed)
        val pending: Recent = recent.firstOrNull()?.takeIf { it.pendingRevert } ?: return Settled.None
        recent.removeFirst()
        // WHY anderswo übernommen (Befund 2): das zurückgeholte Wort blieb stehen wie beim Feldwechsel; das übernommene lernt für sich
        if (settling.elsewhere) {
            recent.addFirst(pending.copy(pendingRevert = false))
            return Settled.None
        }
        if (committed == pending.committed) {
            recent.addFirst(pending.copy(pendingRevert = false))
            return Settled.Same
        }
        unlearn(pending, context.nowMs, config)
        return Settled.Replaced(pending.committed)
    }

    /**
     * Feldwechsel: das zurückgeholte Wort blieb stehen (z.B. direkt gesendet) -> Punkte gelten.
     * Merkliste der Korrekturen verfällt: sie gehört zum Text des alten Felds.
     */
    @Synchronized
    fun onFieldChanged() {
        reverted = null
        revertEditing.clear()
        val pending: Recent? = recent.firstOrNull()?.takeIf { it.pendingRevert }
        if (pending != null) {
            recent.removeFirst()
            recent.addFirst(pending.copy(pendingRevert = false))
        }
        corrections.clear()
    }

    /**
     * Das Original meldet: [text] wurde gelöscht, bearbeitet oder zurückgenommen -> letzten Lernschritt je Wort zurücknehmen.
     * [text] ist ein einzelnes Wort (Löschtaste) oder eine markierte Textstelle mit mehreren Wörtern (Wisch-Löschen, Auswahl).
     */
    @Synchronized
    fun onUnlearned(text: String, nowMs: Long, config: CoreConfig) {
        if (unlearnWord(text, nowMs, config)) return
        text.takeLast(MAX_UNLEARN_CHARS).split(WORD_SEPARATORS).forEach { word ->
            if (word.isNotEmpty() && word != text) unlearnWord(word, nowMs, config)
        }
    }

    /**
     * Nach [onUnlearned]: [committed] wurde nicht verworfen, sondern geht im nächsten Wort weiter ("Schule" -> "Schulen", "irge" + "dwie").
     * WHY: sonst gälte das nächste Wort als "drittes Wort" nach einer falschen Korrektur und lernte Tippfehler, die keine waren.
     * WHY markiert statt entfernt: führt das Weitertippen genau zum Getippten zurück ("dicts" -> "dict", "s" angehängt), ist das Neu-Tippen
     *     ([isIntendedRetype]); sonst korrigierte das wieder aufgenommene Wort jedes Mal neu (Gerät 2026-12-29).
     */
    @Synchronized
    fun onContinued(committed: String) {
        corrections.replaceAll { if (it.deleted && it.committed == committed) it.copy(continued = true) else it }
    }

    /** Liefert true, wenn [word] ein kürzlich übernommenes Wort oder eine kürzliche Korrektur war. */
    private fun unlearnWord(word: String, nowMs: Long, config: CoreConfig): Boolean {
        val index: Int = corrections.indexOfLast { !it.deleted && it.committed == word }
        if (index >= 0) corrections[index] = corrections[index].copy(deleted = true)
        val spaces: SpaceLearn? = spaceLearns.firstOrNull { it.committed == word }
        if (spaces != null) unlearnSpaces(spaces, nowMs, config)
        val entry: Recent = recent.firstOrNull { it.committed == word } ?: return index >= 0 || spaces != null
        recent.remove(entry)
        unlearn(entry, nowMs, config)
        return true
    }

    /** Umkehrung von [MeantCounts.addMissingSpaces] für [entry]; danach nicht mehr zurücknehmbar (kein zweites Abziehen). */
    private fun unlearnSpaces(entry: SpaceLearn, nowMs: Long, config: CoreConfig) {
        spaceLearns.remove(entry)
        meant.subtractMissingSpaces(entry.count, config.pointsTyped, nowMs, config.halfLifeDays, config.deleteThreshold)
    }

    /** Gelerntes wurde in den Einstellungen gelöscht oder zurückgenommen -> Merklisten passen nicht mehr zum Stand. */
    @Synchronized
    fun forgetRecent() {
        recent.clear()
        revertEditing.clear()
        corrections.clear()
        spaceLearns.clear()
    }

    /**
     * Getipptes ist ein Kürzel -> weder Kürzel noch Zieltext bekommen Punkte (auch nicht das zurückgeholte Kürzel).
     * WHY beide Formen: beim Zurücknehmen/Wiederaufnehmen ist nicht mehr bekannt, ob automatisch großgeschrieben wurde.
     */
    /**
     * INVARIANT: kein Lernen in Inkognito-/Passwort-Feldern und Apps mit "nicht lernen", auch keine Fehlerphase.
     * WHY ohne angetippten Vorschlag: Vorhersage und Vervollständigung („Ent“ → „Entscheidung“) zählten jeden ergänzten Buchstaben als Fehler (Fund 1).
     */
    private fun observePhase(typed: String, committed: String, kind: CommitKind, context: LearnContext, config: CoreConfig, touch: TouchInput?) {
        if (kind == CommitKind.PICKED || !mayLearn(context, config)) return
        val p: ProbabilityConfig = config.probability
        if (config.phaseEnabled) phase.onCommitted(typed, committed, context.nowMs, p)
        if (config.spreadPhaseEnabled && touch != null) spread.onCommitted(typed, committed, touch, fingers.spreads(touch.posture, p.defaultSpread), context.nowMs, p)
    }

    /** Fehler- und Streuungsphase zum Zeitpunkt [nowMs]; je 1, wenn ausgeschaltet ([CoreConfig.phaseEnabled], [CoreConfig.spreadPhaseEnabled]). */
    fun phase(nowMs: Long, config: CoreConfig): PhaseReading = PhaseReading(
        if (config.phaseEnabled) phase.factor(nowMs, config.probability) else 1.0,
        if (config.spreadPhaseEnabled) spread.scale(nowMs, config.probability) else 1.0,
    )

    private fun isShortcutKey(typed: String): Boolean =
        shortcuts.isShortcut(typed, atSentenceStart = false) || shortcuts.isShortcut(typed, atSentenceStart = true)

    /** Lernen erlaubt (Einstellung, Feld, App-Modus); auch für die Sprach-Zähler ([MBoardCore.onCommitted]). */
    fun mayLearn(context: LearnContext, config: CoreConfig): Boolean =
        config.learningEnabled && !context.fieldBlocksLearning && !context.appMode.blocksLearning

    private companion object {
        /** Wert eines bewussten Ereignisses im Zähler "bewusst"; das Gewicht setzt B ([ProbabilityConfig.consciousFactor]). */
        const val CONSCIOUS_POINT: Double = 1.0

        /** Punkte je Korrektur von Hand im Korrektur-Paar (E11); als Quote gewogen in [ErrorModel]. */
        const val CORRECTION_PAIR_POINT: Double = 1.0

        /** So viele Wörter nach einer Autokorrektur gilt "gelöscht und erneut getippt" noch als Absicht. */
        const val CORRECTION_WINDOW: Long = 8L

        /** Von einer gelöschten Textstelle zählt nur das Ende: mehr als [CoreConfig.MAX_UNLEARN_REACH_WORDS] Wörter sind ohnehin nicht gemerkt. */
        const val MAX_UNLEARN_CHARS: Int = 2000

        /** Trennt eine Textstelle in Wörter; Apostroph und Bindestrich gehören zum Wort ([WordForms.isLearnable]). */
        val WORD_SEPARATORS: Regex = Regex("[^\\p{L}\\p{N}'’-]+")
    }
}
