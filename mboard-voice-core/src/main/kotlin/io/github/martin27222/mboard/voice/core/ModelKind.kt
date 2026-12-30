// WHAT: Arten lokaler Modelle: je Art ihr Schritt und die Dateien, die ihre Engine braucht (Rollen mit festen Namen, bevorzugter zuerst).
// WHY: feste Namen, denn ein Pfad aus dem Netz wird nur übernommen, wenn er genau einem davon gleicht; so kommt kein fremder Pfad aufs Gerät.
// Neue Art: Wert hier + ein Zweig je `when` über ModelKind in der App (der Compiler zeigt jede Stelle).
package io.github.martin27222.mboard.voice.core

/** Eine Datei, die eine Engine braucht; [names] in Reihenfolge der Wahl, z.B. int8 vor voller Genauigkeit. */
class FileRole(val names: List<String>) {
    /** Bevorzugter Name, der in [available] vorkommt; null, wenn keiner. */
    fun pick(available: Collection<String>): String? = names.firstOrNull { it in available }
}

enum class ModelKind(val step: ProviderStep, val roles: List<FileRole>) {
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
    ),
    ;

    /** Gewählter Name je Rolle (Reihenfolge wie [roles]); null, wenn eine Rolle fehlt. */
    fun pick(available: Collection<String>): List<String>? = roles.map { it.pick(available) ?: return null }

    /** Kennung in Dateien.  WHY eigener Text statt `name`: Umbenennen im Code darf gespeicherte Listen nicht brechen. */
    val key: String get() = when (this) {
        PARAKEET -> "parakeet"
    }

    companion object {
        fun ofKey(key: String): ModelKind? = entries.firstOrNull { it.key == key }
    }
}
