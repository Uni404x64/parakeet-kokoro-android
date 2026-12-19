package com.uni404.speechkit.clip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TimelineMathTest {
    private val dur = 42L * 60_000 + 57_000 // the 41:57 video from the bug report, give or take
    private val w = 1080f

    @Test fun spanLimits() {
        assertEquals(6_442L, TimelineMath.minSpan(dur)) // 1/400 of a long source
        assertEquals(2_000L, TimelineMath.minSpan(60_000))
        assertEquals(500L, TimelineMath.minSpan(500)) // never more than the source
        assertEquals(dur, TimelineMath.zoom(dur, 0.1f, dur))
        assertEquals(TimelineMath.minSpan(dur), TimelineMath.zoom(10_000, 100f, dur))
        assertEquals(30_000L, TimelineMath.zoom(60_000, 2f, dur))
        assertEquals(60_000L, TimelineMath.zoom(60_000, 0f, dur))
    }

    @Test fun zoomKeepsThePlayheadTimeUnderTheCentre() {
        val centre = 1_234_567L
        for (span in listOf(dur, 600_000L, 20_000L)) {
            val z = TimelineMath.zoom(span, 1.7f, dur)
            assertTrue(abs(TimelineMath.msAt(w / 2, w, centre, z) - centre) <= 1L)
        }
    }

    @Test fun msAndXRoundTrip() {
        val centre = 500_000L; val span = 30_000L
        for (x in listOf(0f, 100f, 540f, 1079f)) {
            val ms = TimelineMath.msAt(x, w, centre, span)
            assertTrue(abs(TimelineMath.xOf(ms, w, centre, span) - x) < 0.5f)
        }
        assertEquals(485_000L, TimelineMath.msAt(0f, w, centre, span))
    }

    @Test fun scrubFollowsTheFingerAndClampsAtBothEnds() {
        // Finger moves right across the whole strip: the time under the playhead goes back one span.
        assertEquals(470_000L, TimelineMath.scrub(500_000, w, w, 30_000, dur))
        assertEquals(0L, TimelineMath.scrub(1_000, w, w, 30_000, dur))
        assertEquals(dur, TimelineMath.scrub(dur - 1_000, -w, w, 30_000, dur))
        assertTrue(TimelineMath.flingMsPerSec(1000f, w, 30_000) < 0f)
    }

    @Test fun edgePanOnlyAtTheEdgesAndFasterDeeper() {
        assertEquals(0L, TimelineMath.edgePan(540f, w, 30_000))
        assertTrue(TimelineMath.edgePan(50f, w, 30_000) < 0)
        assertTrue(TimelineMath.edgePan(1070f, w, 30_000) > 0)
        assertTrue(TimelineMath.edgePan(0f, w, 30_000) < TimelineMath.edgePan(80f, w, 30_000))
    }

    @Test fun rulerStepLeavesRoomForLabels() {
        val step = TimelineMath.rulerStep(60_000, w, 150f)
        assertTrue(step * w / 60_000 >= 150f)
        assertEquals(10_000L, step)
        assertEquals(100L, TimelineMath.rulerStep(2_000, w, 40f))
        assertEquals(3_600_000L, TimelineMath.rulerStep(100L * 3_600_000, w, 150f))
    }

    @Test fun tilesGetFinerAsYouZoomAndLevel0MatchesTheLoadStrip() {
        assertEquals(0, TimelineMath.tileLevel(dur, dur, w, 200f))
        val deep = TimelineMath.tileLevel(dur, 20_000, w, 200f)
        assertTrue(deep > 0)
        assertTrue(TimelineMath.tileMs(dur, deep) <= 20_000L * 200f / w)
        // The 10 load-time frames are taken at the middle of each tenth, the same as level 0.
        assertEquals(dur * 3 / (2 * 10), TimelineMath.tileFrameMs(dur, 0, 1))
        val r = TimelineMath.visibleTiles(dur, deep, 600_000, 20_000)
        assertTrue(!r.isEmpty())
        val t = TimelineMath.tileMs(dur, deep)
        assertTrue(r.first * t <= 590_000 && (r.last + 1) * t >= 610_000)
        assertEquals(0, TimelineMath.visibleTiles(dur, 0, 0, dur).first)
        assertEquals(9, TimelineMath.visibleTiles(dur, 0, dur, dur).last)
    }
}
