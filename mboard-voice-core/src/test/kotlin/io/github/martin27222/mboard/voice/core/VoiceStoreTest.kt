// WHAT: Anbieter-Listen, Prompts und Schlüssel: Änderungen, strenge Dateiform, Bindung des Schlüssels an den Host, Abbruch zwischen den Schritten.
package io.github.martin27222.mboard.voice.core

import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MemorySecrets : Secrets {
    val kept = mutableMapOf<String, String>()
    var broken = false

    override fun read(name: String): String? = kept[name]
    override fun write(name: String, value: String) = guarded { kept[name] = value }
    override fun delete(name: String) = guarded { kept.remove(name) }
    override fun clear() = guarded { kept.clear() }

    private fun guarded(step: () -> Unit) {
        if (broken) throw IOException("keystore")
        step()
    }
}

val testProviders = ProviderLists(
    speech = listOf(ProviderEntry.Remote("preset-speech", "Vorgabe", "https://vorgabe.example.org/v1", "hoeren")),
    form = listOf(ProviderEntry.Remote("preset-form", "Vorgabe", "https://vorgabe.example.org/v1", "formen")),
)
private val testPrompts = PromptList(listOf(Prompt("sauber", "Sauber", "Schreibe sauber ab"), Prompt("woertlich", "Wörtlich", "")))

fun storeIn(folder: File, secrets: Secrets) = VoiceStore(folder, secrets, testProviders, testPrompts)

/** Nutzbare Anbieter im Netz nach Rang. */
fun VoiceStore.remotes(step: ProviderStep): List<Provider> = providers().of(step).filterIsInstance<ProviderEntry.Remote>().mapNotNull(::remoteOf)

class VoiceStoreTest {
    private val folder: File = Files.createTempDirectory("voice").toFile()
    private val secrets = MemorySecrets()
    private val store = storeIn(folder, secrets)
    private val entry = ProviderEntry.Remote("a", "Anbieter", "https://ki.example.org/v1", "modell-1")

    @AfterTest
    fun clean() {
        folder.deleteRecursively()
    }

    private fun ids(step: ProviderStep): List<String> = store.providers().of(step).map { it.id }

    @Test
    fun `preset until the first change, then every change survives a restart`() {
        assertEquals(testProviders, store.providers())
        assertTrue(store.remotes(ProviderStep.SPEECH).isEmpty())
        store.saveProvider(ProviderStep.SPEECH, entry, "sk-1")
        store.orderProviders(ProviderStep.SPEECH, listOf("a", "preset-speech"))
        store.saveProvider(ProviderStep.SPEECH, entry.copy(name = "Neu"), null)
        val again = storeIn(folder, secrets)
        assertEquals(listOf("Neu", "Vorgabe"), again.providers().speech.map { it.name })
        assertEquals(testProviders.form, again.providers().form)
        assertEquals(listOf("sk-1"), again.remotes(ProviderStep.SPEECH).map { it.key })
        assertFalse(File(folder, VoiceRules.PROVIDER_FILE).readText().contains("sk-1"))
    }

    @Test
    fun `order with an outdated list loses no entry`() {
        store.saveProvider(ProviderStep.FORM, entry, null)
        store.saveProvider(ProviderStep.FORM, entry.copy(id = "b"), null)
        store.orderProviders(ProviderStep.FORM, listOf("b", "weg"))
        assertEquals(listOf("b", "preset-form", "a"), ids(ProviderStep.FORM))
    }

    @Test
    fun `key counts only for host and port it was typed for`() {
        store.saveProvider(ProviderStep.SPEECH, entry, "sk-1")
        store.saveProvider(ProviderStep.SPEECH, entry.copy(address = "https://KI.example.org:443/v2"), null)
        assertEquals("sk-1", store.remotes(ProviderStep.SPEECH).single().key)
        listOf("https://fremd.example.org/v1", "https://ki.example.org:8443/v1").forEach { address ->
            store.saveProvider(ProviderStep.SPEECH, entry.copy(address = address), null)
            assertTrue(store.remotes(ProviderStep.SPEECH).isEmpty(), address)
        }
    }

    @Test
    fun `break between list and key never leaves an unseen key`() {
        secrets.broken = true
        assertFailsWith<IOException> { store.saveProvider(ProviderStep.SPEECH, entry, "sk-1") }
        assertTrue("a" in ids(ProviderStep.SPEECH))
        secrets.broken = false
        store.saveProvider(ProviderStep.SPEECH, entry, "sk-1")
        secrets.broken = true
        assertFailsWith<IOException> { store.removeProvider(ProviderStep.SPEECH, "a") }
        assertTrue("a" in ids(ProviderStep.SPEECH))
        secrets.broken = false
        store.removeProvider(ProviderStep.SPEECH, "a")
        assertFalse("a" in ids(ProviderStep.SPEECH))
        assertTrue(secrets.kept.isEmpty())
    }

