package com.uni404.speechkit.edge.fetch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FetchTextTest {
    @Test fun shortTextIsWhole() {
        assertEquals("hello", FetchText.slice("hello", 0, FetchDo.READ, "https://x.org"))
    }

    @Test fun longTextEndsWithRangeAndNextJson() {
        val text = "a".repeat(120_000)
        val s = FetchText.slice(text, 0, FetchDo.READ, "https://x.org/p")
        assertTrue(s.contains("[Truncated: showing 0–50000 of 120000 chars]"))
        assertTrue(s.contains("""{"fetch":[{"do":"read","url":"https://x.org/p","from":50000}]}"""))
        val last = FetchText.slice(text, 100_000, FetchDo.READ, "https://x.org/p")
        assertTrue(last.contains("[End: showing 100000–120000 of 120000 chars]"))
        assertTrue(FetchText.slice(text, 200_000, FetchDo.READ, "https://x.org/p").startsWith("[Nothing"))
    }

    @Test fun linksDedupedSameSiteFirstCapped() {
        val raw = listOf(
            PageLink("Other", "https://other.org/a"),
            PageLink("Home", "https://www.x.org/"),
            PageLink("Home again", "https://www.x.org/#top"),
            PageLink("Insecure", "http://x.org/old"),
            PageLink("Sub", "https://docs.x.org/guide"),
        ) + (1..200).map { PageLink("n$it", "https://x.org/n$it") }
        val l = FetchText.cleanLinks(raw, "https://x.org/page")
        assertEquals(150, l.size)
        assertEquals("https://www.x.org/", l[0].url)
        assertTrue(l.none { it.url.startsWith("http://") })
        assertTrue(l.count { it.url == "https://www.x.org/" } == 1)
    }

    @Test fun github() {
        assertEquals("Uni404x64" to "parakeet-kokoro-android", FetchText.repoOf("https://github.com/Uni404x64/parakeet-kokoro-android/tree/main/app"))
        assertNull(FetchText.repoOf("https://gitlab.com/a/b"))
        assertEquals("https://github.com/o/r/raw/HEAD/app/src/A.kt", FetchText.rawOf("https://github.com/o/r/blob/HEAD/app/src/A.kt"))
        assertNull(FetchText.rawOf("https://github.com/o/r/tree/HEAD/app"))
        val json = """{"sha":"x","tree":[{"path":"README.md","type":"blob","size":12},{"path":"app","type":"tree"},{"path":"app/A.kt","type":"blob","size":3400}],"truncated":true}"""
        val list = FetchText.fileList(json, "o", "r")
        assertTrue(list.contains("2 files"))
        assertTrue(list.contains("app/A.kt (3400 bytes)"))
        assertTrue(list.contains("truncated"))
        assertTrue(list.contains("https://github.com/o/r/blob/HEAD/<path>"))
    }

    @Test fun promptIsShort() {
        assertTrue(FetchText.PROMPT.split(Regex("\\s+")).size < 150)
        assertTrue(FetchPlan.parse(FetchText.PROMPT).map { it.what }.containsAll(FetchDo.entries))
    }

    @Test fun chunksCutAtLinesAndKeepEverything() {
        val text = (1..20_000).joinToString("\n") { "line $it with some words" }
        val parts = FetchText.chunks(text, 50_000)
        assertEquals(text, parts.joinToString(""))
        assertTrue(parts.all { it.length <= 50_000 })
        assertTrue(parts.dropLast(1).all { it.endsWith("\n") })
        val emoji = "😀".repeat(30_000)
        val e = FetchText.chunks(emoji, 50_001)
        assertEquals(emoji, e.joinToString(""))
        assertTrue(e.all { !it.first().isLowSurrogate() })
    }

    @Test fun stuckPages() {
        assertTrue(FetchText.looksStuck("Just a moment...", "Checking your browser", false))
        assertTrue(FetchText.looksStuck("Sign in to GitHub", "Username Password", true))
        assertTrue(!FetchText.looksStuck("A long article", "word ".repeat(5000), false))
        assertTrue(!FetchText.looksStuck("Reddit thread", "A post about login screens. " + "reply ".repeat(2000), false))
    }

    @Test fun copyPartsOnlyPastTheLimit() {
        assertEquals(1, com.uni404.speechkit.edge.FetchActions.copyParts("x".repeat(250_000)).size)
        val big = "line\n".repeat(120_000)
        val parts = com.uni404.speechkit.edge.FetchActions.copyParts(big)
        assertTrue(parts.size >= 3)
        assertEquals(big, parts.joinToString(""))
    }
}
