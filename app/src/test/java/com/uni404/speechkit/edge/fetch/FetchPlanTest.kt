package com.uni404.speechkit.edge.fetch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class FetchPlanTest {
    @Test fun jsonInsideAnAiReply() {
        val reply = """
            Sure, here's what I need:
            ```json
            {"fetch":[{"do":"files","url":"https://github.com/owner/repo"},{"do":"read","url":"https://example.com/a","from":50000},{"do":"links","url":"https://example.com"}]}
            ```
            Thanks!
        """.trimIndent()
        val items = FetchPlan.parse(reply)
        assertEquals(listOf(FetchDo.FILES, FetchDo.READ, FetchDo.LINKS), items.map { it.what })
        assertEquals(50000, items[1].from)
        assertTrue(items.all { it.allowed })
    }

    @Test fun plainLinksAreReadsFromZero() {
        val items = FetchPlan.parse("Look at https://example.com/a, and \"https://example.com/b\". Also (https://en.wikipedia.org/wiki/Foo_(bar)).")
        assertEquals(listOf("https://example.com/a", "https://example.com/b", "https://en.wikipedia.org/wiki/Foo_(bar)"), items.map { it.url })
        assertTrue(items.all { it.what == FetchDo.READ && it.from == 0 })
    }

    @Test fun bracketsComeOffOnlyWhenUnmatched() {
        assertEquals("https://x.org/a", FetchPlan.trimLink("https://x.org/a)"))
        assertEquals("https://x.org/a(1)", FetchPlan.trimLink("https://x.org/a(1)"))
        assertEquals("https://x.org/[a]", FetchPlan.trimLink("https://x.org/[a]"))
        assertEquals("https://x.org/a", FetchPlan.trimLink("https://x.org/a],"))
        assertEquals("https://x.org/a", FetchPlan.trimLink("https://x.org/a'\","))
    }

    @Test fun otherSchemesAndLocalAddressesAreShownButBlocked() {
        val items = FetchPlan.parse("intent://scan#Intent;end reddit://r/x http://example.com https://localhost/a https://192.168.1.5/ https://10.0.0.1 https://[::1]/ https://2130706433/ https://example.com/ok")
        val allowed = items.filter { it.allowed }.map { it.url }
        assertEquals(listOf("https://example.com/ok"), allowed)
        assertTrue(items.size >= 8)
    }

    @Test fun unknownActionIsBlocked() {
        val items = FetchPlan.parse("""{"fetch":[{"do":"delete","url":"https://example.com"}]}""")
        assertEquals(1, items.size)
        assertFalse(items[0].allowed)
    }

    @Test fun nextSliceJsonRoundTrips() {
        val j = FetchPlan.request(FetchDo.READ, "https://example.com/a?b=1", 50000)
        assertEquals("""{"fetch":[{"do":"read","url":"https://example.com/a?b=1","from":50000}]}""", j)
        val back = FetchPlan.parse(j).single()
        assertEquals(50000, back.from)
    }

    @Test fun guard() {
        assertNull(FetchGuard.problem("https://github.com/x/y"))
        assertNotNull(FetchGuard.problem("https://user:pw@example.com/"))
        assertNotNull(FetchGuard.problem("https://printer/"))
        assertNotNull(FetchGuard.problem("https://nas.local/"))
        assertTrue(FetchGuard.isPrivate(InetAddress.getByName("100.64.1.1")))
        assertTrue(FetchGuard.isPrivate(InetAddress.getByName("::ffff:192.168.0.1")))
        assertTrue(FetchGuard.isPrivate(InetAddress.getByName("fd00::1")))
        assertFalse(FetchGuard.isPrivate(InetAddress.getByName("140.82.112.3")))
        // A public name that resolves to a private address is refused.
        assertNotNull(FetchGuard.resolvePublic("https://evil.example/") { arrayOf(InetAddress.getByName("127.0.0.1")) })
        assertNull(FetchGuard.resolvePublic("https://ok.example/") { arrayOf(InetAddress.getByName("93.184.216.34")) })
    }
}
