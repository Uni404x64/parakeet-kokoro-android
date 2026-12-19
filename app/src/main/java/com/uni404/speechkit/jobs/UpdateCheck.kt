package com.uni404.speechkit.jobs

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Settings → Check for updates. Asks GitHub for the latest release, only when tapped (no
 * background checks), and never installs anything: a newer build opens its release page.
 */
object UpdateCheck {
    const val REPO = "Uni404x64/parakeet-kokoro-android"
    private const val API = "https://api.github.com/repos/$REPO/releases/latest"
    const val RELEASES = "https://github.com/$REPO/releases"

    sealed interface Result {
        data class UpToDate(val build: Int) : Result
        data class Newer(val build: Int, val url: String) : Result
    }

    /** "build-66" -> 66, anything else -> null. */
    fun buildOf(tag: String?): Int? {
        val t = tag?.trim() ?: return null
        return if (t.startsWith("build-")) t.removePrefix("build-").toIntOrNull() else null
    }

    /** Only ever open this repository's own release pages. */
    fun safePage(url: String?, build: Int): String =
        url?.takeIf { it.startsWith("$RELEASES/") } ?: "$RELEASES/tag/build-$build"

    fun compare(current: Int, latestTag: String?, latestUrl: String?): Result {
        val latest = buildOf(latestTag) ?: throw IllegalStateException("GitHub didn't say which build is newest")
        return if (latest > current) Result.Newer(latest, safePage(latestUrl, latest)) else Result.UpToDate(current)
    }

    /** Network call: run off the main thread. Throws with a short reason on failure. */
    fun check(current: Int): Result {
        val conn = URL(API).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "SpeechKit404")
            when (val code = conn.responseCode) {
                200 -> {}
                403, 429 -> throw IllegalStateException("GitHub is limiting requests right now. Try again in a while.")
                404 -> throw IllegalStateException("No release found on GitHub.")
                else -> throw IllegalStateException("GitHub answered $code.")
            }
            val o = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            return compare(current, o.optString("tag_name"), o.optString("html_url"))
        } finally {
            conn.disconnect()
        }
    }
}
