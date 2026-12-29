// WHAT: Schreib-Stapel: einzeln außerhalb eines Blocks, ein Stapel je äußerstem Block in Reihenfolge, leerer Block schreibt nichts.
package io.github.martin27222.mboard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class WriteBatchTest {
    private val submitted: MutableList<List<String>> = ArrayList()
    private val batch = WriteBatch<String> { synchronized(submitted) { submitted.add(it) } }

    @Test
    fun outsideBlockEachWriteAlone() {
        batch.write("a")
        batch.write("b")
        assertEquals(listOf(listOf("a"), listOf("b")), submitted)
    }

    @Test
    fun blockSubmitsOnceInOrderAtItsEnd() {
        batch.write("before")
        val result: Int = batch.batch {
            batch.write("a")
            batch.write("b")
            assertEquals(1, submitted.size) // WHY: noch nichts aus dem Block weitergegeben
            7
        }
        batch.write("after")
        assertEquals(7, result)
        assertEquals(listOf(listOf("before"), listOf("a", "b"), listOf("after")), submitted)
    }

    @Test
    fun nestedBlocksSubmitWithTheOutermost() {
        batch.batch {
            batch.write("a")
            batch.batch { batch.write("b") }
            assertEquals(0, submitted.size)
            batch.write("c")
        }
        assertEquals(listOf(listOf("a", "b", "c")), submitted)
    }

    @Test
    fun emptyBlockSubmitsNothing() {
        batch.batch { }
        assertEquals(0, submitted.size)
    }

    @Test
    fun throwingBlockStillSubmitsAndCloses() {
        assertThrows(IllegalStateException::class.java) {
            batch.batch {
                batch.write("a")
                error("abort")
            }
        }
        batch.write("b")
        assertEquals(listOf(listOf("a"), listOf("b")), submitted)
    }

    @Test
    fun writeOfOtherThreadDuringBlockKeepsOrder() {
        val inside = CountDownLatch(1)
        val written = CountDownLatch(1)
        val worker = Thread {
            inside.await(5, TimeUnit.SECONDS)
            batch.write("other")
            written.countDown()
        }
        worker.start()
        batch.batch {
            batch.write("a")
            inside.countDown()
            written.await(5, TimeUnit.SECONDS)
            batch.write("b")
        }
        worker.join(5_000)
        assertEquals(listOf(listOf("a", "other", "b")), submitted)
    }
}
