// WHAT: Lädt die Tabellen je Sprache aus den Assets: `assets/mboard/compounds_<sprache>.tsv` (Komposita), `common_words_<sprache>.tsv` (häufige
// Wörter) und `endings_<sprache>.tsv` (Beugungs-Endungen), aus den Wörterbüchern des Branches dict-de gebaut; `word_pairs_<sprache>.tsv`
// (Wortpaare, README_WORTPAARE.md); `letters_<sprache>.tsv` (Buchstaben-Dreiergruppen des Wörterbuchs, tools/nachbau/letters_table.py);
// `language_<sprache>.tsv` (Startwerte der Sprache, README_MBOARD_CORE.md "Neue Sprache").
// WHY: Asset statt Datei neben dem Wörterbuch: DE 2,7 MB (im APK gepackt ≈ 0,6 MB); die Tabelle beschreibt die Sprache, nicht ein Wörterbuch.
package io.github.martin27222.mboard

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import helium314.keyboard.latin.utils.Log
import io.github.martin27222.mboard.core.CommonWords
import io.github.martin27222.mboard.core.CompoundTable
import io.github.martin27222.mboard.core.EndingTable
import io.github.martin27222.mboard.core.LanguageDefaults
import io.github.martin27222.mboard.core.LanguageFileNames
import io.github.martin27222.mboard.core.LetterTable
import io.github.martin27222.mboard.core.WordPairTable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object MBoardLanguageTables {
    private const val TAG: String = "MBoardTables"
    private const val DIR: String = "mboard"

    fun compounds(context: Context): Map<String, CompoundTable> = load(context, "compounds", CompoundTable::parse) { it.language }

    fun commonWords(context: Context): Map<String, CommonWords> = load(context, "common_words", CommonWords::parse) { it.language }

    fun endings(context: Context): Map<String, EndingTable> = load(context, "endings", EndingTable::parse) { it.language }

    fun wordPairs(context: Context): Map<String, WordPairTable> = load(context, "word_pairs", WordPairTable::parse) { it.language }

    fun letters(context: Context): Map<String, LetterTable> = load(context, "letters", LetterTable::parse) { it.language }

    @Volatile private var languages: Map<String, LanguageDefaults>? = null

    /**
     * Startwerte je Sprache aus `language_<sprache>.tsv` ([LanguageDefaults]); beim ersten Aufruf nicht im Hauptthread.
     * WHY gemerkt, anders als die Tabellen oben: Einstellungen und Wörterbuch-Dialog brauchen sie auch ohne geladenen Kern; die Dateien
     *     ändern sich erst mit einem neuen APK.  WHY ohne Sperre: gleichzeitige erste Aufrufe laden höchstens doppelt, mit gleichem Ergebnis.
     */
    fun languages(context: Context): Map<String, LanguageDefaults> =
        languages ?: load(context, "language", LanguageDefaults::parse) { it.language }.also { languages = it }

    /** [languages] für Compose; null, solange sie im Hintergrund laden (WHY: kein Dateizugriff im Hauptthread). */
    @Composable
    fun rememberLanguages(): Map<String, LanguageDefaults>? {
        val context: Context = LocalContext.current.applicationContext
        val loaded: Map<String, LanguageDefaults>? by produceState<Map<String, LanguageDefaults>?>(null) {
            value = withContext(Dispatchers.IO) { languages(context) }
        }
        return loaded
    }

    /**
     * Alle Tabellen `<kind>_<sprache>.tsv` je Sprache aus dem Dateinamen ([LanguageFileNames]); [language] = Sprache im Kopf, muss passen.
     * Nicht im Hauptthread aufrufen (liest bis ~3 MB).  Defekt, nicht lesbar oder keine gefunden: leer.
     * WHY leer statt Absturz: eine defekte Tabelle soll die Tastatur nicht beenden; dann fehlen nur ihre Kandidaten, der Fehler steht im Log
     *     (wie beim Laden der Datenbank).  WHY alle oder keine: eine fehlerhafte Datei ist ein Baufehler, kein Zustand für einzelne Sprachen.
     * WHY .tsv statt .tsv.gz: der APK-Bau entpackt Assets mit Endung .gz und legt sie ohne Endung ab (Release .143: `compounds_de.tsv`);
     *     die Suche nach .gz fand nichts, Komposita fehlten auf dem Gerät still ("Liegekonzert" → "Liege Konzert").  Das APK packt die Datei
     *     ohnehin; ungepackt im Repo ist der Name im Code und im APK derselbe.
     */
    private fun <T> load(context: Context, kind: String, parse: (Sequence<String>) -> T, language: (T) -> String): Map<String, T> = try {
        val all: List<String> = context.assets.list(DIR).orEmpty().toList()
        val files: Map<String, String> = all.mapNotNull { file -> LanguageFileNames.languageOf(kind, file)?.let { it to file } }.toMap()
        // WHY Fehler statt still leer: das APK liefert immer Tabellen mit; keine gefunden = Baufehler (so blieb der .gz-Fehler unbemerkt)
        if (files.isEmpty()) Log.e(TAG, "no $kind tables in assets/$DIR: ${all.joinToString()}")
        files.mapValues { (fileLanguage, file) ->
            context.assets.open("$DIR/$file").bufferedReader(Charsets.UTF_8).useLines { parse(it) }.also { table ->
                LanguageFileNames.requireSame(file, fileLanguage, language(table))
                Log.i(TAG, "loaded $file")
            }
        }
    } catch (e: Exception) {
        // WHY breiter Fang: IOException beim Lesen, IllegalArgumentException/IllegalStateException aus dem Einlesen
        Log.e(TAG, "loading $kind tables failed", e)
        emptyMap()
    }
}
