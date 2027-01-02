// WHAT: Einträge der Merklisten des Lernens: letzte Lernschritte, gelernte Leerzeichen, Korrektur-Paar-Änderungen, Abschluss eines Zurücknehmens.
// WHY: eigene Datei: Learning.kt stieß an die Längengrenze; die Einträge sind reine Daten ohne Verhalten außer der Sicht als Beobachtung.
package io.github.martin27222.mboard.core

/**
 * [prev]: Wort davor, mit dem [stored] als Paar gelernt wurde; null = kein Paar ([PairStore.usablePrev]).
 * [edits]: Tippfehler-Schritte, die mit diesem Wort bestätigt wurden ([TypoTable]); bekommen dieselben Punkte.
 * [pendingRevert]: Wort steht nach dem Zurücknehmen wieder zur Bearbeitung im Feld; sein nächstes Übernehmen ist kein neues Tippen.
 */
internal data class Recent(
    val committed: String,
    val stored: String,
    val points: Double,
    val prev: String?,
    /** Aufteilung der Punkte auf Sprachen: Sprache des Worts aus dem Sprach-HMM ([MBoardCore.onCommitted]). */
    val parts: Map<String, Double>,
    val edits: List<Edit>,
    val pendingRevert: Boolean = false,
    /** Tipps fürs Finger-Versatz-Lernen ([FingerOffsets]); verschwinden mit dem Wort. */
    val taps: List<TapSample> = emptyList(),
    /** Bewusster Punkt (E2): Zurücknehmen oder Neu-Tippen; 1 je Ereignis, 0 sonst.  Verschwindet mit dem Wort. */
    val conscious: Double = 0.0,
    /** Änderung eines Korrektur-Paars (E11), mit dem Wort zurückgenommen; null = keine. */
    val correctionPair: PairChange? = null,
    /** Wort war beim Übernehmen unbekannt und blieb stehen: zählt für den Anteil neuer Wörter ν ([MeantCounts.NEW_WORDS_IN]). */
    val isNew: Boolean = false,
    /** Umschalttaste am Wortanfang nötig und benutzt/vergessen ([MeantCounts.SHIFT_MISSED]). */
    val shift: ShiftUse = ShiftUse.NOT_NEEDED,
    /** Fehlerzahl je berichtigtem getipptem Wort für den Folgefehler ([MeantObservation.errorWords]). */
    val errorWords: List<Int> = emptyList(),
    /**
     * Gemeinte Zusatzbuchstaben je Groß/klein, vergessen oder nicht ([MeantObservation.accents]).
     * WHY leer bei zurückgeholten und getrennten Wörtern: dort ist der Satzanfang nicht bekannt, die Schreibweise also nicht sicher; die Zähler
     *     je Schreibweise sind dann eine kleinere Teilmenge, ohne Verzerrung ([ErrorModel] rechnet die Stufe Buchstabe ohne sie).
     */
    val accents: List<AccentUse> = emptyList(),
) {
    val observation: MeantObservation get() = MeantObservation(isNew, errorWords, shift, accents, parts)
}

/** Von der Autokorrektur eingefügte Leerzeichen ([MeantCounts.addMissingSpaces]): [typed] -> [committed], [count] Leerzeichen. */
internal data class SpaceLearn(val typed: String, val committed: String, val count: Int)

/** [points] > 0: Paar "[typed] -> [meant]" bekommt Punkte (Korrektur von Hand); < 0: verliert sie (Autokorrektur zurückgenommen). */
internal data class PairChange(val typed: String, val meant: String, val points: Double)

/** Ergebnis von [Learner.settlePendingRevert]. */
internal sealed interface Settled {
    /** Kein offenes Zurücknehmen. */
    data object None : Settled

    /** Das zurückgeholte Wort wurde unverändert übernommen. */
    data object Same : Settled

    /** Statt des zurückgeholten [typed] wurde ein anderes Wort übernommen. */
    data class Replaced(val typed: String) : Settled
}
