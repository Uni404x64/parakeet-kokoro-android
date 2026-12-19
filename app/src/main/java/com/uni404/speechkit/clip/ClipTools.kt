@file:OptIn(UnstableApi::class)

package com.uni404.speechkit.clip

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.uni404.speechkit.audio.AudioDecoder
import com.uni404.speechkit.audio.Exporter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

/** What a saved clip becomes. */
enum class ClipOut(val label: String, val ext: String, val mime: String, val video: Boolean) {
    MP4("Video MP4", "mp4", "video/mp4", true),
    MP3("Audio MP3", "mp3", "audio/mpeg", false),
    M4A("M4A", "m4a", "audio/mp4", false),
    WAV("WAV", "wav", "audio/wav", false),
}

/** One part of the source, in milliseconds. */
data class ClipPart(val inMs: Long, val outMs: Long) {
    val lengthMs get() = outMs - inMs
}

class SourceInfo(val durationMs: Long, val hasVideo: Boolean)

/**
 * The work behind the Clip editor: reading a source, cutting parts out of it with
 * Media3 Transformer, re-encoding audio with the bundled ffmpeg, and saving into
 * the phone's Movies or Music folder.
 */
object ClipTools {
    fun cacheDir(ctx: Context) = File(ctx.cacheDir, "clip_stage")

