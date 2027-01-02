// WHAT: Zähler "Buchstabe gemeint" (Nenner der gelernten Quoten) und Korrektur-Paare "getippt -> gemeint", samt Beobachtung je gelerntem Wort.
// WHY: eigene Datei: Lernstoff des Fehler-Modells ([ErrorModel]), getrennt von seiner Rechnung; ErrorModel.kt lag über der Längengrenze.
// WHY: auf WordStore (wie PairStore): Punkte, Verblassen, Lern-Tagebuch ohne zweite Implementierung.
package io.github.martin27222.mboard.core

import java.util.Locale

/**
 * Beobachtung je gelerntem Wort für die gelernten Quoten ([MeantCounts]).
 * [isNew]: beim Übernehmen unbekannt und stehen geblieben -> Anteil neuer Wörter ([MeantCounts.NEW_WORDS_IN]).
 * [errorWords]: Fehlerzahl je berichtigtem getipptem Wort (Autokorrektur, Korrektur von Hand), nur Wörter, in denen 2 Fehler lernbar sind
 *     ([Similarity.maxLearnDistanceFor]) -> Folgefehler ([MeantCounts.FOLLOW_UP_HITS]).
 *     WHY je getipptem Wort (Gegenprüfung F7, Befund 4): "hoer" -> "hör", gelöscht, "hirr" -> "hier" sind 2 Wörter mit je 1 Fehler, nicht 1 mit 2.
 *     WHY nur mit 2 lernbaren Fehlern (Befund 3): in kürzeren Wörtern ist ein 2. Fehler nie beobachtbar, sie verdünnten nur den Nenner.
 * [shift]: Umschalttaste am Wortanfang nötig und benutzt/vergessen -> Quote Groß/klein ([MeantCounts.SHIFT_MISSED]).
 * [accents]: gemeinte Zusatzbuchstaben mit Schreibweise, vergessen oder nicht -> Quote "Zusatzzeichen vergessen" je Groß/klein ([MeantCounts.accentKey]).
 * [languages]: Aufteilung des Worts auf Sprachen (Summe 1, leer = ohne Sprache) -> Anteil neuer Wörter je Sprache ([MeantCounts.pointsIn]) und
 *     "Zusatzzeichen vergessen" je Sprache ([MeantCounts.accentInKey]).
 * WHY ein Objekt: die Werte werden zusammen gelernt und zurückgenommen; einzelne Parameter wuchsen mit jeder gelernten Quote.
 */
data class MeantObservation(
    val isNew: Boolean, val errorWords: List<Int>, val shift: ShiftUse, val accents: List<AccentUse>, val languages: Map<String, Double>,
) {
    companion object {
        /** Gelerntes Wort ohne Besonderheit. */
        val PLAIN: MeantObservation = MeantObservation(isNew = false, errorWords = emptyList(), shift = ShiftUse.NOT_NEEDED, accents = emptyList(), languages = emptyMap())
    }
}

/**
 * Groß gemeintes Wort mitten im Satz: groß getippt oder klein getippt (Umschalttaste vergessen).
 * [NOT_NEEDED]: klein gemeint, Satzanfang oder unbekannt.  WHY klein Gemeintes nicht zählt: dort kann die Umschalttaste nicht vergessen werden;
 *     durch alle Wörter geteilt läge die Quote weit zu niedrig (Brainstorm 2026-12-22, D).
 */
enum class ShiftUse { NOT_NEEDED, USED, MISSED }

/**
 * Zähler "Buchstabe gemeint" (E4): Nenner der eigenen Fehlerquote.  Je gelerntem Wort zählt jeder Buchstabe unter "m:b" und unter
 * "m:b|davor" (davor = Buchstabe davor, [Typos.START] am Wortanfang), dazu "m:^" (Wörter) und "m:*" (alle Buchstaben).
 * Wortende als Leertaste: "m: " und "m: |letzter Buchstabe" ([FingerOffsets.SPACE], Häufigkeit für die Tastenwahl).
 * WHY nur Buchstaben, keine Wörter: aus dem Zähler ist kein getippter Text ablesbar (wie [TypoTable]).
 */
