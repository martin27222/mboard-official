// WHAT: Eigener Wortschatz in den Kompositum-Teilen: ein oft getipptes Wort ist auch als Teil wahrscheinlicher („Zieh|feature“), normiert je Stelle.
// WHY: eigene Datei: die Tabelle zählt Wörterbuch-Komposita ([CompoundTable]); Faktoren und ihr Merken je Wortschatz-Stand sind ein eigenes Thema.
package io.github.martin27222.mboard.core

import java.util.concurrent.Executor

/**
 * Faktoren je Form und Normierung je Stelle ([CompoundTable.ownParts]).
 * Faktor = (P_eigen(w) ÷ P_Wörterbuch(w))^β relativ zu einer nie getippten Form = (1 + c_S(w) ÷ (α × D_S(w)))^β (Unigramm-Anpassung, in der
 *     Sprachmodell-Literatur üblich), c_S = eigene Punkte in der Sprache, D_S = Wörterbuch-Anteil (Groß/klein zusammen; fehlt das Wort:
 *     Anteil beim kleinsten f des Wörterbuchs), β = [ProbabilityConfig.compoundOwnExponent].
 * WHY Verhältnis statt eigener Häufigkeit: „das“ ist häufig, als vorderer Teil fast nie; die Tabelle weiß das, das Verhältnis ändert es kaum
 *     (Vorwissen aus der Häufigkeit allein hob „das“ vorn × 3.400, „dashaus“ blieb; Gegenprüfung Plan 2026-12-24).
 * [frontNorm]/[backNorm]: Z je Stelle; [inflectedShare]: P(Naht nur Beugung) ohne Schlüssel, angepasst.
 */
class OwnParts(private val factors: Map<String, Double>, val frontNorm: Double, val backNorm: Double, val inflectedShare: Double) {
    init {
        require(frontNorm > 0.0 && backNorm > 0.0 && inflectedShare > 0.0 && inflectedShare < 1.0) { "own parts: $frontNorm, $backNorm, $inflectedShare" }
    }

    fun factor(form: String): Double = factors[form] ?: 1.0

    /** [form] hat einen eigenen Faktor (≠ 1). */
    fun adjusts(form: String): Boolean = form in factors
}

/** P(Zelle) einer Form ohne eigenen Wortschatz: vorn, hinten mit echter Naht, hinten nur Beugung ([CompoundTable.cells]). */
data class PartCells(val front: Double, val backReal: Double, val backInflected: Double)

/** Was an einer Form nur vom Wörterbuch und der Tabelle abhängt: Wörterbuch-Anteil (Groß/klein zusammen, 0 = fehlt) und [PartCells]. */
private class FormFacts(val dictionaryShare: Double, val cells: PartCells)

/**
 * Alle Eingaben der Faktoren außer dem Wortschatz selbst; ändert sich eine, rechnet [OwnPartsCache] neu.
 * [lowestF]: kleinstes f der Endungs-Tabelle (Anteil eines Worts, das im Wörterbuch fehlt); null = keine Endungs-Tabelle, keine Anpassung.
 * [dictionaryVersion]: Stand der Wörterbücher ([LanguageSource.dictionaryVersion]), von dem die gemerkten Wörterbuch-Anteile stammen.
 */
data class OwnPartsSettings(
    val vocabularyVersion: Long,
    val dictionaryVersion: Long,
    val exponent: Double,
    val alpha: Double,
    val halfLifeDays: Double,
    val scale: DictScale,
    val lowestF: Int?,
)

/**
 * Merkt [OwnParts] je Tabelle, bis sich [OwnPartsSettings] ändert (Wortschatz-Stand [WordStore.vocabularyVersion], Einstellungen).
 * WHY gemerkt: die Normierung läuft über alle eigenen Wörter.  Verblassen und Punkte zwischen zwei Änderungen bleiben wie beim
 *     Buchstaben-Modell unberücksichtigt ([LetterModelCache]).
 * Nach einer Änderung am Wortschatz gilt bis zum Ende des Neubaus im Hintergrund der vorige Stand ([BackgroundBuild]).
 * Wörterbuch-Anteil und Zellen je Form ([FormFacts]) gemerkt, solange Skala, Tabelle und Wörterbuch-Stand der Sprache gleich bleiben.  WHY: sonst
 *     fragte jedes neue Wort alle eigenen Formen neu ab, klein und groß im Wörterbuch und dreimal in der Tabelle (4.000 eigene Wörter: ≈ 8.400
 *     Abfragen, 55 statt 20 ms, und verdrängte den Abfrage-Zwischenspeicher der App; Gegenprüfung 2026-12-24).
 * Neuer Wörterbuch-Stand: Bau sofort ([BackgroundBuild], wie bei anderen Einstellungen).  WHY nicht im Hintergrund: die alten Anteile können
 *     falsch sein (Wörterbuch lud noch), nicht nur veraltet; kommt selten vor (Laden beim Start, Sperren eines Worts).
 */
class OwnPartsCache(private val background: Executor) {
    /** Alles außer dem Wortschatz-Stand ([OwnPartsSettings.vocabularyVersion] = 0). */
    private data class Key(val settings: OwnPartsSettings, val table: CompoundTable)
    private data class FactsKey(val scale: DictScale, val table: CompoundTable, val dictionaryVersion: Long)

    /** Je Sprache: Bau und gemerkte [FormFacts].  WHY eigene Klasse: [facts] nutzen nur die Bauten dieser Sprache, und die laufen nacheinander. */
    private inner class PerLanguage {
        val built: BackgroundBuild<Key, OwnParts> = BackgroundBuild(background)
        var facts: Pair<FactsKey, MutableMap<String, FormFacts>>? = null
    }

    private val languages: MutableMap<String, PerLanguage> = HashMap()

    /**
     * [factors] bekommt den gemerkten Wörterbuch-Anteil je Form, [dictionaryShare] rechnet ihn beim ersten Mal.  Beide dürfen nur unveränderliche
     *     Eingaben nutzen (laufen womöglich später im Hintergrund).
     */
    fun of(
        settings: OwnPartsSettings,
        table: CompoundTable,
        dictionaryShare: (String) -> Double,
        factors: (shareOf: (String) -> Double) -> Map<String, Double>,
    ): OwnParts {
        val language: PerLanguage = synchronized(languages) { languages.getOrPut(table.language) { PerLanguage() } }
        return language.built.get(Key(settings.copy(vocabularyVersion = 0L), table), settings.vocabularyVersion) { _ ->
            val factsKey = FactsKey(settings.scale, table, settings.dictionaryVersion)
            val known: MutableMap<String, FormFacts> = language.facts?.takeIf { it.first == factsKey }?.second
                ?: HashMap<String, FormFacts>().also { language.facts = factsKey to it }
            fun factsOf(form: String): FormFacts = known.getOrPut(form) { FormFacts(dictionaryShare(form), table.cells(form)) }
            table.ownParts(factors { factsOf(it).dictionaryShare }) { factsOf(it).cells }
        }
    }
}
