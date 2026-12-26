// Hinweis auf die MBoard-Wörterbücher in den Wörterbuch-Dialogen des Originals (Anschlussstelle 13).
// WHY: MBoard liefert keine Wörterbücher mit (APK -15 MB, Vorgabe Nutzer); die Links stehen in den Sprachdateien (`dictionary_url`).
package io.github.martin27222.mboard

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.withHtmlLink
import io.github.martin27222.mboard.core.LanguageDefaults
import java.util.Locale

object MBoardDictionaries {
    /**
     * HTML-Satz mit je einem Direktlink pro Sprache mit `dictionary_url`, wird vor den Text des Originals gestellt; leer, solange die
     * Sprachdateien laden oder keine einen Link hat.  WHY Direktlink (Vorgabe Nutzer): ein Antippen lädt die Datei, kein Suchen im Ordner.
     */
    @Composable
    fun hintHtml(): String {
        val languages: List<LanguageDefaults> = MBoardLanguageTables.rememberLanguages().orEmpty().values.sortedBy { it.language }
        val links: List<String> = languages.mapNotNull { d -> d.dictionaryUrl?.let { url -> displayName(d.language).withHtmlLink(url) } }
        if (links.isEmpty()) return ""
        return stringResource(R.string.mboard_dictionaries_hint, links.joinToString(", "))
    }

    /** Name der Sprache in ihr selbst ("Deutsch", "English").  WHY in ihr selbst: so findet jeder seine Sprache, egal wie die App eingestellt ist. */
    private fun displayName(language: String): String {
        val locale: Locale = Locale.forLanguageTag(language)
        return locale.getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
    }
}
