// WHAT: Die selbst hinzugefügten lokalen Modelle als Liste in einer Datei; strenge Dateiform, jeder Eintrag besteht die Prüfung von LocalModel.
// WHY: eigene Liste neben den eingebauten, denn ein Update der App kann die eingebauten berichtigen, ohne eigene zu berühren.
package io.github.martin27222.mboard.voice.core

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

data class ModelList(val models: List<LocalModel>) {
    internal object Form : FileForm<ModelList> {
        override fun encode(value: ModelList): JsonObject = buildJsonObject { put("models", listJson(value.models, ::modelJson)) }

        override fun decode(json: JsonObject): ModelList {
            val list = ModelList(entriesOf(json.member("models"), ::modelOf))
            requireForm(list.models.distinctBy { it.id }.size == list.models.size && list.models.all { it.isComplete && it.isWithinLimit })
            return list
        }

        private fun modelJson(model: LocalModel): JsonObject = buildJsonObject {
            put("id", model.id)
            put("title", model.title)
            put("kind", model.kind.key)
            put("licence", model.licence)
            put("source", model.source)
            put("files", listJson(model.files, ::fileJson))
        }

        private fun fileJson(file: ModelFile): JsonObject = buildJsonObject {
            put("path", file.path)
            put("bytes", file.bytes)
            put("sha256", file.sha256)
        }

        private fun modelOf(json: JsonElement): LocalModel {
            val licence: JsonElement = json.member("licence") ?: throw ListFormException()
            return checked {
                LocalModel(
                    idOf(json),
                    json.needText("title"),
                    ModelKind.ofKey(json.needText("kind")) ?: throw ListFormException(),
                    if (licence is JsonNull) null else json.needText("licence"),
                    json.needText("source"),
                    entriesOf(json.member("files"), ::fileOf),
                )
            }
        }

        private fun fileOf(json: JsonElement): ModelFile {
            val bytes: Long = (json.member("bytes") as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull ?: throw ListFormException()
            return checked { ModelFile(json.needText("path"), bytes, json.needText("sha256")) }
        }

        /** WHY: die Prüfung im Konstruktor wirft IllegalArgumentException; für die Seite ist das eine Datei falscher Form. */
        private fun <T> checked(make: () -> T): T = try {
            make()
        } catch (_: IllegalArgumentException) {
            throw ListFormException()
        }
    }
}
