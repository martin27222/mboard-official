// WHAT: Nur eine Datei falscher Form gilt als unlesbar (dort bietet die Seite die Vorgabe an, die Schlüssel löscht), kein Lesefehler.
package io.github.martin27222.mboard.voice

import io.github.martin27222.mboard.voice.core.ListFormException
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals

class LoadedTest {
    @Test
    fun `a failed read is not an unreadable list`() {
        assertEquals(Loaded.Ready(1), loadedOf { 1 })
        assertEquals(Loaded.Unreadable, loadedOf<Int> { throw ListFormException() })
        assertEquals(Loaded.Failed, loadedOf<Int> { throw IOException("disk") })
    }
}
