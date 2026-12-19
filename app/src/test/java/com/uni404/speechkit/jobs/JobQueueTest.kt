package com.uni404.speechkit.jobs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JobQueueTest {
    private data class J(val kind: String, val src: String)
    private fun q() = JobQueue<J>(5) { "${it.kind}:${it.src}" }

    @Test fun acceptsUpToTheCapThenSaysFull() {
        val q = q()
        for (i in 1..5) assertEquals(JobQueue.Offer.Accepted(i), q.offer(J("t", "v$i")))
        assertEquals(JobQueue.Offer.Full, q.offer(J("t", "v6")))
        assertEquals(5, q.size)
    }

    @Test fun sameSourceAndActionIsADuplicateButAnotherActionIsNot() {
        val q = q()
        q.offer(J("transcribe", "a"))
        assertEquals(JobQueue.Offer.Duplicate, q.offer(J("transcribe", "a")))
        assertTrue(q.offer(J("mp3", "a")) is JobQueue.Offer.Accepted)
    }

    @Test fun countsRunTwoOfThreeAndResetWhenEmpty() {
        val q = q()
        val a = J("t", "a"); val b = J("t", "b"); val c = J("t", "c")
        q.offer(a); q.offer(b); q.offer(c)
        assertEquals(1, q.runningNumber); assertEquals(3, q.batchTotal)
        q.done(a)
        assertEquals(2, q.runningNumber)
        q.done(b); q.done(c)
        assertTrue(q.isEmpty)
        q.offer(J("t", "d"))
        assertEquals(1, q.runningNumber); assertEquals(1, q.batchTotal)
    }

    @Test fun aFinishedItemCanBeQueuedAgain() {
        val q = q()
        val a = J("t", "a")
        q.offer(a); q.done(a)
        assertTrue(q.offer(J("t", "a")) is JobQueue.Offer.Accepted)
    }

    @Test fun clearDropsEverything() {
        val q = q()
        q.offer(J("t", "a")); q.offer(J("t", "b"))
        assertEquals(2, q.clear().size)
        assertTrue(q.isEmpty)
        q.done(J("t", "a")) // finishing a cleared item changes nothing
        assertEquals(0, q.batchDone)
    }
}

class LinksTest {
    @Test fun findsTheYouTubeLinkInSharedText() {
        assertEquals("https://youtu.be/abc123", Links.youTubeUrl("Watch this! https://youtu.be/abc123"))
        assertEquals("https://www.youtube.com/watch?v=x1", Links.youTubeUrl("Title (https://www.youtube.com/watch?v=x1)."))
        assertNull(Links.youTubeUrl("https://example.com/video"))
        assertNull(Links.youTubeUrl("no link here"))
    }

    @Test fun fileNamesAreSafe() {
        assertEquals("a b c.mp3", Links.fileName("a/b:c", "mp3"))
        assertEquals("speechkit.mp4", Links.fileName("  ", "mp4"))
        assertEquals(84, Links.fileName("x".repeat(200), "mp3").length)
    }
}

class UpdateCheckTest {
    @Test fun readsBuildTags() {
        assertEquals(66, UpdateCheck.buildOf("build-66"))
        assertNull(UpdateCheck.buildOf("v1.0"))
        assertNull(UpdateCheck.buildOf(null))
    }

    @Test fun comparesAndOnlyOpensOwnReleasePages() {
        assertEquals(UpdateCheck.Result.UpToDate(66), UpdateCheck.compare(66, "build-66", null))
        assertEquals(UpdateCheck.Result.UpToDate(70), UpdateCheck.compare(70, "build-66", null))
        val newer = UpdateCheck.compare(66, "build-70", "https://evil.example/apk") as UpdateCheck.Result.Newer
        assertEquals("https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-70", newer.url)
        val ok = UpdateCheck.compare(66, "build-70", "https://github.com/Uni404x64/parakeet-kokoro-android/releases/tag/build-70")
        assertEquals(70, (ok as UpdateCheck.Result.Newer).build)
    }
}
