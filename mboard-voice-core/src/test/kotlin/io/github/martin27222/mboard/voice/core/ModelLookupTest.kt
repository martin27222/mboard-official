// WHAT: Modell aus einer Adresse gegen einen lokalen Server wie Hugging Face: Commit fest, nur Dateien der Art, Prüfsummen, jede Art zu scheitern; Ordner mit getippter SHA-256; Form der Adressen.
package io.github.martin27222.mboard.voice.core

import com.sun.net.httpserver.HttpExchange
import io.github.martin27222.mboard.voice.core.TestServer.Companion.reply
import java.security.MessageDigest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelLookupTest {
    private val commit = "0123456789abcdef0123456789abcdef01234567"
    private val tokens: ByteArray = "a 0\nb 1\n".toByteArray()
    private val servers = mutableListOf<TestServer>()

    @AfterTest
    fun clean() = servers.forEach { it.close() }

    private fun sha256(bytes: ByteArray): String = hexOf(MessageDigest.getInstance("SHA-256").digest(bytes))

    private fun lfs(path: String, bytes: Long = 1000, sum: String = "ab".repeat(32)) =
        """{"type":"file","oid":"${"1".repeat(40)}","size":$bytes,"lfs":{"oid":"$sum","size":$bytes,"pointerSize":133},"path":"$path"}"""

    private fun small(path: String, blob: String = gitBlobOf(tokens)) = """{"type":"file","oid":"$blob","size":${tokens.size},"path":"$path"}"""

    private val parakeetTree: List<String> = listOf(
        """{"type":"directory","oid":"${"2".repeat(40)}","size":0,"path":"test_wavs"}""",
        small("README.md"), lfs("encoder.onnx", 4000), lfs("encoder.int8.onnx", 900, "cd".repeat(32)),
        lfs("decoder.int8.onnx"), lfs("joiner.int8.onnx"), small("tokens.txt"),
    )

    private fun info(sha: String = commit, gated: String = "false") = """{"id":"o/r","sha":"$sha","gated":$gated,"cardData":{"license":"cc-by-4.0"}}"""

    /** Hugging Face im Kleinen; [revision] und [tree] als Antwort-Text, [raw] der Inhalt kleiner Dateien. */
    private fun hub(revision: String = info(), tree: List<String> = parakeetTree, raw: ByteArray = tokens, status: Int = 200): TestServer =
        TestServer { x, got ->
            when {
                status != 200 -> x.reply(status, "")
                got.path == "/api/models/o/r/revision/main" || got.path == "/api/models/o/r/revision/$commit" -> x.reply(200, revision)
                got.path == "/api/models/o/r/tree/$commit" -> x.reply(200, tree.joinToString(",", "[", "]"))
                got.path == "/o/r/raw/$commit/tokens.txt" -> x.bytes(raw)
                else -> x.reply(404, "")
            }
        }.also { servers += it }

    private fun HttpExchange.bytes(body: ByteArray) {
        sendResponseHeaders(200, body.size.toLong())
        responseBody.write(body)
    }

    private fun TestServer.root(): String = address.removeSuffix("/v1")

    private fun lookupAt(server: TestServer) = ModelLookup("test", server.root(), TestServer.trust)

    private fun failure(block: () -> Unit): LookupFailure = assertFailsWith<LookupException> { block() }.failure

    @Test
    fun `hub - commit fixed, int8 files only, LFS sums taken, small file checked by its git sum`() {
        val server = hub()
        val model = lookupAt(server).fromHub("${server.root()}/o/r", ModelKind.PARAKEET)
        assertEquals("${server.root()}/o/r/resolve/$commit/", model.source)
        assertEquals(listOf("encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt"), model.files.map { it.path })
        assertEquals("cd".repeat(32), model.files[0].sha256)
        assertEquals(900, model.files[0].bytes)
        assertEquals(ModelFile("tokens.txt", tokens.size.toLong(), sha256(tokens)), model.files[3])
        assertEquals("r", model.title)
        assertEquals("cc-by-4.0", model.licence)
        assertTrue(model.isComplete)
        val byCommit = lookupAt(server).fromHub("o/r/tree/$commit", ModelKind.PARAKEET)
        assertEquals(model.files, byCommit.files)
        assertTrue(model.id != byCommit.id) // WHY: jedes Hinzufügen ist ein eigenes Modell mit eigenem Ordner
    }

    @Test
    fun `hub - small file other than its git sum, missing file of the kind, too big`() {
        assertEquals(LookupFailure.CHECKSUM, failure { lookupAt(hub(raw = "a 0\nX 1\n".toByteArray())).fromHub("o/r", ModelKind.PARAKEET) })
        val noJoiner: List<String> = parakeetTree.filter { "joiner" !in it }
        assertEquals(LookupFailure.KIND, failure { lookupAt(hub(tree = noJoiner)).fromHub("o/r", ModelKind.PARAKEET) })
        // WHY Unterordner zählen nicht: die Rollen haben feste Namen ohne Ordner
        val nested: List<String> = noJoiner + lfs("sub/joiner.int8.onnx")
        assertEquals(LookupFailure.KIND, failure { lookupAt(hub(tree = nested)).fromHub("o/r", ModelKind.PARAKEET) })
        val huge: List<String> = parakeetTree.map { if ("encoder.int8" in it) lfs("encoder.int8.onnx", VoiceRules.MODEL_MAX_BYTES) else it }
        assertEquals(LookupFailure.TOO_BIG, failure { lookupAt(hub(tree = huge)).fromHub("o/r", ModelKind.PARAKEET) })
        // WHY: 3 × 2^62 + kleine Datei liefe als Summe über und bestünde sonst die Grenze
        val overflow: List<String> = parakeetTree.map { entry ->
            listOf("encoder.int8", "decoder.int8", "joiner.int8").firstOrNull { it in entry }?.let { lfs("$it.onnx", 1L shl 62) } ?: entry
        }
        assertEquals(LookupFailure.TOO_BIG, failure { lookupAt(hub(tree = overflow)).fromHub("o/r", ModelKind.PARAKEET) })
        // WHY: volle Genauigkeit braucht encoder.weights, ohne die das Laden scheitert; die Art nimmt nur int8
        val fullPrecision: List<String> = listOf(lfs("encoder.onnx"), lfs("encoder.weights"), lfs("decoder.onnx"), lfs("joiner.onnx"), small("tokens.txt"))
        assertEquals(LookupFailure.KIND, failure { lookupAt(hub(tree = fullPrecision)).fromHub("o/r", ModelKind.PARAKEET) })
        val bigSmall: List<String> = parakeetTree.map {
            if ("\"tokens.txt\"" in it) """{"type":"file","oid":"${gitBlobOf(tokens)}","size":${VoiceRules.SMALL_FILE_MAX + 1},"path":"tokens.txt"}""" else it
        }
        assertEquals(LookupFailure.ANSWER, failure { lookupAt(hub(tree = bigSmall)).fromHub("o/r", ModelKind.PARAKEET) })
    }

    @Test
    fun `hub - gated, missing or private, server trouble, unreadable answers`() {
        assertEquals(LookupFailure.GATED, failure { lookupAt(hub(revision = info(gated = "\"auto\""))).fromHub("o/r", ModelKind.PARAKEET) })
        assertEquals(LookupFailure.NOT_FOUND, failure { lookupAt(hub(status = 401)).fromHub("o/r", ModelKind.PARAKEET) })
        assertEquals(LookupFailure.NOT_FOUND, failure { lookupAt(hub()).fromHub("o/anders", ModelKind.PARAKEET) })
        assertEquals(LookupFailure.SERVER, failure { lookupAt(hub(status = 503)).fromHub("o/r", ModelKind.PARAKEET) })
        assertEquals(LookupFailure.ANSWER, failure { lookupAt(hub(revision = info(sha = "../../x"))).fromHub("o/r", ModelKind.PARAKEET) })
        assertEquals(LookupFailure.ANSWER, failure { lookupAt(hub(revision = "[".repeat(60_000))).fromHub("o/r", ModelKind.PARAKEET) })
        val badSum: List<String> = parakeetTree.map { if ("decoder" in it) lfs("decoder.int8.onnx", sum = "ZZ") else it }
        assertEquals(LookupFailure.ANSWER, failure { lookupAt(hub(tree = badSum)).fromHub("o/r", ModelKind.PARAKEET) })
        val offline = ModelLookup("test", "https://localhost:1", TestServer.trust)
        assertEquals(LookupFailure.NETWORK, failure { offline.fromHub("o/r", ModelKind.PARAKEET) })
    }

    @Test
    fun `hub - no question leaves for an address of another host or form`() {
        val server = hub()
        listOf("https://example.org/o/r", "http://huggingface.co/o/r", "o", "o/r/blob/main", "o/../r", "o/r/tree/../x", "o/r/tree/a/b").forEach {
            assertEquals(LookupFailure.ADDRESS, failure { lookupAt(server).fromHub(it, ModelKind.PARAKEET) }, it)
        }
        assertTrue(server.received.isEmpty())
    }

    @Test
    fun `addresses - hub names and folders`() {
        assertEquals("o/r" to "main", hubRepoOf("https://huggingface.co/o/r/")?.let { it.path to it.revision })
        assertEquals("o-1/r.x_2" to "v1.0", hubRepoOf(" huggingface.co/o-1/r.x_2/tree/v1.0 ")?.let { it.path to it.revision })
        assertEquals("o/r" to "main", hubRepoOf("o/r")?.let { it.path to it.revision })
        listOf("https://huggingface.co.evil.org/o/r", "https://huggingface.co/o", "-o/r", "o/r?x=1", "o/r#a", "o r/x", "").forEach { assertNull(hubRepoOf(it), it) }
        assertEquals("https://example.org/a/b/", folderOf("https://example.org/a/b"))
        assertEquals("https://example.org:8443/", folderOf("https://example.org:8443"))
        listOf("http://example.org/a", "https://user:pw@example.org/a", "https://example.org/a?x=1", "https://example.org/a#b", "https:///a", "x y").forEach {
            assertNull(folderOf(it), it)
        }
    }

    @Test
    fun `folder - size by HEAD after redirect, typed sums, only names of the kind`() {
        val server = TestServer { x, got ->
            when {
                got.path.startsWith("/weiter/") -> {
                    x.responseHeaders.add("Location", got.path.replace("/weiter/", "/v1/m/"))
                    x.sendResponseHeaders(302, -1)
                }
                got.method == "HEAD" && got.path.startsWith("/v1/m/") -> {
                    x.responseHeaders.add("Content-Length", "1234")
                    x.sendResponseHeaders(200, -1)
                }
                else -> x.reply(404, "")
            }
        }.also { servers += it }
        val sums: List<String> = List(4) { "AB".repeat(32) }
        fun typed(names: List<String>, sha: List<String> = sums) = names.zip(sha, ::TypedFile)
        val names: List<String> = listOf("encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt")
        val model = lookupAt(server).fromFolder("${server.root()}/weiter", " Mein Modell ", ModelKind.PARAKEET, typed(names))
        assertEquals("${server.root()}/weiter/", model.source)
        assertEquals(names.map { ModelFile(it, 1234, "ab".repeat(32)) }, model.files)
        assertEquals("Mein Modell", model.title)
        assertNull(model.licence)
        assertEquals(LookupFailure.NOT_FOUND, failure { lookupAt(server).fromFolder("${server.root()}/fehlt", "M", ModelKind.PARAKEET, typed(names)) })
        val before: Int = server.received.size
        assertEquals(LookupFailure.KIND, failure { lookupAt(server).fromFolder(server.root(), "M", ModelKind.PARAKEET, typed(names.reversed())) })
        assertEquals(LookupFailure.KIND, failure { lookupAt(server).fromFolder(server.root(), "M", ModelKind.PARAKEET, typed(names.take(3) + "../tokens.txt")) })
        assertEquals(LookupFailure.SHA256, failure { lookupAt(server).fromFolder(server.root(), "M", ModelKind.PARAKEET, typed(names, sums.take(3) + "abc")) })
        assertEquals(LookupFailure.NAME, failure { lookupAt(server).fromFolder(server.root(), " ", ModelKind.PARAKEET, typed(names)) })
        assertEquals(LookupFailure.ADDRESS, failure { lookupAt(server).fromFolder("http://localhost/m", "M", ModelKind.PARAKEET, typed(names)) })
        assertEquals(before, server.received.size)
    }

    @Test
    fun `kind - the name of each role, null when one is missing`() {
        val all = listOf("tokens.txt", "joiner.int8.onnx", "decoder.int8.onnx", "decoder.onnx", "encoder.int8.onnx", "x.onnx")
        assertEquals(listOf("encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt"), ModelKind.PARAKEET.pick(all))
        assertNull(ModelKind.PARAKEET.pick(all - "tokens.txt"))
        assertNotNull(ModelKind.ofKey(ModelKind.PARAKEET.key))
        assertNull(ModelKind.ofKey("PARAKEET"))
    }
}
