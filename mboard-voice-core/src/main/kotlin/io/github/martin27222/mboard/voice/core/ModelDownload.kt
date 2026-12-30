// WHAT: Lädt die Dateien eines Modells in Teildateien mit Fortsetzen, prüft Platz, Größe und SHA-256 und benennt erst danach um.
// WHY: ein Abbruch (Netz, App beendet) kostet nie das schon Geladene; eine Datei mit falscher Prüfsumme wird gelöscht und nie geladen.
// Abbruch: den Thread unterbrechen (`Future.cancel(true)`), geprüft nach jedem Stück.
package io.github.martin27222.mboard.voice.core

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory

/** Warum ein Download scheiterte. */
enum class DownloadFailure {
    /** Keine Verbindung, abgebrochen, unvollständig. */
    NETWORK,

    /** Server antwortet nicht mit der Datei (z.B. 404, 429, 5xx). */
    SERVER,

    /** Zu wenig freier Speicher. */
    SPACE,

    /** Inhalt passt nicht zur Prüfsumme oder Größe; gelöscht. */
    CHECKSUM,

    /** Modell rechnet oder lädt schon. */
    BUSY,
}

class DownloadException(val failure: DownloadFailure) : Exception(failure.name)

/** [trust]: null = Zertifikate des Systems.  WHY einstellbar: Tests vertrauen nur ihrem eigenen lokalen Server. */
class ModelDownload(private val files: ModelFiles, private val userAgent: String, private val trust: SSLSocketFactory? = null) {

    /** Blockiert bis fertig; [progress] bekommt geladene und gesamte Bytes.  Wirft [DownloadException], bei Abbruch [InterruptedException]. */
    fun fetch(model: LocalModel, progress: (done: Long, total: Long) -> Unit) {
        if (!files.beginDownload(model)) throw DownloadException(DownloadFailure.BUSY)
        try {
            files.dirOf(model).mkdirs()
            val missing: Long = model.bytes - files.bytesHere(model)
            if (files.dirOf(model).usableSpace < missing + VoiceRules.MODEL_SPACE_RESERVE) throw DownloadException(DownloadFailure.SPACE)
            for (file in model.files) fetchFile(model, file) { progress(files.bytesHere(model), model.bytes) }
        } finally {
            files.endDownload(model)
        }
    }

    private fun fetchFile(model: LocalModel, file: ModelFile, progress: () -> Unit) {
        val target: File = files.fileOf(model, file)
        if (target.length() == file.bytes) return
        val part: File = files.partOf(model, file)
        if (part.length() > file.bytes) part.delete()
        if (part.length() < file.bytes) receive(model, file, part, progress)
        if (sha256(part) != file.sha256) {
            part.delete()
            throw DownloadException(DownloadFailure.CHECKSUM)
        }
        if (!part.renameTo(target)) throw IOException("rename")
    }

    private fun receive(model: LocalModel, file: ModelFile, part: File, progress: () -> Unit) {
        val have: Long = part.length()
        val connection: HttpsURLConnection = open(model, file, have)
        try {
            val status: Int = connection.responseCode
            val append: Boolean = when {
                status == HttpURLConnection.HTTP_OK -> false
                status == HttpURLConnection.HTTP_PARTIAL && rangeStart(connection) == have -> true
                // WHY löschen: ein anderer Anfang setzte fremde Bytes zusammen; neu laden ist sicher
                status == HttpURLConnection.HTTP_PARTIAL -> {
                    part.delete()
                    throw DownloadException(DownloadFailure.NETWORK)
                }
                else -> throw DownloadException(DownloadFailure.SERVER)
            }
            connection.inputStream.use { input -> copy(input, part, append, file.bytes, progress) }
        } catch (_: IOException) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            throw DownloadException(DownloadFailure.NETWORK) // WHY ohne Ursache: der Text nennt Adressen
        } finally {
            connection.disconnect()
        }
        // WHY Abbruch zuerst: ein unterbrochener Lesevorgang endet oft wie ein Ende der Datei
        if (Thread.interrupted()) throw InterruptedException()
        if (part.length() != file.bytes) throw DownloadException(DownloadFailure.NETWORK)
    }

    private fun open(model: LocalModel, file: ModelFile, have: Long): HttpsURLConnection {
        // WHY nur HTTPS: eine Weiterleitung folgt die Klasse nie von HTTPS nach HTTP; die Prüfsumme sichert den Inhalt
        val connection = model.urlOf(file).toURL().openConnection() as? HttpsURLConnection ?: throw DownloadException(DownloadFailure.SERVER)
        trust?.let { connection.sslSocketFactory = it }
        connection.connectTimeout = VoiceRules.DOWNLOAD_TIMEOUT_MS
        connection.readTimeout = VoiceRules.DOWNLOAD_TIMEOUT_MS
        connection.instanceFollowRedirects = true // WHY: Hugging Face leitet zum Speicher weiter
        connection.useCaches = false
        connection.setRequestProperty("User-Agent", userAgent)
        connection.setRequestProperty("Accept-Encoding", "identity") // WHY: gezählt und geprüft werden die Bytes der Datei
        if (have > 0) connection.setRequestProperty("Range", "bytes=$have-")
        return connection
    }

    /** Erstes Byte laut `Content-Range: bytes <start>-<end>/<total>`; -1, wenn unlesbar. */
    private fun rangeStart(connection: HttpURLConnection): Long =
        connection.getHeaderField("Content-Range")?.removePrefix("bytes ")?.substringBefore('-')?.toLongOrNull() ?: -1

    /** WHY Grenze beim Schreiben: ein Server, der mehr schickt, füllte sonst den Speicher. */
    private fun copy(input: InputStream, part: File, append: Boolean, maxBytes: Long, progress: () -> Unit) {
        FileOutputStream(part, append).use { out ->
            var written: Long = if (append) part.length() else 0
            var shown: Long = System.nanoTime()
            val chunk = ByteArray(CHUNK)
            while (true) {
                if (Thread.interrupted()) throw InterruptedException()
                val count: Int = input.read(chunk)
                if (count < 0) break
                if (written + count > maxBytes) {
                    out.close()
                    part.delete()
                    throw DownloadException(DownloadFailure.CHECKSUM)
                }
                out.write(chunk, 0, count)
                written += count
                if (System.nanoTime() - shown > PROGRESS_NS) {
                    shown = System.nanoTime()
                    progress()
                }
            }
            out.fd.sync()
        }
        progress()
    }

    private companion object {
        const val CHUNK = 64 * 1024
        const val PROGRESS_NS = 500_000_000L
    }
}

internal fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val chunk = ByteArray(1 shl 20)
        while (true) {
            if (Thread.interrupted()) throw InterruptedException()
            val count: Int = input.read(chunk)
            if (count < 0) break
            digest.update(chunk, 0, count)
        }
    }
    return hexOf(digest.digest())
}
