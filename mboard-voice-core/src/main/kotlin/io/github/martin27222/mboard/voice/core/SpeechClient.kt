// WHAT: Die drei Aufrufe an einen Anbieter mit OpenAI-Schnittstelle: Sprache zu Text, Text formen, Zugang prüfen.
// WHY: nur freier Text (kein JSON-Schema): das Ergebnis geht unverändert ins Textfeld.
package io.github.martin27222.mboard.voice.core

import java.io.ByteArrayOutputStream
import javax.net.ssl.SSLSocketFactory
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** Alle Aufrufe werfen [SpeechException], bei Abbruch [InterruptedException].  [userAgent] und [trust] wie in [HttpCall]. */
class SpeechClient(userAgent: String, trust: SSLSocketFactory? = null) {
    private val http = HttpCall(userAgent, trust)

    /** Gesprochener Text aus [audio] (M4A).  WHY kein `language`: der Anbieter erkennt die Sprache, getippt wird mehrsprachig. */
    fun transcribe(provider: Provider, audio: ByteArray, limits: CallLimits): String {
        val body: Body = multipart(audio, mapOf("model" to provider.model, "response_format" to "json"))
        return parse(http.send(provider, "audio/transcriptions", body, limits)).text("text") ?: throw SpeechException(Failure.ANSWER)
    }

    /** Antwort des Modells auf [system] (Prompt) und [user] (Rohtext).  Eine leere Antwort ist ein Fehler. */
    fun complete(provider: Provider, system: String, user: String, limits: CallLimits): String {
        val request: JsonObject = buildJsonObject {
            put("model", provider.model)
            putJsonArray("messages") {
                addJsonObject { put("role", "system"); put("content", system) }
                addJsonObject { put("role", "user"); put("content", user) }
            }
        }
        val answer: String = http.send(provider, "chat/completions", Body("application/json", request.toString().toByteArray()), limits)
        val first: JsonElement? = (parse(answer).member("choices") as? JsonArray)?.firstOrNull()
        if (first.text("finish_reason") == "length") throw SpeechException(Failure.CUT)
        return first.member("message").text("content")?.takeIf { it.isNotBlank() } ?: throw SpeechException(Failure.ANSWER)
    }

    /** Ob der Anbieter den Schlüssel nimmt (Liste seiner Modelle).  Ohne `/models` beim Anbieter: [Failure.REFUSED]. */
    fun checkAccess(provider: Provider, limits: CallLimits) {
        parse(http.send(provider, "models", null, limits))
    }

    private fun multipart(audio: ByteArray, fields: Map<String, String>): Body {
        // WHY zufällig: eine feste Trennmarke könnte im Ton vorkommen und die Datei abschneiden
        val boundary: String = "part" + randomHex(16)
        val out = ByteArrayOutputStream(audio.size + 1024)
        fun line(text: String) = out.write("$text\r\n".toByteArray())
        fields.forEach { (name, value) ->
            line("--$boundary")
            line("Content-Disposition: form-data; name=\"$name\"")
            line("")
            line(value)
        }
        line("--$boundary")
        line("Content-Disposition: form-data; name=\"file\"; filename=\"audio.m4a\"")
        line("Content-Type: audio/mp4")
        line("")
        out.write(audio)
        line("")
        line("--$boundary--")
        return Body("multipart/form-data; boundary=$boundary", out.toByteArray())
    }

    private fun parse(text: String): JsonElement = parseOrNull(text) ?: throw SpeechException(Failure.ANSWER)
}

internal fun JsonElement?.member(name: String): JsonElement? = (this as? JsonObject)?.get(name)

/** Zeichenkette unter [name]; null, wenn sie fehlt oder etwas anderes ist (Zahl, Objekt, null). */
internal fun JsonElement?.text(name: String): String? = (member(name) as? JsonPrimitive)?.takeIf { it.isString }?.content

/** null bei unlesbarem Text.  WHY ohne Ursache: sie zitiert den Text. */
internal fun parseOrNull(text: String): JsonElement? = try {
    Json.parseToJsonElement(text)
} catch (_: SerializationException) {
    null
} catch (_: StackOverflowError) {
    null // WHY: die Bibliothek liest verschachtelte Felder rekursiv; eine böswillige Antwort beendete sonst die App
}
