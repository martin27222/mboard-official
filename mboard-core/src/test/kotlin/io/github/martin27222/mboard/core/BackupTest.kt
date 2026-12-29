// WHAT: Tests für Backup.kt: Umfang, private Einstellungen, Datei-Tausch und Ordner-Rückweg, je mit Abbruch nach jedem Dateischritt.
package io.github.martin27222.mboard.core

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackupTest {
    @get:Rule val tmp = TemporaryFolder()

    private val settingsEntries = setOf("preferences.json", "protected_preferences.json")

    /** Schritte, die ab Schritt [failAt] scheitern: [crash] = Ausnahme (Prozess stirbt), sonst Rückgabe false. */
    private class FailingSteps(private val failAt: Int, private val crash: Boolean) : FileSteps {
        var count = 0
        private fun fails(): Boolean {
            val failing = count++ == failAt
            if (failing && crash) throw Crash()
            return failing
        }
        override fun rename(from: File, to: File): Boolean = if (fails()) false else from.renameTo(to)
        override fun delete(file: File): Boolean = if (fails()) false else file.deleteRecursively()
    }

    private class Crash : RuntimeException("simulated crash")

    @Test fun scopeSettingsOnlyWhenOnlySettingsEntries() {
        assertEquals(BackupScope.SETTINGS, BackupScope.of(listOf("preferences.json", "protected_preferences.json"), settingsEntries))
        assertEquals(BackupScope.SETTINGS, BackupScope.of(listOf("preferences.json"), settingsEntries))
        assertEquals(BackupScope.FULL, BackupScope.of(listOf("preferences.json", "mboard.db"), settingsEntries))
        assertEquals(BackupScope.FULL, BackupScope.of(listOf("blacklists/de.txt"), settingsEntries))
        assertEquals(BackupScope.FULL, BackupScope.of(emptyList(), settingsEntries))
    }

    @Test fun settingsExportDropsPrivateKeys() {
        val prefs = mapOf(
            "recent_emojis" to "x", "pinned_clips" to "y", "saved_app_subtype_com.example" to "de",
            "gesture_data_word_exclusions" to "[]", "theme_colors" to "dark", "mboard_touch_enabled" to true,
            "version_code" to 4300, "lib_checksum" to "abc",
        )
        assertEquals(setOf("theme_colors", "mboard_touch_enabled"), PrivatePrefs.exported(prefs, BackupScope.SETTINGS).keys)
        assertEquals(prefs, PrivatePrefs.exported(prefs, BackupScope.FULL))
    }

    @Test fun settingsRestoreKeepsPrivateKeys() {
        val keys = listOf("recent_emojis", "saved_app_subtype_a", "theme_colors")
        assertEquals(listOf("theme_colors"), PrivatePrefs.clearedOnRestore(keys, BackupScope.SETTINGS))
        assertEquals(keys, PrivatePrefs.clearedOnRestore(keys, BackupScope.FULL))
    }

    private fun prepareDb(withTarget: Boolean = true): Pair<File, DatabaseSwap> {
        val dir = tmp.newFolder()
        val target = File(dir, "mboard.db")
        if (withTarget) target.writeText("old")
        val swap = DatabaseSwap(target)
        swap.staged.writeText("new")
        return target to swap
    }

    @Test fun replaceSwapsFileAndRemovesLeftovers() {
        val (target, swap) = prepareDb()
        File(target.path + "-wal").writeText("old wal")
        File(swap.staged.path + "-shm").writeText("x")
        swap.replaceWith()
        assertEquals("new", target.readText())
        assertEquals(listOf("mboard.db"), target.parentFile.list().orEmpty().toList())
    }

    @Test fun replaceWithoutOldFile() {
        val (target, swap) = prepareDb(withTarget = false)
        swap.replaceWith()
        assertEquals("new", target.readText())
    }

    @Test fun recoverBringsBackMovedFile() {
        val dir = tmp.newFolder()
        val target = File(dir, "mboard.db")
        File(target.path + ".old").writeText("old")
        File(target.path + ".restore").writeText("new")
        DatabaseSwap(target).recover()
        assertEquals("old", target.readText())
        assertEquals(setOf("mboard.db", "mboard.db.restore"), dir.list().orEmpty().toSet()) // vorbereitete Datei bleibt (Import könnte laufen)
        DatabaseSwap(target).discardStaged()
        assertEquals(listOf("mboard.db"), dir.list().orEmpty().toList())
    }

    /** Abbruch nach jedem Schritt (Prozess stirbt), danach Neustart mit recover(): Datei ist alt oder neu, nie weg. */
    @Test fun crashAfterEachStepLeavesOldOrNew() {
        (0..8).forEach { failAt ->
            val (target, _) = prepareDb()
            File(target.path + "-wal").writeText("old wal")
            val steps = FailingSteps(failAt, crash = true)
            runCatching { DatabaseSwap(target, steps).replaceWith() }
            DatabaseSwap(target).recover()
            assertTrue(target.readText() in setOf("old", "new"), "failAt $failAt: ${target.readText()}")
            assertFalse(File(target.path + ".old").exists(), "failAt $failAt")
        }
    }

    /** Scheitert ein Schritt ohne Absturz: Ausnahme und alte Datei, außer nur das Aufräumen scheiterte (dann neue). */
    @Test fun failedStepThrowsAndKeepsOld() {
        (0..8).forEach { failAt ->
            val (target, swap) = prepareDb()
            val steps = FailingSteps(failAt, crash = false)
            val result = runCatching { DatabaseSwap(target, steps).replaceWith() }
            val content = target.readText()
            if (result.isFailure) assertEquals("old", content, "failAt $failAt")
            else assertEquals("new", content, "failAt $failAt")
            swap.recover()
            assertEquals(content, target.readText(), "failAt $failAt")
        }
    }

    @Test fun replaceNeedsStagedFile() {
        val target = File(tmp.newFolder(), "mboard.db")
        assertFailsWith<IllegalStateException> { DatabaseSwap(target).replaceWith() }
    }

    private fun filesDir(): File {
        val dir = File(tmp.newFolder(), "files")
        File(dir, "dicts").mkdirs()
        File(dir, "dicts/user.dict").writeText("mine")
        return dir
    }

    /** Fall des Originals: zwei Pfade auf denselben Ordner.  Rückweg muss die eigenen Dateien behalten. */
    @Test fun rollbackWithSameDirTwiceKeepsFiles() {
        val dir = filesDir()
        val alias = File(dir.parentFile, "x/../files")
        val aside = AsideDirs.moveAside(listOf(dir, alias))
        File(dir, "dicts").mkdirs()
        File(dir, "dicts/user.dict").writeText("restored half")
        aside.rollback()
        assertEquals("mine", File(dir, "dicts/user.dict").readText())
        assertFalse(File(dir.path + "2").exists())
    }

    @Test fun commitDeletesAside() {
        val dir = filesDir()
        val aside = AsideDirs.moveAside(listOf(dir))
        File(dir, "new.txt").apply { parentFile.mkdirs() }.writeText("restored")
        aside.commit()
        assertEquals(listOf("new.txt"), dir.list().orEmpty().toList())
        assertFalse(File(dir.path + "2").exists())
    }

    @Test fun rollbackDeletesDirThatDidNotExist() {
        val dir = File(tmp.newFolder(), "files")
        val aside = AsideDirs.moveAside(listOf(dir))
        File(dir, "half.txt").apply { parentFile.mkdirs() }.writeText("x")
        aside.rollback()
        assertFalse(dir.exists())
    }

    /** Absturz nach dem Beiseitelegen (halber Import in files, echte Dateien in files2), dann zweiter Import: echte Dateien bleiben. */
    @Test fun interruptedRestoreIsRolledBackFirst() {
        val dir = filesDir()
        AsideDirs.moveAside(listOf(dir)) // Prozess stirbt danach
        File(dir, "half.txt").apply { parentFile.mkdirs() }.writeText("half")
        val second = AsideDirs.moveAside(listOf(dir))
        second.rollback()
        assertEquals("mine", File(dir, "dicts/user.dict").readText())
        assertFalse(File(dir, "half.txt").exists())
        assertFalse(File(dir.path + "2").exists())
    }

    /** Wie oben, aber files fehlt ganz (Absturz vor dem ersten Schreiben). */
    @Test fun interruptedRestoreWithoutDirIsRolledBack() {
        val dir = filesDir()
        AsideDirs.moveAside(listOf(dir))
        assertFalse(dir.exists())
        AsideDirs.moveAside(listOf(dir)).rollback()
        assertEquals("mine", File(dir, "dicts/user.dict").readText())
    }

    /** Scheitert das Beiseitelegen des zweiten Ordners, kommt der erste zurück, der zweite bleibt unberührt. */
    @Test fun moveAsideFailureRestoresMovedDirs() {
        val first = filesDir()
        val second = File(tmp.newFolder(), "other").apply { mkdirs() }.also { File(it, "a.txt").writeText("a") }
        assertFailsWith<IllegalStateException> { AsideDirs.moveAside(listOf(first, second), FailingSteps(1, crash = false)) }
        assertEquals("mine", File(first, "dicts/user.dict").readText())
        assertEquals("a", File(second, "a.txt").readText())
    }
}
