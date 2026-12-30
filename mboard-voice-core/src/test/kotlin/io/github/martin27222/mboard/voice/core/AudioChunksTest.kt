// WHAT: Kanäle gemittelt; Stücke des lokalen Tons: lückenlos, höchstens 30 s, Schnitt in der Pause; Text der Reihe nach, Frist und Abbruch zwischen den Stücken.
package io.github.martin27222.mboard.voice.core

import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AudioChunksTest {
    private val rate = 16_000

    /** Lauter Ton mit Pausen (0,3 s Stille) ab den Sekunden [pauses]. */
    private fun speech(seconds: Int, vararg pauses: Double): FloatArray = FloatArray(seconds * rate) { i ->
        val t: Double = i.toDouble() / rate
        if (pauses.any { t >= it && t < it + 0.3 }) 0f else if (i % 2 == 0) 0.5f else -0.5f
    }

    private fun assertGapless(chunks: List<IntRange>, size: Int) {
        assertEquals(0, chunks.first().first)
        assertEquals(size - 1, chunks.last().last)
        chunks.zipWithNext().forEach { (a, b) -> assertEquals(a.last + 1, b.first) }
        chunks.forEach { assertTrue(it.count() <= VoiceRules.CHUNK_MAX_S * rate, "$it") }
    }

    @Test
    fun `short sound is one chunk, empty sound none`() {
        assertEquals(emptyList(), chunksOf(FloatArray(0), rate))
        assertEquals(listOf(0 until 5 * rate), chunksOf(speech(5), rate))
        assertEquals(listOf(0 until 30 * rate), chunksOf(speech(30), rate))
    }

    @Test
    fun `long sound is cut inside the pauses`() {
        val sound: FloatArray = speech(70, 25.0, 52.0)
        val chunks: List<IntRange> = chunksOf(sound, rate)
        assertGapless(chunks, sound.size)
        assertEquals(3, chunks.size)
        chunks.dropLast(1).forEach { assertEquals(0f, sound[it.last + 1], "cut at ${it.last + 1}") }
    }

    @Test
    fun `ten minutes without any pause stay within limits`() {
        val sound: FloatArray = speech(600)
        val started: Long = System.nanoTime()
        val chunks: List<IntRange> = chunksOf(sound, rate)
        assertTrue(System.nanoTime() - started < 2_000_000_000L)
        assertGapless(chunks, sound.size)
    }

    @Test
    fun `text in order, empty pieces left out`() {
        val texts = ArrayDeque(listOf(" eins ", "", "drei"))
        assertEquals("eins drei", transcribeInChunks(speech(70, 25.0, 52.0), rate, 1_000, { texts.removeFirst() }))
    }

    @Test
    fun `deadline is checked before every chunk`() {
        var now = 0L
        val thrown = assertFailsWith<SpeechException> {
            transcribeInChunks(speech(70, 25.0, 52.0), rate, 1_000, { now += 2_000; "x" }, { now })
        }
        assertEquals(Failure.TIMEOUT, thrown.failure)
        assertEquals(2_000, now)
    }

    @Test
    fun `interrupt stops before the next chunk`() {
        val decoded = mutableListOf<Int>()
        val thrown = AtomicReference<Throwable>()
        val caller = thread {
            thrown.set(runCatching {
                transcribeInChunks(speech(70, 25.0, 52.0), rate, 60_000, {
                    decoded += it.size
                    Thread.currentThread().interrupt()
                    "x"
                })
            }.exceptionOrNull())
        }
        caller.join(5_000)
        assertIs<InterruptedException>(thrown.get())
        assertEquals(1, decoded.size)
    }

    @Test
    fun `channels are averaged, an incomplete rest is dropped`() {
        assertContentEquals(floatArrayOf(0.5f, -0.25f), mixDown(floatArrayOf(1f, 0f, -0.5f, 0f, 0.7f), 2))
        assertContentEquals(floatArrayOf(0.1f, 0.2f), mixDown(floatArrayOf(0.1f, 0.2f), 1))
        assertFailsWith<IllegalArgumentException> { mixDown(floatArrayOf(1f), 0) }
    }
}
