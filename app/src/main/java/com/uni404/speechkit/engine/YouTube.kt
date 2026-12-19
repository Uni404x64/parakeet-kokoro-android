package com.uni404.speechkit.engine

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File

/**
 * yt-dlp running on the phone (youtubedl-android bundles Python + QuickJS for
 * this; it is only used to fetch audio, never for speech).
 */
object YouTube {
    @Volatile private var ready = false
    /** False until yt-dlp's runtime has been unpacked (first use only). */
    val isReady get() = ready

    @Synchronized
    fun init(ctx: Context) {
        if (ready) return
        YoutubeDL.getInstance().init(ctx.applicationContext)
        ready = true
    }

    /**
     * The yt-dlp version actually installed. youtubedl-android only records a version
     * after an update, so for the copy bundled in the APK we ask yt-dlp itself.
     */
    fun version(ctx: Context): String = runCatching {
        init(ctx)
        YoutubeDL.getInstance().version(ctx.applicationContext)?.takeIf { it.isNotBlank() }
            ?: YoutubeDL.getInstance().execute(YoutubeDLRequest(emptyList<String>()).addOption("--version"))
                .out.lines().firstOrNull { it.isNotBlank() }?.trim()
            ?: "?"
    }.getOrDefault("?")

    /** Returns a human status like "Updated" or "Already newest". */
    fun update(ctx: Context): String {
        init(ctx)
        val st = YoutubeDL.getInstance().updateYoutubeDL(ctx.applicationContext, YoutubeDL.UpdateChannel.STABLE)
        markChecked(ctx)
        return when (st) {
            YoutubeDL.UpdateStatus.DONE -> "Updated to ${version(ctx)}"
            YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "Already on the newest (${version(ctx)})"
            else -> "Update finished"
        }
    }

    private const val CHECK_EVERY_MS = 3L * 24 * 60 * 60 * 1000
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("speechkit", Context.MODE_PRIVATE)
    private fun markChecked(ctx: Context) = sp(ctx).edit().putLong("ytdlp_checked_at", System.currentTimeMillis()).apply()

    /**
     * YouTube changes often and the yt-dlp bundled in the APK goes stale, so before a
     * download we update yt-dlp the first time and then every few days. Offline or a
     * failed check just keeps the current copy. Returns true if it ran an update check.
     */
    fun updateIfStale(ctx: Context): Boolean {
        init(ctx)
        val last = sp(ctx).getLong("ytdlp_checked_at", 0L)
        if (System.currentTimeMillis() - last < CHECK_EVERY_MS) return false
        runCatching { update(ctx) }
        return true
    }

    /** Keeps the ERROR lines of yt-dlp's output and drops the noisy warnings. */
    fun explain(t: Throwable): String {
        val msg = t.message.orEmpty()
        val errors = msg.lines().filter { it.trimStart().startsWith("ERROR") }
        return (if (errors.isNotEmpty()) errors.joinToString("\n") else msg).take(500)
    }

    /**
     * Which audio track yt-dlp picked. [lang] and [note] come from yt-dlp's format info
     * (YouTube's own track language, and a note such as "original" or "dubbed-auto");
     * [offered] is every audio language the video lists.
     */
    class Track(val lang: String?, val note: String?, val offered: List<String>, val altClient: Boolean) {
        val english get() = lang?.lowercase()?.startsWith("en") == true
        /** For the diagnostic line, e.g. "en (dubbed-auto)" or "ru (no English track offered)". */
        fun describe(): String {
            val l = lang ?: return "unknown language"
            val kind = note?.let { n ->
                listOf("dubbed-auto", "dubbed", "original", "descriptive").firstOrNull { n.contains(it, ignoreCase = true) }
            }
            val extra = when {
                english -> kind
                offered.none { it.lowercase().startsWith("en") } -> "no English track offered"
                else -> kind
            }
            return l + (extra?.let { " ($it)" } ?: "") + if (altClient) ", other client" else ""
        }
    }

    class Result(val file: File, val title: String, val track: Track? = null)

    fun cancel(proc: String = PROC) = runCatching { YoutubeDL.getInstance().destroyProcessById(proc) }

    private const val PROC = "speechkit-yt"
    /**
     * Process id and cache folder for share-action jobs, so a background download never
     * shares a process (or a Cancel) or a temp folder with one started in the app.
     */
    const val BG_PROC = "speechkit-yt-bg"

