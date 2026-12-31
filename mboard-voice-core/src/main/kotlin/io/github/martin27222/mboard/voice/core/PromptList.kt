// WHAT: Die Prompts (Name, Text); die Reihenfolge ist die der Knöpfe „Style:“ in der Tastatur.
// WHY: leerer Text = „wörtlich“, der Schritt Formen entfällt; so braucht es keinen eigenen Schalter.
package io.github.martin27222.mboard.voice.core

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class Prompt(override val id: String, val name: String, val text: String) : Ranked

enum class PromptFault { NAME, TEXT }

fun promptFault(prompt: Prompt): PromptFault? = when {
    !isShortLine(prompt.name, VoiceRules.MAX_PROMPT_NAME) -> PromptFault.NAME
    prompt.text.length > VoiceRules.MAX_PROMPT_TEXT -> PromptFault.TEXT
    else -> null
}

data class PromptList(val prompts: List<Prompt>) {
    internal object Form : FileForm<PromptList> {
        override fun encode(value: PromptList): JsonObject = buildJsonObject {
            put("prompts", listJson(value.prompts) { p ->
                buildJsonObject {
                    put("id", p.id)
                    put("name", p.name)
                    put("text", p.text)
                }
            })
        }

        override fun decode(json: JsonObject): PromptList {
            val prompts: List<Prompt> = entriesOf(json.member("prompts"), ::promptOf)
            // WHY nie leer: die Tastatur liest eine leere Liste als „nicht eingerichtet“ (VoiceFlow.onServiceAnswer)
            requireForm(prompts.isNotEmpty() && prompts.distinctBy { it.id }.size == prompts.size)
            return PromptList(prompts)
        }

        private fun promptOf(json: JsonElement): Prompt = Prompt(idOf(json), json.needText("name"), json.needText("text"))
    }
}
