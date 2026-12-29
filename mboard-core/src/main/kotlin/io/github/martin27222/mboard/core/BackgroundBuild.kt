// WHAT: Gemerktes Modell, das nach einer Änderung am Wortbestand im Hintergrund neu gebaut wird; bis dahin gilt das alte.
// WHY: der Neubau nach jedem neuen Wort lief im nächsten Tastendruck und verzögerte ihn (PC +71 ms, Vorgabe Nutzer 2026-12-24, README_MBOARD_RECHENZEIT.md).
package io.github.martin27222.mboard.core

import java.util.concurrent.Executor

/**
 * Hält den zuletzt gebauten Wert je [S] (alles außer dem Wortbestand) und Bestands-Version.
 * Gleiches [S], ältere Version: der alte Wert gilt, ein Neubau läuft über [background] (je Version höchstens einer).
 * Anderes [S] oder noch keiner: Bau sofort.  WHY: andere Einstellungen oder Tabellen machen den alten Wert falsch, nicht nur veraltet.
 * Bauten laufen nacheinander (eigene Sperre).  Lesen wartet nie auf einen Bau im Hintergrund, außer beim Bau sofort: der wartet auf einen
 *     laufenden.  WHY hingenommen: nur bei geänderten Einstellungen oder Tabellen (Sprachwechsel), und Bauten teilen gemerkte Teile (z.B. Grund-Modelle).
 * [build] bekommt den vorigen Wert (für Bauten, die nur den Unterschied rechnen) und darf nur unveränderliche Eingaben nutzen: er läuft womöglich
 *     nach dem Ende der Entscheidung, die ihn auslöste.
 * Wirft [build] im Hintergrund, geht die Ausnahme an [background] (App: Fehlerprotokoll), und die Version gilt als versucht; der nächste Versuch
 *     kommt mit der nächsten Version.  WHY: ein Bau, der stets scheitert, liefe sonst bei jedem Tastendruck.
 */
class BackgroundBuild<S : Any, V : Any>(private val background: Executor) {
    private class Built<S, V>(val stable: S, val version: Long, val value: V)

    private val lock = Any()
    private val buildLock = Any()

    /** Unter [lock]. */
    private var built: Built<S, V>? = null

    /** Unter [lock]: [S] und höchste Version, für die ein Bau im Hintergrund angestoßen ist. */
    private var queued: Pair<S, Long>? = null

    /** Wert für [stable] mit Bestand ab [version]; neuerer Bestand ist ebenso gültig. */
    fun get(stable: S, version: Long, build: (previous: V?) -> V): V {
        val current: Built<S, V>? = synchronized(lock) { built }
        if (current == null || current.stable != stable) return buildNow(stable, version, build)
        if (current.version >= version) return current.value
        queue(stable, version, build)
        // WHY neu lesen: mit [background] im selben Thread (Tests) ist der Neubau schon fertig
        return synchronized(lock) { built }?.takeIf { it.stable == stable }?.value ?: current.value
    }

    private fun buildNow(stable: S, version: Long, build: (previous: V?) -> V): V = synchronized(buildLock) {
        val current: Built<S, V>? = synchronized(lock) { built }
        if (current != null && current.stable == stable && current.version >= version) return current.value
        val value: V = build(current?.value)
        synchronized(lock) { built = Built(stable, version, value) }
        value
    }

    private fun queue(stable: S, version: Long, build: (previous: V?) -> V) {
        synchronized(lock) {
            val pending: Pair<S, Long>? = queued
            if (pending != null && pending.first == stable && pending.second >= version) return
            queued = stable to version
        }
        background.execute {
            synchronized(buildLock) {
                val (current: Built<S, V>?, newest: Pair<S, Long>?) = synchronized(lock) { built to queued }
                // WHY nur über denselben Stand: wurde inzwischen für andere Einstellungen gebaut, gehört dieser Bau nicht mehr dazu
                if (current == null || current.stable != stable || current.version >= version) return@execute
                // WHY: steht schon ein neuerer Auftrag an, baut nur der (sonst je neuem Wort ein Bau, der gleich wieder ersetzt wird)
                if (newest != null && newest.first == stable && newest.second > version) return@execute
                val value: V = build(current.value)
                synchronized(lock) {
                    val now: Built<S, V>? = built
                    if (now != null && now.stable == stable && now.version < version) built = Built(stable, version, value)
                }
            }
        }
    }
}
