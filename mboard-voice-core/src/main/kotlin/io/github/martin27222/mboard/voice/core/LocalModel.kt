// WHAT: Ein Modell zum Rechnen auf dem Gerät (Art, Dateien mit Größe und SHA-256, Quelle mit festem Commit) und sein Ordner: fertig, in Benutzung, löschen.
// WHY: Zählung der Benutzer: ein Modell, das gerade rechnet oder herunterlädt, darf nicht gelöscht werden.
package io.github.martin27222.mboard.voice.core

import java.io.File
import java.net.URI

private val MODEL_ID = Regex("[a-z0-9-]{1,40}")
private val MODEL_PATH = Regex("[A-Za-z0-9_-]+(\\.[A-Za-z0-9_-]+)*")
private val SHA256 = Regex("[0-9a-f]{64}")

/** [path] relativ zum Ordner des Modells, ohne Unterordner. */
data class ModelFile(val path: String, val bytes: Long, val sha256: String) {
    init {
        // WHY streng: der Pfad wird zur Datei auf dem Gerät; „..“ oder „/“ schriebe außerhalb des Ordners
        require(MODEL_PATH.matches(path) && bytes > 0 && SHA256.matches(sha256)) { "model file" }
    }
}

/**
 * [source]: HTTPS-Adresse mit festem Commit, endet auf „/“; jede Datei liegt unter [source] + [ModelFile.path].
 * [files]: für die Engine genau eine je Rolle der [kind] ([isComplete]).  [licence] null: Quelle nennt keine.
 */
data class LocalModel(
    override val id: String,
    val title: String,
    val kind: ModelKind,
    val licence: String?,
    val source: String,
    val files: List<ModelFile>,
) : Ranked {
    init {
        require(MODEL_ID.matches(id) && isShortLine(title, VoiceRules.MAX_NAME) && (licence == null || isShortLine(licence, VoiceRules.MAX_NAME))) { "model" }
        // WHY folderOf: nur HTTPS, ohne Anmeldedaten, Abfrage oder Anker
        require(folderOf(source) == source && files.distinctBy { it.path }.size == files.size) { "model source" }
    }

    /**
     * Jede Datei und alle zusammen höchstens [VoiceRules.MODEL_MAX_BYTES].  WHY je Datei zuerst: so läuft die Summe nie über (4 × 2^62 ergäbe 0).
     * Geprüft, wo Daten hereinkommen (ModelLookup, ModelList); WHY nicht im Konstruktor: Tests des Downloads brauchen Größen über dem freien Speicher.
     */
    val isWithinLimit: Boolean get() = files.all { it.bytes <= VoiceRules.MODEL_MAX_BYTES } && bytes <= VoiceRules.MODEL_MAX_BYTES

    /** Genau eine Datei je Rolle der [kind], in deren Reihenfolge.  WHY geprüft, wo Daten hereinkommen (ModelLookup, ModelList): die Engine findet ihre Dateien über die Rollen. */
    val isComplete: Boolean get() = files.map { it.path }.let { kind.pick(it) == it }

    val step: ProviderStep get() = kind.step

    val bytes: Long get() = files.sumOf { it.bytes }

    fun urlOf(file: ModelFile): URI = URI(source + file.path)

    /** Datei zur Rolle [index] von [ModelKind.roles]. */
    fun fileOf(index: Int): ModelFile = files[index]
}

/** Ordner aller Modelle.  Eine Datei ohne Endung „.part“ ist geprüft: sie entsteht erst nach der Prüfsumme (ModelDownload). */
class ModelFiles(private val root: File) {
    private val users = mutableMapOf<String, Int>()
    private val downloading = mutableSetOf<String>()

    // WHY: eine Seite mit altem Stand könnte ein entferntes Modell noch laden; es füllte einen Ordner ohne Eintrag (Kennungen sind je Hinzufügen neu)
    private val removed = mutableSetOf<String>()

    // WHY: die Marke liegt auch während des Ladens; nur ohne laufendes Laden heißt sie „abgestürzt“
    private val loading = mutableSetOf<String>()

    fun dirOf(model: LocalModel): File = File(root, model.id)

