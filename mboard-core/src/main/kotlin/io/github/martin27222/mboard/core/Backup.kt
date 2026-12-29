// WHAT: Sicherung und Wiederherstellung: Umfang einer Sicherungsdatei, private Einstellungen, Tausch von Datei und Ordnern mit Rückweg.
// WHY: im Kern: reine Entscheidungs- und Dateilogik ohne Android; Tests brechen nach jedem Dateischritt ab (Projektregel Störfälle).
package io.github.martin27222.mboard.core

import java.io.File

/** Umfang einer Sicherung.  [FULL] = Einstellungen, Dateien, Datenbanken (Original + `mboard.db`); [SETTINGS] = nur Einstellungen ohne private Schlüssel. */
enum class BackupScope {
    FULL,
    SETTINGS;

    /** Dateien und Datenbanken gehören dazu (Export schreibt sie, Import ersetzt sie). */
    val includesData: Boolean
        get() = when (this) {
            FULL -> true
            SETTINGS -> false
        }

    companion object {
        /**
         * Umfang aus dem Inhalt einer Sicherungsdatei: nur Einstellungs-Einträge = [SETTINGS], sonst [FULL].
         * WHY aus dem Inhalt statt einer Markierung: gilt auch für Sicherungen des Originals, die nur Einstellungen enthalten;
         *     deren Import löschte sonst alle Dateien, die nicht in der Sicherung stehen.
         */
        fun of(entryNames: Collection<String>, settingsEntries: Set<String>): BackupScope =
            if (entryNames.isNotEmpty() && entryNames.all { it in settingsEntries }) SETTINGS else FULL
    }
}

/**
 * Einstellungs-Schlüssel, die nicht zum Umfang „nur Einstellungen“ gehören: persönliche Inhalte (benutzte Apps, Wörter, Emojis,
 * Zwischenablage) und Gerätestand (Versionsnummer, Prüfsumme der Gesten-Bibliothek).
 * WHY Gerätestand: gehört zu den Dateien des Geräts; importiert stieße eine ältere Versionsnummer Datei-Umbauten des Originals an (AppUpgrade).
 * WHY Sperrliste statt Freigabeliste: das Original hat über 300 Einstellungen, neue kämen sonst nie mit.
 *     Folge: jedes Upstream-Update auf neue Schlüssel mit Inhalt prüfen (README_UPSTREAM.md).
 */
object PrivatePrefs {
    private val EXACT: Set<String> = setOf(
        "recent_emojis",  // zuletzt benutzte Emojis
        "pinned_clips",   // alte Ablage angehefteter Zwischenablage-Einträge
        "version_code",   // Gerätestand
        "lib_checksum",   // Gerätestand: zur Datei der Gesten-Bibliothek
    )
    private val PREFIXES: List<String> = listOf(
        "saved_app_subtype_", // Sprache je App: verrät, welche Apps benutzt werden
        "gesture_data_",      // Gestendaten: Wort- und App-Listen
    )

    fun isPrivate(key: String): Boolean = key in EXACT || PREFIXES.any { key.startsWith(it) }

    /** Einstellungen für den Export im Umfang [scope]. */
    fun <V> exported(prefs: Map<String, V>, scope: BackupScope): Map<String, V> = when (scope) {
        BackupScope.FULL -> prefs
        BackupScope.SETTINGS -> prefs.filterKeys { !isPrivate(it) }
    }

    /** Schlüssel, die ein Import im Umfang [scope] vor dem Einlesen löscht; [SETTINGS][BackupScope.SETTINGS] behält die privaten. */
    fun clearedOnRestore(keys: Collection<String>, scope: BackupScope): List<String> = when (scope) {
        BackupScope.FULL -> keys.toList()
        BackupScope.SETTINGS -> keys.filter { !isPrivate(it) }
    }
}

/** Einzelne Dateischritte; austauschbar, damit Tests nach jedem Schritt abbrechen können. */
interface FileSteps {
    fun rename(from: File, to: File): Boolean
    fun delete(file: File): Boolean
}

object RealFileSteps : FileSteps {
    override fun rename(from: File, to: File): Boolean = from.renameTo(to)
    override fun delete(file: File): Boolean = file.deleteRecursively()
}

/**
 * Ersetzt eine Datenbank-Datei atomar durch eine vorbereitete Datei im selben Ordner.
 * Zustand nach jedem Abbruch: [target] ist die alte oder die neue Datei, nie keine (fehlt sie, holt [recover] die alte zurück).
 * Aufrufer garantiert: keine offene Verbindung auf [target] (sonst schriebe sie in die neue Datei).
 */
class DatabaseSwap(private val target: File, private val steps: FileSteps = RealFileSteps) {
    private val previous: File = File(target.path + ".old")

    /** Vorbereitete Datei für [replaceWith]; gleicher Ordner, damit das Umbenennen atomar ist. */
    val staged: File = File(target.path + ".restore")

