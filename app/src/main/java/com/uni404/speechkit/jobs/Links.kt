package com.uni404.speechkit.jobs

/** Finding a YouTube link in shared text (plain JVM, unit tested). */
object Links {
    private val youtube = Regex("(youtube\\.com|youtu\\.be)/", RegexOption.IGNORE_CASE)
    private val url = Regex("https?://\\S+")

    fun looksLikeYouTube(s: String) = youtube.containsMatchIn(s)

    /** The first web address in [s] (apps often share "Title https://…"), or [s] trimmed. */
    fun extractUrl(s: String) = url.find(s)?.value?.trimEnd('.', ',', ')', '"', '\'') ?: s.trim()

    /** The YouTube link in [s], or null. */
    fun youTubeUrl(s: String): String? =
        url.findAll(s).map { it.value.trimEnd('.', ',', ')', '"', '\'') }.firstOrNull { looksLikeYouTube(it) }

    /** A file name made from a video title: no path characters, not too long. */
    fun fileName(title: String, ext: String): String {
        val base = title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(80)
        return (base.ifBlank { "speechkit" }) + "." + ext
    }
}
