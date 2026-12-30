// WHAT: Lokaler HTTPS-Server mit frisch erzeugtem Zertifikat für die Tests der Aufrufe; merkt sich, was ankam.
// WHY: echter TLS-Server statt Attrappe: geprüft wird genau der Weg, auf dem Ton und Schlüssel das Gerät verlassen.
package io.github.martin27222.mboard.voice.core

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.io.File
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.security.KeyStore
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory

class Received(val method: String, val path: String, val headers: Map<String, String>, val body: ByteArray)

class TestServer(private val answer: (HttpExchange, Received) -> Unit) : AutoCloseable {
    val received = CopyOnWriteArrayList<Received>()
    private val server: HttpsServer = HttpsServer.create(InetSocketAddress("localhost", 0), 0).apply {
        httpsConfigurator = HttpsConfigurator(context)
        executor = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
        createContext("/") { exchange ->
            val headers: Map<String, String> = exchange.requestHeaders.entries.associate { it.key.lowercase() to it.value.joinToString() }
            val got = Received(exchange.requestMethod, exchange.requestURI.path, headers, exchange.requestBody.readBytes())
            received += got
            exchange.use { answer(it, got) }
        }
        start()
    }
    val address: String = "https://localhost:${server.address.port}/v1"

    fun provider(name: String = "Test", key: String = "sk-geheim"): Provider = Provider(name, URI(address), "modell-1", key)

    override fun close() = server.stop(0)

    companion object {
        private const val PASSWORD = "test-only"

        // WHY zur Laufzeit erzeugt: ein privater Schlüssel im Repo fiele im Regel-Check auf
        private val store: KeyStore by lazy {
            val folder: File = Files.createTempDirectory("voice-tls").toFile()
            val file = File(folder, "server.p12")
            val keytool = File(System.getProperty("java.home"), "bin/keytool").path
            val made: Process = ProcessBuilder(
                keytool, "-genkeypair", "-alias", "a", "-keyalg", "EC", "-dname", "CN=localhost", "-ext", "san=dns:localhost",
                "-storetype", "PKCS12", "-keystore", file.path, "-storepass", PASSWORD,
            ).redirectErrorStream(true).start()
            val log: String = made.inputStream.bufferedReader().readText()
            check(made.waitFor() == 0) { log }
            KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, PASSWORD.toCharArray()) } }
                .also { folder.deleteRecursively() }
        }
        private val context: SSLContext by lazy {
            val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, PASSWORD.toCharArray()) }
            val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }
            SSLContext.getInstance("TLS").apply { init(keys.keyManagers, trust.trustManagers, null) }
        }
        val trust: SSLSocketFactory by lazy { context.socketFactory }

        fun HttpExchange.reply(status: Int, body: String) {
            val bytes: ByteArray = body.toByteArray()
            sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            if (bytes.isNotEmpty()) responseBody.write(bytes)
        }
    }
}
