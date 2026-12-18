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

    class Result(val file: File, val title: String)

    fun cancel() = runCatching { YoutubeDL.getInstance().destroyProcessById(PROC) }

    private const val PROC = "speechkit-yt"

    /** Downloads just the audio stream. [progress] gets 0..1 and the raw yt-dlp line. */
    fun downloadAudio(ctx: Context, url: String, progress: (Float, String) -> Unit): Result {
        init(ctx)
        val dir = File(ctx.cacheDir, "yt").apply { deleteRecursively(); mkdirs() }
        val req = YoutubeDLRequest(url.trim())
            .addOption("-f", "bestaudio[ext=m4a]/bestaudio/best")
            .addOption("--no-playlist")
            .addOption("--no-mtime")
            .addOption("--no-part")
            .addOption("--no-simulate")
            .addOption("-o", File(dir, "%(id)s.%(ext)s").absolutePath)
            .addOption("--print", "before_dl:TITLE=%(title)s")
            .addOption("--print", "after_move:FILE=%(filepath)s")
        val resp = YoutubeDL.getInstance().execute(req, PROC, false) { p, _, line ->
            progress((p / 100f).coerceIn(0f, 1f), line)
        }
        val lines = resp.out.lines()
        val title = lines.firstOrNull { it.startsWith("TITLE=") }?.removePrefix("TITLE=") ?: url
        val path = lines.lastOrNull { it.startsWith("FILE=") }?.removePrefix("FILE=")
        val file = path?.let { File(it) }?.takeIf { it.exists() }
            ?: dir.listFiles()?.filter { it.isFile }?.maxByOrNull { it.length() }
            ?: throw IllegalStateException("yt-dlp finished but no audio file showed up.\n${resp.err.takeLast(600)}")
        return Result(file, title)
    }
}