    /**
     * English first, because Parakeet only understands English: an original English
     * track, then any English track (YouTube's AI auto-dubs included), then the video's
     * default track. m4a is preferred at each step because MediaCodec reads it on every phone.
     */
    const val AUDIO_FORMAT =
        "ba[language^=en][format_note*=original][ext=m4a]/ba[language^=en][format_note*=original]/" +
            "ba[language^=en][ext=m4a]/ba[language^=en]/bestaudio[ext=m4a]/bestaudio/best"

    /** Clients asked for the format list when the default ones show no English track. */
    private const val ALT_CLIENTS = "youtube:player_client=default,web_safari,mweb,tv"

    /** Downloads just the audio stream. [progress] gets 0..1 and the raw yt-dlp line. */
    fun downloadAudio(ctx: Context, url: String, progress: (Float, String) -> Unit): Result =
        downloadAudio(ctx, url, PROC, File(ctx.cacheDir, "yt"), progress)

    fun downloadAudio(ctx: Context, url: String, proc: String, cache: File, progress: (Float, String) -> Unit): Result {
        init(ctx)
        val dir = cache.apply { deleteRecursively(); mkdirs() }
        val first = fetchAudio(url, File(dir, "a"), null, proc, progress)
        val t = first.track ?: return first
        if (t.english || t.offered.any { it.lowercase().startsWith("en") }) return first
        // The default clients listed no English track. Some YouTube clients leave the
        // dubbed tracks out of their format list, so ask a wider set once before settling.
        val more = runCatching { probeLanguages(url, ALT_CLIENTS, proc) }.getOrDefault(emptyList())
        if (more.none { it.lowercase().startsWith("en") }) return first
        return runCatching { fetchAudio(url, File(dir, "b"), ALT_CLIENTS, proc, progress) }
            .getOrNull()?.takeIf { it.track?.english == true }
            ?.also { first.file.delete() }
            ?: first
    }

    private fun fetchAudio(url: String, dir: File, clients: String?, proc: String, progress: (Float, String) -> Unit): Result {
        dir.mkdirs()
        val req = YoutubeDLRequest(url.trim())
            .addOption("-f", AUDIO_FORMAT)
            .addOption("--no-playlist")
            .addOption("--no-mtime")
            .addOption("--no-part")
            .addOption("--no-simulate")
            .addOption("-o", File(dir, "%(id)s.%(ext)s").absolutePath)
            .addOption("--print", "before_dl:TITLE=%(title)s")
            .addOption("--print", "before_dl:TRACK=%(language)s|%(format_note)s")
            .addOption("--print", "before_dl:LANGS=%(formats.:.language)j")
            .addOption("--print", "after_move:FILE=%(filepath)s")
        progressOptions(req)
        if (clients != null) req.addOption("--extractor-args", clients)
        val resp = YoutubeDL.getInstance().execute(req, proc, false) { p, _, line ->
            progress((p / 100f).coerceIn(0f, 1f), line)
        }
        val lines = resp.out.lines()
        val title = lines.firstOrNull { it.startsWith("TITLE=") }?.removePrefix("TITLE=") ?: url
        val path = lines.lastOrNull { it.startsWith("FILE=") }?.removePrefix("FILE=")
        val file = path?.let { File(it) }?.takeIf { it.exists() }
            ?: dir.listFiles()?.filter { it.isFile }?.maxByOrNull { it.length() }
            ?: throw IllegalStateException("yt-dlp finished but no audio file showed up.\n${resp.err.takeLast(600)}")
        val trackLine = lines.firstOrNull { it.startsWith("TRACK=") }?.removePrefix("TRACK=")
        val track = trackLine?.let { tl ->
            val lang = tl.substringBefore('|').takeUnless { it.isBlank() || it == "NA" || it == "None" }
            val note = tl.substringAfter('|', "").takeUnless { it.isBlank() || it == "NA" }
            Track(lang, note, parseLangs(lines.firstOrNull { it.startsWith("LANGS=") }), clients != null)
        }
        return Result(file, title, track)
    }

