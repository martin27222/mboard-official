// WHAT: Klartext zu den festen Fehlerarten der Anbieter, Downloads und Quellen von Modellen, zu Arten und Schritten, für die Seiten und die Leiste der Tastatur.
// WHY: eine Stelle: derselbe Fehler liest sich überall gleich.
package io.github.martin27222.mboard.voice

import android.content.Context
import androidx.annotation.StringRes
import io.github.martin27222.mboard.voice.core.Attempt
import io.github.martin27222.mboard.voice.core.DownloadFailure
import io.github.martin27222.mboard.voice.core.EntryGap
import io.github.martin27222.mboard.voice.core.EntryState
import io.github.martin27222.mboard.voice.core.Failure
import io.github.martin27222.mboard.voice.core.LookupFailure
import io.github.martin27222.mboard.voice.core.ModelKind
import io.github.martin27222.mboard.voice.core.ProviderStep

@StringRes
fun textOf(failure: Failure): Int = when (failure) {
    Failure.NETWORK -> R.string.failure_network
    Failure.TIMEOUT -> R.string.failure_timeout
    Failure.KEY -> R.string.failure_key
    Failure.BUSY -> R.string.failure_busy
    Failure.REFUSED -> R.string.failure_refused
    Failure.SERVER -> R.string.failure_server
    Failure.ANSWER -> R.string.failure_answer
    Failure.CUT -> R.string.failure_cut
    Failure.MODEL -> R.string.failure_model
    Failure.SKIPPED -> R.string.failure_skipped
}

@StringRes
fun textOf(failure: DownloadFailure): Int = when (failure) {
    DownloadFailure.NETWORK -> R.string.download_network
    DownloadFailure.SERVER -> R.string.download_server
    DownloadFailure.SPACE -> R.string.download_space
    DownloadFailure.CHECKSUM -> R.string.download_checksum
    DownloadFailure.BUSY -> R.string.download_busy
}

/** Ohne Zahl im Text; [LookupFailure.TOO_BIG] braucht die Grenze in MB (AddModelPage). */
@StringRes
fun textOf(failure: LookupFailure): Int = when (failure) {
    LookupFailure.ADDRESS -> R.string.lookup_address
    LookupFailure.NAME -> R.string.lookup_name
    LookupFailure.SHA256 -> R.string.lookup_sha256
    LookupFailure.NOT_FOUND -> R.string.lookup_not_found
    LookupFailure.GATED -> R.string.lookup_gated
    LookupFailure.KIND -> R.string.lookup_kind
    LookupFailure.TOO_BIG -> R.string.lookup_too_big
    LookupFailure.CHECKSUM -> R.string.lookup_checksum
    LookupFailure.NETWORK -> R.string.failure_network
    LookupFailure.SERVER -> R.string.failure_server
    LookupFailure.ANSWER -> R.string.lookup_answer
}

@StringRes
fun titleOf(kind: ModelKind): Int = when (kind) {
    ModelKind.PARAKEET -> R.string.kind_parakeet
    ModelKind.COHERE -> R.string.kind_cohere
}

@StringRes
fun titleOf(step: ProviderStep): Int = when (step) {
    ProviderStep.SPEECH -> R.string.step_speech
    ProviderStep.FORM -> R.string.step_form
}

@StringRes
fun textOf(gap: EntryGap): Int = when (gap) {
    EntryGap.KEY -> R.string.gap_key
    EntryGap.MODEL -> R.string.failure_model // WHY: isReady ist auch bei kaputtem oder unbekanntem Modell false
    EntryGap.CLOUD_OFF -> R.string.failure_skipped
}

/** Was [step] fehlt, z.B. „Speech to text: Parakeet: local model missing or cannot be loaded · OVHcloud: no key“; ohne Eintrag „No provider …“. */
fun setupReasonOf(context: Context, states: List<EntryState>, step: ProviderStep): String {
    val title: String = context.getString(titleOf(step))
    return gapsOf(context, states)?.let { "$title: $it" } ?: context.getString(R.string.reason_no_provider, title)
}

/** Was den Einträgen fehlt, z.B. „Parakeet: local model missing or cannot be loaded · OVHcloud: no key“; null ohne Lücke.  WHY eine Stelle: Startseite und Leiste der Tastatur nennen denselben Grund. */
fun gapsOf(context: Context, states: List<EntryState>): String? =
    states.mapNotNull { state -> state.gap?.let { "${state.entry.name}: ${context.getString(textOf(it))}" } }.ifEmpty { null }?.joinToString(" · ")

/** Alle gescheiterten Aufrufe eines Schritts, z.B. „OVHcloud: Schlüssel abgelehnt“. */
fun reasonOf(context: Context, failed: List<Attempt>, step: ProviderStep): String =
    if (failed.isEmpty()) context.getString(R.string.reason_no_provider, context.getString(titleOf(step)))
    else failed.joinToString(" · ") { "${it.provider}: ${context.getString(textOf(it.failure))}" }
