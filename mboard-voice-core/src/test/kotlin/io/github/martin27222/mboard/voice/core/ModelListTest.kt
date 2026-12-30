// WHAT: Eigene Modelle: Hinzufügen, Entfernen samt Dateien und Einträgen „Lokal“, danach nie mehr laden, Marke nach Absturz beim Laden, strenge Dateiform.
package io.github.martin27222.mboard.voice.core

import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModelListTest {
    private val folder: File = Files.createTempDirectory("models").toFile()
    private val store = storeIn(folder, MemorySecrets())
    private val sum = "ab".repeat(32)
    private val files: List<ModelFile> = listOf("encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt").map { ModelFile(it, 10, sum) }
    private val model = LocalModel("0123456789abcdef", "Eigenes", ModelKind.PARAKEET, null, "https://example.org/m/", files)

    @AfterTest
    fun clean() {
        folder.deleteRecursively()
    }

    private val listFile: File get() = File(folder, VoiceRules.MODEL_FILE)

    @Test
    fun `added models are kept, also without licence, and removed again`() {
        assertEquals(emptyList(), store.addedModels())
        store.addModel(model)
        val other = model.copy(id = "fedcba9876543210", licence = "MIT")
        store.addModel(other)
        assertEquals(listOf(model, other), storeIn(folder, MemorySecrets()).addedModels())
        store.removeModel(model.id)
        assertEquals(listOf(other), store.addedModels())
        assertFailsWith<IllegalArgumentException> { store.addModel(model.copy(files = files.take(3))) }
    }

    @Test
    fun `remove deletes the files and the entry in one go, not while busy`() {
        store.addModel(model)
        val modelFiles = ModelFiles(File(folder, "models"))
        modelFiles.dirOf(model).mkdirs()
        files.forEach { modelFiles.fileOf(model, it).writeBytes(ByteArray(10)) }
        assertTrue(modelFiles.use(model))
        assertFalse(modelFiles.remove(model) { store.removeModel(model.id) })
        assertEquals(listOf(model), store.addedModels())
        modelFiles.release(model)
        assertTrue(modelFiles.remove(model) { store.removeModel(model.id) })
        assertEquals(emptyList(), store.addedModels())
        assertFalse(modelFiles.dirOf(model).exists())
        // WHY: eine Seite mit altem Stand darf es weder laden noch belegen
        assertFalse(modelFiles.beginDownload(model))
        files.forEach { modelFiles.dirOf(model).mkdirs(); modelFiles.fileOf(model, it).writeBytes(ByteArray(10)) }
        assertFalse(modelFiles.use(model))
    }

    @Test
    fun `removing a model also removes its entries Lokal, other entries stay`() {
        store.addModel(model)
        val mine = ProviderEntry.Local("l1", "Eigenes", model.id)
        val other = ProviderEntry.Local("l2", "Anderes", "parakeet-v3")
        store.addLocal(ProviderStep.SPEECH, mine)
        store.addLocal(ProviderStep.SPEECH, other)
        store.removeModel(model.id)
        assertEquals(testProviders.speech + other, store.providers().speech)
    }

    @Test
    fun `a model whose loading ended the process is marked until its files are deleted`() {
        val modelFiles = ModelFiles(File(folder, "models"))
        modelFiles.dirOf(model).mkdirs()
        assertFalse(modelFiles.loadGuarded(model) { modelFiles.isBroken(model) }) // WHY: während des Ladens nicht „abgestürzt“
        assertFalse(modelFiles.isBroken(model))
        assertFailsWith<IllegalStateException> { modelFiles.loadGuarded(model) { error("load") } }
        assertFalse(modelFiles.isBroken(model)) // WHY: eine Ausnahme beendet den Prozess nicht
        File(modelFiles.dirOf(model), ".loading").createNewFile() // so bleibt die Marke nach `exit` in der nativen Bibliothek
        assertTrue(modelFiles.isBroken(model))
        assertEquals(Failure.MODEL, assertFailsWith<SpeechException> { modelFiles.loadGuarded(model) { 1 } }.failure)
        modelFiles.unmark(model)
        assertEquals(1, modelFiles.loadGuarded(model) { 1 })
        File(modelFiles.dirOf(model), ".loading").createNewFile()
        assertTrue(modelFiles.delete(model))
        assertFalse(modelFiles.isBroken(model))
    }

    @Test
    fun `a failed forget keeps the model loadable`() {
        val modelFiles = ModelFiles(File(folder, "models"))
        assertFailsWith<IOException> { modelFiles.remove(model) { throw IOException("voll") } }
        assertTrue(modelFiles.beginDownload(model))
    }

    @Test
    fun `a changed file with paths out of the folder, missing roles or twice the same id is unreadable`() {
        store.addModel(model)
        val good: String = listFile.readText()
        listOf(
            good.replace("\"tokens.txt\"", "\"../tokens.txt\""),
            good.replace("\"tokens.txt\"", "\"joiner.int8.onnx\""),
            good.replace("\"kind\":\"parakeet\"", "\"kind\":\"whisper\""),
            good.replace("\"https://example.org/m/\"", "\"http://example.org/m/\""),
            good.replace("\"bytes\":10", "\"bytes\":\"10\""),
            good.replace("\"bytes\":10", "\"bytes\":${VoiceRules.MODEL_MAX_BYTES + 1}"),
            good.replace("\"https://example.org/m/\"", "\"https://nutzer@example.org/m/\""),
            good.replace(",\"licence\":null", ""),
        ).forEach { changed ->
            listFile.writeText(changed)
            assertFailsWith<ListFormException>(changed) { store.addedModels() }
        }
        listFile.writeText(good.replace("\"models\":[", "\"models\":[" + good.substringAfter("\"models\":[").removeSuffix("]}") + ","))
        assertFailsWith<ListFormException> { store.addedModels() }
        store.resetModels()
        assertEquals(emptyList(), store.addedModels())
    }
}
