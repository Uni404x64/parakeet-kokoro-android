package com.uni404.speechkit.audio

import android.content.Context
import android.net.Uri
import java.io.File

enum class SaveFormat(val label: String, val ext: String, val mime: String) {
    MP3("MP3", "mp3", "audio/mpeg"),
    M4A("M4A", "m4a", "audio/mp4"),
    WAV("WAV", "wav", "audio/wav"),
}

/**
 * Turns a generated WAV into MP3 or M4A with SpeechKit's own FFmpeg (an LGPL build with
 * LAME, see scripts/build-ytdlp-runtime.sh), then writes it wherever the user picked.
 */
object Exporter {
    /** Runs FFmpeg with [args]; throws with FFmpeg's last lines if it fails. */
    fun ffmpeg(ctx: Context, args: List<String>) {
        try {
            com.uni404.speechkit.engine.YtRuntime.ffmpeg(ctx, args)
        } catch (e: com.uni404.speechkit.engine.YtRuntime.RunException) {
            throw IllegalStateException("ffmpeg failed (${e.code}): ${e.message.orEmpty().takeLast(500)}")
        }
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
