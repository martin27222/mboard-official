// WHAT: Führt "Leertaste statt Buchstabe" aus: die letzten zwei Wörter im Text werden durch eines ersetzt ("irge dwie" -> "irgendwie").
// WHY: eigene Datei: das Original kennt als Korrektur nur das Wort im Aufbau; hier wird es vor dem Übernehmen um das Wort davor erweitert.
//     Entschieden hat das schon der Kern (Decision.Joined).
package io.github.martin27222.mboard

import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.RichInputConnection
import helium314.keyboard.latin.WordComposer
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.common.CoordinateUtils
import helium314.keyboard.latin.common.StringUtils
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.suggestions.SuggestedWordInfo
import io.github.martin27222.mboard.core.Decision

object MBoardJoinedWord {
    /** Quelle des Vorschlags; trägt die Entscheidung mit.  WHY am Vorschlag selbst: so gehört sie auch nach einer neueren Rechnung noch zu ihm. */
    private class JoinedDictionary(val joined: Decision.Joined) : Dictionary.PhonyDictionary("mboard_joined")

    /** Vorschlag für die Liste des Originals. */
    fun suggestion(joined: Decision.Joined): SuggestedWordInfo = SuggestedWordInfo(
        joined.word, "", SuggestedWordInfo.MAX_SCORE, SuggestedWordInfo.KIND_CORRECTION,
        JoinedDictionary(joined), SuggestedWordInfo.NOT_AN_INDEX, SuggestedWordInfo.NOT_A_CONFIDENCE,
    )

    @JvmStatic
    fun isJoined(info: SuggestedWordInfo?): Boolean = info?.sourceDict is JoinedDictionary

    /**
     * InputLogic.commitChosenWord, zuerst: nimmt das Wort davor samt Leerzeichen in das Wort im Aufbau auf; danach übernimmt, lernt und
     * merkt das Original wie bei jedem Wort (Getipptes = "irge dwie", die Löschtaste holt es zurück).
     * Liefert das aufgenommene Wort davor (sein Punkt ist zurückzunehmen); null = der Text passt nicht mehr, nichts geändert.
     */
    @JvmStatic
    fun extendComposing(info: SuggestedWordInfo, connection: RichInputConnection, wordComposer: WordComposer): String? {
        val joined: Decision.Joined = (info.sourceDict as? JoinedDictionary)?.joined ?: return null
        val end: Int = connection.expectedSelectionEnd
        val fits: Boolean = wordComposer.isComposingWord && wordComposer.typedWord == joined.typedLast && !connection.hasSelection() &&
            connection.isCursorPositionKnown && end >= joined.replaced.length && connection.sameAsTextBeforeCursor(joined.replaced)
        if (!fits) return null
        MBoardBridge.forgetKeyChoices() // WHY: gemerkt je Zeichen-Index des Worts im Aufbau, das jetzt weiter vorn beginnt
        connection.setComposingRegion(end - joined.replaced.length, end)
        val codePoints: IntArray = StringUtils.toCodePointArray(joined.replaced)
        wordComposer.setComposingWord(codePoints, coordinatesOf(codePoints))
        return joined.committedBefore
    }

    /** Wörter im Wort im Aufbau: 1, nach [extendComposing] 2.  WHY: so viele Wörter liegt das Wort davor zurück. */
    @JvmStatic
    fun wordCount(wordComposer: WordComposer): Int = 1 + wordComposer.typedWord.count { it.code == Constants.CODE_SPACE }

    private fun coordinatesOf(codePoints: IntArray): IntArray =
        KeyboardSwitcher.getInstance().keyboard?.getCoordinates(codePoints)
            ?: CoordinateUtils.newCoordinateArray(codePoints.size, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE)
}
