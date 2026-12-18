package com.uni404.speechkit.engine

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/** The downloaded file didn't match its published SHA-256. The partial file is already gone. */
class ChecksumMismatch(name: String) :
    IOException("$name arrived damaged (its checksum didn't match), so it was thrown away. Tap Try again to download it fresh.")

/**
 * Resumable, checksum-verified download into a .part file. Plain JVM code (no Android), so
 * the resume and cleanup rules are covered by unit tests.
 *
 * - A .part left by an earlier try is continued with an HTTP Range request.
 * - 206: the server continues where we stopped; the bytes are appended.
 * - 200: the server ignored the Range; the .part is started over from byte 0.
 * - 416: nothing left to send. If the .part already matches the checksum it's done; otherwise
 *   it is deleted and fetched again once from the start.
 * - When the bytes are all there, the SHA-256 is checked. On a mismatch the .part is deleted
 *   and [ChecksumMismatch] is thrown, so the next try starts clean.
 * - Network errors leave the .part in place, so the next try resumes.
 */
object Download {
    class Response(
        val code: Int,
        /** Content-Length of this response, or -1. For a 206 that's what's left, not the whole file. */
        val length: Long,
        val body: InputStream?,
        /** First byte of a 206 response (from Content-Range), or null if not given. */
        val rangeStart: Long? = null,
        val close: () -> Unit = {},
    )

    /** Opens [url], asking for bytes from [from] onward when [from] > 0. */
    fun interface Opener { fun open(url: String, from: Long): Response }

    fun fetch(url: String, part: File, sha256: String, open: Opener, progress: (done: Long, total: Long) -> Unit) {
        val name = url.substringAfterLast('/')
        var restarts = 0
        while (true) {
            val have = if (part.exists()) part.length() else 0L
            val r = open.open(url, have)
            var restart = false
            try {
                when (r.code) {
                    206 -> {
                        if (r.rangeStart != null && r.rangeStart != have) {
                            // The server answered a different range than asked: don't splice it.
                            part.delete(); restart = true
                        } else {
                            val total = if (r.length >= 0) have + r.length else -1L
                            copy(requireNotNull(r.body), part, append = true, start = have, total = total, progress = progress)
                        }
                    }
                    200 -> copy(requireNotNull(r.body), part, append = false, start = 0L, total = r.length, progress = progress)
                    416 -> {
                        if (have > 0 && matches(part, sha256)) { progress(have, have); return }
                        part.delete(); restart = true
                    }
                    else -> throw IOException("HTTP ${r.code} for $name")
                }
            } finally {
                runCatching { r.close() }
            }
            if (restart) {
                if (restarts++ >= 1) throw IOException("The server wouldn't resume $name. Tap Try again.")
                continue
            }
            if (matches(part, sha256)) return
            part.delete()
            throw ChecksumMismatch(name)
        }
    }

    private fun copy(input: InputStream, part: File, append: Boolean, start: Long, total: Long, progress: (Long, Long) -> Unit) {
        var done = start
        var last = start
        FileOutputStream(part, append).use { o ->
            val buf = ByteArray(1 shl 16)
            input.use {
                while (true) {
                    val n = it.read(buf)
                    if (n < 0) break
                    o.write(buf, 0, n)
                    done += n
                    if (done - last > 512 * 1024) { last = done; progress(done, total) }
                }
            }
            o.flush()
            runCatching { o.fd.sync() }
        }
        progress(done, total)
    }

    fun matches(f: File, sha256: String): Boolean = f.exists() && sha256Of(f).equals(sha256, ignoreCase = true)

    fun sha256Of(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s ->
            val buf = ByteArray(1 shl 16)
            while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Startup cleanup: half-unpacked .staging folders are always useless and go. A .part is kept
     * only if it belongs to a download that can still be resumed ([keepParts], by file name).
     */
    fun cleanLeftovers(modelsRoot: File, partsDir: File, keepParts: Set<String>) {
        modelsRoot.listFiles()?.filter { it.name.startsWith(".staging-") }?.forEach { it.deleteRecursively() }
        partsDir.listFiles()?.filter { it.name.endsWith(".part") && it.name !in keepParts }?.forEach { it.delete() }
    }
}