class MeantCounts(private val store: WordStore) {
    val size: Int get() = store.size

    fun add(word: String, points: Double, observation: MeantObservation, nowMs: Long, halfLifeDays: Double) {
        keysOf(word, observation).forEach { (key, count) -> store.add(key, points * count, nowMs, halfLifeDays, parts = emptyMap()) }
    }

    fun subtract(word: String, points: Double, observation: MeantObservation, nowMs: Long, halfLifeDays: Double, deleteThreshold: Double) {
        keysOf(word, observation).forEach { (key, count) -> store.subtract(key, points * count, nowMs, halfLifeDays, deleteThreshold) }
    }

    /**
     * [count] fehlende Leerzeichen, von der Autokorrektur eingefügt ("aufdem" -> "auf dem"); Treffer der Quote "Leerzeichen fehlt" ([SPACE_HITS]).
     * WHY eigene Funktion: ein Mehrwort-Vorschlag ist kein lernbares Wort, er hat keinen Eintrag mit [add].
     */
    fun addMissingSpaces(count: Int, points: Double, nowMs: Long, halfLifeDays: Double) {
        store.add(SPACE_HITS, points * count, nowMs, halfLifeDays, parts = emptyMap())
    }

    fun subtractMissingSpaces(count: Int, points: Double, nowMs: Long, halfLifeDays: Double, deleteThreshold: Double) {
        store.subtract(SPACE_HITS, points * count, nowMs, halfLifeDays, deleteThreshold)
    }

    fun pointsOf(key: String, nowMs: Long, halfLifeDays: Double): Double = store.scoreAt(key, nowMs, halfLifeDays)

    /**
     * Punkte von [key] ([WORDS_IN], [NEW_WORDS_IN]) in [language], samt den ohne Sprache gelernten Wörtern; null = über alle Sprachen.
     * WHY ohne Sprache Gelerntes überall: wie bei eigenen Wörtern ([FrequencyModel.h0]).
     */
    fun pointsIn(key: String, language: String?, nowMs: Long, halfLifeDays: Double): Double =
        if (language == null) store.inGroup(key).sumOf { Decay.scoreAt(it, nowMs, halfLifeDays) }
        else listOf(language, NO_LANGUAGE).sumOf { pointsOf(languageKey(key, it), nowMs, halfLifeDays) }

    /**
     * Zähler des Sprach-HMM ([LanguageStep.counts]).  WHY hier: gleiche Ablage, gleiches Verblassen und Lern-Tagebuch wie die übrigen Quoten;
     *     Schlüssel mit "m:L…" kollidieren mit keinem Buchstaben-Schlüssel (dort klein, ein Zeichen).
     */
    fun addLanguageCounts(counts: Map<String, Double>, nowMs: Long, halfLifeDays: Double) {
        counts.filterValues { it > 0.0 }.forEach { (key, value) -> store.add(key, value, nowMs, halfLifeDays, parts = emptyMap()) }
    }

    /**
     * Erstbefüllung aus den schon gelernten Wörtern [words]: jedes Wort zählt seine Buchstaben mit seinen aktuellen Punkten.
     * WHY: die Fehler-Tabelle (Zähler der Quote) ist älter als dieser Zähler (Nenner); mit leerem Nenner wäre jede schon
     *     gelernte Fehlerquote um ein Vielfaches zu hoch (30 Punkte "m statt n" = 12 % statt 0,17 %).
     * WHY je Schlüssel summiert: ein Schreibvorgang je Schlüssel statt je Wort.
     */
    fun seed(words: List<WordEntry>, nowMs: Long, halfLifeDays: Double) {
        words.flatMap { entry ->
            val points: Double = Decay.scoreAt(entry, nowMs, halfLifeDays)
            // WHY ohne neue Wörter: ob ein schon gelerntes Wort beim ersten Tippen neu war, ist nicht mehr bekannt.
            // WHY ohne Sprach-Zähler ([groupOf]): nur „nicht neu“ gezählt drückte ν sofort auf Startwert ÷ (1 + N ÷ 1.000) (Gegenprüfung 2026-12-24)
            keysOf(entry.word, MeantObservation.PLAIN).filterKeys { groupOf(it) == null }.map { (key, count) -> key to points * count }
        }.groupBy({ it.first }, { it.second })
            .forEach { (key, points) -> store.add(key, points.sum(), nowMs, halfLifeDays, parts = emptyMap()) }
    }