    fun fileOf(model: LocalModel, file: ModelFile): File = File(dirOf(model), file.path)

    internal fun partOf(model: LocalModel, file: ModelFile): File = File(dirOf(model), file.path + PART)

    /** Ob alle Dateien geprüft vorliegen.  WHY nur die Größe: die Prüfsumme kostet bei 700 MB Sekunden je Diktat. */
    fun isReady(model: LocalModel): Boolean = model.files.all { fileOf(model, it).length() == it.bytes }

    /** Schon geladene Bytes, auch halbe Dateien. */
    fun bytesHere(model: LocalModel): Long = model.files.sumOf { file ->
        if (fileOf(model, file).length() == file.bytes) file.bytes else minOf(partOf(model, file).length(), file.bytes)
    }

    /** Belegt das Modell zum Rechnen; false, wenn es fehlt oder gerade herunterlädt.  Danach immer [release]. */
    @Synchronized
    fun use(model: LocalModel): Boolean {
        if (model.id in downloading || model.id in removed || !isReady(model)) return false
        users[model.id] = (users[model.id] ?: 0) + 1
        return true
    }

    @Synchronized
    fun release(model: LocalModel) {
        val left: Int = (users[model.id] ?: error("release without use")) - 1
        if (left == 0) users.remove(model.id) else users[model.id] = left
    }

    /** Ob das Laden schon einmal den Prozess beendete (Marke blieb liegen, lädt gerade nicht).  Löschen und [unmark] entfernen die Marke. */
    @Synchronized
    fun isBroken(model: LocalModel): Boolean = model.id !in loading && markOf(model).exists()

    /** „Erneut versuchen“.  WHY: auch ein beendeter Prozess mitten im Laden (Beenden erzwingen, Update) hinterlässt die Marke. */
    fun unmark(model: LocalModel) {
        markOf(model).delete()
    }

    /**
     * Lädt mit [load], wenn das Modell nicht als kaputt markiert ist, sonst [Failure.MODEL].  WHY Marke: passt eine Datei nicht, beendet
     * sherpa-onnx den Prozess (`exit`), kein `catch` greift; ohne Marke stürzte jedes Vorladen erneut ab und der nächste Eintrag käme nie dran.
     */
    fun <T> loadGuarded(model: LocalModel, load: () -> T): T {
        val mark: File = markOf(model)
        synchronized(this) {
            if (mark.exists() || !mark.createNewFile()) throw SpeechException(Failure.MODEL)
            loading += model.id
        }
        try {
            return load()
        } finally {
            synchronized(this) {
                loading -= model.id
                mark.delete() // WHY auch bei Fehler: eine Ausnahme beendet den Prozess nicht, das Modell bleibt nutzbar
            }
        }
    }

    private fun markOf(model: LocalModel): File = File(dirOf(model), LOADING)

    @Synchronized
    fun isBusy(model: LocalModel): Boolean = model.id in downloading || model.id in users

    /** Löscht alle Dateien, auch halbe; false, wenn es gerade rechnet oder herunterlädt. */
    @Synchronized
    fun delete(model: LocalModel): Boolean {
        if (isBusy(model)) return false
        dirOf(model).deleteRecursively()
        return true
    }

    /** Wie [delete], danach [forget] (z.B. den Eintrag der Liste streichen); danach lädt und rechnet das Modell nie mehr.  WHY in einem Zug: dazwischen begänne sonst ein Download. */
    @Synchronized
    fun remove(model: LocalModel, forget: () -> Unit): Boolean {
        if (!delete(model)) return false
        forget()
        removed += model.id // WHY nach forget: wirft es, bleibt der Eintrag und lässt sich neu laden
        return true
    }

    /** false, wenn es gerade rechnet oder schon herunterlädt. */
    @Synchronized
    internal fun beginDownload(model: LocalModel): Boolean = !isBusy(model) && model.id !in removed && downloading.add(model.id)

    @Synchronized
    internal fun endDownload(model: LocalModel) {
        downloading.remove(model.id)
    }

    private companion object {
        const val PART = ".part"
        const val LOADING = ".loading" // WHY Punkt vorn: kein Name einer Modelldatei (MODEL_PATH) beginnt so
    }
}
