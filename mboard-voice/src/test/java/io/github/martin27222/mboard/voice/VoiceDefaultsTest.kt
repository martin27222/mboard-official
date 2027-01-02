// WHAT: Die mitgelieferten Anbieter und Prompts bestehen die Prüfung, die für getippte gilt; der Katalog der Modelle passt zur Erkennung.
package io.github.martin27222.mboard.voice

import io.github.martin27222.mboard.voice.core.ModelKind
import io.github.martin27222.mboard.voice.core.ProviderEntry
import io.github.martin27222.mboard.voice.core.entryFault
import io.github.martin27222.mboard.voice.core.promptFault
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceDefaultsTest {
    @Test
    fun `presets pass the checks of typed values`() {
        VoiceDefaults.prompts.prompts.forEach { assertNull(promptFault(it), it.name) }
        with(VoiceDefaults.providers) {
            (speech + form).forEach { assertNull(entryFault(assertIs<ProviderEntry.Remote>(it), null, keyed = null), it.id) }
            assertFalse(cloudAfterLocal)
        }
    }

    @Test
    fun `catalog - unique ids, Parakeet has the int8 file of each role`() {
        assertEquals(VoiceDefaults.catalog.size, VoiceDefaults.catalog.distinctBy { it.id }.size)
        val parakeet = VoiceDefaults.models.single { it.id == VoiceDefaults.PARAKEET_ID }
        assertEquals(ModelKind.PARAKEET, parakeet.kind)
        assertEquals(listOf("encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt"), parakeet.files.map { it.path })
        assertTrue(parakeet.source.startsWith("https://huggingface.co/") && Regex("/resolve/[0-9a-f]{40}/$").containsMatchIn(parakeet.source))
    }

    @Test
    fun `catalog - each entry has the preferred file of each role of its kind at a fixed commit`() {
        VoiceDefaults.catalog.forEach { model ->
            assertEquals(model.kind.roles.map { it.names.first() }, model.files.map { it.path }, model.id)
            assertTrue(Regex("^https://huggingface.co/.+/resolve/[0-9a-f]{40}/$").matches(model.source), model.id)
        }
    }

    @Test
    fun `offered models and kinds - only what the built-in runtime loads`() {
        assertTrue(VoiceDefaults.kinds.isNotEmpty() && VoiceDefaults.kinds.all { it.runsOn(BuildConfig.SHERPA_VERSION) })
        assertEquals(VoiceDefaults.catalog.filter { it.kind.runsOn(BuildConfig.SHERPA_VERSION) }, VoiceDefaults.models)
    }
}
