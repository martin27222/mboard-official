// WHAT: Brücke zwischen Original (HeliBoard) und Bewertungsschicht (mboard-core).
// Je Anschlussstelle im Original genau eine Funktion (Liste: README_MBOARD_ANSCHLUSSSTELLEN.md).
// WHY: keine Regeln hier: die Brücke erhebt nur Werte und führt Entscheidungen aus; entschieden wird in mboard-core (testbar).
// WHY: alle Funktionen ohne geladenen Kern = Verhalten des Originals: die Datenbank lädt im Hintergrund, Tippen darf nie warten.
package io.github.martin27222.mboard

import android.content.Context
import android.content.res.Configuration
import android.os.SystemClock
import com.android.inputmethod.latin.utils.BinaryDictionaryUtils
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.KeyDetector
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.keyboard.KeyboardElement
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.PopupKeysDetector
import helium314.keyboard.latin.BuildConfig
import helium314.keyboard.latin.DictionaryFacilitator
import helium314.keyboard.latin.LastComposedWord
import helium314.keyboard.latin.NgramContext
import helium314.keyboard.latin.RichInputConnection
import helium314.keyboard.latin.WordComposer
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.settings.SettingsValues
import helium314.keyboard.latin.suggestions.SuggestedWordInfo
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.prefs
import io.github.martin27222.mboard.core.CachedLookup
import io.github.martin27222.mboard.core.CommitKind
import io.github.martin27222.mboard.core.CoreConfig
import io.github.martin27222.mboard.core.Decision
import io.github.martin27222.mboard.core.DecisionInput
import io.github.martin27222.mboard.core.FingerOffsets
import io.github.martin27222.mboard.core.KeyChoiceInput
import io.github.martin27222.mboard.core.KeyChoiceOutcome
import io.github.martin27222.mboard.core.KeyChoiceResult
import io.github.martin27222.mboard.core.KeyPoint
import io.github.martin27222.mboard.core.LanguageDefaults
import io.github.martin27222.mboard.core.LanguageSource
import io.github.martin27222.mboard.core.LearnContext
import io.github.martin27222.mboard.core.MBoardCore
import io.github.martin27222.mboard.core.OffsetEstimate
import io.github.martin27222.mboard.core.OriginalSuggestion
import io.github.martin27222.mboard.core.OriginalView
import io.github.martin27222.mboard.core.Posture
import io.github.martin27222.mboard.core.RevertTrail
import io.github.martin27222.mboard.core.SeparatorTap
import io.github.martin27222.mboard.core.SentenceStart
import io.github.martin27222.mboard.core.ShortcutHit
import io.github.martin27222.mboard.core.TouchInput
import io.github.martin27222.mboard.core.WordForms
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

object MBoardBridge {
    private const val TAG: String = "MBoardBridge"

    /** So viele Zeichen je Wort führt das Original Fingerpunkte (WordComposer.MAX_WORD_LENGTH). */
    private const val MAX_TRACKED_TAPS: Int = 48

    /** So viele Tastenerkennungen werden gemerkt.  WHY 8: genug für überlappende Tipps mehrerer Finger, alte verfallen. */
    private const val MAX_RECENT_TAPS: Int = 8

    /** Längste Zeit (ms) zwischen Aufsetzen und Loslassen, in der ein noch nicht übernommener Tipp als Taste davor gilt.  Startwert ohne Beleg. */
    private const val ROLLOVER_MS: Long = 1000L

    /** Quelle eigener Kandidaten in der Vorschlagsliste des Originals. */
    private val PERSONAL_DICTIONARY: Dictionary = Dictionary.PhonyDictionary("mboard_personal")

    /** So viel Text vor dem Cursor wird für den Abgleich mit einer älteren Übernahme gelesen. */
    private const val LOOK_BEHIND_CHARS: Int = 300

    /**
     * Höchstzahl gemerkter Wörterbuch-Abfragen je Art.  WHY 10.000: Messung 2026-12-24 (README_MBOARD_RECHENZEIT.md): 5.000 → 10.000 spart ein
     *     Zehntel der Rechenzeit, 20.000 kaum mehr; geschätzt 1 bis 2 MB je Art (nicht gemessen).
     */
    private const val DICTIONARY_CACHE_SIZE: Int = 10_000

