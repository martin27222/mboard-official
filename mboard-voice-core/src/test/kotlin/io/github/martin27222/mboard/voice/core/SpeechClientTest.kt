// WHAT: Aufrufe gegen einen lokalen HTTPS-Server: Inhalt der Anfrage, Fehlerarten, keine Weiterleitung, Frist, Größe, Abbruch.
package io.github.martin27222.mboard.voice.core

import com.sun.net.httpserver.HttpExchange
import io.github.martin27222.mboard.voice.core.TestServer.Companion.reply
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SpeechClientTest {
    private val limits = CallLimits(timeoutMs = 5_000, maxAnswerBytes = 64 * 1024)
    private val client = SpeechClient("test", TestServer.trust)

    private fun failure(call: () -> Unit): Failure {
        val e = assertFailsWith<SpeechException> { call() }
        assertEquals(null, e.cause)
        return e.failure
    }

    private fun <T> serving(answer: (HttpExchange, Received) -> Unit, use: (TestServer) -> T): T = TestServer(answer).use(use)

    @Test
    fun `transcribe sends the file unchanged and returns the text`() = serving({ x, _ -> x.reply(200, """{"text":"Grüße"}""") }) { server ->
        val audio = ByteArray(100_000) { (it * 31).toByte() }
        assertEquals("Grüße", client.transcribe(server.provider(), audio, limits))
        val got: Received = server.received.single()
        assertEquals("POST /v1/audio/transcriptions", "${got.method} ${got.path}")
        assertEquals("Bearer sk-geheim", got.headers["authorization"])
        assertEquals("test", got.headers["user-agent"])
        val boundary: String = got.headers.getValue("content-type").substringAfter("boundary=")
        val text = String(got.body, Charsets.ISO_8859_1)
        assertTrue(text.contains("name=\"model\"\r\n\r\nmodell-1\r\n--$boundary\r\n"))
        assertTrue(text.contains("name=\"response_format\"\r\n\r\njson\r\n"))
        assertFalse(text.contains("language"))
        val start: Int = text.indexOf("audio/mp4\r\n\r\n") + "audio/mp4\r\n\r\n".length
        assertContentEquals(audio, got.body.copyOfRange(start, got.body.size - "\r\n--$boundary--\r\n".length))
        assertTrue(text.endsWith("\r\n--$boundary--\r\n"))
    }

    @Test
    fun `complete sends prompt and text as two messages without response format`() =
        serving({ x, _ -> x.reply(200, """{"choices":[{"message":{"content":"Fertig."},"finish_reason":"stop"}]}""") }) { server ->
            assertEquals("Fertig.", client.complete(server.provider(), "Regel \"1\"\n", "roh", limits))
            assertEquals(
                """{"model":"modell-1","messages":[{"role":"system","content":"Regel \"1\"\n"},{"role":"user","content":"roh"}]}""",
                String(server.received.single().body),
            )
        }

    @Test
    fun `status becomes a fixed failure and the answer text is dropped`() {
        val expected = mapOf(
            400 to Failure.REFUSED, 401 to Failure.KEY, 402 to Failure.BUSY, 403 to Failure.KEY, 404 to Failure.REFUSED,
            413 to Failure.REFUSED, 429 to Failure.BUSY, 500 to Failure.SERVER, 503 to Failure.SERVER,
        )
        expected.forEach { (status, failure) ->
            serving({ x, _ ->
                if (status == 401) x.responseHeaders.add("WWW-Authenticate", "Basic realm=\"x\"")
                x.reply(status, """{"text":"gesprochen"}""")
            }) { server ->
                assertEquals(failure, failure { client.transcribe(server.provider(), ByteArray(50_000), limits) }, "$status")
                assertEquals(1, server.received.size, "$status")
            }
        }
    }

    @Test
    fun `redirect is not followed`() = serving({ x, _ -> x.reply(200, """{"text":"x"}""") }) { target ->
        serving({ x, _ ->
            x.responseHeaders.add("Location", "${target.address}/audio/transcriptions")
            x.reply(307, "")
        }) { server ->
            assertEquals(Failure.REFUSED, failure { client.transcribe(server.provider(), ByteArray(10), limits) })
            assertEquals(0, target.received.size)
        }
    }

    @Test
    fun `unusable answers`() {
        val bad = mapOf(
            "" to Failure.ANSWER, "kein json" to Failure.ANSWER, "[]" to Failure.ANSWER, "{}" to Failure.ANSWER,
            """{"choices":[]}""" to Failure.ANSWER, """{"choices":[{"message":{"content":null}}]}""" to Failure.ANSWER,
            """{"choices":[{"message":{"content":"  "}}]}""" to Failure.ANSWER,
            """{"choices":[{"message":{"content":"halb"},"finish_reason":"length"}]}""" to Failure.CUT,
            "[".repeat(60_000) to Failure.ANSWER, "x".repeat(65 * 1024) to Failure.ANSWER,
        )
        bad.forEach { (body, failure) ->
            serving({ x, _ -> x.reply(200, body) }) { server ->
                assertEquals(failure, failure { client.complete(server.provider(), "s", "u", limits) }, body.take(60))
            }
        }
        serving({ x, _ -> x.reply(200, """{"text":5}""") }) { server ->
            assertEquals(Failure.ANSWER, failure { client.transcribe(server.provider(), ByteArray(1), limits) })
        }
    }

    @Test
    fun `slow answer ends at the time limit of the whole call`() {
        // WHY tröpfelnd: jede Lese-Frist für sich würde eingehalten
        serving({ x, _ ->
            x.sendResponseHeaders(200, 0)
            runCatching { repeat(100) { x.responseBody.write(32); x.responseBody.flush(); Thread.sleep(50) } }
        }) { server ->
            val start: Long = System.nanoTime()
            assertEquals(Failure.TIMEOUT, failure { client.checkAccess(server.provider(), limits.copy(timeoutMs = 400)) })
            assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 2_000)
        }
    }

    @Test
    fun `no connection and untrusted certificate`() {
        val closed: Int = ServerSocket(0).use { it.localPort }
        assertEquals(Failure.NETWORK, failure { client.checkAccess(Provider("n", URI("https://localhost:$closed"), "m", "k"), limits) })
        serving({ x, _ -> x.reply(200, "{}") }) { server ->
            assertEquals(Failure.NETWORK, failure { SpeechClient("test").checkAccess(server.provider(), limits) })
            assertEquals(0, server.received.size)
        }
    }

    @Test
    fun `key that breaks the header is never sent`() = serving({ x, _ -> x.reply(200, "{}") }) { server ->
        listOf("", "a b", "a\r\nX: 1", "schlüssel").forEach { key ->
            assertEquals(Failure.KEY, failure { client.checkAccess(server.provider(key = key), limits) })
        }
        assertEquals(0, server.received.size)
    }

    @Test
    fun `interrupt while the answer is awaited ends the call`() {
        val arrived = CountDownLatch(1)
        serving({ x, _ -> arrived.countDown(); Thread.sleep(3_000); x.reply(200, "{}") }) { server ->
            val thrown = AtomicReference<Throwable>()
            val caller = thread { thrown.set(runCatching { client.checkAccess(server.provider(), limits) }.exceptionOrNull()) }
            assertTrue(arrived.await(5, TimeUnit.SECONDS))
            caller.interrupt()
            caller.join(1_000)
            assertIs<InterruptedException>(thrown.get())
        }
    }

    @Test
    fun `interrupt while connecting sends nothing afterwards`() {
        // WHY stummer Server: die TLS-Verbindung kommt erst nach dem Abbruch zustande, genau dann darf kein Ton mehr folgen
        ServerSocket(0, 1, InetAddress.getByName("localhost")).use { silent ->
            val provider = Provider("n", URI("https://localhost:${silent.localPort}"), "m", "k")
            val thrown = AtomicReference<Throwable>()
            val caller = thread { thrown.set(runCatching { client.transcribe(provider, ByteArray(1_000_000), limits) }.exceptionOrNull()) }
            silent.accept().use { socket ->
                socket.getInputStream().read() // Beginn des Handschlags
                caller.interrupt()
                caller.join(1_000)
                assertIs<InterruptedException>(thrown.get())
                socket.soTimeout = 2_000
                val rest: Int = runCatching { socket.getInputStream().readBytes().size }.getOrDefault(0)
                assertTrue(rest < 10_000, "$rest")
            }
        }
    }
}
