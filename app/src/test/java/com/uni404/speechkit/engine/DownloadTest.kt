package com.uni404.speechkit.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

class DownloadTest {
    @get:Rule val tmp = TemporaryFolder()

    private val data = ByteArray(300_000) { (it * 31 % 251).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
    private val url = "https://example.invalid/model.tar.bz2"

    /** A fake server: records the Range asked for and answers with [answer]. */
    private class Server(val answer: (from: Long) -> Download.Response) : Download.Opener {
        val asked = mutableListOf<Long>()
        override fun open(url: String, from: Long): Download.Response { asked += from; return answer(from) }
    }

    private fun ok(bytes: ByteArray) = Download.Response(200, bytes.size.toLong(), ByteArrayInputStream(bytes))
    private fun partial(from: Long) = Download.Response(
        206, data.size - from, ByteArrayInputStream(data, from.toInt(), data.size - from.toInt()), from,
    )

    @Test fun resumesWith206AndAppends() {
        val part = File(tmp.root, "m.part").apply { writeBytes(data.copyOf(120_000)) }
        val server = Server { from -> partial(from) }
        var lastDone = 0L
        Download.fetch(url, part, sha, server) { done, _ -> lastDone = done }
        assertEquals(listOf(120_000L), server.asked)
        assertArrayEquals(data, part.readBytes())
        assertEquals(data.size.toLong(), lastDone) // progress counts the bytes already there
    }

    @Test fun serverIgnoringRangeStartsOver() {
        val part = File(tmp.root, "m.part").apply { writeBytes(ByteArray(5000) { 7 }) }
        Download.fetch(url, part, sha, Server { ok(data) }) { _, _ -> }
        assertArrayEquals(data, part.readBytes())
    }

    @Test fun completePartAnd416IsAccepted() {
        val part = File(tmp.root, "m.part").apply { writeBytes(data) }
        Download.fetch(url, part, sha, Server { Download.Response(416, -1, null) }) { _, _ -> }
        assertArrayEquals(data, part.readBytes())
    }

    @Test fun badPartAnd416RestartsFromZero() {
        val part = File(tmp.root, "m.part").apply { writeBytes(ByteArray(data.size) { 1 }) }
        val server = Server { from -> if (from > 0) Download.Response(416, -1, null) else ok(data) }
        Download.fetch(url, part, sha, server) { _, _ -> }
        assertEquals(listOf(data.size.toLong(), 0L), server.asked)
        assertArrayEquals(data, part.readBytes())
    }

    @Test fun checksumMismatchDeletesThePart() {
        val part = File(tmp.root, "m.part")
        val bad = data.copyOf().also { it[1000] = (it[1000] + 1).toByte() }
        try {
            Download.fetch(url, part, sha, Server { ok(bad) }) { _, _ -> }
            fail("expected ChecksumMismatch")
        } catch (e: ChecksumMismatch) { /* expected */ }
        assertFalse(part.exists())
    }

    @Test fun networkErrorKeepsThePartForResume() {
        val part = File(tmp.root, "m.part")
        val dying = object : InputStream() {
            var n = 0
            override fun read(): Int = if (n < 70_000) data[n++].toInt() and 0xff else throw IOException("connection reset")
        }
        try {
            Download.fetch(url, part, sha, Server { Download.Response(200, data.size.toLong(), dying) }) { _, _ -> }
            fail("expected IOException")
        } catch (e: IOException) {
            assertFalse(e is ChecksumMismatch)
        }
        assertEquals(70_000L, part.length())
        // and the next try resumes from there
        val server = Server { from -> partial(from) }
        Download.fetch(url, part, sha, server) { _, _ -> }
        assertEquals(listOf(70_000L), server.asked)
        assertArrayEquals(data, part.readBytes())
    }

    @Test fun cleanupKeepsResumablePartsOnly() {
        val models = tmp.newFolder("models")
        val cache = tmp.newFolder("cache")
        File(models, ".staging-parakeet").apply { mkdirs(); File(this, "x").writeText("half") }
        File(models, "kokoro").mkdirs()
        val keep = File(cache, "parakeet-6fc4426b54aa.part").apply { writeText("resume me") }
        val stale = File(cache, "parakeet-000000000000.part").apply { writeText("old version") }
        val other = File(cache, "notes.txt").apply { writeText("not ours") }
        Download.cleanLeftovers(models, cache, setOf(keep.name))
        assertFalse(File(models, ".staging-parakeet").exists())
        assertTrue(File(models, "kokoro").exists())
        assertTrue(keep.exists())
        assertFalse(stale.exists())
        assertTrue(other.exists())
    }
}