    /** What Clip asks yt-dlp for. Video picks prefer H.264 MP4 so the phone can trim and export it. */
    enum class Quality(val label: String, val format: String) {
        P1080("1080p", video("[height<=1080]")),
        P720("720p", video("[height<=720]")),
        BEST("Best", video("")),
        AUDIO("Audio only", AUDIO_FORMAT),
    }

    /** H.264 MP4 video plus the English audio track when there is one (YouTube dubs included). */
    private fun video(h: String) =
        "bv*$h[ext=mp4][vcodec^=avc1]+ba[language^=en][ext=m4a]/bv*$h[ext=mp4][vcodec^=avc1]+ba[ext=m4a]/" +
            "b[ext=mp4]$h/bv*$h+ba[language^=en]/bv*$h+ba/b$h/best"

    /**
     * Downloads a video (or just its audio) into [dir] for the Clip editor. ffmpeg, bundled
     * with youtubedl-android, merges separate video and audio streams into one MP4.
     */
    fun downloadMedia(ctx: Context, url: String, q: Quality, dir: File, progress: (Float, String) -> Unit): Result =
        downloadMedia(ctx, url, q, dir, PROC, progress)

    fun downloadMedia(ctx: Context, url: String, q: Quality, dir: File, proc: String, progress: (Float, String) -> Unit): Result {
        init(ctx)
        com.uni404.speechkit.audio.Exporter.init(ctx)
        dir.mkdirs()
        val req = YoutubeDLRequest(url.trim())
            .addOption("-f", q.format)
            .addOption("--no-playlist")
            .addOption("--no-mtime")
            .addOption("--no-part")
            .addOption("--no-simulate")
            .addOption("-o", File(dir, "%(id)s_${q.name.lowercase()}.%(ext)s").absolutePath)
            .addOption("--print", "before_dl:TITLE=%(title)s")
            .addOption("--print", "before_dl:FORMAT=%(format_id)s")
            .addOption("--print", "before_dl:SIZE=%(filesize,filesize_approx)s")
            .addOption("--print", "before_dl:SIZES=%(requested_formats.:.filesize)j")
            .addOption("--print", "after_move:FILE=%(filepath)s")
        progressOptions(req)
        if (q != Quality.AUDIO) req.addOption("--merge-output-format", "mp4")
        val resp = YoutubeDL.getInstance().execute(req, proc, false) { p, _, line ->
            progress((p / 100f).coerceIn(0f, 1f), line)
        }
        val lines = resp.out.lines()
        val title = lines.firstOrNull { it.startsWith("TITLE=") }?.removePrefix("TITLE=") ?: url
        val path = lines.lastOrNull { it.startsWith("FILE=") }?.removePrefix("FILE=")
        val file = path?.let { File(it) }?.takeIf { it.exists() }
            ?: dir.listFiles()?.filter { it.isFile }?.maxByOrNull { it.lastModified() }
            ?: throw IllegalStateException("yt-dlp finished but no file showed up.\n${resp.err.takeLast(600)}")
        return Result(file, title)
    }
    /**
     * --print implies --quiet, which hides yt-dlp's progress lines, so the progress bar never
     * moved (build 71 and earlier). --progress brings them back, one per line with --newline.
     * The timeouts and retries stop a dead connection from hanging a download for hours.
     */
    private fun progressOptions(req: YoutubeDLRequest) {
        req.addOption("--progress")
            .addOption("--newline")
            .addOption("--socket-timeout", "30")
            .addOption("--retries", "10")
            .addOption("--fragment-retries", "10")
    }

    /** Lists the audio languages a video offers, without downloading anything. */
    private fun probeLanguages(url: String, clients: String, proc: String): List<String> {
        val req = YoutubeDLRequest(url.trim())
            .addOption("--no-playlist")
            .addOption("--simulate")
            .addOption("--extractor-args", clients)
            .addOption("--print", "LANGS=%(formats.:.language)j")
        val resp = YoutubeDL.getInstance().execute(req, proc)
        return parseLangs(resp.out.lines().firstOrNull { it.startsWith("LANGS=") })
    }

    /** LANGS=["ru", "en-US", null, ...] -> distinct non-empty language codes. */
    private fun parseLangs(line: String?): List<String> =
        Regex("\"([^\"]+)\"").findAll(line?.removePrefix("LANGS=").orEmpty())
            .map { it.groupValues[1] }.filter { it.isNotBlank() }.distinct().toList()
}