    /**
     * Neubau der Modelle nach einem neuen Wort ([MBoardCore], [io.github.martin27222.mboard.core.BackgroundBuild]): ein Thread, niedrige Priorität.
     * WHY niedrig: Tastendrücke und Vorschläge gehen vor; bis der Bau fertig ist, gilt das alte Modell.
     * WHY eigener Fehler-Handler: sonst beendet eine Ausnahme im Bau die App; so bleibt das alte Modell, der Executor ersetzt den Thread.
     *     Nur Art und Stelle, keine Meldung (sie kann Wörter enthalten).
     */
    private val modelBuilds: Executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "mboard-model-build").apply {
            priority = Thread.MIN_PRIORITY
            isDaemon = true
            setUncaughtExceptionHandler { _, e -> Log.e(TAG, "model build failed: ${e.javaClass.name} at ${e.stackTrace.firstOrNull()}") }
        }
    }

    /** Rücknehmbare Übernahmen des aktuellen Felds (Autokorrektur, Kürzel) mit dem Objekt des Originals dazu. */
    private val revertTrail = RevertTrail<LastComposedWord>()

    /**
     * Textverbindung des Originals, für die Satzanfang-Erkennung auch im Vorschlags-Thread.
     * WHY gemerkt: die Anschlussstelle in Suggest.kt hat keine Verbindung; das Original liest dort selbst Text (NgramContext).
     * WHY schwach: hält sonst den Tastatur-Dienst über sein Ende hinaus fest.
     */
    @Volatile private var connectionRef: WeakReference<RichInputConnection>? = null

    /** Zuletzt benutzte Wörterbücher, für die Einstellungen ([dictionaryCheck]).  WHY schwach: wie [connectionRef]. */
    @Volatile private var facilitatorRef: WeakReference<DictionaryFacilitator>? = null

    /** Tastenmitten der zuletzt benutzten Tastatur.  WHY gemerkt: je Tastendruck gebraucht, ändert sich nur beim Layout-Wechsel. */
    @Volatile private var keyCentres: Pair<Keyboard, Map<Char, KeyPoint>>? = null

    /** Fingerpunkt nach Abzug (Pixel), abgezogener Versatz und Aufsetzzeit (null = unbekannt, z.B. Aufklapp-Menü) eines Zeichens. */
    private class AppliedTap(val x: Int, val y: Int, val offset: OffsetEstimate, val downMs: Long?)

    /**
     * Je Zeichen-Index des laufenden Worts der zuletzt gespeicherte Fingerpunkt ([correctedTouchPoint]).
     * WHY: gelernt wird aus Rohpunkten, das Original speichert nur den verschobenen Punkt.
     * WHY Index statt Liste: das Original überschreibt beim Weitertippen nach Löschen denselben Index; passt der Punkt
     *     beim Lesen nicht mehr ([touchInput]), gilt der Rohpunkt als unbekannt.
     * WHY atomar: geschrieben im UI-Thread, gelesen auch im Vorschlags-Thread.
     */
    private val appliedTaps = AtomicReferenceArray<AppliedTap?>(MAX_TRACKED_TAPS)

    /**
     * Je Zeichen-Index des laufenden Worts die Tastenwahl, die einen anderen Buchstaben als das Rechteck ergab (null = keine).
     * WHY: Zähler "behalten / rückgängig" ([io.github.martin27222.mboard.core.KeyChoiceOutcome]) urteilen erst beim Übernehmen oder Neu-Tippen.
     */
    private val keyChoiceMarks = AtomicReferenceArray<KeyChoiceResult?>(MAX_TRACKED_TAPS)

    /**
     * Tastenerkennung eines Punkts (Pixel wie gespeichert): Shift-Tipp davor und Tastenwahl (null = Baustein aus).
     * [timeMs] = Zeitpunkt der Erkennung, [downMs] = Aufsetzen laut Android.
     * WHY beide: wartet der UI-Thread auf Vorschläge, stauen sich Tipps; ihre Erkennungen folgen dann viel dichter als die Finger.
     */
    private class TapRecord(
        val x: Int, val y: Int, val manualShift: Boolean, val result: KeyChoiceResult?, val letter: Char, val timeMs: Long, val downMs: Long,
    )

    /**
     * Letzte Aufsetz-Erkennungen (eine je Tipp); das gespeicherte Zeichen ([correctedTouchPoint]) findet seine über den Punkt.
     * WHY über den Punkt: die Taste steht beim Aufsetzen fest, das Zeichen kommt beim Loslassen; bei überlappenden Tipps (zweiter
     *     Finger setzt vor dem Loslassen des ersten auf) wäre "die letzte" falsch.  Das Original speichert den Punkt, an dem die Taste
     *     zuletzt wechselte (`PointerTracker.mKeyX`) = Aufsetzpunkt, solange der Finger auf der Taste bleibt.
     * WHY nur UI-Thread: Tastenerkennung und Zeichen-Verarbeitung laufen dort; trotzdem synchronisiert (billig, sicher).
     */
    private val recentTaps = ArrayDeque<TapRecord>()

    /** Wahl eines Fingers beim Aufsetzen: [rectKey] = Rechteck-Taste am Aufsetzpunkt, [key] = gelieferte Taste. */
    private class PointerChoice(val rectKey: Key, val key: Key, val tap: TapRecord)

    /**
     * Je Finger (Pointer-Nummer des Originals) die Wahl beim Aufsetzen; geschützt durch [recentTaps].
     * WHY eingefroren: Bewegungen rufen die Erkennung erneut; neu rechnen könnte die Wahl kippen, und das Original wertet einen
     *     Tastenwechsel als Weiterziehen (Tipp abgebrochen oder vorzeitig ausgelöst).  Außerdem rechnet so nur das Aufsetzen.
     */
    private val pointerChoices = HashMap<Int, PointerChoice>()

    /** Finger, deren nächste Erkennung ein Aufsetzen ist ([onPointerDown]), mit dessen Zeitpunkt. */
    private val pointersDown = HashMap<Int, Long>()

    /** Je Zeichen-Index des laufenden Worts: nach Shift-Tipp getippt (für Versatz und Lernen, [FingerOffsets.prevKey]). */
    private val shiftedTaps = AtomicReferenceArray<Boolean?>(MAX_TRACKED_TAPS)

    /** Je Zeichen-Index des laufenden Worts: Ergebnis der Tastenwahl (auch unverändert), fürs Entscheidungs-Protokoll. */
    private val keyChoices = AtomicReferenceArray<KeyChoiceResult?>(MAX_TRACKED_TAPS)

    /** Wort im Aufbau des Originals (für die Taste davor bei der Tastenwahl).  WHY schwach: hält sonst den Tastatur-Dienst fest. */
    @Volatile private var wordComposerRef: WeakReference<WordComposer>? = null

    private val loadStarted = AtomicBoolean(false)
    private val state = MutableStateFlow<MBoardCore?>(null)

    /** Startwerte je Sprache, gelesen mit dem Kern in [ensureLoaded]; [refreshConfig] nutzt sie ohne Dateizugriff (läuft im Hauptthread). */
    @Volatile private var languages: Map<String, LanguageDefaults> = emptyMap()

    /** Geladener Kern; null, solange die Datenbank noch lädt.  Die Einstellungen beobachten diesen Wert. */
    val core: StateFlow<MBoardCore?> = state

    /** Lädt die Datenbank und die Kompositum-Tabellen einmal im Hintergrund. */
    fun ensureLoaded(context: Context) {
        if (!loadStarted.compareAndSet(false, true)) return
        val appContext: Context = context.applicationContext
        val database = MBoardDatabase.create(appContext)
        database.load { persisted ->
            if (persisted == null) {
                loadStarted.set(false) // nächster Feldwechsel versucht es erneut
            } else {
                // WHY hier: läuft schon im Hintergrund-Thread der Datenbank
                val loadedLanguages: Map<String, LanguageDefaults> = MBoardLanguageTables.languages(appContext)
                val loaded = MBoardCore(persisted, database, MBoardPrefs.readConfig(appContext.prefs(), loadedLanguages),
                    MBoardLanguageTables.compounds(appContext), MBoardLanguageTables.commonWords(appContext),
                    MBoardLanguageTables.endings(appContext), MBoardLanguageTables.wordPairs(appContext), MBoardLanguageTables.letters(appContext),
                    modelBuilds)
                loaded.prune(System.currentTimeMillis())
                loaded.warmUp()
                languages = loadedLanguages // WHY vor dem Kern: wer den Kern sieht, findet die Sprachen schon vor
                state.value = loaded
                Log.i(TAG, "loaded ${loaded.words.size} words, ${loaded.pairs.size} pairs")
            }
        }
    }

    /**
     * Wiederherstellung: ersetzt die Datenbank durch die vorbereitete Datei ([MBoardDatabase.replace]) und lädt den Kern neu.
     * Bis dahin gilt der alte Kern; seine Schreibvorgänge danach entfallen.  Blockiert; nicht im UI-Thread aufrufen.
     * WHY Laden erst nach dem Tausch: [loadStarted] bleibt bis dahin gesetzt, kein paralleles Laden liest die alte Datei.
     * WHY auch bei Fehler neu laden: der alte Kern schreibt nach [MBoardDatabase.replace] nichts mehr; dann gilt wieder die alte Datei.
     */
    fun replaceDatabase(context: Context) {
        try {
            MBoardDatabase.replace(context)
        } finally {
            state.value = null // WHY: bis der neue Kern da ist, wie das Original (Kopfzeile)
            loadStarted.set(false)
            ensureLoaded(context)
        }
    }

    /** Übernimmt geänderte Einstellungen in den Kern. */
    fun refreshConfig(context: Context) {
        state.value?.config = MBoardPrefs.readConfig(context.prefs(), languages)
    }

    /** Tastenmitten der zuletzt benutzten Tastatur (Tasten-Einheiten); leer, wenn seit dem Start nicht getippt wurde.  Für die Einstellungen. */
    fun lastKeyCentres(): Map<Char, KeyPoint> = keyCentres?.second ?: emptyMap()

    /**
     * Prüft, ob ein Wort in einem Hauptwörterbuch steht; WHY nicht isValidSpellingWord: das kennt auch den Verlauf des Originals, also Tippfehler.
     * null, wenn seit dem Start nicht getippt wurde oder kein Hauptwörterbuch geladen ist.
     */
    fun dictionaryCheck(): ((String) -> Boolean)? =
        facilitatorRef?.get()?.takeIf { it.hasAtLeastOneInitializedMainDictionary() }?.let { facilitator -> { word -> facilitator.mboardMainDictionaryFrequencies(word).isNotEmpty() } }

    // ---------------------------------------------------------------- Anschlussstellen

    /** InputLogic.startInput: bei jedem Feldwechsel Kern laden bzw. Einstellungen übernehmen. */
    @JvmStatic
    fun onStartInput(context: Context, connection: RichInputConnection, wordComposer: WordComposer) {
        connectionRef = WeakReference(connection)
        wordComposerRef = WeakReference(wordComposer)
        clearKeyChoices()
        clearTaps() // WHY: Tipps aus dem alten Feld sind keine Taste davor
        MBoardLateCorrection.settle() // WHY vor dem neuen Feld: das offene Wort steht im alten, dort bleibt es wie getippt
        MBoardLateSuggestions.clear()
        ensureLoaded(context)
        refreshConfig(context)
        revertTrail.clear() // Textstellen gelten nur im alten Feld
        MBoardWordEnd.clear()
        state.value?.onFieldChanged()
    }

    /**
     * InputLogic.handleSeparatorEvent: Treffer, wenn das getippte Wort ein Kürzel ist, sonst null.
     * [separatorCodePoint]: das Zeichen, das das Wort gerade beendet; gehört es zum Kürzel ("mz."), meldet der Treffer das.
     */
    @JvmStatic
    fun shortcutExpansion(wordComposer: WordComposer, separatorCodePoint: Int): ShortcutHit? {
        val loaded: MBoardCore = state.value ?: return null
        // WHY nicht bei Wischen/wieder aufgenommenem Wort: dort wurde das Kürzel nicht gerade getippt (unerwartetes Ersetzen).
        if (wordComposer.isBatchMode || wordComposer.isResumed) return null
        val separator: String = if (Character.isValidCodePoint(separatorCodePoint)) String(Character.toChars(separatorCodePoint)) else ""
        return loaded.expandShortcut(wordComposer.typedWord, capitalizeStart(wordComposer), separator)
    }

    /**
     * Suggest.getSuggestedWordsForNonBatchInput: ersetzt die Autokorrektur-Entscheidung des Originals.
     * Bei Korrektur auf ein eigenes Wort oder einen anderen Vorschlag steht dieser danach an erster Stelle von [suggestionsContainer]
     * (das Original übernimmt bei Autokorrektur den ersten Eintrag).
     * [originalAllowsCorrection]: Vorprüfung des Originals, nur fürs Entscheidungs-Protokoll.
     */
    @JvmStatic
    fun decideAutoCorrection(
        originalAllowsCorrection: Boolean,
        originalHasAutoCorrection: Boolean,
        typedWord: String,
        trailingSingleQuotesCount: Int,
        suggestionsContainer: MutableList<SuggestedWordInfo>,
        wordComposer: WordComposer,
        isCorrectionEnabled: Boolean,
        facilitator: DictionaryFacilitator,
        ngramContext: NgramContext,
        keyboard: Keyboard,
    ): Boolean {
        facilitatorRef = WeakReference(facilitator)
        val loaded: MBoardCore = state.value ?: return originalHasAutoCorrection
        if (typedWord.isEmpty() || trailingSingleQuotesCount > 0 || wordComposer.isBatchMode) return originalHasAutoCorrection
        val sentenceStart: Boolean = atSentenceStart(wordComposer)
        val request: RequestState = MBoardSuggestQueue.current() ?: requestState()
        val input = DecisionInput(
            typed = typedWord,
            atSentenceStart = sentenceStart,
            capitalizeStart = capitalizeStart(wordComposer),
            typedInDictionary = facilitator.isValidSpellingWord(typedWord)
                || (sentenceStart && facilitator.isValidSpellingWord(WordForms.lowerFirst(typedWord))),
            originalCorrection = if (originalHasAutoCorrection) suggestionsContainer.firstOrNull()?.word else null,
            // WHY wieder aufgenommen nicht hier gesperrt (Original: nie korrigieren, Suggest.kt): der Kern entscheidet nach Einstellung
            //     (CoreConfig.correctResumedWords, Vorgabe Nutzer 2026-12-25: sonst bliebe "Bildqualitat" nach neu getipptem Leerzeichen stehen)
            // WHY nicht bei Cursor vor oder mitten im Wort: das Original übernimmt so ein Wort nie korrigiert (InputLogic setzt es zurück);
            //     eine Korrektur hier schaltete nur die Unterstreichung ein, deren setComposingText den Cursor ans Wortende setzt (Gerät 2026-12-26)
            correctionAllowed = isCorrectionEnabled && wordComposer.isComposingWord && !wordComposer.isCursorFrontOrMiddleOfComposingWord,
            appMode = loaded.appRules.modeFor(Settings.getValues().mInputAttributes.mTargetApplicationPackageName),
            nowMs = request.atMs,
            prevWord = prevWord(ngramContext),
            originalSuggestions = suggestionsContainer.map { it.word },
            // WHY immer erhoben: Tipp-Ort prüft seinen Schalter selbst; das Protokoll zeigt den Finger-Versatz auch ohne ihn
            touch = touchInput(wordComposer, typedWord, keyboard),
            textToCursor = request.textToCursor,
            resumed = wordComposer.isResumed,
        )
        val loggedSuggestions: Int = loaded.config.originalSuggestionsConsidered
        val original: () -> OriginalView = {
            originalView(originalAllowsCorrection, originalHasAutoCorrection, typedWord, suggestionsContainer, loggedSuggestions)
        }
        return when (val decision: Decision = loaded.decide(input, languageSource(facilitator), original)) {
            Decision.KeepTyped -> false
            Decision.UseOriginal -> originalHasAutoCorrection
            is Decision.Correct -> {
                moveToFront(decision.word, suggestionsContainer)
                true
            }
            is Decision.Joined -> {
                suggestionsContainer.removeAll { it.word == decision.word }
                suggestionsContainer.add(0, MBoardJoinedWord.suggestion(decision))
                true
            }
        }
    }

    /**
     * Zeit und Text bis zum Cursor beim Stellen einer Vorschlags-Anfrage ([MBoardSuggestQueue.newestOnly], UI-Thread).
     * WHY Zeit der Anfrage: danach ordnet der Kern Entscheidungen dem Wort zu, vor dessen Übernahme sie gestellt wurden ([OpenDecisions]).
     */
    class RequestState(val atMs: Long, val textToCursor: String)

    fun requestState(): RequestState = RequestState(
        System.currentTimeMillis(), connectionRef?.get()?.getTextBeforeCursor(SentenceStart.LOOK_BEHIND_CHARS, 0)?.toString() ?: "",
    )

    /**
     * InputLogic.commitChosenWord: ein Wort wurde ins Feld übernommen.  Gelernt wird sofort, außer die Rechnung für das Wort läuft noch: dann
     *     erst mit dem endgültigen Text ([MBoardLateCorrection]).
     */
    @JvmStatic
    fun onWordCommitted(
        wordComposer: WordComposer,
        chosenWord: String,
        commitType: Int,
        settingsValues: SettingsValues,
        facilitator: DictionaryFacilitator,
        hasSlowInputConnection: Boolean,
        ngramContext: NgramContext,
        separator: String,
    ) {
        // WHY zuerst: ein noch offenes Wort davor gilt jetzt wie getippt und lernt vor diesem (Reihenfolge wie im Text)
        MBoardLateCorrection.settle()
        // WHY vor allen Rücksprüngen: die Rechnung gilt nur für das Wort, das jetzt übernommen ist
        val late: MBoardLateSuggestions.Open? = MBoardLateSuggestions.pendingFor(wordComposer)
        val loaded: MBoardCore = state.value ?: return
        if (wordComposer.isBatchMode) return // Wischen ist kein Ziel (README_MBOARD_CORE.md "Rules")
        val kind: CommitKind = when (commitType) {
            LastComposedWord.COMMIT_TYPE_USER_TYPED_WORD -> CommitKind.TYPED
            LastComposedWord.COMMIT_TYPE_MANUAL_PICK -> CommitKind.PICKED
            LastComposedWord.COMMIT_TYPE_DECIDED_WORD -> CommitKind.DECIDED
            else -> return
        }
        val typed: String = wordComposer.typedWord
        // WHY ohne Getipptes nichts zu lernen außer bei angetipptem Vorschlag (Vorhersage); dann auch keinen Tipp der Leertaste verbrauchen
        val learnsWord: Boolean = typed.isNotEmpty() || kind == CommitKind.PICKED
        val commit = Commit(
            core = loaded,
            typed = typed,
            kind = kind,
            learnsWord = learnsWord,
            keyChoices = typed.indices.map { if (it < MAX_TRACKED_TAPS) keyChoiceMarks.get(it) else null },
            atSentenceStart = atSentenceStart(wordComposer),
            prevWord = prevWord(ngramContext),
            facilitator = facilitator,
            context = learnContext(loaded, settingsValues, facilitator, hasSlowInputConnection),
            touch = if (!learnsWord) null else
                KeyboardSwitcher.getInstance().keyboard?.let { touchInput(wordComposer, typed, it, separatorTap(it, loaded, separator)) },
        )
        clearKeyChoices()
        val connection: RichInputConnection? = connectionRef?.get()
        // WHY nur Autokorrektur des Getippten: ein angetippter Vorschlag oder eine schon gewählte Korrektur ist endgültig
        if (late == null || kind != CommitKind.DECIDED || chosenWord != typed || connection == null || !connection.isCursorPositionKnown) {
            learn(commit, chosenWord)
            return
        }
        loaded.onCommitPending(commit.context.nowMs)
        MBoardLateCorrection.begin(MBoardLateCorrection.Pending(
            typed, separator, connection.expectedSelectionEnd, late.holder, late.requestId, ngramContext, facilitator,
        ) { committed -> learn(commit, committed) })
    }

    /**
     * Alles, was das Lernen eines übernommenen Worts braucht, erhoben beim Übernehmen.
     * WHY eingefroren: bei nachträglicher Korrektur wird erst gelernt, wenn das nächste Wort schon im Aufbau ist (Tipps, Tastatur, Zeit).
     */
    private class Commit(
        val core: MBoardCore,
        val typed: String,
        val kind: CommitKind,
        val learnsWord: Boolean,
        val keyChoices: List<KeyChoiceResult?>,
        val atSentenceStart: Boolean,
        val prevWord: String?,
        val facilitator: DictionaryFacilitator,
        val context: LearnContext,
        val touch: TouchInput?,
    )

    private fun learn(commit: Commit, committed: String) {
        commit.core.onKeyChoicesCommitted(commit.typed, committed, commit.keyChoices)
        if (!commit.learnsWord) return
        commit.core.onCommitted(
            typed = commit.typed,
            committed = committed,
            kind = commit.kind,
            atSentenceStart = commit.atSentenceStart,
            prevWord = commit.prevWord,
            isInDictionary = { commit.facilitator.isValidSpellingWord(it) },
            languages = languageSource(commit.facilitator),
            context = commit.context,
            touch = commit.touch,
        )
    }

    /**
     * WordComposer.applyProcessedEvent: Fingerpunkt des [index]-ten Zeichens ([codePoint]) um den gelernten Finger-Versatz
     * zurückschieben, bevor das Original ihn speichert; liefert {x, y} in Pixeln.  [typedWord] enthält das Zeichen schon.
     * Unverändert ohne Kern, ohne Tastatur, bei Kennwerten statt Punkt (< 0) und für Zeichen ohne eigene Taste.
     */
    @JvmStatic
    fun correctedTouchPoint(index: Int, typedWord: CharSequence, codePoint: Int, x: Int, y: Int): IntArray {
        if (index !in 0 until MAX_TRACKED_TAPS) return intArrayOf(x, y)
        val tap: TapRecord? = takeTap(x, y)
        shiftedTaps.set(index, tap?.manualShift == true)
        keyChoices.set(index, tap?.result)
        recordKeyChoice(index, codePoint, tap?.result)
        val offset: OffsetEstimate? = fingerOffsetAt(index, typedWord, codePoint, x, y)
        val keyboard: Keyboard? = KeyboardSwitcher.getInstance().keyboard
        if (offset == null || keyboard == null) {
            appliedTaps.set(index, null)
            return intArrayOf(x, y)
        }
        val corrected = AppliedTap(
            (x - offset.x * keyboard.mMostCommonKeyWidth).roundToInt(), (y - offset.y * keyboard.mMostCommonKeyHeight).roundToInt(), offset, tap?.downMs,
        )
        appliedTaps.set(index, corrected)
        return intArrayOf(corrected.x, corrected.y)
    }

    /** PointerTracker.onDownKey: Finger [pointerId] setzt um [eventTimeMs] auf (MotionEvent, Uhr wie uptimeMillis); seine nächste Erkennung ([chooseKey]) wählt neu. */
    @JvmStatic
    fun onPointerDown(pointerId: Int, eventTimeMs: Long) {
        synchronized(recentTaps) {
            pointerChoices.remove(pointerId)
            pointersDown[pointerId] = eventTimeMs
        }
    }

    /**
     * PointerTracker.onMoveKeyInternal: Taste nach Wahrscheinlichkeit ([io.github.martin27222.mboard.core.KeyChoice]) statt nach Rechteck.
     * Gewählt wird nur beim Aufsetzen; danach liefert das die gewählte Taste, solange der Finger im Rechteck der Aufsetz-Taste bleibt,
     * sonst das Rechteck ([hit]).  [x]/[y]: Punkt der Rechteck-Prüfung (dasselbe speichert das Original je Zeichen).
     * Unverändert ([hit]) ohne Kern, in Aufklapp-Menüs, außerhalb der Buchstaben-Tastaturen, für Nicht-Buchstaben und bei Baustein aus.
     */
    @JvmStatic
    fun chooseKey(pointerId: Int, keyDetector: KeyDetector, x: Int, y: Int, hit: Key?): Key? {
        val downMs: Long?
        val frozen: PointerChoice?
        synchronized(recentTaps) {
            downMs = pointersDown.remove(pointerId)
            frozen = pointerChoices[pointerId]
        }
        if (downMs == null) return keptKey(pointerId, frozen, hit)
        val chosen: Choice = choose(keyDetector, x, y, hit) ?: return hit
        val tap = TapRecord(x, y, chosen.manualShift, chosen.result, chosen.result?.chosen ?: chosen.hitLetter, SystemClock.uptimeMillis(), downMs)
        synchronized(recentTaps) {
            addTap(tap)
            if (hit != null) pointerChoices[pointerId] = PointerChoice(hit, chosen.key, tap)
        }
        return chosen.key
    }

    /** Ergebnis einer Wahl beim Aufsetzen ([choose]). */
    private class Choice(val key: Key, val hitLetter: Char, val manualShift: Boolean, val result: KeyChoiceResult?)

    /**
     * Bewegung von Finger [pointerId]: im Rechteck der Aufsetz-Taste bleibt die Wahl; verlässt er es, gilt das Rechteck und die
     * Aufsetz-Erkennung verfällt (WHY: das Original speichert dann einen anderen Punkt oder bricht den Tipp ab).
     */
    private fun keptKey(pointerId: Int, frozen: PointerChoice?, hit: Key?): Key? {
        if (frozen == null) return hit
        if (hit === frozen.rectKey) return frozen.key
        synchronized(recentTaps) {
            pointerChoices.remove(pointerId)
            recentTaps.remove(frozen.tap)
        }
        return hit
    }

    /** Wahl am Aufsetzpunkt [x]/[y]; null = Erkennung nicht zuständig (Rechteck gilt, nichts gemerkt). */
    private fun choose(keyDetector: KeyDetector, x: Int, y: Int, hit: Key?): Choice? {
        val loaded: MBoardCore = state.value ?: return null
        if (keyDetector is PopupKeysDetector) return null
        val keyboard: Keyboard = keyDetector.keyboard ?: return null
        if (hit == null || !keyboard.mId.element.isAlphabet) return null
        if (hit.code !in Char.MIN_VALUE.code..Char.MAX_VALUE.code) return null
        val keyWidth: Double = keyboard.mMostCommonKeyWidth.toDouble()
        val keyHeight: Double = keyboard.mMostCommonKeyHeight.toDouble()
        if (keyWidth <= 0.0 || keyHeight <= 0.0 || x < 0 || y < 0) return null
        val choiceKeys: ChoiceKeys = choiceKeysOf(keyboard, keyWidth, keyHeight)
        val hitLetter: Char = Character.toLowerCase(hit.code).toChar()
        if (hitLetter !in choiceKeys.centres) return null
        val manualShift: Boolean = keyboard.mId.element == KeyboardElement.ALPHABET_MANUAL_SHIFTED
        val input = KeyChoiceInput(
            KeyPoint(x / keyWidth, y / keyHeight), hitLetter, prevKeyAtTap(manualShift, x, y, keyWidth), choiceKeys.centres, choiceKeys.halfSpans,
        )
        val result: KeyChoiceResult? = loaded.chooseKey(posture(), input, System.currentTimeMillis())
        val key: Key = result?.takeIf { it.changed }?.let { letterKey(keyboard, it.chosen) } ?: hit
        if (BuildConfig.DEBUG && result != null && result.changed) {
            Log.d(TAG, "key choice ${result.hit} -> ${result.chosen} (${result.reason}, prev ${input.prev}, p ${result.posteriors})")
        }
        return Choice(key, hitLetter, manualShift, result)
    }

    /** InputLogic.revertCommit: Autokorrektur per Löschtaste zurückgenommen, [typedWord] steht wieder im Feld. */
    @JvmStatic
    fun onCommitReverted(
        typedWord: String,
        settingsValues: SettingsValues,
        facilitator: DictionaryFacilitator,
        hasSlowInputConnection: Boolean,
    ) {
        MBoardLateCorrection.settle()
        val loaded: MBoardCore = state.value ?: return
        if (typedWord.isEmpty()) return
        loaded.onReverted(typedWord, { facilitator.isValidSpellingWord(it) }, learnContext(loaded, settingsValues, facilitator, hasSlowInputConnection))
    }

    /** InputLogic.commitChosenWord, nach `mWordComposer.commitWord`: merkt eine rücknehmbare Übernahme samt Textstelle. */
    @JvmStatic
    fun onCommitFinished(lastComposedWord: LastComposedWord, connection: RichInputConnection) {
        if (!connection.isCursorPositionKnown) {
            revertTrail.clear()
            return
        }
        // der Text ist übernommen, das Trennzeichen folgt erst -> Cursor steht am Wortende
        rememberCommit(lastComposedWord, connection.expectedSelectionEnd)
        MBoardLateCorrection.onCommitFinished(lastComposedWord)
    }

    /** Merkt [lastComposedWord] mit Wortende [endPos] fürs Zurücknehmen ([olderRevertibleCommit]); auch nach nachträglicher Korrektur. */
    internal fun rememberCommit(lastComposedWord: LastComposedWord, endPos: Int) {
        revertTrail.remember(
            lastComposedWord.mCommittedWord.toString(), lastComposedWord.mSeparatorString, endPos, lastComposedWord.takeIf { it.canRevertCommit() }
        )
    }

    /** Verbindung und Wort im Aufbau des aktuellen Felds ([onStartInput]); null ohne Feld. */
    internal fun connection(): RichInputConnection? = connectionRef?.get()

    internal fun wordComposer(): WordComposer? = wordComposerRef?.get()

    /**
     * InputLogic.handleBackspaceEvent, vor dem Zurücknehmen des Originals: wurde bis hinter Wort + Trennzeichen einer
     * älteren Übernahme zurückgelöscht, liefert das diese als "letztes Wort" -> das Original nimmt sie wie gewohnt zurück.
     * Sonst [current].
     */
    @JvmStatic
    fun olderRevertibleCommit(connection: RichInputConnection, current: LastComposedWord): LastComposedWord {
        if (connection.hasSelection()) return current
        val reach: Int = olderRevertReach(connection)
        if (reach <= 0) return current
        val text: CharSequence = connection.getTextBeforeCursor(LOOK_BEHIND_CHARS, 0) ?: return current
        val older: LastComposedWord =
            revertTrail.takeAfterSeparator(text, connection.expectedSelectionStart, reach) ?: return current
        return reactivated(older, older.mSeparatorString)
    }

    /**
     * InputLogic.handleBackspaceEvent, nach dem Löschen einer Auswahl (Wisch-Löschen): endet der Text jetzt genau
     * mit einer älteren Übernahme, liefert das diese (ohne Trennzeichen, es ist schon gelöscht); sonst null.
     */
    @JvmStatic
    fun olderRevertibleCommitAtWordEnd(connection: RichInputConnection): LastComposedWord? {
        val reach: Int = olderRevertReach(connection)
        if (reach <= 0) return null
        val text: CharSequence = connection.getTextBeforeCursor(LOOK_BEHIND_CHARS, 0) ?: return null
        val older: LastComposedWord =
            revertTrail.takeAtWordEnd(text, connection.expectedSelectionStart, reach) ?: return null
        return reactivated(older, LastComposedWord.NOT_A_SEPARATOR)
    }

    /** Übernahme [word], an deren Ende der Cursor steht, wieder rücknehmbar machen ([MBoardWordEnd]; [olderRevertibleCommit] hat sie evtl. entnommen). */
    internal fun rememberRevertible(word: LastComposedWord, connection: RichInputConnection) =
        revertTrail.remember(word.mCommittedWord.toString(), word.mSeparatorString, connection.expectedSelectionEnd, word)

    /** InputLogic.unlearnWord: das Original meldet ein gelöschtes, bearbeitetes oder zurückgenommenes Wort. */
    @JvmStatic
    fun onWordUnlearned(word: String) {
        // WHY settle zuerst: das offene Wort muss gelernt sein, bevor das Original es vergisst (sonst lernt es danach doch noch)
        MBoardLateCorrection.settle()
        state.value?.onUnlearned(word, System.currentTimeMillis())
    }

    /** InputLogic, nach unlearnWord: das gelöschte [word] geht im nächsten Wort weiter (Anschlussstellen 16, 18). */
    @JvmStatic
    fun onWordContinued(word: String) {
        MBoardLateCorrection.settle()
        state.value?.onContinued(word)
    }

    // ---------------------------------------------------------------- Helfer

    /**
     * Versatz für den Tipp [index] (Rohpunkt [x]/[y] in Pixeln); [OffsetEstimate.NONE] = Rohpunkt bleibt, ist aber bekannt
     * (z.B. Baustein aus, Zeichen ohne eigene Taste); null = kein verwertbarer Punkt.
     * Taste davor = das Zeichen davor im Getippten: dort kam der Finger her.
     */
    private fun fingerOffsetAt(index: Int, typedWord: CharSequence, codePoint: Int, x: Int, y: Int): OffsetEstimate? {
        val loaded: MBoardCore = state.value ?: return null
        val keyboard: Keyboard = KeyboardSwitcher.getInstance().keyboard ?: return null
        // WHY < 0: das Original trägt dort Kennwerte ein (kein Punkt, Vorschlagsleiste, externe Tastatur; Constants.*_COORDINATE)
        if (x < 0 || y < 0 || index > typedWord.length - 1) return null
        val keyWidth: Double = keyboard.mMostCommonKeyWidth.toDouble()
        val keyHeight: Double = keyboard.mMostCommonKeyHeight.toDouble()
        if (keyWidth <= 0.0 || keyHeight <= 0.0) return null
        if (codePoint !in Char.MIN_VALUE.code..Char.MAX_VALUE.code) return OffsetEstimate.NONE
        val keys: Map<Char, KeyPoint> = keyCentresOf(keyboard, keyWidth, keyHeight)
        val key: Char = Character.toLowerCase(codePoint).toChar()
        if (key !in keys) return OffsetEstimate.NONE
        val prev: Char = FingerOffsets.prevKey(typedWord, index, shiftedTaps.get(index) == true)
        return loaded.fingerOffset(posture(), prev, key, keys)
    }

    /**
     * Taste davor für die Tastenwahl ([FingerOffsets.prevKeyAtTap]); null = unbekannt.
     * WHY von Hand umgeschaltet = Element ALPHABET_MANUAL_SHIFTED: Feststelltaste und Umschalt-Automatik sind kein Shift-Tipp davor.
     */
    private fun prevKeyAtTap(manualShift: Boolean, x: Int, y: Int, keyWidth: Double): Char? {
        // WHY null ohne Wort-Zusammensetzung: das Wort im Aufbau bleibt dort leer, jeder Buchstabe sähe wie ein Wortanfang aus;
        //     auch kein noch gedrückter Tipp, weil dort kein Zeichen seine Erkennung abholt (Taste davor wäre mal bekannt, mal nicht)
        if (!Settings.getValues().needsToLookupSuggestions()) return null
        if (!manualShift) pressedNotReleased(x, y, keyWidth)?.let { return it }
        val wordComposer: WordComposer = wordComposerRef?.get() ?: return null
        val typedSoFar: CharSequence? =
            if (wordComposer.isResumed || wordComposer.isCursorFrontOrMiddleOfComposingWord) null else wordComposer.typedWord
        return FingerOffsets.prevKeyAtTap(typedSoFar, manualShift)
    }

    /**
     * Buchstabe des letzten Tipps, der schon aufgesetzt, aber noch nicht losgelassen ist (zweiter Finger setzt vor dem Loslassen des
     * ersten auf); null, wenn keiner.  WHY (Vorgabe Nutzer): Taste davor = letzter Druck, nicht letztes Loslassen; das Wort im Aufbau
     * enthält den Buchstaben erst beim Loslassen.
     * Gilt nur, wenn der Tipp höchstens [ROLLOVER_MS] alt ist (WHY: Tipps ohne Zeichen, z.B. Aufklapp-Menü, bleiben sonst ewig "gedrückt")
     * und mindestens eine halbe Taste entfernt liegt (WHY: derselbe Finger, schnell an fast derselben Stelle neu aufgesetzt, ist
     * schon losgelassen; sein Zeichen steht dann im Wort im Aufbau).
     */
    private fun pressedNotReleased(x: Int, y: Int, keyWidth: Double): Char? = synchronized(recentTaps) {
        val now: Long = SystemClock.uptimeMillis()
        val minDistance: Double = keyWidth / 2.0
        recentTaps.lastOrNull { tap ->
            now - tap.timeMs <= ROLLOVER_MS && hypot((x - tap.x).toDouble(), (y - tap.y).toDouble()) >= minDistance
        }?.letter
    }

    /** Taste des Buchstabens [letter] (klein) auf [keyboard]; null, wenn keine. */
    private fun letterKey(keyboard: Keyboard, letter: Char): Key? =
        keyboard.sortedKeys.firstOrNull { it.code in Char.MIN_VALUE.code..Char.MAX_VALUE.code && Character.toLowerCase(it.code).toChar() == letter }

    private fun addTap(tap: TapRecord) = synchronized(recentTaps) {
        recentTaps.addLast(tap)
        while (recentTaps.size > MAX_RECENT_TAPS) recentTaps.removeFirst()
    }

    private fun clearTaps() {
        synchronized(recentTaps) {
            recentTaps.clear()
            pointerChoices.clear()
        }
    }

    /** Neueste Erkennung genau an [x]/[y], wird entfernt; null, wenn keine (z.B. Zeichen aus dem Aufklapp-Menü). */
    private fun takeTap(x: Int, y: Int): TapRecord? = synchronized(recentTaps) {
        val tap: TapRecord = recentTaps.lastOrNull { it.x == x && it.y == y } ?: return null
        recentTaps.remove(tap)
        tap
    }

    /**
     * Ordnet die Tastenwahl [choice] dem [index]-ten Zeichen zu, falls sie dieses Zeichen ([codePoint]) ergab, und zählt:
     * geändert, oder an derselben Stelle durch den Buchstaben der getroffenen Taste ersetzt (Wahl war falsch).
     */
    private fun recordKeyChoice(index: Int, codePoint: Int, choice: KeyChoiceResult?) {
        val loaded: MBoardCore? = state.value
        val letter: Char? = if (codePoint in Char.MIN_VALUE.code..Char.MAX_VALUE.code) Character.toLowerCase(codePoint).toChar() else null
        val previous: KeyChoiceResult? = keyChoiceMarks.get(index)
        if (loaded != null && letter != null && KeyChoiceOutcome.retypedAsHit(previous, letter)) loaded.onKeyChoiceRetyped()
        val mark: KeyChoiceResult? = choice?.takeIf { it.changed && it.chosen == letter }
        keyChoiceMarks.set(index, mark)
        if (loaded != null && mark != null) loaded.onKeyChoiceUsed()
    }

    /** Das Wort im Aufbau wurde umgebaut ([MBoardJoinedWord]): gemerkte Tastenwahl passt nicht mehr zu seinen Zeichen. */
    internal fun forgetKeyChoices() = clearKeyChoices()

    private fun clearKeyChoices() {
        (0 until MAX_TRACKED_TAPS).forEach { keyChoiceMarks.set(it, null) }
    }

    /** Hoch- oder Querformat, wie das Original es für seine Tastaturgröße nutzt. */
    private fun posture(): Posture =
        if (Settings.getValues().mDisplayOrientation == Configuration.ORIENTATION_LANDSCAPE) Posture.LANDSCAPE else Posture.PORTRAIT

    /** Reichweite in Wörtern, in der ältere Übernahmen zurückgenommen werden dürfen; 0 = gar nicht. */
    private fun olderRevertReach(connection: RichInputConnection): Int {
        val config: CoreConfig = state.value?.config ?: return 0
        return if (config.revertOlderEnabled && connection.isCursorPositionKnown) config.revertOlderWords else 0
    }

    /** WHY Kopie: das gemerkte Objekt wurde vom Original beim nächsten Tastendruck abgeschaltet (`deactivate`). */
    internal fun reactivated(word: LastComposedWord, separator: String): LastComposedWord = LastComposedWord(
        word.mEvents, word.mInputPointers, word.mTypedWord, word.mCommittedWord, separator, word.mNgramContext, word.mCapitalizedMode
    )

    /**
     * Wort steht am Satzanfang: Umschalt-Automatik des Originals hat großgeschrieben (gleiche Bedingung wie
     * InputLogic.performAdditionToUserHistoryDictionary) ODER der Text davor beginnt einen Satz ([SentenceStart]).
     * WHY beides: Automatik aus (Vorgabe Nutzer) -> nur der Text zeigt den Satzanfang; Automatik an -> ihr Urteil gilt weiter.
     */
    private fun atSentenceStart(wordComposer: WordComposer): Boolean = sentenceCheck(wordComposer, SentenceStart::isAt)

    /** Wie [atSentenceStart], nur die Stellen, an denen MBoard selbst großschreibt ([SentenceStart.capitalizesAt]). */
    private fun capitalizeStart(wordComposer: WordComposer): Boolean = sentenceCheck(wordComposer, SentenceStart::capitalizesAt)

    private fun sentenceCheck(wordComposer: WordComposer, check: (CharSequence, Boolean) -> Boolean): Boolean {
        if (wordComposer.wasAutoCapitalized() && !wordComposer.isMostlyCaps) return true
        val connection: RichInputConnection = connectionRef?.get() ?: return false
        val text: CharSequence = connection.getTextBeforeCursor(SentenceStart.LOOK_BEHIND_CHARS, 0) ?: return false
        return check(text, text.length < SentenceStart.LOOK_BEHIND_CHARS)
    }

    /**
     * Fingerpunkt je getipptem Zeichen und Tastenmitten, in Tasten-Einheiten; null, wenn die Punkte nicht zum Getippten passen.
     * WHY nicht bei wieder aufgenommenem Wort / Cursor im Wort: dort stammen die Zeichen nicht der Reihe nach aus Tastendrücken.
     * WHY Längenvergleich: das Original führt einen Punkt je Zeichen; weicht die Zahl ab (z.B. Zeichen außerhalb der BMP), ist die Zuordnung unklar.
     */
    private fun touchInput(wordComposer: WordComposer, typedWord: String, keyboard: Keyboard, separator: SeparatorTap? = null): TouchInput? {
        if (wordComposer.isResumed || wordComposer.isCursorFrontOrMiddleOfComposingWord) return null
        val pointers = wordComposer.inputPointers
        val keyWidth: Double = keyboard.mMostCommonKeyWidth.toDouble()
        val keyHeight: Double = keyboard.mMostCommonKeyHeight.toDouble()
        if (pointers.pointerSize != typedWord.length || keyWidth <= 0.0 || keyHeight <= 0.0) return null
        val xs: IntArray = pointers.xCoordinates
        val ys: IntArray = pointers.yCoordinates
        if (xs.size < typedWord.length || ys.size < typedWord.length) return null
        // WHY < 0: das Original trägt dort Kennwerte ein (kein Punkt, Vorschlagsleiste, externe Tastatur; Constants.*_COORDINATE)
        val points: List<KeyPoint?> = typedWord.indices.map { index ->
            if (xs[index] < 0 || ys[index] < 0) null else KeyPoint(xs[index] / keyWidth, ys[index] / keyHeight)
        }
        // abgezogener Versatz nur, wenn der gemerkte Punkt noch der gespeicherte ist; sonst Rohpunkt unbekannt (nicht lernen)
        val applied: List<AppliedTap?> = typedWord.indices.map { index ->
            if (index < MAX_TRACKED_TAPS) appliedTaps.get(index)?.takeIf { it.x == xs[index] && it.y == ys[index] } else null
        }
        val offsets: List<OffsetEstimate?> = applied.map { it?.offset }
        val shifted: List<Boolean> = typedWord.indices.map { index -> index < MAX_TRACKED_TAPS && shiftedTaps.get(index) == true }
        val choices: List<KeyChoiceResult?> = typedWord.indices.map { index -> if (index < MAX_TRACKED_TAPS) keyChoices.get(index) else null }
        val choice: ChoiceKeys = choiceKeysOf(keyboard, keyWidth, keyHeight)
        val space: Map<Char, KeyPoint> = choice.centres.filterKeys { it == FingerOffsets.SPACE }
        return TouchInput(
            points, keyCentresOf(keyboard, keyWidth, keyHeight), offsets, posture(), shifted, separator, choices,
            otherKeys = digitCentresOf(keyboard, keyWidth, keyHeight) + space, halfSpans = choice.halfSpans, downMs = applied.map { it?.downMs },
        )
    }

    @Volatile private var digitCentres: Pair<Keyboard, Map<Char, KeyPoint>>? = null

    /**
     * Mitte jeder Ziffern-Taste von [keyboard] (Ziffernreihe), in Tasten-Einheiten; leer ohne Ziffernreihe.
     * WHY: das Fehler-Modell wiegt "3 statt e" über den Fingerpunkt (README_MBOARD_MODELL_VERTIPPEN.md "Taste statt Taste mit Fingerpunkt").
     */
    private fun digitCentresOf(keyboard: Keyboard, keyWidth: Double, keyHeight: Double): Map<Char, KeyPoint> {
        digitCentres?.takeIf { it.first === keyboard }?.let { return it.second }
        val centres: Map<Char, KeyPoint> = keyboard.sortedKeys
            .filter { it.code in '0'.code..'9'.code }
            .associate { key -> key.code.toChar() to KeyPoint((key.x + key.width / 2.0) / keyWidth, (key.y + key.height / 2.0) / keyHeight) }
        digitCentres = Pair(keyboard, centres)
        return centres
    }

    /** Wählbare Tasten der Tastenwahl: Mitten (Buchstaben klein, Leertaste, Punkt) und halbe Zusatzbreite der Leertaste, in Tasten. */
    private class ChoiceKeys(val centres: Map<Char, KeyPoint>, val halfSpans: Map<Char, Double>)

    @Volatile private var choiceKeys: Pair<Keyboard, ChoiceKeys>? = null

    /**
     * [keyCentresOf] plus Leertaste und Punkt.  WHY getrennt: die Buchstaben-Liste dient auch Stufe 2 des Versatzes (Nachbarn der Taste
     * davor); mit der Leertaste darin bekäme der Wortanfang ([FingerOffsets.WORD_START] = Leerzeichen) ungewollt eine Stufe 2.
     */
    private fun choiceKeysOf(keyboard: Keyboard, keyWidth: Double, keyHeight: Double): ChoiceKeys {
        choiceKeys?.takeIf { it.first === keyboard }?.let { return it.second }
        val extra: List<Key> = keyboard.sortedKeys.filter { it.code == FingerOffsets.SPACE.code || it.code == FingerOffsets.PERIOD.code }
        val centres: Map<Char, KeyPoint> = keyCentresOf(keyboard, keyWidth, keyHeight) + extra.associate { key ->
            key.code.toChar() to KeyPoint((key.x + key.width / 2.0) / keyWidth, (key.y + key.height / 2.0) / keyHeight)
        }
        val halfSpans: Map<Char, Double> = extra.filter { it.code.toChar() in FingerOffsets.HORIZONTAL_UNMEASURED }
            .associate { key -> key.code.toChar() to ((key.width / keyWidth - 1.0) / 2.0).coerceAtLeast(0.0) }
        val result = ChoiceKeys(centres, halfSpans)
        choiceKeys = Pair(keyboard, result)
        return result
    }

    /**
     * Tipp auf Leertaste oder Punkt, der gerade das Wort beendet ([separator] = dieses Zeichen; jüngste Erkennung, höchstens
     * [ROLLOVER_MS] alt); wird entfernt.  WHY Abgleich mit [separator]: ein Leerzeichen ohne Wort davor (z.B. nach angetipptem
     * Vorschlag) bliebe sonst liegen und würde einem Wort zugeordnet, das mit Komma oder Enter endet.
     * WHY über die Erkennung: das Trennzeichen läuft nicht durch das Wort im Aufbau, sein Fingerpunkt steht nur dort.
     * Zählt eine geänderte Wahl ([io.github.martin27222.mboard.core.KeyChoiceOutcome.CHANGED]).
     */
    private fun separatorTap(keyboard: Keyboard, loaded: MBoardCore, separator: String): SeparatorTap? {
        val letter: Char = separator.singleOrNull()?.takeIf { it == FingerOffsets.SPACE || it == FingerOffsets.PERIOD } ?: return null
        val keyWidth: Double = keyboard.mMostCommonKeyWidth.toDouble()
        val keyHeight: Double = keyboard.mMostCommonKeyHeight.toDouble()
        if (keyWidth <= 0.0 || keyHeight <= 0.0) return null
        val now: Long = SystemClock.uptimeMillis()
        val tap: TapRecord = synchronized(recentTaps) {
            recentTaps.lastOrNull { it.letter == letter && now - it.timeMs <= ROLLOVER_MS }
                ?.also { recentTaps.remove(it) }
        } ?: return null
        if (tap.result?.changed == true) loaded.onKeyChoiceUsed()
        val centre: KeyPoint = choiceKeysOf(keyboard, keyWidth, keyHeight).centres[tap.letter] ?: return null
        return SeparatorTap(tap.letter, KeyPoint(tap.x / keyWidth, tap.y / keyHeight), centre, tap.manualShift)
    }

    /** Mitte jeder Buchstaben-Taste (klein) von [keyboard], in Tasten-Einheiten. */
    private fun keyCentresOf(keyboard: Keyboard, keyWidth: Double, keyHeight: Double): Map<Char, KeyPoint> {
        keyCentres?.takeIf { it.first === keyboard }?.let { return it.second }
        val centres: Map<Char, KeyPoint> = keyboard.sortedKeys
            .filter { it.code in Char.MIN_VALUE.code..Char.MAX_VALUE.code && Character.isLetter(it.code) }
            .associate { key ->
                Character.toLowerCase(key.code).toChar() to KeyPoint((key.x + key.width / 2.0) / keyWidth, (key.y + key.height / 2.0) / keyHeight)
            }
        keyCentres = Pair(keyboard, centres)
        return centres
    }

    /**
     * Wort direkt vor dem aktuellen, wie das Original es für seine Vorhersage liest; null am Satz-/Feldanfang oder ohne Wort davor.
     * WHY aus dem Original statt eigener Merkliste: stimmt auch nach Cursor-Sprung und Löschen mit dem Text überein.
     */
    private fun prevWord(ngramContext: NgramContext): String? =
        ngramContext.getNthPrevWord(1)?.toString()?.takeIf { it.isNotEmpty() }

    /**
     * Geladene Sprachen und Abfragen "Häufigkeitswert je Hauptwörterbuch, in dem das Wort steht" und "… nach dem Wort davor"
     * (Sprachcode ohne Land: en_US und en_GB = "en", der größere Wert zählt), über [dictionaryCacheOf] zwischengespeichert.
     */
    private fun languageSource(facilitator: DictionaryFacilitator): LanguageSource {
        val cache: DictionaryCache = dictionaryCacheOf(facilitator)
        return LanguageSource(
            available = cache.locales.map { it.language }.filter { it.isNotEmpty() }.toSet(),
            frequenciesOf = { word -> cache.frequencies.get(word) },
            frequencyIn = { word, language -> cache.inLanguage.get(word to language) },
            ngramFrequenciesOf = { prev, word -> cache.ngrams.get(prev to word) },
            dictionaryVersion = cache.version,
        )
    }

    /** Zwischenspeicher der Wörterbuch-Abfragen für ein Wörterbuch-Objekt mit seinen Sprachen im Stand [version] ([DictionaryFacilitator.mboardDictionaryVersion]). */
    private class DictionaryCache(
        val facilitator: WeakReference<DictionaryFacilitator>,
        val locales: List<Locale>,
        val version: Long,
        val frequencies: CachedLookup<String, Map<String, Int>>,
        val inLanguage: CachedLookup<Pair<String, String>, Int?>,
        val ngrams: CachedLookup<Pair<String, String>, Map<String, Int>>,
    )

    @Volatile private var dictionaryCache: DictionaryCache? = null

    /**
     * Gültiger Zwischenspeicher: gleiches Wörterbuch-Objekt, gleiche Sprachen, gleicher Wörterbuch-Stand; sonst neu.
     * WHY Stand statt Zeitgrenze: ein neu geladenes Hauptwörterbuch (Update) behält Objekt und Sprachen; vorher galt es nach spätestens einer
     *     Minute, und jede Minute zahlte ein Tastendruck alle Abfragen neu.
     * WHY Stand vor den Sprachen lesen: ändert sich etwas dazwischen, gehört dieser Speicher zum alten Stand und die nächste Entscheidung legt neu an
     *     (das Original erhöht den Stand erst nach der Änderung).
     */
    private fun dictionaryCacheOf(facilitator: DictionaryFacilitator): DictionaryCache {
        val version: Long = facilitator.mboardDictionaryVersion()
        val locales: List<Locale> = facilitator.mboardLocales()
        dictionaryCache?.takeIf { it.facilitator.get() === facilitator && it.locales == locales && it.version == version }
            ?.let { return it }
        return DictionaryCache(
            WeakReference(facilitator), locales, version,
            CachedLookup(DICTIONARY_CACHE_SIZE) { word -> byLanguage(facilitator.mboardMainDictionaryFrequencies(word)) },
            CachedLookup(DICTIONARY_CACHE_SIZE) { (word, language) -> facilitator.mboardMainDictionaryFrequency(word, language) },
            CachedLookup(DICTIONARY_CACHE_SIZE) { (prev, word) -> byLanguage(facilitator.mboardMainDictionaryNgramFrequencies(prev, word)) },
        ).also { dictionaryCache = it }
    }

    /** Sprachcode ohne Land; mehrere Wörterbücher einer Sprache: der größere Wert. */
    private fun byLanguage(values: Map<Locale, Int>): Map<String, Int> =
        values.entries.filter { it.key.language.isNotEmpty() }
            .groupBy({ it.key.language }, { it.value })
            .mapValues { (_, list) -> list.max() }

    private fun learnContext(
        loaded: MBoardCore,
        settingsValues: SettingsValues,
        facilitator: DictionaryFacilitator,
        hasSlowInputConnection: Boolean,
    ): LearnContext = LearnContext(
        appMode = loaded.appRules.modeFor(settingsValues.mInputAttributes.mTargetApplicationPackageName),
        // gleiche Sperren wie das Original: Inkognito/Passwort, Feld ohne Vorschläge, träge Verbindung (dort meldet es kein Löschen)
        fieldBlocksLearning = settingsValues.mIncognitoModeEnabled || !settingsValues.needsToLookupSuggestions() || hasSlowInputConnection,
        nowMs = System.currentTimeMillis(),
        privateField = settingsValues.mIncognitoModeEnabled, // Original: Inkognito-Einstellung, Passwortfeld, App-Flag "nicht lernen"
    )

    /**
     * Werte des Originals fürs Entscheidungs-Protokoll; [suggestions] ohne das Getippte, bester zuerst, höchstens [limit].
     * WHY eigene Normierung: das Original rechnet sie in AutoCorrectionUtils.suggestionExceedsThreshold nur intern.
     *     Abweichung möglich bei Großschreib-Modus: dort normiert das Original mit dem großgeschriebenen Getippten.
     */
    private fun originalView(
        allowsCorrection: Boolean,
        hasCorrection: Boolean,
        typedWord: String,
        suggestions: List<SuggestedWordInfo>,
        limit: Int,
    ): OriginalView {
        val values: SettingsValues = Settings.getValues()
        return OriginalView(
            allowsCorrection = allowsCorrection,
            hasCorrection = hasCorrection,
            // WHY: das Original setzt Float.MAX_VALUE, wenn Autokorrektur im Feld aus ist (SettingsValues)
            threshold = values.mAutoCorrectionThreshold.takeIf { it != Float.MAX_VALUE },
            scoreLimit = values.mScoreLimitForAutocorrect,
            suggestions = suggestions.take(limit).map { s ->
                OriginalSuggestion(
                    s.word, s.score, BinaryDictionaryUtils.calcNormalizedScore(typedWord, s.word, s.score), s.sourceDict.mDictType
                )
            },
        )
    }

    private fun moveToFront(word: String, suggestions: MutableList<SuggestedWordInfo>) {
        val existing: SuggestedWordInfo? = suggestions.firstOrNull { it.word == word }
        if (existing != null) suggestions.remove(existing)
        suggestions.add(0, existing ?: SuggestedWordInfo(
            word, "", SuggestedWordInfo.MAX_SCORE, SuggestedWordInfo.KIND_CORRECTION,
            PERSONAL_DICTIONARY, SuggestedWordInfo.NOT_AN_INDEX, SuggestedWordInfo.NOT_A_CONFIDENCE
        ))
    }
}
