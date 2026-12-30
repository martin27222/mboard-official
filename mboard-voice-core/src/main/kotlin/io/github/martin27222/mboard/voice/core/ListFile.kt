// WHAT: Eine Liste des Nutzers als JSON-Datei: Vorgabe vor der ersten Änderung, strenges Lesen, Schreiben in einem Zug.
// WHY: streng: eine falsch gelesene Liste schickte Ton an einen Anbieter, den der Nutzer nicht gewählt hat.
package io.github.martin27222.mboard.voice.core

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** Die Datei hat eine andere Form.  WHY ohne Ursache: sie zitiert den Inhalt. */
class ListFormException : Exception("list file")

internal interface FileForm<T> {
    fun encode(value: T): JsonObject
    fun decode(json: JsonObject): T
}

internal fun requireForm(ok: Boolean) {
    if (!ok) throw ListFormException()
}

private val ID_FORM = Regex("[a-z0-9-]{1,40}")

internal fun JsonElement.needText(name: String): String = text(name) ?: throw ListFormException()

internal fun idOf(json: JsonElement): String = json.needText("id").also { requireForm(ID_FORM.matches(it)) }

internal fun <T> entriesOf(json: JsonElement?, entry: (JsonElement) -> T): List<T> = (json as? JsonArray ?: throw ListFormException()).map(entry)

internal fun <T> listJson(list: List<T>, entry: (T) -> JsonObject): JsonArray = JsonArray(list.map(entry))

/** Zugriffe nacheinander.  WHY: Dienst und Seiten lesen und schreiben aus verschiedenen Threads. */
internal class ListFile<T>(private val file: File, private val preset: T, private val form: FileForm<T>) {

    @Synchronized
    fun read(): T {
        if (!file.exists()) return preset
        val json: JsonElement = try {
            Json.parseToJsonElement(file.readText())
        } catch (_: SerializationException) {
            throw ListFormException()
        }
        requireForm((json.member("v") as? JsonPrimitive)?.intOrNull == VERSION)
        return form.decode(json as? JsonObject ?: throw ListFormException())
    }

    @Synchronized
    fun change(change: (T) -> T) {
        val json = JsonObject(mapOf("v" to JsonPrimitive(VERSION)) + form.encode(change(read())))
        // WHY erst daneben: ein Absturz mitten im Schreiben lässt die alte Datei ganz
        val beside = File(file.path + ".neu")
        FileOutputStream(beside).use { out ->
            out.write(json.toString().toByteArray())
            out.fd.sync()
        }
        Files.move(beside.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    /** Zurück zur Vorgabe, z.B. wenn die Datei unlesbar ist. */
    @Synchronized
    fun reset() {
        Files.deleteIfExists(file.toPath())
    }

    private companion object {
        const val VERSION = 1
    }
}
