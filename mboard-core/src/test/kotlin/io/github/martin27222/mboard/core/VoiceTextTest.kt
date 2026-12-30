// WHAT: Leerzeichen vor diktiertem Text: nach Wort und Satzende ja, am Anfang, nach Leerraum, Klammer auf und vor Satzzeichen nein.
package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VoiceTextTest {
    private fun space(before: Char?, text: String = "Hallo"): Boolean = VoiceText.needsSpaceBefore(before?.code, text)

    @Test fun afterWordAndSentenceEnd() = assertTrue(listOf('a', 'ß', '7', '.', '?', ')', ',').all { space(it) })

    @Test fun notAtStartOrAfterSpaceOrOpening() = assertFalse(listOf(null, ' ', '\n', '(', '„', '/', '@').any { space(it) })

    @Test fun notBeforePunctuationOrEmptyText() = assertFalse(space('a', ", danke") || space('a', ""))

    @Test fun outsideTheBasicPlane() = assertFalse(VoiceText.needsSpaceBefore(0x1F600, "Hallo"))
}