    /**
     * Erstbefüllung nur der Wortende-Zähler (Leertaste) aus [words], wenn sie fehlen.
     * WHY: ältere Zähler kennen kein Wortende; ohne Befüllung wäre die Leertaste bei der Tastenwahl wochenlang fast unmöglich.
     */
    fun seedSpace(words: List<WordEntry>, nowMs: Long, halfLifeDays: Double) {
        if (store.contains(letterKey(FingerOffsets.SPACE))) return
        words.filter { it.word.isNotEmpty() }.flatMap { entry ->
            val points: Double = Decay.scoreAt(entry, nowMs, halfLifeDays)
            spaceKeys(entry.word.lowercase(Locale.ROOT).last()).map { it to points }
        }.groupBy({ it.first }, { it.second })
            .forEach { (key, points) -> store.add(key, points.sum(), nowMs, halfLifeDays, parts = emptyMap()) }
    }

    fun undoSince(sinceMs: Long, nowMs: Long, halfLifeDays: Double, deleteThreshold: Double): Int =
        store.undoSince(sinceMs, nowMs, halfLifeDays, deleteThreshold)

    fun prune(nowMs: Long, halfLifeDays: Double, deleteThreshold: Double): Int = store.prune(nowMs, halfLifeDays, deleteThreshold)

    fun clear() {
        store.clear()
    }

