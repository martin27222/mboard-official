// WHAT: Hinweis mit Links auf die MBoard-Wörterbücher in den Wörterbuch-Dialogen und bei „Multilingual typing“ des Originals (Anschlussstelle 13).
// WHY: MBoard liefert keine Wörterbücher mit (APK -15 MB, Vorgabe Nutzer); die Links stehen in den Sprachdateien (`dictionary_url`).
package io.github.martin27222.mboard

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.htmlToAnnotated
import helium314.keyboard.latin.utils.withHtmlLink
import helium314.keyboard.settings.ActionRow
import helium314.keyboard.settings.WithSmallTitle
import io.github.martin27222.mboard.core.LanguageDefaults
import java.util.Locale

object MBoardDictionaries {
    /**
     * HTML-Satz mit je einem Direktlink pro Sprache mit `dictionary_url`, wird vor den Text des Originals gestellt; leer, solange die
     * Sprachdateien laden oder keine einen Link hat.  WHY Direktlink (Vorgabe Nutzer): ein Antippen lädt die Datei, kein Suchen im Ordner.
     */
    @Composable
    fun hintHtml(): String {
        val links: String = linksHtml()
        if (links.isEmpty()) return ""
        return stringResource(R.string.mboard_dictionaries_hint, links)
    }

    /**
     * Ersatz für die Zeile „Multilingual typing“, solange kein weiteres Wörterbuch derselben Schrift installiert ist: Titel + Lade-Hinweis.
     * WHY: ohne mitgelieferte Wörterbücher fehlte die Zeile nach frischer Installation ganz, ohne Hinweis warum.
     */
    @Composable
    fun SecondaryLocaleHint() {
        val links: String = linksHtml()
        if (links.isEmpty()) return
        WithSmallTitle(stringResource(R.string.secondary_locale)) {
            ActionRow {
                Text(
                    stringResource(R.string.mboard_secondary_locale_hint, links).htmlToAnnotated(),
                    modifier = Modifier.weight(1f).padding(start = 10.dp),
                )
            }
        }
    }

    /** Direktlinks je Sprache mit `dictionary_url`, durch Komma getrennt; leer, solange die Sprachdateien laden oder keine einen Link hat. */
    @Composable
    private fun linksHtml(): String {
        val languages: List<LanguageDefaults> = MBoardLanguageTables.rememberLanguages().orEmpty().values.sortedBy { it.language }
        return languages.mapNotNull { d -> d.dictionaryUrl?.let { url -> displayName(d.language).withHtmlLink(url) } }.joinToString(", ")
    }

    /** Name der Sprache in ihr selbst ("Deutsch", "English").  WHY in ihr selbst: so findet jeder seine Sprache, egal wie die App eingestellt ist. */
    private fun displayName(language: String): String {
        val locale: Locale = Locale.forLanguageTag(language)
        return locale.getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
    }
}
