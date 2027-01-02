// WHAT: Wer einen Schritt rechnet: ein Anbieter im Netz oder ein Modell auf dem Gerät; dazu die Engines einer Liste nach Rang.
// WHY: VoiceJob sieht nur Engine; ob im Netz oder lokal gerechnet wird, zählt dort nur für den Schalter „Cloud nach lokalem Fehler“.
package io.github.martin27222.mboard.voice.core

/** Beide Aufrufe werfen [SpeechException], bei Abbruch [InterruptedException]. */
interface Engine {
    /** Steht in Meldungen. */
    val name: String
    val isLocal: Boolean

    /** Gesprochener Text aus [audio] (M4A). */
    fun transcribe(audio: ByteArray): String

    /** Antwort auf [system] (Prompt) und [user] (Rohtext); leer ist ein Fehler. */
    fun complete(system: String, user: String): String
}

/** Die lokale Hälfte; die App kennt Katalog, Dateien und native Bibliothek. */
interface LocalEngines {
    /** Ob das Modell von [entry] für [step] vollständig auf dem Gerät liegt. */
    fun isReady(entry: ProviderEntry.Local, step: ProviderStep): Boolean

    /** Lädt erst beim Aufruf; ein fehlendes oder falsches Modell wirft dann [Failure.MODEL]. */
    fun of(entry: ProviderEntry.Local, step: ProviderStep): Engine
}

class RemoteEngine(private val provider: Provider, private val client: SpeechClient) : Engine {
    override val name: String get() = provider.name
    override val isLocal: Boolean get() = false

    override fun transcribe(audio: ByteArray): String = client.transcribe(provider, audio, VoiceRules.transcribeLimits)

    override fun complete(system: String, user: String): String = client.complete(provider, system, user, VoiceRules.formLimits)
}

/** Engines von [step] aus [lists] nach Rang; Anbieter ohne Schlüssel fehlen.  WHY [lists] als Wert: ein Auftrag liest die Datei einmal. */
fun VoiceStore.engines(lists: ProviderLists, step: ProviderStep, client: SpeechClient, local: LocalEngines): List<Engine> =
    lists.of(step).mapNotNull { entry ->
        when (entry) {
            is ProviderEntry.Remote -> remoteOf(entry)?.let { RemoteEngine(it, client) }
            is ProviderEntry.Local -> local.of(entry, step)
        }
    }

/**
 * INVARIANT: nach einem lokalen Fehler kommt ein Anbieter im Netz nur dran, wenn der Nutzer es erlaubt (README_MBOARD_SPRECHEN.md).
 * WHY eine Stelle: Auftrag und Anzeige „Bereit“ folgen derselben Regel.
 */
internal fun isCloudBlocked(lists: ProviderLists, localFailed: Boolean, isLocal: Boolean): Boolean =
    localFailed && !isLocal && !lists.cloudAfterLocal

/** Warum ein Eintrag nicht drankommt. */
enum class EntryGap { KEY, MODEL, CLOUD_OFF }

/** [gap] null = der Eintrag kann rechnen und käme dran. */
data class EntryState(val entry: ProviderEntry, val gap: EntryGap?)

/** Alle Einträge von [step] nach Rang mit dem, was ihnen fehlt.  WHY eine Stelle: „bereit“ und der Grund an die Tastatur folgen derselben Regel. */
fun VoiceStore.statesOf(step: ProviderStep, local: LocalEngines): List<EntryState> {
    val lists: ProviderLists = providers()
    var localFailed = false
    return lists.of(step).map { entry ->
        val gap: EntryGap? = when (entry) {
            is ProviderEntry.Remote -> when {
                remoteOf(entry) == null -> EntryGap.KEY
                isCloudBlocked(lists, localFailed, isLocal = false) -> EntryGap.CLOUD_OFF
                else -> null
            }
            is ProviderEntry.Local -> if (local.isReady(entry, step)) null else EntryGap.MODEL
        }
        localFailed = localFailed || (entry is ProviderEntry.Local && gap != null)
        EntryState(entry, gap)
    }
}

/** Erster Eintrag von [step], der rechnen kann und drankäme: Anbieter mit Schlüssel oder geladenes Modell; null = nicht eingerichtet. */
fun VoiceStore.firstUsable(step: ProviderStep, local: LocalEngines): ProviderEntry? = statesOf(step, local).firstOrNull { it.gap == null }?.entry

/** Prompts für die Knöpfe „Style:“ der Tastatur: leer, solange kein Eintrag unter „Text formen“ rechnen kann.  WHY: ein Knopf ohne Anbieter fürs Formen scheitert immer (Nutzer 2026-12-31). */
fun VoiceStore.offeredPrompts(local: LocalEngines): List<Prompt> = if (firstUsable(ProviderStep.FORM, local) != null) prompts() else emptyList()