    companion object {
        const val ALL_LETTERS: String = "m:*"

        /** Gelernte Wörter (jedes Wort zählt seinen Wortanfang einmal).  Nenner der Quoten je Wort. */
        val WORDS: String = letterKey(Typos.START)

        /**
         * Gelernte Wörter je Sprache ([languageKey]), Nenner des Anteils neuer Wörter ν.
         * WHY eigener Zähler neben [WORDS]: ν zählt je Sprache; Neustart 2026-12-24 (Entscheidung Nutzer), der alte gemeinsame Zähler "m:new"
         *     bleibt ungelesen und verblasst.
         */
        const val WORDS_IN: String = "m:words"

        /** Davon beim Übernehmen unbekannt und stehen geblieben. */
        const val NEW_WORDS_IN: String = "m:newwords"

        /** Kleinster gezählter Sprach-Anteil.  WHY: spart Schreibvorgänge für Rundungsreste und Sprachen mit praktisch 0. */
        private const val MIN_PART: Double = 1e-6

        /** Statt einer Sprache: ohne Sprache gelernt (Baustein aus). */
        private const val NO_LANGUAGE: String = ""

        /** Zähler [key] in [language].  WHY mehrere Zeichen vor dem Punkt: kollidiert mit keinem Buchstaben-Schlüssel ("m:" + 1 Zeichen). */
        private fun languageKey(key: String, language: String): String = "$key.$language"

        /** Gruppe für [WordStore.inGroup]: Zähler eines Sprach-Anteils ([languageKey]), sonst null. */
        fun groupOf(key: String): String? = listOf(WORDS_IN, NEW_WORDS_IN).firstOrNull { key.startsWith("$it.") }

        /** Folgefehler (F7 P4): Gelegenheiten = Buchstaben nach dem 1. Fehler (Länge − 1) in Wörtern mit ≥ 1 Fehler. */
        const val FOLLOW_UP_CHANCES: String = "m:f1"

        /** Folgefehler: Fehler über den ersten hinaus (Anzahl − 1). */
        const val FOLLOW_UP_HITS: String = "m:f2"

        /** Groß/klein: mitten im Satz groß gemeinte Wörter ([ShiftUse]), Nenner.  WHY neuer Schlüssel: "m:case" (bis 2026-12-22) zählte je Wort. */
        const val SHIFT_NEEDED: String = "m:shift"

        /** Davon klein getippt. */
        const val SHIFT_MISSED: String = "m:shift0"

        /** Leerzeichen fehlt (F7 P6): von der Autokorrektur eingefügte Leerzeichen.  Gelegenheiten = [WORDS] (je Wort eine Wortgrenze). */
        const val SPACE_HITS: String = "m:space"

        fun letterKey(letter: Char): String = "m:$letter"

        /**
         * Zusatzbuchstabe [letter] in Schreibweise [case] gemeint (Nenner); mit "0" dahinter: davon vergessen (Treffer).
         * WHY eigene Zähler statt Fehler-Tabelle: deren Schritte sind klein geschrieben, Groß/klein ist dort verloren.  Kollidiert mit keinem
         *     Schlüssel: "m:" + Buchstabe + "|" ([contextKey]) hat an 4. Stelle immer "|", Sprach-Zähler beginnen mit "m:L".
         */
        fun accentKey(letter: Char, case: LetterCase): String = "m:@${case.code}$letter"

        fun accentForgottenKey(letter: Char, case: LetterCase): String = accentKey(letter, case) + "0"

        /**
         * Zusatzbuchstabe [letter] in [language] gemeint (Nenner, Anteil der Sprache am Wort); [accentForgottenInKey]: davon vergessen.
         * WHY ohne Schreibweise: die gilt über alle Sprachen ([ErrorModel.accentRate]).  Kollidiert mit keinem Schlüssel: nach "m:@" steht
         *     hier der Zusatzbuchstabe (nie ASCII), bei [accentKey] die Schreibweise (ASCII).
         */
        fun accentInKey(letter: Char, language: String): String = languageKey("m:@$letter", language)

        fun accentForgottenInKey(letter: Char, language: String): String = languageKey("m:@${letter}0", language)

        fun contextKey(letter: Char, before: Char): String = "m:$letter|$before"

        /** Schlüssel "Leertaste nach [last]" (Wortende).  WHY Leertaste: das Wort endet meist mit ihr; Punkt wird nicht gezählt. */
        private fun spaceKeys(last: Char): List<String> = listOf(letterKey(FingerOffsets.SPACE), contextKey(FingerOffsets.SPACE, last))

        /** Schlüssel und Anzahl je Wort.  WHY zusammengefasst: ein Schreibvorgang je Schlüssel statt je Buchstabe. */
        private fun keysOf(word: String, observation: MeantObservation): Map<String, Double> {
            val lower: String = word.lowercase(Locale.ROOT)
            val letters: List<String> = lower.indices.flatMap { i ->
                val before: Char = if (i > 0) lower[i - 1] else Typos.START
                listOf(letterKey(lower[i]), contextKey(lower[i], before))
            }
            val end: List<String> = if (lower.isEmpty()) emptyList() else spaceKeys(lower.last())
            val shift: List<String> = when (observation.shift) {
                ShiftUse.NOT_NEEDED -> emptyList()
                ShiftUse.USED -> listOf(SHIFT_NEEDED)
                ShiftUse.MISSED -> listOf(SHIFT_NEEDED, SHIFT_MISSED)
            }
            // WHY Länge − 1: nach dem ersten Fehler bleiben so viele Stellen für einen weiteren
            val withErrors: List<Int> = observation.errorWords.filter { it >= 1 }
            val followUp: Map<String, Int> = mapOf(
                FOLLOW_UP_CHANCES to withErrors.size * maxOf(0, lower.length - 1),
                FOLLOW_UP_HITS to withErrors.sumOf { it - 1 },
            ).filterValues { it > 0 }
            val accents: List<String> = observation.accents.flatMap { use ->
                listOf(accentKey(use.letter, use.case)) + listOfNotNull(accentForgottenKey(use.letter, use.case).takeIf { use.forgotten })
            }
            val counts: Map<String, Int> = (letters + WORDS + end + shift + accents).groupingBy { it }.eachCount() + (ALL_LETTERS to lower.length) + followUp
            val inLanguage: List<String> = if (observation.isNew) listOf(WORDS_IN, NEW_WORDS_IN) else listOf(WORDS_IN)
            val byLanguage: Map<String, Double> = (observation.languages + (NO_LANGUAGE to 1.0 - observation.languages.values.sum()))
                .filterValues { it > MIN_PART }.flatMap { (language, part) -> inLanguage.map { languageKey(it, language) to part } }.toMap()
            // WHY ohne den Anteil ohne Sprache: der zählt nur in der Stufe "alle Sprachen" (die Zähler oben, Vorgabe Nutzer 2026-12-27)
            val accentsIn: Map<String, Double> = observation.languages.filterValues { it > MIN_PART }.flatMap { (language, part) ->
                observation.accents.flatMap { use ->
                    listOf(accentInKey(use.letter, language) to part) + listOfNotNull((accentForgottenInKey(use.letter, language) to part).takeIf { use.forgotten })
                }
            }.groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }
            return counts.mapValues { it.value.toDouble() } + byLanguage + accentsIn
        }
    }
}