    @Test
    fun `unreadable key entry counts as missing`() {
        listOf("geheim{", "[]", """{"host":"ki.example.org:443"}""", """{"key":"k"}""").forEach { text ->
            secrets.kept["provider.a"] = text
            assertNull(store.keyOf(entry), text)
        }
    }

    @Test
    fun `strict file form, error without content`() {
        val good = """{"id":"a","name":"n","address":"a","model":"m"}"""
        listOf(
            "geheim{", "", "[]", """{"v":2,"speech":[],"form":[]}""", """{"v":1,"speech":[]}""",
            """{"v":1,"speech":[$good],"form":[$good]}""", """{"v":1,"speech":[{"id":"../A","name":"n","address":"a","model":"m"}],"form":[]}""",
            """{"v":1,"speech":[{"id":"a","name":1,"address":"a","model":"m"}],"form":[]}""",
        ).forEach { text ->
            File(folder, VoiceRules.PROVIDER_FILE).writeText(text)
            assertEquals("list file", assertFailsWith<ListFormException>(text) { store.providers() }.message)
            assertFailsWith<ListFormException>(text) { store.saveProvider(ProviderStep.FORM, entry, null) }
        }
        secrets.kept["provider.a"] = "k"
        store.resetProviders()
        assertEquals(testProviders, store.providers())
        assertTrue(secrets.kept.isEmpty())
        File(folder, VoiceRules.PROMPT_FILE).writeText("""{"v":1,"prompts":[]}""")
        assertFailsWith<ListFormException> { store.prompts() }
    }

    @Test
    fun `prompts - order, change, the last one stays`() {
        val mail = Prompt("mail", "E-Mail", "Als E-Mail\nformulieren")
        store.savePrompt(mail)
        store.orderPrompts(listOf("mail"))
        assertEquals(mail, storeIn(folder, secrets).prompts().first())
        store.prompts().forEach { store.removePrompt(it.id) }
        assertEquals(listOf("woertlich"), store.prompts().map { it.id })
    }

    @Test
    fun `faults of typed values`() {
        assertNull(entryFault(entry, null, keyed = null))
        assertNull(entryFault(entry, "sk-1", keyed = null))
        listOf("", " ", "a\nb", "x".repeat(101)).forEach {
            assertEquals(EntryFault.NAME, entryFault(entry.copy(name = it), null, keyed = null))
            assertEquals(EntryFault.MODEL, entryFault(entry.copy(model = it), null, keyed = null))
        }
        listOf("", "mit leer", "schlüssel", "a\n", "x".repeat(4097)).forEach { assertEquals(EntryFault.KEY, entryFault(entry, it, keyed = null)) }
        listOf(
            "", "ki.example.org", "http://ki.example.org", "https://", "https://nutzer@ki.example.org", "https://a.de\\@b.de",
            "https://ki.example.org?x=1", "https://ki.example.org#x", "https://ki.example.org:0", "https://ki.example.org:70000", "file:///x",
        ).forEach { assertEquals(EntryFault.ADDRESS, entryFault(entry.copy(address = it), null, keyed = null), it) }
        assertNotNull(baseOf(" HTTPS://ki.example.org:8443/v1/ "))
        assertEquals(PromptFault.NAME, promptFault(Prompt("p", "", "")))
        assertEquals(PromptFault.TEXT, promptFault(Prompt("p", "n", "x".repeat(8001))))
    }

    @Test
    fun `a kept key fits only the host it was typed for`() {
        val moved: ProviderEntry.Remote = entry.copy(address = "https://ki.example.org:8443/v1")
        assertEquals(EntryFault.KEY_HOST, entryFault(moved, null, keyed = entry))
        assertNull(entryFault(moved, "sk-2", keyed = entry))
        assertNull(entryFault(moved, null, keyed = null))
        assertNull(entryFault(entry.copy(address = "https://KI.example.org:443/v2"), null, keyed = entry))
    }

    @Test
    fun `local entries and the cloud switch survive a restart, old files read as remote and off`() {
        val local = ProviderEntry.Local("l1", "Parakeet", "parakeet-v3")
        store.addLocal(ProviderStep.SPEECH, local)
        store.setCloudAfterLocal(true)
        val again = storeIn(folder, secrets)
        assertEquals(listOf(testProviders.speech.single(), local), again.providers().speech)
        assertTrue(again.providers().cloudAfterLocal)
        File(folder, VoiceRules.PROVIDER_FILE).writeText("""{"v":1,"speech":[{"id":"a","name":"n","address":"https://ki.example.org/v1","model":"m"}],"form":[]}""")
        assertEquals(ProviderLists(listOf(ProviderEntry.Remote("a", "n", "https://ki.example.org/v1", "m")), emptyList(), false), store.providers())
    }

