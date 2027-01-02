// WHAT: Arten lokaler Modelle: je Art ihr Schritt und die Dateien, die ihre Engine braucht (Rollen mit festen Namen, bevorzugter zuerst).
// WHY: feste Namen, denn ein Pfad aus dem Netz wird nur übernommen, wenn er genau einem davon gleicht; so kommt kein fremder Pfad aufs Gerät.
// Neue Art: Wert hier + ein Zweig je `when` über ModelKind in der App (der Compiler zeigt jede Stelle).
package io.github.martin27222.mboard.voice.core

/** Eine Datei, die eine Engine braucht; [names] in Reihenfolge der Wahl, z.B. int8 vor voller Genauigkeit. */
class FileRole(val names: List<String>) {
    /** Bevorzugter Name, der in [available] vorkommt; null, wenn keiner. */
    fun pick(available: Collection<String>): String? = names.firstOrNull { it in available }
}

/**
 * [minRuntime]: kleinste sherpa-onnx-Version, deren native Bibliothek die Art lädt.  WHY: die Kotlin-Schnittstelle kann eine Art kennen,
 * die die native Seite noch ablehnt (2.0.4 kennt Cohere v1, lehnt Nano ab); so reicht später das Hochsetzen der Version im Bau.
 */
enum class ModelKind(val step: ProviderStep, val roles: List<FileRole>, val minRuntime: String) {
    /**
     * sherpa-onnx, NeMo-Transducer (Parakeet TDT), nur int8.  WHY: so gemessen (Pixel 9a, RTF 0,05); volle Genauigkeit lagert die Gewichte
     * in eine weitere Datei aus (`encoder.weights`, 2,4 GB), ohne sie scheitert das Laden.
     */
    PARAKEET(
        ProviderStep.SPEECH,
        listOf(
            FileRole(listOf("encoder.int8.onnx")),
            FileRole(listOf("decoder.int8.onnx")),
            FileRole(listOf("joiner.int8.onnx")),
            FileRole(listOf("tokens.txt")),
        ),
        "1.12.36",
    ),

    /**
     * sherpa-onnx, Cohere Transcribe 2 (Nano), nur int8, Sprache „auto“.  WHY ab 2.0.5: Unterstützung kam nach dem Release 2.0.4 (2026-12-09)
     * auf master (Messung x86 2026-12-31: Rechenzeit und WER wie Parakeet).
     */
    COHERE(
        ProviderStep.SPEECH,
        listOf(
            FileRole(listOf("cohere-encoder.int8.onnx")),
            FileRole(listOf("cohere-decoder.int8.onnx")),
            FileRole(listOf("tokens.txt")),
        ),
        "2.0.5",
    ),
    ;

    /** Gewählter Name je Rolle (Reihenfolge wie [roles]); null, wenn eine Rolle fehlt. */
    fun pick(available: Collection<String>): List<String>? = roles.map { it.pick(available) ?: return null }

    /** Kennung in Dateien.  WHY eigener Text statt `name`: Umbenennen im Code darf gespeicherte Listen nicht brechen. */
    val key: String get() = when (this) {
        PARAKEET -> "parakeet"
        COHERE -> "cohere"
    }

    /** Lädt die Laufzeit [runtime] (Version „x.y.z“) diese Art? */
    fun runsOn(runtime: String): Boolean = versionOf(runtime) >= versionOf(minRuntime)

    companion object {
        fun ofKey(key: String): ModelKind? = entries.firstOrNull { it.key == key }

        /** WHY Zahlen statt Text: „2.0.10“ ist neuer als „2.0.9“.  Fail fast bei anderem Format (Tippfehler im Bau). */
        private fun versionOf(text: String): Version {
            val parts = text.split('.').map { requireNotNull(it.toIntOrNull()) { "Version nicht x.y.z: $text" } }
            require(parts.size == 3) { "Version nicht x.y.z: $text" }
            return Version(parts[0], parts[1], parts[2])
        }
    }

    private data class Version(val major: Int, val minor: Int, val patch: Int) : Comparable<Version> {
        override fun compareTo(other: Version): Int = compareValuesBy(this, other, Version::major, Version::minor, Version::patch)
    }
}
