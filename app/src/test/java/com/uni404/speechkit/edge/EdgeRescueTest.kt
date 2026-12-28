package com.uni404.speechkit.edge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeRescueTest {
    @Test fun roundTripKeepsNewlines() {
        val text = "first line\nsecond line\n"
        val d = EdgeRescue.decode(EdgeRescue.encode(1234L, text))!!
        assertEquals(1234L, d.first)
        assertEquals(text, d.second)
    }

    @Test fun damagedFileReadsAsNothing() {
        assertNull(EdgeRescue.decode(""))
        assertNull(EdgeRescue.decode("no time here"))
        assertNull(EdgeRescue.decode("abc\nwords"))
    }

    @Test fun goneAfter24Hours() {
        val now = 100L * 3600 * 1000
        assertFalse(EdgeRescue.expired(now - 23L * 3600 * 1000, now))
        assertTrue(EdgeRescue.expired(now - 25L * 3600 * 1000, now))
        // A clock set back past the save time doesn't keep it forever.
        assertTrue(EdgeRescue.expired(now + 3600_000, now))
    }
}
