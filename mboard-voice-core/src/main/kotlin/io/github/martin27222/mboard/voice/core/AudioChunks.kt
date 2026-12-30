// WHAT: Mischt PCM auf eine Spur, teilt langen Ton in Stücke bis 30 s (Schnitt an der leisesten Stelle) und macht Stück für Stück Text daraus, mit Frist.
// WHY: das lokale Modell rechnet ein Stück auf einmal; zehn Minuten am Stück füllten den Arbeitsspeicher.
package io.github.martin27222.mboard.voice.core

/** Mittelt [channels] verschränkte Kanäle zu einer Spur.  WHY: das Modell erwartet eine Spur; ein unvollständiger Rest am Ende fällt weg. */
fun mixDown(interleaved: FloatArray, channels: Int): FloatArray {
    require(channels > 0) { "channels" }
    return FloatArray(interleaved.size / channels) { frame ->
        var sum = 0f
        for (c in 0 until channels) sum += interleaved[frame * channels + c]
        sum / channels
    }
}

/** Grenzen der Stücke in Proben, lückenlos von 0 bis zum Ende; leer bei leerem Ton. */
fun chunksOf(samples: FloatArray, rate: Int): List<IntRange> {
    require(rate > 0) { "rate" }
    val maxLen: Int = VoiceRules.CHUNK_MAX_S * rate
    val frame: Int = maxOf(1, rate / VoiceRules.CHUNK_FRAMES_PER_S)
    val chunks = mutableListOf<IntRange>()
    var start = 0
    while (samples.size - start > maxLen) {
        val cut: Int = quietestCut(samples, start + maxLen - VoiceRules.CHUNK_SEARCH_S * rate, start + maxLen, frame)
        chunks += start until cut
        start = cut
    }
    if (start < samples.size) chunks += start until samples.size
    return chunks
}

/** Mitte des leisesten Fensters in [from, to). */
private fun quietestCut(samples: FloatArray, from: Int, to: Int, frame: Int): Int {
    var best: Int = from
    var bestEnergy: Double = Double.MAX_VALUE
    for (begin in from..(to - frame) step frame) {
        var energy = 0.0
        for (i in begin until begin + frame) energy += samples[i] * samples[i]
        if (energy < bestEnergy) {
            bestEnergy = energy
            best = begin
        }
    }
    return best + frame / 2
}

/**
 * Text aus [samples], Stück für Stück mit [decode].  Vor jedem Stück: Abbruch prüfen, dann die Frist [timeoutMs] (sonst [Failure.TIMEOUT]).
 * WHY vor jedem Stück: das native Rechnen eines Stücks lässt sich nicht unterbrechen; ein Stück dauert höchstens Sekunden.
 */
fun transcribeInChunks(
    samples: FloatArray,
    rate: Int,
    timeoutMs: Long,
    decode: (FloatArray) -> String,
    nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
): String {
    val deadline: Long = nowMs() + timeoutMs
    return chunksOf(samples, rate).map { range ->
        if (Thread.interrupted()) throw InterruptedException()
        if (nowMs() > deadline) throw SpeechException(Failure.TIMEOUT)
        decode(samples.copyOfRange(range.first, range.last + 1)).trim()
    }.filter { it.isNotEmpty() }.joinToString(" ")
}
