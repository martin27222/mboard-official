// WHAT: Einträge „Lokal“ zu eingebauten und eigenen Modellen: nur für ihren Schritt, nur vollständig geladen; unbekannte Modelle, unlesbare eigene Liste und lokales Formen scheitern als MODEL.
package io.github.martin27222.mboard.voice

import io.github.martin27222.mboard.voice.core.Failure
import io.github.martin27222.mboard.voice.core.ListFormException
import io.github.martin27222.mboard.voice.core.LocalModel
import io.github.martin27222.mboard.voice.core.ModelFiles
import io.github.martin27222.mboard.voice.core.ProviderEntry
import io.github.martin27222.mboard.voice.core.ProviderStep
import io.github.martin27222.mboard.voice.core.SpeechException
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalModelsTest {
    private val folder: File = Files.createTempDirectory("local-models").toFile()
    private val files = ModelFiles(folder)
    private var added: () -> List<LocalModel> = { emptyList() }
    private val local = LocalModels(VoiceDefaults.models, { added() }, files)
    private val parakeet = ProviderEntry.Local("l1", "Parakeet", VoiceDefaults.PARAKEET_ID)
    private val builtIn: LocalModel = VoiceDefaults.models.single { it.id == VoiceDefaults.PARAKEET_ID }
    private val own: LocalModel = builtIn.copy(id = "0123456789abcdef", title = "Eigenes")

    @AfterTest
    fun clean() {
        folder.deleteRecursively()
    }

    /** Legt Dateien der richtigen Größe an, ohne Inhalt.  WHY: „fertig“ hängt nur an der Größe der geprüften Dateien. */
    private fun placeAll() {
        val model = builtIn
        files.dirOf(model).mkdirs()
        model.files.forEach { RandomAccessFile(files.fileOf(model, it), "rw").use { raf -> raf.setLength(it.bytes) } }
    }

    private fun failureOf(block: () -> Unit): Failure = assertFailsWith<SpeechException> { block() }.failure

    @Test
    fun `ready only with every file and only for its own step`() {
        assertFalse(local.isReady(parakeet, ProviderStep.SPEECH))
        placeAll()
        assertTrue(local.isReady(parakeet, ProviderStep.SPEECH))
        assertFalse(local.isReady(parakeet, ProviderStep.FORM))
        assertFalse(local.isReady(parakeet.copy(model = "unbekannt"), ProviderStep.SPEECH))
    }

    @Test
    fun `missing or unknown model and local forming fail as MODEL, nothing is loaded`() {
        assertEquals(Failure.MODEL, failureOf { local.of(parakeet, ProviderStep.SPEECH).transcribe(byteArrayOf(1)) })
        assertEquals(Failure.MODEL, failureOf { local.of(parakeet.copy(model = "unbekannt"), ProviderStep.SPEECH).transcribe(byteArrayOf(1)) })
        assertEquals(Failure.MODEL, failureOf { local.of(parakeet, ProviderStep.FORM).complete("p", "t") })
        assertTrue(local.of(parakeet, ProviderStep.SPEECH).isLocal)
        placeAll()
        assertTrue(files.delete(builtIn)) // WHY: kein Auftrag hält es
    }

    @Test
    fun `own models count like built-in ones, an unreadable own list leaves only the built-in ones`() {
        val mine = ProviderEntry.Local("l2", "Eigenes", own.id)
        added = { listOf(own) }
        assertEquals(listOf(builtIn, own), local.catalog())
        assertEquals(own, local.modelOf(mine, ProviderStep.SPEECH))
        assertTrue(local.isBuiltIn(builtIn) && !local.isBuiltIn(own))
        added = { throw ListFormException() }
        assertFailsWith<ListFormException> { local.catalog() }
        assertEquals(listOf(builtIn), local.usable())
        assertEquals(null, local.modelOf(mine, ProviderStep.SPEECH))
        assertEquals(Failure.MODEL, failureOf { local.of(mine, ProviderStep.SPEECH).transcribe(byteArrayOf(1)) })
        assertEquals(builtIn, local.modelOf(parakeet, ProviderStep.SPEECH))
    }
}
