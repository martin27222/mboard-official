// WHAT: Startwerte einer Sprache aus der Datei `language_<sprache>.tsv` (Assets): Umrechnung f -> Anteil ([DictScale]) und Link zum MBoard-Wörterbuch.
// WHY: Datei statt Code: neue Sprache = neue Datei, ohne Programmänderung (README_MBOARD_CORE.md "Neue Sprache").
package io.github.martin27222.mboard.core

/**
 * [dictionaryUrl]: Direkt-Download des MBoard-Wörterbuchs; null = für diese Sprache gibt es keins.
 * [newWordShare]: Startwert von ν, Anteil neuer Wörter ([ProbabilityConfig.newWordShareOf]); null = allgemeiner Startwert.
 */
data class LanguageDefaults(val language: String, val scale: DictScale, val dictionaryUrl: String?, val newWordShare: Double?) {
    companion object {
        const val FORMAT: String = "mboard-language 1"

        private const val SCALE: String = "scale"
        private const val ANCHORS: String = "anchors"
        private const val ANCHOR_SHARE: String = "anchor_share"
        private const val STEP: String = "step"
        private const val ANCHOR_RANK: String = "anchor_rank"
        private const val RANKS_PER_STEP: String = "ranks_per_step"
        private const val ZIPF_SUM: String = "zipf_sum"
        private const val NEW_WORD_SHARE: String = "new_word_share"
        private const val DICTIONARY_URL: String = "dictionary_url"

        /** Pflicht-Schlüssel je Art; [COMMON_KEYS] gehen bei jeder Art. */
        private fun keysOf(kind: DictScaleKind): Set<String> = when (kind) {
            DictScaleKind.LOG -> setOf(ANCHOR_SHARE, STEP)
            DictScaleKind.RANK -> setOf(ANCHOR_RANK, RANKS_PER_STEP, ZIPF_SUM)
        }
        private val COMMON_KEYS: Set<String> = setOf(SCALE, ANCHORS, NEW_WORD_SHARE, DICTIONARY_URL)

        private val LANGUAGE: Regex = Regex("[a-z]{2,3}")

        /**
         * WHY so eng: der Link landet als HTML in einem Dialog (`withHtmlLink`: `href='…'`); Anführungszeichen, spitze Klammern, `&` oder
         *     Leerzeichen könnten ihn aufbrechen.  Andere Zeichen als Prozent-Kodierung (`%27`).
         */
        private val URL: Regex = Regex("https://[A-Za-z0-9._~:/?#@!*+,;=%-]+")

        /**
         * Kopf "# FORMAT <sprache>", dann je Zeile "schlüssel⇥wert"; Leerzeilen und Zeilen mit "#" sind Kommentare (WHY: Begründungen gehören
         *     neben die Zahl).  Fehlerhafte Datei: [IllegalArgumentException] (WHY fail fast wie [CommonWords.parse]: eine fehlerhafte Datei ist ein Baufehler).
         * Unbekannte oder zur Art nicht passende Schlüssel sind Fehler.  WHY: ein Tippfehler im Schlüssel fiele sonst still auf den Startwert zurück.
         */
        fun parse(lines: Sequence<String>): LanguageDefaults {
            val iterator: Iterator<String> = lines.iterator()
            val header: String = requireNotNull(if (iterator.hasNext()) iterator.next() else null) { "language: empty" }
            require(header.startsWith("# $FORMAT ")) { "language: unknown header '$header'" }
            val language: String = header.removePrefix("# $FORMAT ").trim()
            require(LANGUAGE.matches(language)) { "language: invalid language '$language'" }
            val entries: List<Pair<String, String>> = iterator.asSequence()
                .filter { it.isNotBlank() && !it.startsWith("#") }
                .map { line ->
                    val parts: List<String> = line.split('\t')
                    require(parts.size == 2) { "language $language: expected 'key<TAB>value', was '$line'" }
                    parts[0].trim() to parts[1].trim()
                }.toList()
            val values: Map<String, String> = entries.toMap()
            require(values.size == entries.size) { "language $language: duplicate key" }
            val kindName: String = requireNotNull(values[SCALE]) { "language $language: missing '$SCALE'" }
            val kind: DictScaleKind = requireNotNull(DictScaleKind.entries.firstOrNull { it.name.equals(kindName, ignoreCase = true) }) {
                "language $language: unknown $SCALE '$kindName'"
            }
            val required: Set<String> = keysOf(kind)
            val unknown: Set<String> = values.keys - required - COMMON_KEYS
            require(unknown.isEmpty()) { "language $language: keys not allowed for $kindName: $unknown" }
            val missing: Set<String> = required - values.keys
            require(missing.isEmpty()) { "language $language: missing keys $missing" }
            val anchors: List<String> = values[ANCHORS]?.split(',')?.map { it.trim() }.orEmpty()
            require(anchors.all { word -> word.isNotEmpty() && word.all { it.isLetter() } }) { "language $language: invalid $ANCHORS '${values[ANCHORS]}'" }
            fun number(key: String): Double = requireNotNull(values.getValue(key).toDoubleOrNull()?.takeIf { it.isFinite() }) {
                "language $language: '$key' is not a number: '${values[key]}'"
            }
            // WHY Bereiche nicht hier: die Skalen prüfen ihre Zahlen selbst (init von [DictScale.Log]/[DictScale.Rank]), eine Stelle.
            val scale: DictScale = when (kind) {
                DictScaleKind.LOG -> DictScale.Log(anchors, anchorShare = number(ANCHOR_SHARE), step = number(STEP))
                DictScaleKind.RANK -> DictScale.Rank(anchors, anchorRank = number(ANCHOR_RANK), ranksPerStep = number(RANKS_PER_STEP), zipfSum = number(ZIPF_SUM))
            }
            val url: String? = values[DICTIONARY_URL]
            require(url == null || URL.matches(url)) { "language $language: invalid $DICTIONARY_URL '$url'" }
            val newWordShare: Double? = if (NEW_WORD_SHARE in values) number(NEW_WORD_SHARE) else null
            require(newWordShare == null || newWordShare > 0.0 && newWordShare < 1.0) { "language $language: '$NEW_WORD_SHARE' must be in (0,1), was $newWordShare" }
            return LanguageDefaults(language, scale, url, newWordShare)
        }

        /** Skala je Sprache für [ProbabilityConfig.dictionaryScales]. */
        fun scales(languages: Map<String, LanguageDefaults>): Map<String, DictScale> = languages.mapValues { it.value.scale }

        /** Startwert von ν je Sprache für [ProbabilityConfig.newWordShares]; Sprachen ohne Angabe fehlen. */
        fun newWordShares(languages: Map<String, LanguageDefaults>): Map<String, Double> =
            languages.mapNotNull { (language, defaults) -> defaults.newWordShare?.let { language to it } }.toMap()
    }
}
