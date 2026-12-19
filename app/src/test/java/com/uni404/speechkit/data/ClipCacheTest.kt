package com.uni404.speechkit.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ClipCacheTest {
    private val hour = 3600_000L

    private fun cache(): Pair<ClipCache, File> {
        val tmp = Files.createTempDirectory("cc").toFile()
        return ClipCache(File(tmp, "clip_cache")) to tmp
    }

    private fun src(tmp: File, name: String, bytes: Int): File =
        File(tmp, name).apply { writeBytes(ByteArray(bytes)) }

    @Test fun sameVideoIdAndQualityIsOneEntryWhateverTheLinkLooksLike() {
        assertEquals(ClipCache.id("https://youtu.be/dQw4w9WgXcQ", "P1080"), ClipCache.id("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=5", "P1080"))
        assertTrue(ClipCache.id("https://youtu.be/dQw4w9WgXcQ", "P1080") != ClipCache.id("https://youtu.be/dQw4w9WgXcQ", "P720"))
        assertEquals("dQw4w9WgXcQ", ClipCache.videoId("https://youtube.com/shorts/dQw4w9WgXcQ?si=x"))
    }

    @Test fun putMovesTheFileInAndFindReturnsIt() {
        val (c, tmp) = cache()
        val s = src(tmp, "dl.mp4", 1000)
        val e = c.put("https://youtu.be/dQw4w9WgXcQ", "Title", "P1080", s, now = 10 * hour)
        assertTrue(!s.exists())
        assertEquals(1000L, e.bytes)
        assertNotNull(c.find("https://www.youtube.com/watch?v=dQw4w9WgXcQ", "P1080"))
        assertNull(c.find("https://youtu.be/dQw4w9WgXcQ", "P720"))
        assertEquals(e.id, c.idOf(e.file))
        assertNull(c.idOf(File(tmp, "elsewhere/video.mp4")))
    }

    @Test fun twentyFourHoursCountsFromTheLastOpen() {
        val (c, tmp) = cache()
        val a = c.put("https://youtu.be/aaaaaaaaaaa", "A", "P720", src(tmp, "a.mp4", 10), now = 0)
        c.put("https://youtu.be/bbbbbbbbbbb", "B", "P720", src(tmp, "b.mp4", 10), now = 0)
        c.touch(a.id, now = 20 * hour)
        val gone = c.prune(now = 30 * hour, keep = ClipCache.Keep.DAY, maxBytes = Long.MAX_VALUE, protect = null)
        assertEquals(listOf("B"), gone.map { it.title })
        assertEquals(listOf("A"), c.entries().map { it.title })
    }

    @Test fun sizeCapDropsTheLeastRecentlyOpenedButNeverTheLoadedOne() {
        val (c, tmp) = cache()
        val a = c.put("https://youtu.be/aaaaaaaaaaa", "A", "P720", src(tmp, "a.mp4", 600), now = 1)
        c.put("https://youtu.be/bbbbbbbbbbb", "B", "P720", src(tmp, "b.mp4", 600), now = 2)
        c.put("https://youtu.be/ccccccccccc", "C", "P720", src(tmp, "c.mp4", 600), now = 3)
        // A is the oldest but loaded in Clip, so B goes instead, then the total fits.
        val gone = c.prune(now = 4, keep = ClipCache.Keep.FULL, maxBytes = 1300, protect = a.id)
        assertEquals(listOf("B"), gone.map { it.title })
        assertEquals(setOf("A", "C"), c.entries().map { it.title }.toSet())
    }

    @Test fun offClearsAllButTheLoadedOne() {
        val (c, tmp) = cache()
        val a = c.put("https://youtu.be/aaaaaaaaaaa", "A", "P720", src(tmp, "a.mp4", 10), now = 1)
        c.put("https://youtu.be/bbbbbbbbbbb", "B", "P720", src(tmp, "b.mp4", 10), now = 2)
        val gone = c.prune(now = 3, keep = ClipCache.Keep.OFF, maxBytes = Long.MAX_VALUE, protect = a.id)
        assertEquals(listOf("B"), gone.map { it.title })
        assertEquals(listOf("A"), c.clear(protect = null).map { it.title })
        assertEquals(0L, c.usedBytes())
    }

    @Test fun capAlwaysLeavesOneGigabyteFree() {
        assertEquals(2_000_000_000L, ClipCache.effectiveMax(2_000_000_000L, 500_000_000L, 10_000_000_000L))
        assertEquals(1_000_000_000L, ClipCache.effectiveMax(5_000_000_000L, 500_000_000L, 1_500_000_000L))
        assertEquals(0L, ClipCache.effectiveMax(5_000_000_000L, 0L, 200_000_000L))
    }
}

class MediaIndexTest {
    @Test fun savedAndGoneSurviveAReload() {
        val f = File(Files.createTempDirectory("mi").toFile(), "media-meta.json")
        val a = MediaIndex(f)
        a.putSaved(MediaIndex.Saved(42, "https://youtu.be/x", "Title", "P720", "share", 1))
        a.addGone(MediaIndex.Gone("https://youtu.be/y", "Old", "P1080", 2))
        a.addGone(MediaIndex.Gone("https://youtu.be/y", "Old again", "P1080", 3)) // same link + quality: one entry
        val b = MediaIndex(f)
        assertEquals("P720", b.saved()[42]?.quality)
        assertEquals(listOf("Old again"), b.gone().map { it.title })
        b.removeGone("https://youtu.be/y", "P1080")
        b.removeSaved(42)
        val c = MediaIndex(f)
        assertTrue(c.gone().isEmpty())
        assertTrue(c.saved().isEmpty())
    }

    @Test fun damagedFileIsSetAsideNotOverwritten() {
        val dir = Files.createTempDirectory("mi").toFile()
        val f = File(dir, "media-meta.json").apply { writeText("{broken") }
        val m = MediaIndex(f)
        assertTrue(m.saved().isEmpty())
        assertTrue(dir.listFiles()!!.any { it.name.startsWith("media-meta.json.damaged-") })
    }
}
