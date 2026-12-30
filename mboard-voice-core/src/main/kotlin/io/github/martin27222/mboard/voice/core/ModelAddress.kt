// WHAT: Liest getippte Adressen von Modellen: Hugging Face („owner/repo“, mit oder ohne Adresse davor, optional „/tree/<rev>“) und Ordner einer HTTPS-Adresse.
// WHY: streng, denn die Teile werden zu Adressen zusammengesetzt; nur Buchstaben, Ziffern, „.“, „_“ und „-“ halten Pfad und Host fest.
package io.github.martin27222.mboard.voice.core

import java.net.URI
import java.net.URISyntaxException

private val HUB_PART = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,95}")
private val REVISION = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,99}")

/** Ein Modell-Repo bei Hugging Face; [revision]: Zweig oder Commit, ohne Angabe „main“. */
class HubRepo(val owner: String, val name: String, val revision: String) {
    val path: String get() = "$owner/$name"
}

/** null: keine Hugging-Face-Adresse.  [hub] wie [VoiceRules.HUB]; WHY Parameter: Tests fragen einen lokalen Server. */
fun hubRepoOf(typed: String, hub: String = VoiceRules.HUB): HubRepo? {
    val host: String = hub.removePrefix("https://")
    val rest: String = typed.trim().trimEnd('/').removePrefix("$hub/").removePrefix("$host/")
    val parts: List<String> = rest.split('/')
    val revision: String = when {
        parts.size == 2 -> DEFAULT_REVISION
        parts.size == 4 && parts[2] == "tree" -> parts[3]
        else -> return null
    }
    // WHY „..“ ausgeschlossen: als Pfadteil wiese es aus dem Repo heraus
    if (!parts.take(2).all { HUB_PART.matches(it) && ".." !in it } || !REVISION.matches(revision) || ".." in revision) return null
    return HubRepo(parts[0], parts[1], revision)
}

/** Ordner einer HTTPS-Adresse, endet auf „/“; null bei anderem Schema, Anmeldedaten, Abfrage oder Anker. */
fun folderOf(typed: String): String? {
    val uri: URI = try {
        URI(typed.trim())
    } catch (_: URISyntaxException) {
        return null
    }
    val plain: Boolean = uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null
    if (uri.scheme != "https" || uri.host.isNullOrEmpty() || !plain) return null
    return "https://${uri.rawAuthority}${uri.rawPath.orEmpty().trimEnd('/')}/"
}

private const val DEFAULT_REVISION = "main"
