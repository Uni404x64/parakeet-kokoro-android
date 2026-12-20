package com.uni404.speechkit.clip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuietSnapTest {
    private val loud = 0.5f
    private val quiet = 0.001f // about −60 dB

    @Test fun snapsToTheQuietestSpotNearby() {
        // 50 ms slices; loud everywhere except a gap at slices 12 and 13 (13 is the quietest).
        val env = FloatArray(40) { loud }.also { it[12] = 0.005f; it[13] = quiet }
        assertEquals(13L * 50 + 25, QuietSnap.snap(env, 50, 11L * 50 + 10, 2000))
    }

    @Test fun leavesItAloneWithNoQuietSpotInReach() {
        val env = FloatArray(40) { loud }.also { it[30] = quiet }
        assertNull(QuietSnap.snap(env, 50, 10L * 50, 2000))
    }

    @Test fun leavesItAloneWhenAlreadyQuietOrOutOfRange() {
        val env = FloatArray(40) { quiet }
        assertNull(QuietSnap.snap(env, 50, 500, 2000))
        assertNull(QuietSnap.snap(env, 50, 99_999, 2000))
        assertNull(QuietSnap.snap(FloatArray(0), 50, 0, 2000))
    }

    @Test fun tiePicksTheClosestAndNeverLeavesTheSource() {
        val env = FloatArray(10) { loud }.also { it[0] = quiet; it[4] = quiet }
        assertEquals(4L * 50 + 25, QuietSnap.snap(env, 50, 3L * 50, 450))
        val edge = FloatArray(4) { loud }.also { it[3] = quiet }
        assertEquals(170L, QuietSnap.snap(edge, 50, 100, 170)) // clamped to the source's end
    }
}
