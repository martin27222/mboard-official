// WHAT: Sicherung: eigene Datenbank in Export und Import, Umfang „nur Einstellungen“ (Anschlussstelle 20 in BackupRestorePreference).
// WHY: eigene Datei: das Original ruft nur diese Funktionen; entschieden wird in mboard-core (Backup.kt), hier nur ausgeführt.
package io.github.martin27222.mboard

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import androidx.core.content.edit
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.FileUtils
import helium314.keyboard.latin.utils.IntentUtils
import io.github.martin27222.mboard.core.AsideDirs
import io.github.martin27222.mboard.core.BackupScope
import io.github.martin27222.mboard.core.PrivatePrefs
import java.io.File
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object MBoardBackup {

    /** Dateiauswahl zum Speichern einer Sicherung im Umfang [scope]; Name mit Datum. */
    fun backupIntent(context: Context, scope: BackupScope): Intent {
        val date: String = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Calendar.getInstance().time)
        val kind: String = when (scope) {
            BackupScope.FULL -> "backup"
            BackupScope.SETTINGS -> "settings"
        }
        return IntentUtils.getResolvableTypeIntent(context, "application/zip")
            .setAction(Intent.ACTION_CREATE_DOCUMENT)
            .putExtra(Intent.EXTRA_TITLE, context.getString(R.string.english_ime_name).replace(" ", "_") + "_${kind}_$date.zip")
    }

    /** Einstellungen für den Export im Umfang [scope] ([PrivatePrefs.exported]). */
    fun exportedPrefs(all: Map<String?, Any?>, scope: BackupScope): Map<String?, Any?> {
        val named: Map<String, Any?> = all.entries.mapNotNull { (key, value) -> key?.let { it to value } }.toMap()
        return HashMap<String?, Any?>(PrivatePrefs.exported(named, scope))
    }

    /**
     * Schreibt `mboard.db` in die Sicherung, falls es sie gibt.  Blockiert; nicht im UI-Thread aufrufen.
     * WHY erst in eine lokale Datei: ein langsames Ziel (Cloud) hielte sonst den Schreib-Thread der Tastatur auf.
     */
    fun writeDatabase(context: Context, zip: ZipOutputStream) {
        val copy = File(context.cacheDir, "mboard_backup.db")
        try {
            if (!MBoardDatabase.snapshot(context, copy)) return
            zip.putNextEntry(ZipEntry(MBoardDatabase.BACKUP_ENTRY))
            copy.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        } finally {
            copy.delete() // WHY: enthält private Daten
        }
    }

    /** Umfang der Sicherung [uri] aus ihren Eintragsnamen ([BackupScope.of]); liest die Datei einmal ganz. */
    fun scopeOf(context: Context, uri: Uri, settingsEntries: Set<String>): BackupScope {
        val input: InputStream = context.contentResolver.openInputStream(uri) ?: error("cannot open backup")
        val names: List<String> = ZipInputStream(input).use { zip -> generateSequence { zip.nextEntry }.map { it.name }.toList() }
        return BackupScope.of(names, settingsEntries)
    }

    /** Legt die Ordner des Originals nur bei vollem Umfang beiseite; null = nichts verschoben (nur Einstellungen). */
    fun moveFilesAside(dirs: List<File>, scope: BackupScope): AsideDirs? =
        if (scope.includesData) AsideDirs.moveAside(dirs) else null

    /** Löscht vor dem Einlesen die Einstellungen, die der Import im Umfang [scope] ersetzt ([PrivatePrefs.clearedOnRestore]). */
    fun clearForRestore(prefs: SharedPreferences, scope: BackupScope) {
        val keys: List<String> = PrivatePrefs.clearedOnRestore(prefs.all.keys.filterNotNull(), scope)
        prefs.edit { keys.forEach { remove(it) } }
    }

    /** Legt `mboard.db` aus der Sicherung bereit und prüft sie ([MBoardDatabase.validate]); wirft, wenn sie unbrauchbar ist. */
    fun stageDatabase(context: Context, zip: ZipInputStream) {
        val swap = MBoardDatabase.swap(context)
        swap.discardStaged() // WHY: Rest eines abgebrochenen Imports
        FileUtils.copyStreamToNewFile(zip, swap.staged)
        MBoardDatabase.validate(context, swap.staged)
    }

    /** Ersetzt die Datenbank durch die bereitgelegte und lädt den Kern neu ([MBoardBridge.replaceDatabase]). */
    fun commitDatabase(context: Context) = MBoardBridge.replaceDatabase(context)

    /** Import gescheitert: bereitgelegte Datenbank löschen (enthält private Daten). */
    fun discardStaged(context: Context) = MBoardDatabase.swap(context).discardStaged()
}
