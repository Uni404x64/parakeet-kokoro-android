package com.uni404.speechkit.audio

import android.content.Context
import android.net.Uri
import com.yausername.ffmpeg.FFmpeg
import java.io.File

enum class SaveFormat(val label: String, val ext: String, val mime: String) {
    MP3("MP3", "mp3", "audio/mpeg"),
    M4A("M4A", "m4a", "audio/mp4"),
    WAV("WAV", "wav", "audio/wav"),
}

/**
 * Turns a generated WAV into MP3 or M4A with the ffmpeg that ships with
 * youtubedl-android (the same binary yt-dlp uses), then writes it wherever
 * the user picked.
 */
object Exporter {
    @Volatile private var ready = false

    @Synchronized
    fun init(ctx: Context) {
        if (ready) return
        // ffmpeg loads libraries from yt-dlp's unpacked runtime, so unpack that first.
        com.uni404.speechkit.engine.YouTube.init(ctx)
        FFmpeg.getInstance().init(ctx.applicationContext)
        ready = true
    }

    /** Runs ffmpeg with [args]; throws with ffmpeg's last lines if it fails. */
    fun ffmpeg(ctx: Context, args: List<String>) {
        init(ctx)
        val bin = File(ctx.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        val base = File(ctx.noBackupFilesDir, "youtubedl-android/packages")
        val pb = ProcessBuilder(listOf(bin.absolutePath, "-hide_banner", "-nostdin", "-y") + args)
            .redirectErrorStream(true)
        pb.environment()["LD_LIBRARY_PATH"] =
            listOf(File(base, "python/usr/lib"), File(base, "ffmpeg/usr/lib")).joinToString(":") { it.absolutePath }
        val p = pb.start()
        val out = p.inputStream.bufferedReader().readText()
        val code = p.waitFor()
        if (code != 0) throw IllegalStateException("ffmpeg failed ($code): ${out.takeLast(500)}")
    }

    /** Encodes [wav] to [fmt] and copies it to [dest]. */
    fun export(ctx: Context, wav: File, fmt: SaveFormat, dest: Uri) {
        val src = if (fmt == SaveFormat.WAV) wav else {
            val out = File(ctx.cacheDir, "export.${fmt.ext}").apply { delete() }
            val codec = when (fmt) {
                SaveFormat.MP3 -> listOf("-codec:a", "libmp3lame", "-b:a", "128k")
                else -> listOf("-c:a", "aac", "-b:a", "128k", "-movflags", "+faststart")
            }
            ffmpeg(ctx, listOf("-i", wav.absolutePath) + codec + out.absolutePath)
            out
        }
        try {
            val os = ctx.contentResolver.openOutputStream(dest, "wt") ?: throw IllegalStateException("Couldn't open the save location")
            os.use { o -> src.inputStream().use { it.copyTo(o) } }
        } finally {
            if (src != wav) src.delete()
        }
    }
}