    /** Begleitdateien von SQLite (Protokoll, gemeinsamer Speicher) zu [file]. */
    private fun sidecars(file: File): List<File> = SIDECAR_SUFFIXES.map { File(file.path + it) }

    /**
     * Räumt nach einem Abbruch auf: fehlt [target], kommt die alte Datei zurück; sonst wird ein Rest der alten gelöscht.  Vor dem ersten Öffnen aufrufen.
     * WHY [staged] bleibt: ein Import könnte gerade vorbereiten; Reste löscht der nächste Import ([discardStaged]).
     */
    fun recover() {
        if (!target.exists() && previous.exists() && !steps.rename(previous, target)) error("cannot restore ${previous.name}")
        if (previous.exists()) steps.delete(previous)
    }

    /** Löscht eine vorbereitete Datei samt Begleitdateien (Import abgebrochen). */
    fun discardStaged() {
        (listOf(staged) + sidecars(staged)).filter { it.exists() }.forEach { steps.delete(it) }
    }

    /** Ersetzt [target] durch [staged]; wirft, wenn das scheitert (dann gilt die alte Datei). */
    fun replaceWith() {
        check(staged.exists()) { "nothing staged" }
        recover() // WHY: ein Rest eines früheren Abbruchs darf den Rückweg nicht blockieren
        // WHY Begleitdateien löschen: nach dem Schließen gehören sie zur alten Datei; SQLite würde sie sonst auf die neue anwenden
        sidecars(target).filter { it.exists() }.forEach { if (!steps.delete(it)) error("cannot delete ${it.name}") }
        val hadTarget: Boolean = target.exists()
        if (hadTarget && !steps.rename(target, previous)) error("cannot move ${target.name} aside")
        if (!steps.rename(staged, target)) {
            if (hadTarget && !steps.rename(previous, target)) error("cannot restore ${previous.name}; recover() retries")
            error("cannot move ${staged.name} into place")
        }
        if (hadTarget) steps.delete(previous) // WHY Fehlschlag egal: recover() löscht den Rest beim nächsten Öffnen
        sidecars(staged).filter { it.exists() }.forEach { steps.delete(it) }
    }

    private companion object {
        val SIDECAR_SUFFIXES: List<String> = listOf("-wal", "-shm", "-journal")
    }
}

/**
 * Ordner vor einem Import beiseitelegen ([moveAside]) und danach endgültig löschen ([commit]) oder zurückholen ([rollback]).
 * WHY Ordner einmal je echtem Pfad: zeigen zwei Pfade auf denselben Ordner (gerätegeschützter Speicher als Standard),
 *     löschte der Rückweg des Originals den gerade zurückgeholten Ordner, also alle Dateien.
 */
class AsideDirs private constructor(
    private val dirs: List<File>,
    private val moved: List<Pair<File, File>>,
    private val steps: FileSteps,
) {

    /** Import erfolgreich: beiseitegelegte Ordner löschen. */
    fun commit() {
        moved.forEach { (_, aside) -> steps.delete(aside) }
    }

    /** Import gescheitert: alle (halb) wiederhergestellten Ordner löschen, beiseitegelegte zurückholen. */
    fun rollback() {
        dirs.forEach { steps.delete(it) }
        renameBack(moved, steps)
    }

    companion object {
        /** Legt jeden vorhandenen Ordner unter `<name>2` beiseite; scheitert ein Schritt, kommen die schon verschobenen zurück. */
        fun moveAside(dirs: List<File>, steps: FileSteps = RealFileSteps): AsideDirs {
            val unique: List<File> = dirs.map { it.canonicalFile }.distinctBy { it.path }
            val moved = ArrayList<Pair<File, File>>()
            unique.filter { it.exists() || File(it.path + "2").exists() }.forEach { dir ->
                val aside = File(dir.path + "2")
                // WHY zurückholen statt löschen: ein früherer Import brach ab; dann liegen die echten Dateien nur noch dort
                if (aside.exists()) {
                    steps.delete(dir)
                    if (!steps.rename(aside, dir)) {
                        renameBack(moved, steps)
                        error("cannot restore ${dir.name} from ${aside.name} (earlier restore interrupted)")
                    }
                }
                if (!steps.rename(dir, aside)) {
                    renameBack(moved, steps) // WHY nur zurück, nicht löschen: die übrigen Ordner sind noch unberührt
                    error("cannot move ${dir.name} aside")
                }
                moved.add(dir to aside)
            }
            return AsideDirs(unique, moved, steps)
        }

        private fun renameBack(moved: List<Pair<File, File>>, steps: FileSteps) {
            val failed: List<File> = moved.filter { (dir, aside) -> !steps.rename(aside, dir) }.map { it.first }
            if (failed.isNotEmpty()) error("cannot restore ${failed.joinToString { it.name }}")
        }
    }
}
