package com.uni404.speechkit.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File

/**
 * History → Media: the files in Movies/SpeechKit404 and Music/SpeechKit404, read live from the
 * phone's media library (no copies), plus Clip-cache videos and cleared ones from [ClipCache]
 * and [MediaIndex]. Without a media permission Android shows only the files this install saved;
 * [hasAccess] says whether older ones (from before a reinstall) are visible too.
 */
object MediaLibrary {
    enum class State { SAVED, CACHED, GONE }

    data class Item(
        val key: String,
        val state: State,
        val title: String,
        /** content:// for saved files, file:// for cached ones, null when gone. */
        val uri: Uri?,
        val video: Boolean,
        val mime: String,
        val durationMs: Long,
        val bytes: Long,
        val time: Long,
        val url: String?,
        val quality: String?,
        val origin: String?,
        val mediaId: Long? = null,
        val cacheId: String? = null,
        val expiresAt: Long? = null,
    )

    fun accessPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    /** Older files (not saved by this install) are visible too. Always true on Android 8-9. */
    fun hasAccess(ctx: Context): Boolean = Build.VERSION.SDK_INT < 29 ||
        accessPermissions().all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }

    fun list(ctx: Context, cache: ClipCache, index: MediaIndex, keep: ClipCache.Keep): List<Item> {
        val meta = index.saved()
        val saved = if (Build.VERSION.SDK_INT >= 29) query(ctx, meta) else legacy(ctx)
        val cached = cache.entries().map { e ->
            Item(
                "cache:${e.id}", State.CACHED, e.title.ifBlank { "YouTube video" }, Uri.fromFile(e.file),
                e.quality != "AUDIO", if (e.quality == "AUDIO") "audio/mp4" else "video/mp4", 0L, e.bytes, e.savedAt,
                e.url, e.quality, "clip", cacheId = e.id, expiresAt = e.expiresAt(keep),
            )
        }
        val cachedKeys = cached.map { "${it.url}|${it.quality}" }.toSet()
        val gone = index.gone().filter { "${it.url}|${it.quality}" !in cachedKeys }.map { g ->
            Item("gone:${g.url}|${g.quality}", State.GONE, g.title.ifBlank { g.url }, null, g.quality != "AUDIO", "video/mp4", 0L, 0L, g.at, g.url, g.quality, "clip")
        }
        return (saved + cached + gone).sortedByDescending { it.time }
    }

    @androidx.annotation.RequiresApi(29)
    private fun query(ctx: Context, meta: Map<Long, MediaIndex.Saved>): List<Item> {
        val out = ArrayList<Item>()
        val cols = arrayOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DURATION,
            MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.MIME_TYPE,
        )
        for ((coll, video, folder) in listOf(
            Triple(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL), true, Environment.DIRECTORY_MOVIES),
            Triple(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL), false, Environment.DIRECTORY_MUSIC),
        )) {
            runCatching {
                ctx.contentResolver.query(
                    coll, cols,
                    "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.IS_PENDING} = 0",
                    arrayOf("$folder/SpeechKit404/%"),
                    "${MediaStore.MediaColumns.DATE_ADDED} DESC",
                )?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val name = c.getString(1).orEmpty()
                        val m = meta[id]
                        out += Item(
                            "ms:$id", State.SAVED, m?.title?.takeIf { it.isNotBlank() } ?: name.substringBeforeLast('.'),
                            ContentUris.withAppendedId(coll, id), video, c.getString(5) ?: if (video) "video/mp4" else "audio/mpeg",
                            c.getLong(2), c.getLong(3), c.getLong(4) * 1000, m?.url, m?.quality, m?.origin, mediaId = id,
                        )
                    }
                }
            }
        }
        return out
    }

    /** Android 8-9: the app saves into its own Movies and Music folders. */
    private fun legacy(ctx: Context): List<Item> {
        val out = ArrayList<Item>()
        for ((folder, video) in listOf(Environment.DIRECTORY_MOVIES to true, Environment.DIRECTORY_MUSIC to false)) {
            val dir = File(ctx.getExternalFilesDir(folder), "SpeechKit404")
            dir.listFiles()?.filter { it.isFile }?.forEach { f ->
                val uri = runCatching { FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f) }.getOrNull() ?: return@forEach
                val mime = when (f.extension.lowercase()) { "mp3" -> "audio/mpeg"; "m4a" -> "audio/mp4"; "wav" -> "audio/wav"; else -> "video/mp4" }
                out += Item("file:${f.name}", State.SAVED, f.nameWithoutExtension, uri, video, mime, 0L, f.length(), f.lastModified(), null, null, null)
            }
        }
        return out
    }

    /** The MediaStore id of a uri that [com.uni404.speechkit.clip.ClipTools.publish] returned, or null. */
    fun mediaIdOf(uri: Uri): Long? =
        if (uri.authority == MediaStore.AUTHORITY) runCatching { ContentUris.parseId(uri) }.getOrNull()?.takeIf { it > 0 } else null
}
