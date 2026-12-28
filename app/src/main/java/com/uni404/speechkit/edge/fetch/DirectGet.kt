package com.uni404.speechkit.edge.fetch

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** A fetch step that can't go ahead, with the reason shown in the bundle. */
class FetchBlocked(reason: String) : IOException(reason)

/**
 * Plain HTTPS downloads (GitHub's file list and raw files), never through the WebView. Every
 * hop, redirects included, passes [FetchGuard] first; the WebView's github.com cookies go to
 * github.com itself only, never to the host a redirect points to.
 */
internal object DirectGet {
    const val UA = "SpeechKit404-EdgeFetch"
    const val MAX_BYTES = 16 shl 20
    private const val MAX_HOPS = 10

    class Result(val code: Int, val url: String, val type: String?, val body: ByteArray, val cut: Boolean)

    fun get(url: String, githubCookie: String?, accept: String?, cancelled: () -> Boolean): Result {
        var u = url
        for (hop in 0..MAX_HOPS) {
            if (cancelled()) throw kotlinx.coroutines.CancellationException("Cancelled")
            FetchGuard.resolvePublic(u)?.let { throw FetchBlocked(it) }
            val c = URL(u).openConnection() as? HttpsURLConnection ?: throw FetchBlocked("Only https:// links are fetched")
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 15_000
                c.readTimeout = 30_000
                c.setRequestProperty("User-Agent", UA)
                accept?.let { c.setRequestProperty("Accept", it) }
                val host = URI(u).host.orEmpty().lowercase()
                if (githubCookie != null && host == "github.com") c.setRequestProperty("Cookie", githubCookie)
                val code = c.responseCode
                if (code in 300..399) {
                    val loc = c.getHeaderField("Location") ?: throw IOException("A redirect with no address")
                    u = runCatching { URI(u).resolve(loc.trim()).toString() }.getOrElse { throw FetchBlocked("A redirect to an address that isn't valid") }
                    continue
                }
                val stream = (if (code >= 400) c.errorStream else c.inputStream) ?: return Result(code, u, c.contentType, ByteArray(0), false)
                val out = ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                var cut = false
                stream.use { s ->
                    while (true) {
                        if (cancelled()) throw kotlinx.coroutines.CancellationException("Cancelled")
                        val n = s.read(buf)
                        if (n < 0) break
                        if (out.size() + n > MAX_BYTES) { out.write(buf, 0, MAX_BYTES - out.size()); cut = true; break }
                        out.write(buf, 0, n)
                    }
                }
                return Result(code, u, c.contentType, out.toByteArray(), cut)
            } finally {
                c.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }

    /** Text, not a picture, archive or other binary file. */
    fun isText(type: String?, body: ByteArray): Boolean {
        val t = type?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (t.startsWith("image/") || t.startsWith("audio/") || t.startsWith("video/") || t.startsWith("font/")) return false
        if (t in setOf("application/pdf", "application/zip", "application/gzip", "application/x-tar", "application/vnd.android.package-archive")) return false
        val probe = minOf(body.size, 8000)
        for (i in 0 until probe) if (body[i].toInt() == 0) return false
        return true
    }
}
