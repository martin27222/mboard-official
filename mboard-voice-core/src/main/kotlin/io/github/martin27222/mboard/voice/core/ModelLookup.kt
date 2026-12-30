// WHAT: Macht aus einer Adresse ein lokales Modell: bei Hugging Face liest die App Commit, Dateien, Größe und SHA-256 selbst; sonst SHA-256 je Datei von Hand, Größe per HEAD.
// WHY: danach stehen Commit und Prüfsummen fest; jeder Download (auch Fortsetzen über Weiterleitungen) wird daran geprüft (ModelDownload).
// Blockiert; Abbruch: den Thread unterbrechen.
package io.github.martin27222.mboard.voice.core

import java.net.URI
import java.security.MessageDigest
import javax.net.ssl.SSLSocketFactory
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull

/** Warum ein Modell nicht hinzugefügt wurde. */
enum class LookupFailure {
    /** Adresse in falscher Form oder anderer Host. */
    ADDRESS,

    /** Name fehlt oder ist zu lang. */
    NAME,

    /** Eine SHA-256 hat nicht 64 Hex-Zeichen. */
    SHA256,

    /** Repo fehlt, ist privat, oder Datei fehlt. */
    NOT_FOUND,

    /** Repo nur mit Anmeldung (gated). */
    GATED,

    /** Eine Datei, die die Art braucht, fehlt in der Quelle oder heißt anders. */
    KIND,

    /** Größer als [VoiceRules.MODEL_MAX_BYTES]. */
    TOO_BIG,

    /** Inhalt einer kleinen Datei passt nicht zur Prüfsumme der Quelle. */
    CHECKSUM,
    NETWORK,
    SERVER,

    /** Antwort der Quelle unlesbar. */
    ANSWER,
}

class LookupException(val failure: LookupFailure) : Exception(failure.name)

/** Eine Datei, von Hand angegeben; [name] wie in [FileRole.names]. */
class TypedFile(val name: String, val sha256: String)

private val COMMIT = Regex("[0-9a-f]{40}")
private val SHA256_FORM = Regex("[0-9a-f]{64}")
private val LICENCE = Regex("[A-Za-z0-9.+-]{1,64}")

/** [hub], [trust]: WHY einstellbar: Tests fragen einen lokalen Server und vertrauen nur ihm. */
class ModelLookup internal constructor(private val http: HttpCall, private val hub: String) {
    constructor(userAgent: String) : this(HttpCall(userAgent, null), VoiceRules.HUB)

    internal constructor(userAgent: String, hub: String, trust: SSLSocketFactory) : this(HttpCall(userAgent, trust), hub)

    /** Modell aus einem Repo bei Hugging Face; Commit fest, auch wenn ein Zweig getippt wurde. */
    fun fromHub(address: String, kind: ModelKind): LocalModel {
        val repo: HubRepo = hubRepoOf(address, hub) ?: fail(LookupFailure.ADDRESS)
        val info: JsonElement = json("$hub/api/models/${repo.path}/revision/${repo.revision}")
        val commit: String = info.text("sha")?.takeIf { COMMIT.matches(it) } ?: fail(LookupFailure.ANSWER)
        if (isGated(info.member("gated"))) fail(LookupFailure.GATED)
        val tree: JsonArray = json("$hub/api/models/${repo.path}/tree/$commit") as? JsonArray ?: fail(LookupFailure.ANSWER)
        // WHY nur Dateien der obersten Ebene: die Namen der Rollen haben keinen Ordner
        val entries: Map<String, JsonElement> = tree.filter { it.text("type") == "file" }.associateBy { it.text("path") ?: fail(LookupFailure.ANSWER) }
        val names: List<String> = kind.pick(entries.keys) ?: fail(LookupFailure.KIND)
        val files: List<ModelFile> = names.map { hubFile(repo, commit, it, entries.getValue(it)) }
        return modelOf(repo.name, kind, licenceOf(info), "$hub/${repo.path}/resolve/$commit/", files)
    }

    /** Modell aus dem Ordner [folder]; [typed] je Rolle von [kind] eine Datei, in deren Reihenfolge. */
    fun fromFolder(folder: String, title: String, kind: ModelKind, typed: List<TypedFile>): LocalModel {
        val source: String = folderOf(folder) ?: fail(LookupFailure.ADDRESS)
        if (!isShortLine(title.trim(), VoiceRules.MAX_NAME)) fail(LookupFailure.NAME)
        val names: List<String> = typed.map { it.name.trim() }
        if (kind.pick(names) != names) fail(LookupFailure.KIND)
        val sums: List<String> = typed.map { it.sha256.trim().lowercase() }
        if (!sums.all { SHA256_FORM.matches(it) }) fail(LookupFailure.SHA256)
        val files: List<ModelFile> = names.zip(sums) { name, sum -> ModelFile(name, sizeOf(URI(source + name)), sum) }
        return modelOf(title.trim(), kind, null, source, files)
    }

