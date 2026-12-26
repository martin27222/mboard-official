// SQLite-Ablage der Bewertungsschicht: Wörter, Wortpaare, Tippfehler, Finger-Versatz, bewusste Punkte, Zähler "gemeint", Korrektur-Paare,
//     Kürzel, App-Ausnahmen, Zähler, Lern-Tagebücher.
// Exports: MBoardDatabase.  Dependencies: Persistence + Sinks (mboard-core), Android SQLite.
// WHY ein eigener Schreib-Thread: kein Datenbankzugriff auf dem UI-Thread (Projektregel "Threads"); ein Thread hält die Reihenfolge.
// WHY derselbe Thread für alle Instanzen: Sicherung und Wiederherstellung ([snapshot], [replace]) laufen so nie neben einem Lesen oder Schreiben.
// WHY noBackupFilesDir: von Android-Cloud-Backups ausgeschlossen, ohne Änderung am Manifest.
// WHY gleicher Speicherbereich wie das Original (gerätegeschützt): Tastatur funktioniert auch vor dem ersten Entsperren.
package io.github.martin27222.mboard

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import android.os.Looper
import helium314.keyboard.latin.utils.Log
import io.github.martin27222.mboard.core.AppMode
import io.github.martin27222.mboard.core.AppRuleSink
import io.github.martin27222.mboard.core.DatabaseSwap
import io.github.martin27222.mboard.core.FingerKey
import io.github.martin27222.mboard.core.FingerRow
import io.github.martin27222.mboard.core.FingerSink
import io.github.martin27222.mboard.core.FingerStats
import io.github.martin27222.mboard.core.JournalEntry
import io.github.martin27222.mboard.core.JournalSink
import io.github.martin27222.mboard.core.LanguageProfile
import io.github.martin27222.mboard.core.PersistedState
import io.github.martin27222.mboard.core.Posture
import io.github.martin27222.mboard.core.Persistence
import io.github.martin27222.mboard.core.ShortcutSink
import io.github.martin27222.mboard.core.StatSink
import io.github.martin27222.mboard.core.WordEntry
import io.github.martin27222.mboard.core.WordSink
import io.github.martin27222.mboard.core.WriteBatch
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MBoardDatabase private constructor(context: Context, file: File) :
    SQLiteOpenHelper(context, file.path, null, VERSION), Persistence {

    /** Nach [replace]: die Datei gehört einem neuen Stand; Lesen und Schreiben dieser Instanz entfallen.  Nur im Schreib-Thread. */
    private var retired: Boolean = false

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE words (word TEXT PRIMARY KEY NOT NULL, score REAL NOT NULL, last_ms INTEGER NOT NULL, lang TEXT)")
        db.execSQL("CREATE TABLE shortcuts (key TEXT PRIMARY KEY NOT NULL, target TEXT NOT NULL)")
        db.execSQL("CREATE TABLE app_rules (package TEXT PRIMARY KEY NOT NULL, mode TEXT NOT NULL)")
        db.execSQL("CREATE TABLE stats (name TEXT PRIMARY KEY NOT NULL, value INTEGER NOT NULL)")
        createJournal(db)
        createPairs(db)
        createTypos(db)
        createFingers(db)
        createConscious(db)
        createErrorModel(db)
    }

    /**
     * Version 8: Zähler "gemeint" je Buchstabe ([io.github.martin27222.mboard.core.MeantCounts], nur Buchstaben) und
     * Korrektur-Paare "getippt gemeint" ([io.github.martin27222.mboard.core.CorrectionPairs]), je mit Lern-Tagebuch.
     */
    private fun createErrorModel(db: SQLiteDatabase) {
        createScoreTables(db, "meant", "meant_journal", "letter")
        createScoreTables(db, "corrections", "correction_journal", "pair")
    }

    /** Version 7: Zähler "bewusst" je Wort (Zurücknehmen, Neu-Tippen; [io.github.martin27222.mboard.core.ScoringData.conscious]) mit Lern-Tagebuch. */
    private fun createConscious(db: SQLiteDatabase) = createScoreTables(db, "conscious", "conscious_journal", "word")

    /**
     * Version 6: Finger-Versatz ([io.github.martin27222.mboard.core.FingerOffsets]): Summen je Haltung, Taste davor, Taste.
     * Nur Buchstaben und Versätze, keine Wörter und keine Reihenfolge.
     */
    private fun createFingers(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE fingers (posture TEXT NOT NULL, prev TEXT NOT NULL, key TEXT NOT NULL, n REAL NOT NULL, " +
                "sum_x REAL NOT NULL, sum_y REAL NOT NULL, sum_xx REAL NOT NULL, sum_yy REAL NOT NULL, PRIMARY KEY (posture, prev, key))"
        )
    }

    /** Version 2: Lern-Tagebuch ([io.github.martin27222.mboard.core.Journal]). */
    private fun createJournal(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE journal (word TEXT NOT NULL, bucket_ms INTEGER NOT NULL, delta REAL NOT NULL, PRIMARY KEY (word, bucket_ms))")
    }

    /**
     * Version 3: Wortpaare ([io.github.martin27222.mboard.core.PairStore]) mit eigenem Lern-Tagebuch.
     * Spalte `pair` = "davor wort"; gleicher Aufbau wie words/journal ohne Sprache.
     */
    private fun createPairs(db: SQLiteDatabase) = createScoreTables(db, "pairs", "pair_journal", "pair")

    /**
     * Version 5: Fehler-Tabelle ([io.github.martin27222.mboard.core.TypoTable]) mit eigenem Lern-Tagebuch.
     * Spalte `typo` = Schlüssel eines Tippfehler-Schritts (nur Buchstaben, keine Wörter).
     */
    private fun createTypos(db: SQLiteDatabase) = createScoreTables(db, "typos", "typo_journal", "typo")

    /** Tabelle Schlüssel -> Score samt Lern-Tagebuch.  Namen sind feste Werte aus dieser Datei, keine Eingaben. */
    private fun createScoreTables(db: SQLiteDatabase, table: String, journalTable: String, keyColumn: String) {
        db.execSQL("CREATE TABLE $table ($keyColumn TEXT PRIMARY KEY NOT NULL, score REAL NOT NULL, last_ms INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE $journalTable ($keyColumn TEXT NOT NULL, bucket_ms INTEGER NOT NULL, delta REAL NOT NULL, PRIMARY KEY ($keyColumn, bucket_ms))")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Schema-Änderungen stufenweise: jede Version baut auf der vorigen auf.
        if (oldVersion < 1 || newVersion > VERSION) throw SQLiteException("no upgrade path from $oldVersion to $newVersion")
        if (oldVersion < 2) createJournal(db)
        if (oldVersion < 3) createPairs(db)
        // Version 4: Spalte lang trägt das Sprachprofil ("de:0.8,en:0.2", LanguageProfile); der alte Inhalt war die Tastatursprache -> verwerfen
        if (oldVersion < 4) db.execSQL("UPDATE words SET lang = NULL")
        if (oldVersion < 5) createTypos(db)
        if (oldVersion < 6) createFingers(db)
        if (oldVersion < 7) createConscious(db)
        if (oldVersion < 8) createErrorModel(db)
    }

    /** Lädt den gesamten Zustand im Schreib-Thread; [onResult] bekommt null, wenn das Lesen scheitert, und gar nichts, wenn die Instanz ersetzt ist ([replace]). */
    fun load(onResult: (PersistedState?) -> Unit) {
        io.execute {
            // WHY ohne Rückmeldung: der Stand ist ersetzt; [MBoardBridge.replaceDatabase] lädt selbst neu, ein null hier gäbe das Laden doppelt frei
            if (retired) return@execute
            val state: PersistedState? = try {
                readState(readableDatabase)
            } catch (e: RuntimeException) {
                // WHY RuntimeException statt nur SQLiteException: ein unbehandelter Fehler in diesem Thread würde die Tastatur beenden.
                Log.e(TAG, "loading failed", e)
                null
            }
            onResult(state)
        }
    }

    private fun readState(db: SQLiteDatabase): PersistedState {
        val words = ArrayList<WordEntry>()
        db.rawQuery("SELECT word, score, last_ms, lang FROM words", null).use { c ->
            while (c.moveToNext()) {
                words.add(WordEntry(c.getString(0), c.getDouble(1), c.getLong(2), LanguageProfile.decode(if (c.isNull(3)) null else c.getString(3))))
            }
        }
        val shortcuts = HashMap<String, String>()
        db.rawQuery("SELECT key, target FROM shortcuts", null).use { c ->
            while (c.moveToNext()) shortcuts[c.getString(0)] = c.getString(1)
        }
        val appRules = HashMap<String, AppMode>()
        db.rawQuery("SELECT package, mode FROM app_rules", null).use { c ->
            while (c.moveToNext()) {
                val modeName: String = c.getString(1)
                val mode: AppMode? = AppMode.entries.firstOrNull { it.name == modeName }
                // unbekannter Modus (z.B. aus neuerer Version) wird übersprungen statt geraten
                if (mode == null) Log.w(TAG, "unknown app mode $modeName") else appRules[c.getString(0)] = mode
            }
        }
        val stats = HashMap<String, Long>()
        db.rawQuery("SELECT name, value FROM stats", null).use { c ->
            while (c.moveToNext()) stats[c.getString(0)] = c.getLong(1)
        }
        return PersistedState(
            words, shortcuts, appRules, stats, readJournal(db, "journal", "word"),
            readScores(db, "pairs", "pair"), readJournal(db, "pair_journal", "pair"),
            readScores(db, "typos", "typo"), readJournal(db, "typo_journal", "typo"),
            readFingers(db),
            readScores(db, "conscious", "word"), readJournal(db, "conscious_journal", "word"),
            readScores(db, "meant", "letter"), readJournal(db, "meant_journal", "letter"),
            readScores(db, "corrections", "pair"), readJournal(db, "correction_journal", "pair"),
        )
    }

    private fun readFingers(db: SQLiteDatabase): List<FingerRow> {
        val rows = ArrayList<FingerRow>()
        db.rawQuery("SELECT posture, prev, key, n, sum_x, sum_y, sum_xx, sum_yy FROM fingers", null).use { c ->
            while (c.moveToNext()) {
                val postureName: String = c.getString(0)
                val posture: Posture? = Posture.entries.firstOrNull { it.name == postureName }
                val prev: String = c.getString(1)
                val key: String = c.getString(2)
                // unbekannte Haltung oder kaputter Schlüssel (z.B. aus neuerer Version) wird übersprungen statt geraten
                if (posture == null || prev.length != 1 || key.length != 1) {
                    Log.w(TAG, "skipping finger row")
                    continue
                }
                val stats = FingerStats(c.getDouble(3), c.getDouble(4), c.getDouble(5), c.getDouble(6), c.getDouble(7))
                rows.add(FingerRow(FingerKey(posture, prev[0], key[0]), stats))
            }
        }
        return rows
    }

    private fun readScores(db: SQLiteDatabase, table: String, keyColumn: String): List<WordEntry> {
        val entries = ArrayList<WordEntry>()
        db.rawQuery("SELECT $keyColumn, score, last_ms FROM $table", null).use { c ->
            while (c.moveToNext()) entries.add(WordEntry(c.getString(0), c.getDouble(1), c.getLong(2), emptyMap()))
        }
        return entries
    }

    private fun readJournal(db: SQLiteDatabase, table: String, keyColumn: String): List<JournalEntry> {
        val journal = ArrayList<JournalEntry>()
        db.rawQuery("SELECT $keyColumn, bucket_ms, delta FROM $table", null).use { c ->
            while (c.moveToNext()) journal.add(JournalEntry(c.getString(0), c.getLong(1), c.getDouble(2)))
        }
        return journal
    }

    /** Ein Schreibvorgang. */
    private class Statement(val sql: String, val args: Array<out Any?>)

    /** WHY ein Auftrag je Block: Sicherung und Wiederherstellung laufen im selben Thread, also nie mitten in einem Lernschritt. */
    private val writes: WriteBatch<Statement> = WriteBatch { statements -> io.execute { run(statements) } }

    /** Führt [sql] asynchron aus, innerhalb von [batch] zusammen mit dem Rest des Blocks. */
    private fun write(sql: String, vararg args: Any?) = writes.write(Statement(sql, args))

    override fun <T> batch(block: () -> T): T = writes.batch(block)

    /**
     * Schreibt [statements] in einer Transaktion.  Fehler werden geloggt (ohne Wortinhalt); der Speicherstand bleibt maßgeblich.
     * WHY Fehler je Vorgang abfangen: ein fehlerhafter Vorgang soll die übrigen nicht verwerfen (wie vor dem Zusammenfassen).
     */
    private fun run(statements: List<Statement>) {
        if (retired) return // WHY: Schreiben eines alten Stands nach einer Wiederherstellung käme in die neue Datei
        try {
            val db: SQLiteDatabase = writableDatabase
            db.beginTransaction()
            try {
                statements.forEach { execute(db, it) }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (e: RuntimeException) {
            Log.e(TAG, "write batch failed (${statements.size})", e)
        }
    }

    private fun execute(db: SQLiteDatabase, statement: Statement) {
        try {
            db.execSQL(statement.sql, statement.args)
        } catch (e: RuntimeException) {
            Log.e(TAG, "write failed: ${statement.sql.substringBefore('(')}", e)
        }
    }

    override val words: WordSink = object : WordSink {
        override fun upsert(entry: WordEntry) =
            write("INSERT OR REPLACE INTO words (word, score, last_ms, lang) VALUES (?, ?, ?, ?)", entry.word, entry.score, entry.lastMs, LanguageProfile.encode(entry.profile))
        override fun delete(word: String) = write("DELETE FROM words WHERE word = ?", word)
        override fun deleteAll() = write("DELETE FROM words")
    }

    override val shortcuts: ShortcutSink = object : ShortcutSink {
        override fun upsert(key: String, target: String) =
            write("INSERT OR REPLACE INTO shortcuts (key, target) VALUES (?, ?)", key, target)
        override fun delete(key: String) = write("DELETE FROM shortcuts WHERE key = ?", key)
    }

    override val appRules: AppRuleSink = object : AppRuleSink {
        override fun upsert(packageName: String, mode: AppMode) =
            write("INSERT OR REPLACE INTO app_rules (package, mode) VALUES (?, ?)", packageName, mode.name)
        override fun delete(packageName: String) = write("DELETE FROM app_rules WHERE package = ?", packageName)
    }

    override val stats: StatSink = object : StatSink {
        override fun save(name: String, value: Long) =
            write("INSERT OR REPLACE INTO stats (name, value) VALUES (?, ?)", name, value)
    }

    override val journal: JournalSink = journalSink("journal", "word")

    override val pairs: WordSink = scoreSink("pairs", "pair")

    override val pairJournal: JournalSink = journalSink("pair_journal", "pair")

    override val typos: WordSink = scoreSink("typos", "typo")

    override val typoJournal: JournalSink = journalSink("typo_journal", "typo")

    override val conscious: WordSink = scoreSink("conscious", "word")

    override val consciousJournal: JournalSink = journalSink("conscious_journal", "word")

    override val meant: WordSink = scoreSink("meant", "letter")

    override val meantJournal: JournalSink = journalSink("meant_journal", "letter")

    override val corrections: WordSink = scoreSink("corrections", "pair")

    override val correctionJournal: JournalSink = journalSink("correction_journal", "pair")

    override val fingers: FingerSink = object : FingerSink {
        override fun upsert(row: FingerRow) = write(
            "INSERT OR REPLACE INTO fingers (posture, prev, key, n, sum_x, sum_y, sum_xx, sum_yy) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            row.key.posture.name, row.key.prev.toString(), row.key.key.toString(),
            row.stats.n, row.stats.sumX, row.stats.sumY, row.stats.sumXX, row.stats.sumYY,
        )
        override fun delete(key: FingerKey) = write(
            "DELETE FROM fingers WHERE posture = ? AND prev = ? AND key = ?", key.posture.name, key.prev.toString(), key.key.toString(),
        )
        override fun deleteAll() = write("DELETE FROM fingers")
    }

    /** Einträge ohne Sprachprofil.  [table]/[keyColumn] sind feste Namen aus dieser Datei, keine Eingaben. */
    private fun scoreSink(table: String, keyColumn: String): WordSink = object : WordSink {
        override fun upsert(entry: WordEntry) =
            write("INSERT OR REPLACE INTO $table ($keyColumn, score, last_ms) VALUES (?, ?, ?)", entry.word, entry.score, entry.lastMs)
        override fun delete(word: String) = write("DELETE FROM $table WHERE $keyColumn = ?", word)
        override fun deleteAll() = write("DELETE FROM $table")
    }

    /** [table]/[keyColumn] sind feste Namen aus dieser Datei, keine Eingaben. */
    private fun journalSink(table: String, keyColumn: String): JournalSink = object : JournalSink {
        override fun upsert(entry: JournalEntry) =
            write("INSERT OR REPLACE INTO $table ($keyColumn, bucket_ms, delta) VALUES (?, ?, ?)", entry.word, entry.bucketMs, entry.delta)
        override fun deleteWord(word: String) = write("DELETE FROM $table WHERE $keyColumn = ?", word)
        override fun deleteFrom(bucketMs: Long) = write("DELETE FROM $table WHERE bucket_ms >= ?", bucketMs)
        override fun deleteBefore(bucketMs: Long) = write("DELETE FROM $table WHERE bucket_ms < ?", bucketMs)
        override fun deleteAll() = write("DELETE FROM $table")
    }

    companion object {
        private const val TAG: String = "MBoardDatabase"
        private const val NAME: String = "mboard.db"
        private const val VERSION: Int = 8

        /** Eintrag in der Sicherungsdatei. */
        const val BACKUP_ENTRY: String = NAME

        private val io: ExecutorService = Executors.newSingleThreadExecutor()

        /** Instanzen mit (möglicherweise) offener Verbindung.  Nur im Schreib-Thread. */
        private val live = ArrayList<MBoardDatabase>()

        /** WHY Anwendungs-Kontext: Sicherung (Einstellungen) und Tastatur müssen dieselbe Datei meinen. */
        private fun file(context: Context): File = File(context.applicationContext.noBackupFilesDir, NAME)

        /** Tausch-Logik für die Datei; vorbereitete Datei für [replace] = [DatabaseSwap.staged]. */
        fun swap(context: Context): DatabaseSwap = DatabaseSwap(file(context))

        /** Neue Instanz; räumt vorher Reste eines abgebrochenen Tauschs auf ([DatabaseSwap.recover]). */
        fun create(context: Context): MBoardDatabase {
            val database = MBoardDatabase(context.applicationContext, file(context))
            val swap: DatabaseSwap = swap(context)
            io.execute {
                try {
                    swap.recover()
                } catch (e: RuntimeException) {
                    Log.e(TAG, "recover failed", e) // WHY weiter: Öffnen legt sonst eine leere Datei an; das Laden meldet den Fehler nicht
                }
                live.add(database)
            }
            return database
        }

        /**
         * Kopiert die Datenbank vollständig nach [target]; false, wenn es noch keine gibt.  Blockiert; nicht im UI-Thread aufrufen.
         * WHY schließen: SQLite schreibt dabei das Protokoll (-wal) in die Datei zurück, die Kopie ist dann vollständig.
         *     Das nächste Lesen oder Schreiben öffnet sie wieder.
         * WHY danach einmal öffnen und schließen: ohne offene Instanz (Prozess neu, Tastatur nicht geladen) liegt sonst ein Protokoll
         *     vom letzten Lauf daneben; Öffnen spielt es ein, Schließen schreibt es zurück.
         */
        fun snapshot(context: Context, target: File): Boolean = onIoThread {
            live.forEach { it.close() }
            val source: File = file(context)
            if (source.exists()) {
                SQLiteDatabase.openDatabase(source.path, null, SQLiteDatabase.OPEN_READWRITE).close()
                val leftover: List<File> = listOf("-wal", "-journal").map { File(source.path + it) }.filter { it.exists() && it.length() > 0 }
                if (leftover.isNotEmpty()) throw SQLiteException("database not closed cleanly: ${leftover.joinToString { it.name }}")
                source.copyTo(target, overwrite = true)
            }
            source.exists()
        }

        /**
         * Prüft eine Datei aus einer Sicherung: SQLite-Datei, unversehrt, Schema-Version, die diese App kennt, und ganz lesbar wie beim Laden.  Wirft sonst.
         * WHY Version prüfen: eine neuere Version ließe sich nicht öffnen (kein Rückweg), MBoard lüde danach nie mehr.
         * WHY echter Lesepfad (Upgrade + [readState]): fehlt eine Tabelle, schlüge sonst erst das Laden nach dem Tausch fehl.
         *     Läuft im Aufrufer-Thread: die Datei gehört noch keiner Instanz in [live].
         */
        fun validate(context: Context, staged: File) {
            SQLiteDatabase.openDatabase(staged.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                val version: Int = db.version
                if (version < 1 || version > VERSION) throw SQLiteException("unsupported MBoard database version $version")
                val check: String = db.rawQuery("PRAGMA quick_check", null).use { c -> if (c.moveToFirst()) c.getString(0) else "" }
                if (check != "ok") throw SQLiteException("damaged MBoard database: $check")
            }
            val probe = MBoardDatabase(context.applicationContext, staged)
            try {
                probe.readState(probe.writableDatabase)
            } finally {
                probe.close()
            }
        }

        /**
         * Ersetzt die Datenbank durch [DatabaseSwap.staged] (vorher [validate]).  Alle bisherigen Instanzen schreiben danach nichts mehr;
         * der Aufrufer lädt mit [create] neu.  Blockiert; nicht im UI-Thread aufrufen.  Wirft, wenn der Tausch scheitert (dann gilt die alte Datei).
         */
        fun replace(context: Context) = onIoThread {
            live.forEach {
                it.retired = true
                it.close()
            }
            live.clear()
            swap(context).replaceWith()
        }

        private fun <T> onIoThread(block: () -> T): T {
            check(Looper.myLooper() != Looper.getMainLooper()) { "database file access on the UI thread" }
            return try {
                io.submit(Callable { block() }).get()
            } catch (e: ExecutionException) {
                throw e.cause ?: e
            }
        }
    }
}
