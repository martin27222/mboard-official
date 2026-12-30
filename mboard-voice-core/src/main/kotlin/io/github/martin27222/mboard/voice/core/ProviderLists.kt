// WHAT: Die zwei Anbieter-Listen (Sprache zu Text, Text formen) mit Einträgen im Netz oder auf dem Gerät; die Reihenfolge ist der Rang.  Strenge Dateiform.
// WHY: reine Daten: die Seite zeigt und ändert nur; Schlüssel stehen nie hier (VoiceStore).
package io.github.martin27222.mboard.voice.core

import java.security.SecureRandom
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class ProviderStep { SPEECH, FORM }

/** Etwas mit Kennung in einer Liste, deren Reihenfolge der Nutzer bestimmt. */
interface Ranked {
    val id: String
}

/** [entry] an die Stelle des Eintrags mit seiner Kennung, sonst ans Ende. */
internal fun <T : Ranked> List<T>.withEntry(entry: T): List<T> =
    if (any { it.id == entry.id }) map { if (it.id == entry.id) entry else it } else this + entry

/** Nach [ids] geordnet; Einträge, die dort fehlen, bleiben am Ende.  WHY: eine alte Anzeige darf keinen Eintrag verlieren. */
internal fun <T : Ranked> List<T>.ordered(ids: List<String>): List<T> =
    sortedBy { entry -> ids.indexOf(entry.id).let { if (it < 0) ids.size else it } }

/** Ein Eintrag einer Anbieter-Liste.  WHY Art im Eintrag: eine Liste mischt beide, ihre Reihenfolge ist der Rang. */
sealed interface ProviderEntry : Ranked {
    val name: String

    /** Anbieter im Netz mit OpenAI-Schnittstelle; der Schlüssel steht im Schlüsselspeicher (VoiceStore). */
    data class Remote(override val id: String, override val name: String, val address: String, val model: String) : ProviderEntry

    /** Modell auf dem Gerät; [model] ist die Kennung im Katalog der App. */
    data class Local(override val id: String, override val name: String, val model: String) : ProviderEntry
}

/** [cloudAfterLocal]: nach einem lokalen Fehler auch Anbieter im Netz fragen.  WHY Vorgabe aus: ohne Zustimmung geht nichts in die Cloud. */
data class ProviderLists(val speech: List<ProviderEntry>, val form: List<ProviderEntry>, val cloudAfterLocal: Boolean = false) {
    fun of(step: ProviderStep): List<ProviderEntry> = when (step) {
        ProviderStep.SPEECH -> speech
        ProviderStep.FORM -> form
    }

    fun with(step: ProviderStep, list: List<ProviderEntry>): ProviderLists = when (step) {
        ProviderStep.SPEECH -> copy(speech = list)
        ProviderStep.FORM -> copy(form = list)
    }

    internal object Form : FileForm<ProviderLists> {
        private const val REMOTE = "remote"
        private const val LOCAL = "local"

        override fun encode(value: ProviderLists): JsonObject = buildJsonObject {
            put("speech", listJson(value.speech, ::entryJson))
            put("form", listJson(value.form, ::entryJson))
            put("cloudAfterLocal", value.cloudAfterLocal)
        }

        // WHY fehlende Felder erlaubt: Dateien von vor dem lokalen Anbieter haben weder Art noch Schalter (= Netz, aus)
        override fun decode(json: JsonObject): ProviderLists {
            val switch: JsonElement? = json.member("cloudAfterLocal")
            val lists = ProviderLists(
                entriesOf(json.member("speech"), ::entryOf),
                entriesOf(json.member("form"), ::entryOf),
                if (switch == null) false else (switch as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: throw ListFormException(),
            )
            requireForm((lists.speech + lists.form).distinctBy { it.id }.size == lists.speech.size + lists.form.size)
            return lists
        }

        private fun entryJson(entry: ProviderEntry): JsonObject = buildJsonObject {
            put("id", entry.id)
            put("name", entry.name)
            when (entry) {
                is ProviderEntry.Remote -> {
                    put("kind", REMOTE)
                    put("address", entry.address)
                    put("model", entry.model)
                }
                is ProviderEntry.Local -> {
                    put("kind", LOCAL)
                    put("model", entry.model)
                }
            }
        }

        private fun entryOf(json: JsonElement): ProviderEntry = when (json.member("kind")?.let { json.needText("kind") } ?: REMOTE) {
            REMOTE -> ProviderEntry.Remote(idOf(json), json.needText("name"), json.needText("address"), json.needText("model"))
            LOCAL -> ProviderEntry.Local(idOf(json), json.needText("name"), json.needText("model"))
            else -> throw ListFormException()
        }
    }
}

/** Neue Kennung aus Kleinbuchstaben und Ziffern; sie benennt auch den Schlüssel-Eintrag. */
fun freshId(): String = randomHex(8)

internal fun randomHex(bytes: Int): String = ByteArray(bytes).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