/**
 * Korrektur-Paare (E11): "getippt -> gemeint" bekommt Punkte, wenn ein Wort von Hand durch ein ähnliches ersetzt wurde.
 * Schlüssel "getippt gemeint", getippt klein, gemeint in gespeicherter Form.  Das Leerzeichen kommt in keinem lernbaren Wort vor.
 */
class CorrectionPairs(private val store: WordStore) {
    val size: Int get() = store.size

    /** Punkte für "[typed] -> [meant]"; auch die klein beginnende Form von [meant] (Kandidat steht am Satzanfang groß da). */
    fun pointsOf(typed: String, meant: String, nowMs: Long, halfLifeDays: Double): Double =
        forms(meant).maxOf { store.scoreAt(key(typed, it), nowMs, halfLifeDays) }

    fun add(typed: String, meant: String, points: Double, nowMs: Long, halfLifeDays: Double) {
        store.add(key(typed, meant), points, nowMs, halfLifeDays, parts = emptyMap())
    }

    /** Zieht Punkte von der vorhandenen Form ab (genau, sonst klein beginnend); liefert die Form oder null, wenn kein Paar existiert. */
    fun subtract(typed: String, meant: String, points: Double, nowMs: Long, halfLifeDays: Double, deleteThreshold: Double): String? {
        val form: String = forms(meant).firstOrNull { store.contains(key(typed, it)) } ?: return null
        store.subtract(key(typed, form), points, nowMs, halfLifeDays, deleteThreshold)
        return form
    }

    /** Löscht alle Paare, in denen [word] gemeint ist (Wort wurde von Hand gelöscht). */
    fun removeWord(word: String) {
        store.snapshot().map { it.word }.filter { it.endsWith(SEPARATOR + word) }.forEach { store.remove(it) }
    }

    fun undoSince(sinceMs: Long, nowMs: Long, halfLifeDays: Double, deleteThreshold: Double): Int =
        store.undoSince(sinceMs, nowMs, halfLifeDays, deleteThreshold)

    fun prune(nowMs: Long, halfLifeDays: Double, deleteThreshold: Double): Int = store.prune(nowMs, halfLifeDays, deleteThreshold)

    fun clear() {
        store.clear()
    }

    private companion object {
        const val SEPARATOR: String = " "

        fun key(typed: String, meant: String): String = typed.lowercase(Locale.ROOT) + SEPARATOR + meant

        fun forms(meant: String): List<String> = listOf(meant, WordForms.lowerFirst(meant)).distinct()
    }
}