    @Test
    fun `a downloaded model goes first, once, an existing entry moves up`() {
        val model = LocalModel("parakeet-v3", "Parakeet", ModelKind.PARAKEET, null, "https://example.org/m/", emptyList())
        store.putLocalFirst(model)
        val added: ProviderEntry = store.providers().speech.first()
        assertEquals(ProviderEntry.Local(added.id, "Parakeet", "parakeet-v3"), added)
        assertEquals(testProviders.speech, store.providers().speech.drop(1))
        store.orderProviders(ProviderStep.SPEECH, listOf(testProviders.speech.single().id))
        store.putLocalFirst(model)
        assertEquals(listOf(added) + testProviders.speech, store.providers().speech, "kein zweiter Eintrag, wieder oben")
        assertEquals(testProviders.form, store.providers().form)
    }

    @Test
    fun `strict form of local entries and the switch`() {
        listOf(
            """{"v":1,"speech":[{"id":"a","kind":"lokal","name":"n","model":"m"}],"form":[]}""",
            """{"v":1,"speech":[{"id":"a","kind":1,"name":"n","model":"m"}],"form":[]}""",
            """{"v":1,"speech":[{"id":"a","kind":"local","name":"n"}],"form":[]}""",
            """{"v":1,"speech":[],"form":[],"cloudAfterLocal":"true"}""",
            """{"v":1,"speech":[],"form":[],"cloudAfterLocal":1}""",
        ).forEach { text ->
            File(folder, VoiceRules.PROVIDER_FILE).writeText(text)
            assertFailsWith<ListFormException>(text) { store.providers() }
        }
        assertFailsWith<IllegalArgumentException> { store.addLocal(ProviderStep.SPEECH, ProviderEntry.Local("b", "", "m")) }
    }

    @Test
    fun `first usable entry - remote with key or local with model, cloud after a missing model only if allowed`() {
        val ready = mutableSetOf<String>()
        val local = object : LocalEngines {
            override fun isReady(entry: ProviderEntry.Local, step: ProviderStep): Boolean = entry.model in ready
            override fun of(entry: ProviderEntry.Local, step: ProviderStep): Engine = error("not used")
        }
        store.addLocal(ProviderStep.SPEECH, ProviderEntry.Local("l1", "Parakeet", "parakeet-v3"))
        store.orderProviders(ProviderStep.SPEECH, listOf("l1"))
        assertNull(store.firstUsable(ProviderStep.SPEECH, local))
        ready += "parakeet-v3"
        assertEquals("l1", store.firstUsable(ProviderStep.SPEECH, local)?.id)
        ready.clear()
        store.saveProvider(ProviderStep.SPEECH, testProviders.speech.single() as ProviderEntry.Remote, "sk-1")
        assertNull(store.firstUsable(ProviderStep.SPEECH, local), "lokal oben fehlt, Cloud danach ist aus")
        assertEquals(listOf(EntryGap.MODEL, EntryGap.CLOUD_OFF), store.statesOf(ProviderStep.SPEECH, local).map { it.gap })
        store.setCloudAfterLocal(true)
        assertEquals("preset-speech", store.firstUsable(ProviderStep.SPEECH, local)?.id)
        store.setCloudAfterLocal(false)
        store.orderProviders(ProviderStep.SPEECH, listOf("preset-speech", "l1"))
        assertEquals("preset-speech", store.firstUsable(ProviderStep.SPEECH, local)?.id)
    }

    @Test
    fun `prompts are offered only when a form entry can run`() {
        val none = object : LocalEngines {
            override fun isReady(entry: ProviderEntry.Local, step: ProviderStep): Boolean = false
            override fun of(entry: ProviderEntry.Local, step: ProviderStep): Engine = error("not used")
        }
        store.saveProvider(ProviderStep.SPEECH, testProviders.speech.single() as ProviderEntry.Remote, "sk-1")
        assertEquals(emptyList(), store.offeredPrompts(none), "Schlüssel nur für Sprache zu Text")
        store.saveProvider(ProviderStep.FORM, testProviders.form.single() as ProviderEntry.Remote, "sk-2")
        assertEquals(listOf("sauber", "woertlich"), store.offeredPrompts(none).map { it.id })
    }
}
