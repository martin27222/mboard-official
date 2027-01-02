// WHAT: Bearbeitung eines zurückgeholten Worts: fallen seine Punkte (anderes Wort an derselben Stelle) oder kommen sie wieder (zurück zur Form)?
// WHY: eigene Datei: entscheidet nur, [Learner] führt aus (cc "Entscheiden ≠ Ausführen"); Stelle per Textvergleich ohne Lern-Zustand testbar
//     (Gegenprüfung PR 255, Befunde 1 und 2).
package io.github.martin27222.mboard.core

/**
 * Zustand eines offenen Zurückholens ([Recent.pendingRevert]) beim Bearbeiten.
 * WHY Punkte schon beim Bearbeiten weg statt erst beim Übernehmen: sonst korrigiert die Tastatur die bearbeitete Form auf die zurückgeholte
 *     zurück (Gerät 2027-01-01: "Lübecknél" -> "Lübecknel").  Gelernt wird nur die Form, die am Ende übernommen wird (Vorgabe Nutzer 2027-01-01).
 */
internal class RevertEditing {
    sealed interface Step {
        data object None : Step

        /** Punkte des Zurückholens zurücknehmen: anderes Wort an derselben Stelle. */
        data class Withdraw(val entry: Recent) : Step

        /** Punkte wieder vergeben: das Wort ist wieder die zurückgeholte Form (Befund 1: "x" angehängt und gelöscht ändert nichts). */
        data class Restore(val entry: Recent) : Step
    }

    /** Beim Übernehmen: [withdrawn] schon zurückgenommener Eintrag, [elsewhere] das letzte Wort im Aufbau stand anderswo. */
    class Settling(val withdrawn: Recent?, val elsewhere: Boolean)

    private var withdrawn: Recent? = null
    private var place: RevertPlace? = null
    private var elsewhere: Boolean = false

    /**
     * Wort im Aufbau ist [typed]; [open] der offene Eintrag (null = keiner).  Stelle: beim ersten Aufbau der zurückgeholten Form erhoben.
     * WHY nur an derselben Stelle (Befund 2): Cursor in ein anderes Wort bearbeitet das zurückgeholte nicht.
     * WHY unbekannte Stelle = dieselbe: ohne Text davor gilt wie bisher jedes andere Wort als Bearbeitung.
     */
    fun composing(open: Recent?, typed: String, textToCursor: String): Step {
        val entry: Recent = withdrawn ?: open ?: return Step.None
        place = place ?: RevertPlace.of(entry.committed, textToCursor).takeIf { typed == entry.committed }
        elsewhere = place?.holds(typed, textToCursor) == false
        val taken: Recent? = withdrawn
        return when {
            elsewhere -> Step.None
            typed == entry.committed -> taken?.let { withdrawn = null; Step.Restore(it) } ?: Step.None
            taken == null -> { withdrawn = entry; Step.Withdraw(entry) }
            else -> Step.None
        }
    }

    /** Übernehmen schließt die Bearbeitung ab. */
    fun settle(): Settling = Settling(withdrawn, elsewhere).also { clear() }

    fun clear() {
        withdrawn = null
        place = null
        elsewhere = false
    }
}

/**
 * Text vor dem zurückgeholten Wort ([before]), erhoben beim ersten Aufbau genau dieses Worts.  [complete]: [before] reicht bis zum Feldanfang
 * (der Text bis zum Cursor war kürzer als [SentenceStart.LOOK_BEHIND_CHARS]).
 */
class RevertPlace private constructor(private val before: String, private val complete: Boolean) {
    /**
     * true = [typed] steht an derselben Stelle: [textToCursor] ist "Text davor + Anfang von [typed]" (Cursor am Ende oder mitten im Wort);
     * null = unbekannt ([textToCursor] leer).
     */
    fun holds(typed: String, textToCursor: String): Boolean? {
        if (textToCursor.isEmpty()) return null
        val completeNow: Boolean = isComplete(textToCursor)
        return (typed.length downTo 0).any { cursor ->
            textToCursor.endsWith(typed.substring(0, cursor)) && sameText(textToCursor.dropLast(cursor), completeNow)
        }
    }

    /**
     * Gleicher Text davor: die Enden stimmen überein, so weit beide reichen; reicht der kürzere bis zum Feldanfang, auch gleich lang.
     * WHY Enden: der Text bis zum Cursor ist abgeschnitten ([SentenceStart.LOOK_BEHIND_CHARS]); wird das Wort länger, fällt vorn Text weg.
     */
    private fun sameText(other: String, otherComplete: Boolean): Boolean {
        val shared: Int = minOf(before.length, other.length)
        if (before.takeLast(shared) != other.takeLast(shared)) return false
        val shorterComplete: Boolean = if (before.length <= other.length) complete else otherComplete
        return before.length == other.length || !shorterComplete
    }

    companion object {
        /** Stelle von [typed] bei Cursor am Wortende; null = unbekannt ([textToCursor] leer oder endet nicht auf [typed]). */
        fun of(typed: String, textToCursor: String): RevertPlace? =
            if (textToCursor.isEmpty() || !textToCursor.endsWith(typed)) null else RevertPlace(textToCursor.dropLast(typed.length), isComplete(textToCursor))

        private fun isComplete(textToCursor: String): Boolean = textToCursor.length < SentenceStart.LOOK_BEHIND_CHARS
    }
}
