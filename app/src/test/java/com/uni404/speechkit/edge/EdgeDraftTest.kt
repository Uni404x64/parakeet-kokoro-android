package com.uni404.speechkit.edge

import android.app.ApplicationExitInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeDraftTest {
    @Test fun shortDictationsNeverTouchTheDisk() {
        assertFalse(EdgeDraft.worthKeeping(elapsedMs = 6_000, chunks = 1))
        assertTrue(EdgeDraft.worthKeeping(elapsedMs = 15_000, chunks = 1))
        assertTrue(EdgeDraft.worthKeeping(elapsedMs = 4_000, chunks = 2))
    }

    @Test fun draftRoundTrips() {
        val d = EdgeDraft.Draft(1234, 1_700_000_000_000, 42L, "line one\nline two")
        assertEquals(d, EdgeDraft.parse(EdgeDraft.format(d)))
        val noContinue = d.copy(continueId = null)
        assertEquals(noContinue, EdgeDraft.parse(EdgeDraft.format(noContinue)))
        assertNull(EdgeDraft.parse("pid=1\nupdated=2\ncontinue=\n   "))
        assertNull(EdgeDraft.parse("garbage"))
    }

    @Test fun autopsyBlamesAndroidOnlyForItsOwnKills() {
        assertEquals(EdgeAutopsy.Verdict.OsKill("LMK"), EdgeAutopsy.classify(ApplicationExitInfo.REASON_LOW_MEMORY, 0, null))
        assertEquals(EdgeAutopsy.Verdict.OsKill("LMK"), EdgeAutopsy.classify(ApplicationExitInfo.REASON_SIGNALED, 9, null))
        assertEquals(EdgeAutopsy.Verdict.OsKill("Freezer"), EdgeAutopsy.classify(ApplicationExitInfo.REASON_FREEZER, 0, null))
        assertEquals(EdgeAutopsy.Verdict.OsKill("Memory Limiter"), EdgeAutopsy.classify(ApplicationExitInfo.REASON_OTHER, 0, "killed by MemoryLimiter"))
        assertEquals(EdgeAutopsy.Verdict.AppCrash, EdgeAutopsy.classify(ApplicationExitInfo.REASON_CRASH, 0, null))
        assertEquals(EdgeAutopsy.Verdict.AppCrash, EdgeAutopsy.classify(ApplicationExitInfo.REASON_CRASH_NATIVE, 0, "MemoryLimiter"))
        assertEquals(EdgeAutopsy.Verdict.Unknown, EdgeAutopsy.classify(ApplicationExitInfo.REASON_SIGNALED, 15, null))
        assertEquals(EdgeAutopsy.Verdict.Unknown, EdgeAutopsy.classify(ApplicationExitInfo.REASON_USER_REQUESTED, 0, null))
        assertTrue(EdgeAutopsy.message(EdgeAutopsy.Verdict.AppCrash).startsWith("SpeechKit crashed"))
    }
}
