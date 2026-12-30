// WHAT: Ein HTTPS-Aufruf mit oder ohne Schlüssel, Frist für den ganzen Aufruf und Größengrenze; jeder Fehler wird zu einer festen Fehlerart.
// WHY: eigener Arbeits-Thread je Aufruf: `HttpsURLConnection` kennt keine Gesamtfrist, und eine Namensauflösung lässt sich nicht unterbrechen.
// Abbruch: den rufenden Thread unterbrechen (`Future.cancel(true)`); danach verlässt kein weiteres Stück des Tons das Gerät.
package io.github.martin27222.mboard.voice.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpRetryException
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory

/** Inhalt eines POST. */
internal class Body(val type: String, val bytes: ByteArray)

/** [trust]: null = Zertifikate des Systems.  WHY einstellbar: Tests vertrauen nur ihrem eigenen lokalen Server. */
internal class HttpCall(private val userAgent: String, private val trust: SSLSocketFactory?) {

    /** Antwort als Text; GET ohne [body], sonst POST.  Wirft [SpeechException], bei Abbruch [InterruptedException]. */
    fun send(provider: Provider, endpoint: String, body: Body?, limits: CallLimits): String {
        if (!isKeyForm(provider.key)) throw SpeechException(Failure.KEY)
        val base = provider.base
        // WHY Authority statt der ganzen Adresse: sie ist geprüft (baseOf) und enthält nur Host und Port
        val url = URI("https://${base.rawAuthority}${base.rawPath.orEmpty().trimEnd('/')}/$endpoint")
        return String(exchange(open(url, provider.key, limits), body, limits) { it.body() }, Charsets.UTF_8)
    }

    /** GET ohne Schlüssel, z.B. eine Dateiliste; folgt Weiterleitungen (nur HTTPS). */
    fun get(url: URI, limits: CallLimits): ByteArray = exchange(open(url, null, limits), null, limits) { it.body() }

    /** Größe laut HEAD (`Content-Length`); ohne Angabe [Failure.ANSWER]. */
    fun size(url: URI, limits: CallLimits): Long {
        val connection: HttpsURLConnection = open(url, null, limits).apply { requestMethod = "HEAD" }
        return exchange(connection, null, limits) { it.connection.contentLengthLong.takeIf { size -> size >= 0 } ?: throw SpeechException(Failure.ANSWER) }
    }

    private fun <T> exchange(connection: HttpsURLConnection, body: Body?, limits: CallLimits, answer: (Exchange) -> T): T {
        // WHY hier geprüft: ein Abbruch zwischen zwei Aufrufen darf den nächsten nicht mehr beginnen lassen
        if (Thread.interrupted()) throw InterruptedException()
        val exchange = Exchange(connection, body, limits.maxAnswerBytes)
        val running: Future<T> = workers.submit(Callable { exchange.run(answer) })
        try {
            return running.get(limits.timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            throw SpeechException(Failure.TIMEOUT)
        } catch (e: ExecutionException) {
            // WHY ohne Ursache: der Text eines Netzfehlers kann Adresse oder Antwort enthalten
            throw SpeechException((e.cause as? SpeechException)?.failure ?: Failure.NETWORK)
        } finally {
            exchange.abandoned.set(true)
            // WHY im Arbeits-Thread: Schließen einer TLS-Verbindung schreibt ins Netz und kann warten
            workers.execute { exchange.connection.disconnect() }
        }
    }

    /** [key] null: ohne Schlüssel. */
    private fun open(url: URI, key: String?, limits: CallLimits): HttpsURLConnection {
        val connection = url.toURL().openConnection() as? HttpsURLConnection ?: throw SpeechException(Failure.REFUSED)
        return connection.apply {
            trust?.let { sslSocketFactory = it }
            connectTimeout = limits.timeoutMs.toInt()
            readTimeout = limits.timeoutMs.toInt()
            // WHY nur ohne Schlüssel: er ginge mit an das Ziel der Weiterleitung.  Die Klasse folgt nie von HTTPS nach HTTP.
            instanceFollowRedirects = key == null
            useCaches = false
            key?.let { setRequestProperty("Authorization", "Bearer $it") }
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept-Encoding", "identity") // WHY: gezählt werden die Bytes des Inhalts, HEAD nennt sonst die gepackte Größe
        }
    }

    private class Exchange(val connection: HttpsURLConnection, private val body: Body?, private val maxBytes: Int) {
        val abandoned = AtomicBoolean(false)

        fun <T> run(answer: (Exchange) -> T): T {
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", body.type)
                // WHY feste Länge: sonst puffert die Klasse und sendet einen POST bei Verbindungsabbruch von selbst ein zweites Mal
                connection.setFixedLengthStreamingMode(body.bytes.size)
            }
            connection.connect()
            goOn()
            if (body != null) write(body.bytes)
            val status: Int = status()
            // WHY Inhalt ungelesen: ein Fehlertext kann das Gesendete wiederholen
            if (status != HttpURLConnection.HTTP_OK) throw SpeechException(failureOf(status))
            return answer(this)
        }

        fun body(): ByteArray = connection.inputStream.use { read(it) }

        // WHY zusätzlich zu disconnect: vor dem Ende des Verbindens wirkt disconnect nicht, der Ton ginge nach dem Abbruch noch hinaus
        private fun goOn() {
            if (abandoned.get()) throw IOException("abandoned")
        }

        private fun write(bytes: ByteArray) = connection.outputStream.use { out ->
            for (start in bytes.indices step CHUNK) {
                goOn()
                out.write(bytes, start, minOf(CHUNK, bytes.size - start))
            }
        }

        private fun status(): Int = try {
            connection.responseCode
        } catch (e: HttpRetryException) {
            e.responseCode() // WHY: so meldet die Klasse 401 bei fester Länge
        }

        // WHY beim Lesen gezählt: die gemeldete Länge kann fehlen oder falsch sein, gepackte Antworten wachsen
        private fun read(input: InputStream): ByteArray {
            val out = ByteArrayOutputStream()
            val chunk = ByteArray(CHUNK)
            while (true) {
                val count: Int = input.read(chunk)
                if (count < 0) return out.toByteArray()
                if (out.size() + count > maxBytes) throw SpeechException(Failure.ANSWER)
                goOn()
                out.write(chunk, 0, count)
            }
        }
    }

    private companion object {
        const val CHUNK = 16 * 1024

        // WHY Daemon: ein hängender Aufruf hält den Prozess nicht am Leben
        val workers: ExecutorService = Executors.newCachedThreadPool { task -> Thread(task, "voice-http").apply { isDaemon = true } }
    }
}

/** Fehlerart einer Antwort mit [status] ungleich 200. */
internal fun failureOf(status: Int): Failure = when (status) {
    HttpURLConnection.HTTP_UNAUTHORIZED, HttpURLConnection.HTTP_FORBIDDEN -> Failure.KEY
    HttpURLConnection.HTTP_PAYMENT_REQUIRED, 429 -> Failure.BUSY
    in 500..599 -> Failure.SERVER
    else -> Failure.REFUSED
}
