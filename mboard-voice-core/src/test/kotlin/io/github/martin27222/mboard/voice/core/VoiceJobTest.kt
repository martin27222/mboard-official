// WHAT: Ein Diktat über zwei Schritte: Rangfolge der Anbieter, wörtlich ohne zweiten Schritt, jede Art zu scheitern, Abbruch.
package io.github.martin27222.mboard.voice.core

import com.sun.net.httpserver.HttpExchange
import io.github.martin27222.mboard.voice.core.TestServer.Companion.reply
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class VoiceJobTest {
    private val folder: File = Files.createTempDirectory("voice-job").toFile()
    private val store = storeIn(folder, MemorySecrets())
    private val local = FakeLocal()
    private val job = VoiceJob(store, SpeechClient("test", TestServer.trust), local)
    private val servers = mutableListOf<TestServer>()

    @AfterTest
    fun clean() {
        servers.forEach { it.close() }
        folder.deleteRecursively()
    }

    private fun server(step: ProviderStep, name: String, answer: (HttpExchange, Received) -> Unit): TestServer =
        TestServer(answer).also {
            servers += it
            store.saveProvider(step, ProviderEntry.Remote(name, name, it.address, "m"), "sk-$name")
        }

    /** Lokale Einträge: Modell-Kennung zu Antwort; fehlt sie, scheitert das Modell. */
    class FakeLocal : LocalEngines {
        val answers = mutableMapOf<String, String>()
        val asked = mutableListOf<String>()

        override fun isReady(entry: ProviderEntry.Local, step: ProviderStep): Boolean = entry.model in answers

        override fun of(entry: ProviderEntry.Local, step: ProviderStep): Engine = object : Engine {
            override val name: String = entry.name
            override val isLocal: Boolean = true
            override fun transcribe(audio: ByteArray): String = answer()
            override fun complete(system: String, user: String): String = answer()
            private fun answer(): String = (answers[entry.model] ?: throw SpeechException(Failure.MODEL)).also { asked += entry.model }
        }
    }

    private fun local(step: ProviderStep, model: String) = store.addLocal(step, ProviderEntry.Local(model, model, model))

    private fun heard(text: String): (HttpExchange, Received) -> Unit = { x, _ -> x.reply(200, """{"text":"$text"}""") }

    private fun formed(text: String): (HttpExchange, Received) -> Unit = { x, _ -> x.reply(200, """{"choices":[{"message":{"content":"$text"}}]}""") }

    private fun failing(status: Int): (HttpExchange, Received) -> Unit = { x, _ -> x.reply(status, "") }

    @Test
    fun `next provider after a failure, prompt goes before the text`() {
        server(ProviderStep.SPEECH, "s1", failing(503))
        val second = server(ProviderStep.SPEECH, "s2", heard(" äh hallo "))
        val form = server(ProviderStep.FORM, "f1", formed(" Hallo. "))
        assertEquals(VoiceOutcome.Done("Hallo."), job.run(byteArrayOf(1), "sauber"))
        assertEquals("Bearer sk-s2", second.received.single().headers["authorization"])
        val sent = String(form.received.single().body)
        assertTrue(sent.contains("""{"role":"user","content":"äh hallo"}"""), sent)
        assertTrue(sent.contains(store.prompts().first().text), sent)
    }

    @Test
    fun `literal prompt leaves out the second step`() {
        server(ProviderStep.SPEECH, "s1", heard("äh hallo"))
        val form = server(ProviderStep.FORM, "f1", formed("Hallo."))
        assertEquals(VoiceOutcome.Done("äh hallo"), job.run(byteArrayOf(1), "woertlich"))
        assertEquals(VoiceOutcome.Done("äh hallo"), job.run(byteArrayOf(1), null))
        assertEquals(0, form.received.size)
    }

    @Test
    fun `ways to fail`() {
        assertEquals(VoiceOutcome.Failed(emptyList()), job.run(byteArrayOf(1), "sauber"))
        val speech = server(ProviderStep.SPEECH, "s1", heard("hallo"))
        assertEquals(VoiceOutcome.RawOnly("hallo", emptyList()), job.run(byteArrayOf(1), "sauber"))
        server(ProviderStep.FORM, "f1", failing(401))
        server(ProviderStep.FORM, "f2", failing(429))
        val expected = VoiceOutcome.RawOnly("hallo", listOf(Attempt("f1", Failure.KEY), Attempt("f2", Failure.BUSY)))
        assertEquals(expected, job.run(byteArrayOf(1), "sauber"))
        val before: Int = speech.received.size
        assertEquals(VoiceOutcome.PromptGone, job.run(byteArrayOf(1), "weg"))
        assertEquals(before, speech.received.size)
    }

    @Test
    fun `speech fails or finds nothing`() {
        server(ProviderStep.SPEECH, "s1", failing(400))
        assertEquals(VoiceOutcome.Failed(listOf(Attempt("s1", Failure.REFUSED))), job.run(byteArrayOf(1), "sauber"))
        server(ProviderStep.SPEECH, "s2", heard("  "))
        val form = server(ProviderStep.FORM, "f1", formed("erfunden"))
        assertEquals(VoiceOutcome.Silence, job.run(byteArrayOf(1), "sauber"))
        assertEquals(0, form.received.size)
    }

    @Test
    fun `interrupt ends the job, no further provider is asked`() {
        val arrived = CountDownLatch(1)
        server(ProviderStep.SPEECH, "s1") { x, _ -> arrived.countDown(); Thread.sleep(2_000); x.reply(503, "") }
        val second = server(ProviderStep.SPEECH, "s2", heard("hallo"))
        val thrown = AtomicReference<Throwable>()
        val caller = thread { thrown.set(runCatching { job.run(byteArrayOf(1), "sauber") }.exceptionOrNull()) }
        assertTrue(arrived.await(5, TimeUnit.SECONDS))
        caller.interrupt()
        caller.join(1_000)
        assertIs<InterruptedException>(thrown.get())
        assertEquals(0, second.received.size)
    }

    @Test
    fun `local first answers, the cloud after it is not asked`() {
        local(ProviderStep.SPEECH, "lokal")
        store.orderProviders(ProviderStep.SPEECH, listOf("lokal"))
        val cloud = server(ProviderStep.SPEECH, "s1", heard("aus der Cloud"))
        local.answers["lokal"] = " hallo "
        assertEquals(VoiceOutcome.Done("hallo"), job.run(byteArrayOf(1), "woertlich"))
        assertEquals(0, cloud.received.size)
    }

    @Test
    fun `after a local failure the cloud is skipped unless allowed, later local entries still count`() {
        local(ProviderStep.SPEECH, "kaputt")
        val cloud = server(ProviderStep.SPEECH, "s1", heard("aus der Cloud"))
        local(ProviderStep.SPEECH, "gut")
        store.orderProviders(ProviderStep.SPEECH, listOf("kaputt", "s1", "gut"))
        local.answers["gut"] = "lokal"
        val skipped = listOf(Attempt("kaputt", Failure.MODEL), Attempt("s1", Failure.SKIPPED))
        assertEquals(VoiceOutcome.Done("lokal"), job.run(byteArrayOf(1), "woertlich"))
        local.answers.clear()
        assertEquals(VoiceOutcome.Failed(skipped + Attempt("gut", Failure.MODEL)), job.run(byteArrayOf(1), "woertlich"))
        assertEquals(0, cloud.received.size)
        store.setCloudAfterLocal(true)
        assertEquals(VoiceOutcome.Done("aus der Cloud"), job.run(byteArrayOf(1), "woertlich"))
        assertEquals(1, cloud.received.size)
    }

    @Test
    fun `cloud first may fail over to local, the switch counts per step`() {
        server(ProviderStep.SPEECH, "s1", failing(503))
        local(ProviderStep.SPEECH, "lokal")
        local.answers["lokal"] = "hallo"
        local(ProviderStep.FORM, "form-lokal")
        val form = server(ProviderStep.FORM, "f1", formed("Hallo."))
        val expected = VoiceOutcome.RawOnly("hallo", listOf(Attempt("form-lokal", Failure.MODEL), Attempt("f1", Failure.SKIPPED)))
        assertEquals(expected, job.run(byteArrayOf(1), "sauber"))
        assertEquals(0, form.received.size)
        assertEquals(listOf("lokal"), local.asked)
    }
}
