// WHAT: Download eines Modells gegen einen lokalen HTTPS-Server: Fortsetzen, Server ohne Range, falsche Bytes, zu viele Bytes, Fehler, Abbruch, Sperren.
package io.github.martin27222.mboard.voice.core

import com.sun.net.httpserver.HttpExchange
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ModelDownloadTest {
    private val folder: File = Files.createTempDirectory("models").toFile()
    private val files = ModelFiles(folder)
    private val download = ModelDownload(files, "test", TestServer.trust)
    private val content: ByteArray = Random(1).nextBytes(300_000)
    private val servers = mutableListOf<TestServer>()

    @AfterTest
    fun clean() {
        servers.forEach { it.close() }
        folder.deleteRecursively()
    }

    private fun hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun server(answer: (HttpExchange, Received) -> Unit): TestServer = TestServer(answer).also { servers += it }

    private fun model(server: TestServer, bytes: Long = content.size.toLong(), sha: String = hex(content)) =
        LocalModel("test-model", "Test", ModelKind.PARAKEET, "MIT", server.address + "/", listOf(ModelFile("encoder.onnx", bytes, sha)))

    /** Liefert [body], auf Wunsch ab dem Byte aus `Range`. */
    private fun serving(body: ByteArray, honourRange: Boolean = true, rangeShift: Int = 0): (HttpExchange, Received) -> Unit = { x, got ->
        val from: Int? = got.headers["range"]?.removePrefix("bytes=")?.removeSuffix("-")?.toInt()?.takeIf { honourRange }
        if (from == null) {
            x.sendResponseHeaders(200, body.size.toLong())
            x.responseBody.write(body)
        } else {
            x.responseHeaders.add("Content-Range", "bytes ${from + rangeShift}-${body.size - 1}/${body.size}")
            x.sendResponseHeaders(206, (body.size - from).toLong())
            x.responseBody.write(body, from, body.size - from)
        }
    }

    private fun failure(block: () -> Unit): DownloadFailure = assertFailsWith<DownloadException> { block() }.failure

    @Test
    fun `fresh download is checked, renamed and ready`() {
        val m = model(server(serving(content)))
        var last = 0L
        download.fetch(m) { done, total -> last = done; assertEquals(content.size.toLong(), total) }
        assertTrue(files.isReady(m))
        assertContentEquals(content, files.fileOf(m, m.files.single()).readBytes())
        assertFalse(files.partOf(m, m.files.single()).exists())
        assertEquals(content.size.toLong(), last)
    }

    @Test
    fun `break keeps the part, next start resumes with Range`() {
        val s = server(serving(content))
        val m = model(s)
        files.dirOf(m).mkdirs()
        files.partOf(m, m.files.single()).writeBytes(content.copyOf(100_000))
        download.fetch(m) { _, _ -> }
        assertEquals("bytes=100000-", s.received.single().headers["range"])
        assertContentEquals(content, files.fileOf(m, m.files.single()).readBytes())
    }

    @Test
    fun `server without Range starts over, wrong start throws the part away`() {
        val m = model(server(serving(content, honourRange = false)))
        files.dirOf(m).mkdirs()
        files.partOf(m, m.files.single()).writeBytes(ByteArray(100_000))
        download.fetch(m) { _, _ -> }
        assertTrue(files.isReady(m))

        val shifted = model(server(serving(content, rangeShift = 1)))
        files.delete(shifted)
        files.dirOf(shifted).mkdirs()
        files.partOf(shifted, shifted.files.single()).writeBytes(content.copyOf(100_000))
        assertEquals(DownloadFailure.NETWORK, failure { download.fetch(shifted) { _, _ -> } })
        assertFalse(files.partOf(shifted, shifted.files.single()).exists())
    }

    @Test
    fun `wrong or too many bytes are deleted and never ready`() {
        val wrong = model(server(serving(content)), sha = hex(byteArrayOf(1)))
        assertEquals(DownloadFailure.CHECKSUM, failure { download.fetch(wrong) { _, _ -> } })
        assertFalse(files.isReady(wrong))
        assertFalse(files.partOf(wrong, wrong.files.single()).exists())

        val tooMany = model(server(serving(content + content)))
        assertEquals(DownloadFailure.CHECKSUM, failure { download.fetch(tooMany) { _, _ -> } })
        assertFalse(files.partOf(tooMany, tooMany.files.single()).exists())
    }

    @Test
    fun `server errors, redirect to plain http, no space`() {
        val missing = model(server { x, _ -> x.sendResponseHeaders(404, -1) })
        assertEquals(DownloadFailure.SERVER, failure { download.fetch(missing) { _, _ -> } })
        val plain = model(server { x, _ -> x.responseHeaders.add("Location", "http://localhost:1/encoder.onnx"); x.sendResponseHeaders(302, -1) })
        assertEquals(DownloadFailure.SERVER, failure { download.fetch(plain) { _, _ -> } })
        val s = server(serving(content))
        assertEquals(DownloadFailure.SPACE, failure { download.fetch(model(s, bytes = Long.MAX_VALUE / 2)) { _, _ -> } })
        assertEquals(0, s.received.size)
    }

    @Test
    fun `interrupt ends the download and keeps the part`() {
        val started = CountDownLatch(1)
        val m = model(server { x, _ ->
            x.sendResponseHeaders(200, content.size.toLong())
            x.responseBody.write(content, 0, 100_000)
            x.responseBody.flush()
            started.countDown()
            Thread.sleep(3_000)
        })
        val thrown = AtomicReference<Throwable>()
        val caller = thread { thrown.set(runCatching { download.fetch(m) { _, _ -> } }.exceptionOrNull()) }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        Thread.sleep(200)
        caller.interrupt()
        caller.join(5_000)
        assertIs<InterruptedException>(thrown.get())
        assertTrue(files.partOf(m, m.files.single()).length() > 0)
        assertFalse(files.isBusy(m))
    }

    @Test
    fun `a model in use is neither deleted nor loaded again`() {
        val m = model(server(serving(content)))
        assertFalse(files.use(m))
        download.fetch(m) { _, _ -> }
        assertTrue(files.use(m))
        assertFalse(files.delete(m))
        assertEquals(DownloadFailure.BUSY, failure { download.fetch(m) { _, _ -> } })
        files.release(m)
        assertTrue(files.delete(m))
        assertFalse(files.isReady(m))
    }

    @Test
    fun `catalog values that could leave the folder are refused`() {
        listOf("../x", "/x", "a/b", "", ".x").forEach { path ->
            assertFailsWith<IllegalArgumentException>(path) { ModelFile(path, 1, hex(content)) }
        }
        assertFailsWith<IllegalArgumentException> { ModelFile("a", 1, "ABC") }
        assertFailsWith<IllegalArgumentException> {
            LocalModel("m", "M", ModelKind.PARAKEET, "MIT", "http://example.org/", listOf(ModelFile("a", 1, hex(content))))
        }
    }
}
