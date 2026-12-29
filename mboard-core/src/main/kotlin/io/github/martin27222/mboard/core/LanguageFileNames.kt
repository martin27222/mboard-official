// WHAT: Dateinamen der Sprachtabellen `<art>_<sprache>.tsv` (Assets `mboard/`): eine Regel für App und Tests.
// WHY: Sprache aus dem Namen prüfen: eine falsch benannte Datei landete sonst still unter der Sprache aus ihrem Kopf.
package io.github.martin27222.mboard.core

object LanguageFileNames {
    /** Sprache aus [fileName], wenn er `<kind>_<sprache>.tsv` heißt; sonst null. */
    fun languageOf(kind: String, fileName: String): String? =
        Regex("${Regex.escape(kind)}_([a-z]+)\\.tsv").matchEntire(fileName)?.groupValues?.get(1)

    /** Sprache im Kopf ([headerLanguage]) muss die im Namen ([fileLanguage]) sein; sonst [IllegalArgumentException]. */
    fun requireSame(fileName: String, fileLanguage: String, headerLanguage: String) {
        require(fileLanguage == headerLanguage) { "$fileName: header language '$headerLanguage' does not match file name" }
    }
}
