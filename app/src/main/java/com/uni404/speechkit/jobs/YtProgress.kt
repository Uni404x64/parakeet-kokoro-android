package com.uni404.speechkit.jobs

/**
 * Reads yt-dlp's output lines (plain JVM, unit tested). The download options print TITLE=,
 * FORMAT=, SIZE= and SIZES= lines before the download and "[download]  42.0% ..." progress
 * lines while it runs. A video plus a separate audio stream downloads one after the other, so
 * the percentage starts over for the second one; this turns that into one overall figure.
 */
class YtProgress {
    enum class Phase { DOWNLOAD, POST }

    var title: String? = null; private set
    /** How many streams yt-dlp will download (2 for "137+140"). */
    var streams = 1; private set
    var phase = Phase.DOWNLOAD; private set
    private var stream = 0
    private var lastPct = -1f
    private var sizeTop = 0L
    private var sizeParts = 0L
    private var sawSize = false

    /** Bytes yt-dlp expects to download, or null when it didn't say (NA). */
    val sizeBytes: Long?
        get() = when {
            sizeParts > 0 -> sizeParts
            sizeTop > 0 -> sizeTop
            else -> null
        }

    /** True once a SIZE line came in, even if it said NA, so the space check can run. */
    val sizeKnownOrNa get() = sawSize

    /** Overall 0..1, or -1 before any progress. */
    var fraction = -1f; private set

    /** Feeds one line; returns true if something the notification shows changed. */
    fun feed(raw: String): Boolean {
        val line = raw.trim()
        when {
            line.startsWith("TITLE=") -> {
                val t = line.removePrefix("TITLE=").trim()
                if (t.isNotEmpty() && t != "NA" && t != title) { title = t; return true }
                return false
            }
            line.startsWith("FORMAT=") -> {
                val f = line.removePrefix("FORMAT=")
                streams = (f.count { it == '+' } + 1).coerceAtLeast(1)
                return false
            }
            line.startsWith("SIZES=") -> {
                sawSize = true
                sizeParts += numbers(line.removePrefix("SIZES=")).sum()
                return false
            }
            line.startsWith("SIZE=") -> {
                sawSize = true
                sizeTop += numbers(line.removePrefix("SIZE=")).sum()
                return false
            }
            line.startsWith("[Merger]") || line.startsWith("[ExtractAudio]") || line.startsWith("[FixupM3u8]") -> {
                if (phase != Phase.POST) { phase = Phase.POST; return true }
                return false
            }
        }
        val m = PCT.find(line) ?: return false
        val pct = m.groupValues[1].toFloatOrNull() ?: return false
        // The percentage starting over means the next stream (audio after video).
        if (lastPct >= 0f && pct + 30f < lastPct) {
            stream++
            if (stream >= streams) streams = stream + 1
        }
        lastPct = pct
        val p = (pct / 100f).coerceIn(0f, 1f)
        val overall = if (streams >= 2) {
            if (stream == 0) p * 0.85f else 0.85f + p * 0.10f
        } else p * 0.95f
        val before = fraction
        fraction = maxOf(fraction, overall)
        if (pct >= 100f && stream >= streams - 1 && phase != Phase.POST) { phase = Phase.POST; return true }
        return (fraction * 100).toInt() != (before * 100).toInt()
    }

    private fun numbers(s: String): List<Long> =
        NUM.findAll(s).mapNotNull { it.value.toDoubleOrNull()?.toLong() }.filter { it > 0 }.toList()

    companion object {
        private val PCT = Regex("""^\[download]\s+(\d+(?:\.\d+)?)%""")
        private val NUM = Regex("""\d+(?:\.\d+)?""")
    }
}

/** Stall and time-limit rules for a running share job (plain JVM, unit tested). */
object Watchdog {
    const val DOWNLOAD_SILENCE_MS = 2 * 60_000L
    const val POST_SILENCE_MS = 5 * 60_000L
    const val HARD_CAP_MS = 3 * 60 * 60_000L

    /** Why the job should be stopped now, or null if it's fine. */
    fun verdict(now: Long, startedAt: Long, lastActivity: Long, phase: YtProgress.Phase, downloading: Boolean): String? {
        if (now - startedAt > HARD_CAP_MS) return "It ran for more than 3 hours, so it was stopped."
        val idle = now - lastActivity
        return when {
            downloading && phase == YtProgress.Phase.DOWNLOAD && idle > DOWNLOAD_SILENCE_MS ->
                "Download stalled: no data from YouTube for 2 minutes."
            idle > POST_SILENCE_MS ->
                if (downloading) "Stalled while finishing the file (no progress for 5 minutes)."
                else "Stalled: no progress for 5 minutes."
            else -> null
        }
    }

    /** Free space needed in the cache: 3x the download (streams + merge + copy), 2 GB when unknown. */
    fun spaceNeeded(sizeBytes: Long?): Long = if (sizeBytes != null && sizeBytes > 0) sizeBytes * 3 else 2L * 1024 * 1024 * 1024
}

/** Where to look for the saved file, as plain descriptions of intents (plain JVM, unit tested). */
object FolderTargets {
    data class Target(
        val action: String,
        val data: String? = null,
        val type: String? = null,
        val pkg: String? = null,
        val extras: Map<String, String> = emptyMap(),
        /** Open the phone's Files app (Intent.makeMainSelectorActivity with CATEGORY_APP_FILES). */
        val filesApp: Boolean = false,
    )

    const val VIEW = "android.intent.action.VIEW"
    const val MAIN = "android.intent.action.MAIN"
    const val MY_FILES = "com.sec.android.app.myfiles"

    /** [relPath] like "Movies/SpeechKit404", relative to the shared storage root. */
    fun targets(relPath: String, samsung: Boolean, sdk: Int): List<Target> {
        val docs = Target(
            VIEW,
            data = "content://com.android.externalstorage.documents/document/" + encode("primary:$relPath"),
            type = "vnd.android.document/directory",
        )
        val myFiles = Target(
            "samsung.myfiles.intent.action.LAUNCH_MY_FILES",
            pkg = MY_FILES,
            extras = mapOf("samsung.myfiles.intent.extra.START_PATH" to "/storage/emulated/0/$relPath"),
        )
        val files = Target(MAIN, filesApp = true)
        val list = ArrayList<Target>()
        if (samsung) { list += myFiles; list += docs } else { list += docs; list += myFiles }
        if (sdk >= 29) list += files
        return list
    }

    private fun encode(s: String): String = buildString {
        for (c in s) when {
            c.isLetterOrDigit() || c in "-_.~" -> append(c)
            else -> c.toString().toByteArray().forEach { append("%%%02X".format(it.toInt() and 0xFF)) }
        }
    }
}
