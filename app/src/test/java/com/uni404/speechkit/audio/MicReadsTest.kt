package com.uni404.speechkit.audio

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class MicReadsTest {
    @Test fun samplesPassStraightThrough() = runBlocking {
        val reads = MicReads { fail("no reopen for good reads"); false }
        assertEquals(512, reads.read { 512 })
    }

    @Test fun zerosKeepTheSessionOpenAndWait() = runBlocking {
        val reads = MicReads { fail("zeros are not an error"); false }
        val start = System.nanoTime()
        repeat(6) { assertEquals(0, reads.read { 0 }) }
        val ms = (System.nanoTime() - start) / 1_000_000
        // The first zero is free, the next five each wait about 20 ms instead of spinning.
        assertTrue("waited $ms ms", ms >= 5 * MicReads.ZERO_WAIT_MS - 5)
        assertEquals(256, reads.read { 256 })
    }

    @Test fun anErrorReopensOnceThenStops() = runBlocking {
        var reopens = 0
        val reads = MicReads { reopens++; true }
        assertEquals(0, reads.read { -3 })
        assertEquals(1, reopens)
        assertEquals(100, reads.read { 100 })
        try { reads.read { -6 }; fail("second error must stop") } catch (_: MicStoppedException) {}
        assertEquals(1, reopens)
    }

    @Test fun aFailedReopenStops() = runBlocking {
        val reads = MicReads { throw IllegalStateException("no mic") }
        try { reads.read { -1 }; fail("must stop") } catch (_: MicStoppedException) {}
    }
}
