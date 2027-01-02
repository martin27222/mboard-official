// WHAT: Alles, was die Zusatz-App behält: Anbieter-Listen, Prompts und eigene Modelle als Dateien, je Anbieter ein Schlüssel im Schlüsselspeicher, gebunden an Host und Port.
// WHY: gebunden: die Listen sind einfache Dateien; eine geänderte Adresse darf den Schlüssel (und den Ton) nie zu einem anderen Server tragen.
package io.github.martin27222.mboard.voice.core

import java.io.File
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Schlüsselspeicher des Geräts.  [read] gibt null, wenn nichts oder nichts mehr Lesbares da ist. */
interface Secrets {
    fun read(name: String): String?
    fun write(name: String, value: String)
    fun delete(name: String)
    fun clear()
}

/** Alle Aufrufe greifen auf Dateien zu, nie auf dem UI-Thread rufen.  Listen werfen [ListFormException] bei unlesbarer Datei. */
class VoiceStore(folder: File, private val secrets: Secrets, providerPreset: ProviderLists, promptPreset: PromptList) {
    private val providerFile = ListFile(File(folder, VoiceRules.PROVIDER_FILE), providerPreset, ProviderLists.Form)
    private val promptFile = ListFile(File(folder, VoiceRules.PROMPT_FILE), promptPreset, PromptList.Form)
    private val modelFile = ListFile(File(folder, VoiceRules.MODEL_FILE), ModelList(emptyList()), ModelList.Form)

    fun providers(): ProviderLists = providerFile.read()

    /** Behält [entry] (neu am Ende) und [key], falls getippt.  WHY Liste zuerst: ein Abbruch hinterlässt nie einen Schlüssel, den niemand sieht. */
    fun saveProvider(step: ProviderStep, entry: ProviderEntry.Remote, key: String?) {
        val host: String = requireNotNull(hostOf(entry.address)) { "address" }
        require(entryFault(entry, key, keyed = null) == null) { "entry" }
        providerFile.change { it.with(step, it.of(step).withEntry(entry)) }
        if (key != null) {
            secrets.write(secretName(entry.id), buildJsonObject { put("host", host); put("key", key) }.toString())
        }
    }

    /** Lokaler Eintrag neu am Ende; ohne Schlüssel. */
    fun addLocal(step: ProviderStep, entry: ProviderEntry.Local) {
        requireLocal(entry)
        providerFile.change { it.with(step, it.of(step).withEntry(entry)) }
    }

    /**
     * Eintrag „Lokal“ zu [model] an die erste Stelle seines Schritts; fehlt er, neu mit dem Namen des Modells.
     * WHY: nach dem Download rechnet das Modell ohne weitere Klicks und vor jedem Anbieter im Netz (Nutzer 2026-12-31).
     */
    fun putLocalFirst(model: LocalModel) = providerFile.change { lists ->
        val list: List<ProviderEntry> = lists.of(model.step)
        val entry: ProviderEntry.Local = list.filterIsInstance<ProviderEntry.Local>().firstOrNull { it.model == model.id }
            ?: ProviderEntry.Local(freshId(), model.title, model.id).also(::requireLocal)
        lists.with(model.step, listOf(entry) + list.filter { it.id != entry.id })
    }

    private fun requireLocal(entry: ProviderEntry.Local) =
        require(isShortLine(entry.name, VoiceRules.MAX_NAME) && isShortLine(entry.model, VoiceRules.MAX_NAME)) { "entry" }

    fun setCloudAfterLocal(on: Boolean) = providerFile.change { it.copy(cloudAfterLocal = on) }

    fun orderProviders(step: ProviderStep, ids: List<String>) = providerFile.change { it.with(step, it.of(step).ordered(ids)) }

    /** WHY Schlüssel zuerst: ein Abbruch lässt einen Eintrag ohne Schlüssel, sichtbar in der Liste. */
    fun removeProvider(step: ProviderStep, id: String) {
        secrets.delete(secretName(id))
        providerFile.change { lists -> lists.with(step, lists.of(step).filter { it.id != id }) }
    }

    /** Schlüssel von [entry], nur für den Host, für den er getippt wurde; sonst null. */
    fun keyOf(entry: ProviderEntry.Remote): String? {
        val kept: JsonElement = try {
            Json.parseToJsonElement(secrets.read(secretName(entry.id)) ?: return null)
        } catch (_: SerializationException) {
            return null // WHY keine Meldung: der Text könnte der Schlüssel selbst sein; der Eintrag gilt als ohne Schlüssel
        }
        return kept.text("key")?.takeIf { kept.text("host") == hostOf(entry.address) }
    }

    /** Nutzbarer Anbieter zu [entry]; null ohne passenden Schlüssel. */
    fun remoteOf(entry: ProviderEntry.Remote): Provider? {
        val base = baseOf(entry.address)
        val key: String? = keyOf(entry)
        return if (base == null || key == null) null else Provider(entry.name, base, entry.model, key)
    }

    /** Zur Vorgabe, ohne alle Schlüssel.  WHY: die unlesbare Liste sagt nicht mehr, wem sie gehören; keiner darf ungesehen bleiben. */
    fun resetProviders() {
        secrets.clear()
        providerFile.reset()
    }

    fun prompts(): List<Prompt> = promptFile.read().prompts

    fun savePrompt(prompt: Prompt) {
        require(promptFault(prompt) == null) { "prompt" }
        promptFile.change { PromptList(it.prompts.withEntry(prompt)) }
    }

    fun orderPrompts(ids: List<String>) = promptFile.change { PromptList(it.prompts.ordered(ids)) }

    /** Der letzte Prompt bleibt.  WHY: die Tastatur liest eine leere Liste als „nicht eingerichtet“. */
    fun removePrompt(id: String) = promptFile.change { list ->
        if (list.prompts.size == 1) list else PromptList(list.prompts.filter { it.id != id })
    }

    fun resetPrompts() = promptFile.reset()

    /** Selbst hinzugefügte lokale Modelle (ohne die eingebauten der App). */
    fun addedModels(): List<LocalModel> = modelFile.read().models

    fun addModel(model: LocalModel) {
        require(model.isComplete) { "model files" }
        modelFile.change { ModelList(it.models.withEntry(model)) }
    }

    /**
     * Der Eintrag und jeder „Lokal“ dazu in den Anbieter-Listen; die Dateien löscht vorher `ModelFiles.remove`.
     * WHY Anbieter zuerst: ein „Lokal“ ohne Modell oben scheiterte bei jedem Diktat, mit aus geschaltetem Cloud-Schalter ohne Ausweg.
     */
    fun removeModel(id: String) {
        providerFile.change { lists ->
            ProviderStep.entries.fold(lists) { now, step -> now.with(step, now.of(step).filter { (it as? ProviderEntry.Local)?.model != id }) }
        }
        modelFile.change { list -> ModelList(list.models.filter { it.id != id }) }
    }

    fun resetModels() = modelFile.reset()

    private fun secretName(id: String): String = "provider.$id"
}