    fun probe(ctx: Context, uri: Uri): SourceInfo {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, uri)
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val video = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
            return SourceInfo(dur, video)
        } finally {
            runCatching { r.release() }
        }
    }

    /** [count] small frames spread over the whole video, for the trim strip. */
    fun filmstrip(ctx: Context, uri: Uri, durationMs: Long, count: Int, heightPx: Int, isCancelled: () -> Boolean): List<ImageBitmap> {
        val r = MediaMetadataRetriever()
        val out = ArrayList<ImageBitmap>()
        try {
            r.setDataSource(ctx, uri)
            for (i in 0 until count) {
                if (isCancelled()) break
                val tUs = (durationMs * 1000L * (2 * i + 1)) / (2L * count)
                val bmp: Bitmap = (if (Build.VERSION.SDK_INT >= 27)
                    r.getScaledFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, heightPx * 16 / 9, heightPx)
                else r.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { f ->
                    Bitmap.createScaledBitmap(f, (heightPx * f.width / f.height.coerceAtLeast(1)).coerceAtLeast(1), heightPx, true)
                }) ?: continue
                out.add(bmp.asImageBitmap())
            }
        } catch (_: Exception) {
        } finally {
            runCatching { r.release() }
        }
        return out
    }

    /** One frame [heightPx] tall at [tUs], from an open retriever; null if the phone can't decode it. */
    fun frameAt(r: MediaMetadataRetriever, tUs: Long, heightPx: Int): ImageBitmap? = runCatching {
        val bmp: Bitmap? = if (Build.VERSION.SDK_INT >= 27)
            r.getScaledFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, heightPx * 16 / 9, heightPx)
        else r.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { f ->
            Bitmap.createScaledBitmap(f, (heightPx * f.width / f.height.coerceAtLeast(1)).coerceAtLeast(1), heightPx, true)
        }
        bmp?.asImageBitmap()
    }.getOrNull()

    /** Loudness bars for an audio source: [bars] values in 0..1. */
    fun waveform(ctx: Context, uri: Uri, durationMs: Long, bars: Int, isCancelled: () -> Boolean): FloatArray {
        val out = FloatArray(bars)
        val total = (durationMs * AudioDecoder.TARGET_RATE / 1000L).coerceAtLeast(1L)
        var pos = 0L
        runCatching {
            AudioDecoder.decode(ctx, uri, isCancelled = isCancelled) { chunk ->
                for (v in chunk) {
                    val b = ((pos * bars) / total).toInt().coerceIn(0, bars - 1)
                    val a = abs(v)
                    if (a > out[b]) out[b] = a
                    pos++
                }
            }
        }
        val peak = out.maxOrNull()?.takeIf { it > 0f } ?: 1f
        for (i in out.indices) out[i] = out[i] / peak
        return out
    }

    /** A source's loudness: [env] holds the peak of each [stepMs] slice (raw, 0..1), [bars] the drawing bars. */
    class Loudness(val env: FloatArray, val stepMs: Int, val bars: FloatArray)

    /**
     * One decode pass that gives both the drawing bars and a fine envelope (50 ms slices, or
     * coarser past an hour) for the HUD's silence meter. Null if the source has no audio.
     */
    fun loudness(ctx: Context, uri: Uri, durationMs: Long, bars: Int, isCancelled: () -> Boolean): Loudness? {
        val stepMs = maxOf(50L, (durationMs + 71_999L) / 72_000L).toInt()
        val n = ((durationMs + stepMs - 1) / stepMs).toInt().coerceAtLeast(1)
        val env = FloatArray(n)
        val out = FloatArray(bars)
        val total = (durationMs * AudioDecoder.TARGET_RATE / 1000L).coerceAtLeast(1L)
        val perStep = AudioDecoder.TARGET_RATE.toLong() * stepMs / 1000L
        var pos = 0L
        val ok = runCatching {
            AudioDecoder.decode(ctx, uri, isCancelled = isCancelled) { chunk ->
                for (v in chunk) {
                    val a = abs(v)
                    val e = (pos / perStep).toInt().coerceIn(0, n - 1)
                    if (a > env[e]) env[e] = a
                    val b = ((pos * bars) / total).toInt().coerceIn(0, bars - 1)
                    if (a > out[b]) out[b] = a
                    pos++
                }
            }
        }.isSuccess
        if (!ok && pos == 0L) return null
        val peak = out.maxOrNull()?.takeIf { it > 0f } ?: 1f
        for (i in out.indices) out[i] = out[i] / peak
        return Loudness(env, stepMs, out)
    }

    /**
     * Cuts [parts] out of [source] and joins them into [out] (MP4 container).
     * [audioOnly] drops the picture. Runs Transformer on the main thread, as it requires.
     */
    suspend fun cut(
        ctx: Context, source: Uri, parts: List<ClipPart>, audioOnly: Boolean, out: File, onProgress: (Float) -> Unit,
    ) = withContext(Dispatchers.Main) {
        out.delete()
        val items = parts.map { p ->
            val mi = MediaItem.Builder()
                .setUri(source)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs(p.inMs).setEndPositionMs(p.outMs).build()
                )
                .build()
            EditedMediaItem.Builder(mi).setRemoveVideo(audioOnly).build()
        }
        val seq = if (audioOnly) EditedMediaItemSequence.withAudioFrom(items) else EditedMediaItemSequence.withAudioAndVideoFrom(items)
        val done = CompletableDeferred<Unit>()
        val tf = Transformer.Builder(ctx)
            // Copies most of a single cut as is, so long clips export fast.
            .experimentalSetTrimOptimizationEnabled(parts.size == 1 && !audioOnly)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) { done.complete(Unit) }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    done.completeExceptionally(IllegalStateException("Export failed: ${exportException.message}", exportException))
                }
            })
            .build()
        tf.start(Composition.Builder(seq).build(), out.absolutePath)
        val holder = ProgressHolder()
        try {
            while (!done.isCompleted) {
                if (tf.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress / 100f)
                delay(200)
            }
            done.await()
            onProgress(1f)
        } finally {
            if (!done.isCompleted) tf.cancel()
        }
    }

    /** Makes the final file for [fmt] in the cache. */
    suspend fun render(
        ctx: Context, source: Uri, parts: List<ClipPart>, fmt: ClipOut, onProgress: (Float) -> Unit,
    ): File {
        val dir = File(cacheDir(ctx), "out").apply { mkdirs() }
        return when (fmt) {
            ClipOut.MP4 -> File(dir, "clip.mp4").also { cut(ctx, source, parts, false, it, onProgress) }
            ClipOut.M4A -> File(dir, "clip.m4a").also { cut(ctx, source, parts, true, it, onProgress) }
            ClipOut.MP3, ClipOut.WAV -> {
                val tmp = File(dir, "clip_audio.m4a")
                cut(ctx, source, parts, true, tmp) { onProgress(it * 0.8f) }
                val dst = File(dir, "clip.${fmt.ext}").apply { delete() }
                withContext(Dispatchers.IO) {
                    val codec = if (fmt == ClipOut.MP3) listOf("-codec:a", "libmp3lame", "-b:a", "192k") else listOf("-codec:a", "pcm_s16le")
                    Exporter.ffmpeg(ctx, listOf("-i", tmp.absolutePath, "-vn") + codec + dst.absolutePath)
                }
                tmp.delete()
                onProgress(1f)
                dst
            }
        }
    }

    /** Where [publish] put a file: a content uri the app can open or share, and a label like "Movies/SpeechKit404/x.mp4". */
    class Published(val uri: Uri, val where: String, val mime: String, val video: Boolean) {
        override fun toString() = where
    }

    /** Copies [file] into Movies/SpeechKit404 or Music/SpeechKit404. */
    fun publish(ctx: Context, file: File, name: String, fmt: ClipOut): Published {
        val folder = if (fmt.video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC
        if (Build.VERSION.SDK_INT >= 29) {
            val coll = if (fmt.video) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, fmt.mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/SpeechKit404")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val cr = ctx.contentResolver
            val uri = cr.insert(coll, values) ?: throw IllegalStateException("Couldn't create the file in $folder")
            try {
                (cr.openOutputStream(uri) ?: throw IllegalStateException("Couldn't write the file")).use { o ->
                    file.inputStream().use { it.copyTo(o) }
                }
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                cr.update(uri, values, null, null)
            } catch (t: Throwable) {
                runCatching { cr.delete(uri, null, null) }
                throw t
            }
            return Published(uri, "$folder/SpeechKit404/$name", fmt.mime, fmt.video)
        }
        // Android 8 and 9: the app's own folder, no storage permission needed.
        val dir = File(ctx.getExternalFilesDir(folder), "SpeechKit404").apply { mkdirs() }
        val dst = File(dir, name)
        file.copyTo(dst, overwrite = true)
        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", dst)
        return Published(uri, dst.absolutePath, fmt.mime, fmt.video)
    }

    /** "My video title" -> "My_video_title", safe for a file name. */
    fun safeName(title: String): String =
        title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().replace(Regex("\\s+"), "_").take(48).ifBlank { "clip" }

    fun clock(ms: Long, tenths: Boolean = true): String {
        val t = ms.coerceAtLeast(0)
        val s = t / 1000
        val base = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
        return if (tenths) "$base.${(t % 1000) / 100}" else base
    }
}