    private fun modelOf(title: String, kind: ModelKind, licence: String?, source: String, files: List<ModelFile>): LocalModel =
        LocalModel(freshId(), title, kind, licence, source, files).takeIf { it.isWithinLimit } ?: fail(LookupFailure.TOO_BIG)

    private fun hubFile(repo: HubRepo, commit: String, name: String, entry: JsonElement): ModelFile {
        val bytes: Long = longOf(entry.member("size"))?.takeIf { it > 0 } ?: fail(LookupFailure.ANSWER)
        val lfs: JsonElement? = entry.member("lfs")
        if (lfs != null) {
            val sum: String = lfs.text("oid")?.takeIf { SHA256_FORM.matches(it) } ?: fail(LookupFailure.ANSWER)
            if (longOf(lfs.member("size")) != bytes) fail(LookupFailure.ANSWER)
            return ModelFile(name, bytes, sum)
        }
        // WHY laden: ohne LFS nennt die Liste nur die Git-Prüfsumme (SHA-1 über Kopf und Inhalt); die Datei ist klein, daran geprüft wird SHA-256 gebildet
        val blob: String = entry.text("oid")?.takeIf { COMMIT.matches(it) } ?: fail(LookupFailure.ANSWER)
        if (bytes > VoiceRules.SMALL_FILE_MAX) fail(LookupFailure.ANSWER)
        val limits = CallLimits(VoiceRules.lookupLimits.timeoutMs, bytes.toInt())
        val content: ByteArray = net { http.get(URI("$hub/${repo.path}/raw/$commit/$name"), limits) }
        if (content.size.toLong() != bytes || gitBlobOf(content) != blob) fail(LookupFailure.CHECKSUM)
        return ModelFile(name, bytes, hexOf(MessageDigest.getInstance("SHA-256").digest(content)))
    }

    private fun sizeOf(url: URI): Long {
        val bytes: Long = net { http.size(url, VoiceRules.lookupLimits) }
        if (bytes > VoiceRules.MODEL_MAX_BYTES) fail(LookupFailure.TOO_BIG)
        return bytes.takeIf { it > 0 } ?: fail(LookupFailure.ANSWER)
    }

    private fun json(url: String): JsonElement =
        parseOrNull(String(net { http.get(URI(url), VoiceRules.lookupLimits) }, Charsets.UTF_8)) ?: fail(LookupFailure.ANSWER)
}

/** WHY Hugging Face antwortet für fehlende und private Repos mit 401. */
private fun <T> net(call: () -> T): T = try {
    call()
} catch (e: SpeechException) {
    fail(
        when (e.failure) {
            Failure.KEY, Failure.REFUSED -> LookupFailure.NOT_FOUND
            Failure.BUSY, Failure.SERVER -> LookupFailure.SERVER
            Failure.NETWORK, Failure.TIMEOUT -> LookupFailure.NETWORK
            Failure.ANSWER, Failure.CUT, Failure.MODEL, Failure.SKIPPED -> LookupFailure.ANSWER
        },
    )
}

private fun fail(failure: LookupFailure): Nothing = throw LookupException(failure)

/** „gated“ ist false oder die Art der Freigabe („auto“, „manual“); fehlt es, gilt das Repo als frei. */
private fun isGated(gated: JsonElement?): Boolean {
    val value = gated as? JsonPrimitive ?: return false
    return value.isString || value.booleanOrNull == true
}

/** WHY nur eine Kennung wie „cc-by-4.0“: der Text kommt von außen und steht auf der Seite. */
private fun licenceOf(info: JsonElement): String? = info.member("cardData").text("license")?.takeIf { LICENCE.matches(it) }

private fun longOf(json: JsonElement?): Long? = (json as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull

/** Git-Prüfsumme einer Datei: SHA-1 über „blob <Größe>\u0000“ und Inhalt. */
internal fun gitBlobOf(content: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-1")
    digest.update("blob ${content.size}\u0000".toByteArray(Charsets.US_ASCII))
    return hexOf(digest.digest(content))
}

internal fun hexOf(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
