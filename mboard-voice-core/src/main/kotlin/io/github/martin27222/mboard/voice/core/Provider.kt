// WHAT: Ein Anbieter mit OpenAI-Schnittstelle (Name, Adresse, Modell, Schlüssel), erlaubte Werte, Bindung an Host und Port, feste Fehlerarten.
// WHY: feste Fehlerarten: Antworten und Fehlertexte eines Anbieters können Gesprochenes enthalten, sie verlassen den Aufruf nie.
package io.github.martin27222.mboard.voice.core

import java.net.URI
import java.net.URISyntaxException

/** Warum ein Aufruf scheiterte.  Nur das und der Name des Anbieters wird gezeigt. */
enum class Failure {
    /** Keine Verbindung, Zertifikat abgelehnt, Antwort abgebrochen. */
    NETWORK,
    TIMEOUT,

    /** 401 oder 403. */
    KEY,

    /** 402 oder 429: kein Guthaben oder zu viele Aufrufe. */
    BUSY,

    /** Andere 3xx oder 4xx: Modell, Format oder Größe passt nicht.  Einer Weiterleitung wird nie gefolgt. */
    REFUSED,

    /** 5xx. */
    SERVER,

    /** Antwort unlesbar, leer oder größer als erlaubt. */
    ANSWER,

    /** Antwort am Längenlimit abgeschnitten.  WHY eigene Art: das Ende des Textes fehlt, er sähe aber vollständig aus. */
    CUT,

    /** Lokales Modell fehlt, ist unvollständig oder lässt sich nicht laden. */
    MODEL,

    /** Nicht gefragt: ein lokales Modell davor scheiterte, und „Wenn lokal scheitert: Cloud nutzen“ ist aus. */
    SKIPPED,
}

class SpeechException(val failure: Failure) : Exception(failure.name)

/** Grenzen eines Aufrufs: gesamte Dauer vom Verbinden bis zum letzten Byte, Größe der entpackten Antwort. */
data class CallLimits(val timeoutMs: Long, val maxAnswerBytes: Int)

/** Ein nutzbarer Anbieter.  [key] lebt nur im Speicher.  WHY keine data class: deren toString gäbe den Schlüssel aus. */
class Provider(val name: String, val base: URI, val model: String, val key: String) {
    override fun toString(): String = "Provider($name)"
}

private const val HTTPS_PORT = 443
private val PORTS: IntRange = 1..65535
private val CONTROL = Regex("\\p{Cntrl}")

// WHY druckbares ASCII ohne Leerzeichen: der Schlüssel steht in der Kopfzeile `Authorization`, ein Zeilenumbruch darin fügte weitere Kopfzeilen ein.
private val KEY_FORM = Regex("[\\x21-\\x7E]{1,4096}")

/**
 * Die getippte Adresse, falls ein Anbieter dort gerufen werden darf: HTTPS, ein Host, kein Benutzername, keine Abfrage.
 * WHY kein Benutzername: „https://bekannt.de@fremd.de“ zeigt einen anderen Host, als es ruft.
 */
fun baseOf(typed: String): URI? {
    val uri: URI = try {
        URI(typed.trim())
    } catch (_: URISyntaxException) {
        return null
    }
    val clean: Boolean = uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null
    val reachable: Boolean = !uri.host.isNullOrEmpty() && (uri.port == -1 || uri.port in PORTS)
    return uri.takeIf { it.scheme.equals("https", ignoreCase = true) && clean && reachable }
}

/** Host und Port einer Adresse: daran ist ein Schlüssel gebunden; null für eine nicht erlaubte Adresse. */
fun hostOf(address: String): String? =
    baseOf(address)?.let { "${it.host.lowercase()}:${if (it.port == -1) HTTPS_PORT else it.port}" }

/** Ob [text] eine kurze Zeile ist.  WHY auch für Namen: sie stehen in Meldungen. */
fun isShortLine(text: String, max: Int): Boolean = text.isNotBlank() && text.length <= max && !text.contains(CONTROL)

fun isKeyForm(key: String): Boolean = KEY_FORM.matches(key)

/** Welcher getippte Wert nicht geht. */
enum class EntryFault {
    NAME,
    ADDRESS,
    MODEL,
    KEY,

    /** Der gespeicherte Schlüssel gilt für einen anderen Host. */
    KEY_HOST,
}

/** Erster Fehler eines getippten Anbieters, null = brauchbar.  [key] null: nicht getippt; [keyed]: der bisherige Eintrag, falls er einen Schlüssel hat. */
fun entryFault(entry: ProviderEntry.Remote, key: String?, keyed: ProviderEntry.Remote?): EntryFault? = when {
    !isShortLine(entry.name, VoiceRules.MAX_NAME) -> EntryFault.NAME
    baseOf(entry.address) == null -> EntryFault.ADDRESS
    !isShortLine(entry.model, VoiceRules.MAX_NAME) -> EntryFault.MODEL
    key != null && !isKeyForm(key) -> EntryFault.KEY
    key == null && keyed != null && hostOf(keyed.address) != hostOf(entry.address) -> EntryFault.KEY_HOST
    else -> null
}
