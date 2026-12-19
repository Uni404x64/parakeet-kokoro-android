package com.uni404.speechkit.data

import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Settings → Engine → Clip cache: YouTube videos loaded in Clip, kept in the app's cache folder
 * (cacheDir/clip_cache, one folder per video and quality) so they reopen without downloading
 * again. Plain JVM, unit tested. Android may also clear this folder by itself when the phone
 * runs out of space, so everything here is best effort, and saved files in Movies and Music
 * are never touched.
 */
class ClipCache(private val root: File) {

    /** How long a loaded video stays after it was last opened. */
    enum class Keep(val label: String, val ms: Long) {
        OFF("Off", 0L),
        DAY("24 hours", 24L * 3600_000),
        WEEK("7 days", 7L * 24 * 3600_000),
        FULL("Until full", Long.MAX_VALUE),
    }

    data class Entry(
        val id: String, val url: String, val title: String, val quality: String,
        val file: File, val bytes: Long, val savedAt: Long, val lastUsed: Long,
    ) {
        /** When it goes, unless it's opened again first (null when kept until full). */
        fun expiresAt(keep: Keep): Long? = if (keep == Keep.FULL || keep == Keep.OFF) null else lastUsed + keep.ms
    }

    private val meta = "entry.json"

    @Synchronized
    fun entries(): List<Entry> =
        root.listFiles()?.filter { it.isDirectory }?.mapNotNull(::read).orEmpty().sortedByDescending { it.lastUsed }

    @Synchronized
    fun find(url: String, quality: String): Entry? = read(File(root, id(url, quality)))

    /** The entry whose folder holds [file], if any (to protect what's loaded in Clip). */
    fun idOf(file: File?): String? {
        val dir = file?.parentFile ?: return null
        return if (dir.parentFile?.absolutePath == root.absolutePath) dir.name else null
    }

    /** Moves [src] into the cache (same storage, so it's a rename) and records it. */
    @Synchronized
    fun put(url: String, title: String, quality: String, src: File, now: Long = System.currentTimeMillis()): Entry {
        val id = id(url, quality)
        val dir = File(root, id).apply { deleteRecursively(); mkdirs() }
        val dst = File(dir, "video." + (src.extension.ifBlank { "mp4" }))
        if (!src.renameTo(dst)) { src.copyTo(dst, overwrite = true); src.delete() }
        val e = Entry(id, url, title, quality, dst, dst.length(), now, now)
        write(dir, e)
        return e
    }

    /** Marks [id] as just opened, which restarts its retention time. */
    @Synchronized
    fun touch(id: String, now: Long = System.currentTimeMillis()) {
        val dir = File(root, id)
        val e = read(dir) ?: return
        write(dir, e.copy(lastUsed = now))
    }

    @Synchronized
    fun remove(id: String): Entry? {
        val dir = File(root, id)
        val e = read(dir)
        dir.deleteRecursively()
        return e
    }

    fun usedBytes(): Long = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /**
     * Drops what [keep] no longer allows, then the least recently opened until the total fits
     * [maxBytes]. [protect] (the video loaded in Clip right now) is never dropped. Returns what
     * was dropped, so it can stay in History as a title and link.
     */
    @Synchronized
    fun prune(now: Long, keep: Keep, maxBytes: Long, protect: String?): List<Entry> {
        // Folders without a readable entry are leftovers from a crash: remove them.
        root.listFiles()?.filter { it.isDirectory && read(it) == null && it.name != protect }?.forEach { it.deleteRecursively() }
        val all = entries()
        val dropped = ArrayList<Entry>()
        val kept = ArrayList<Entry>()
        for (e in all) {
            val expired = keep == Keep.OFF || (keep != Keep.FULL && now - e.lastUsed > keep.ms)
            if (expired && e.id != protect) dropped += e else kept += e
        }
        var total = kept.sumOf { it.bytes }
        for (e in kept.sortedBy { it.lastUsed }) {
            if (total <= maxBytes) break
            if (e.id == protect) continue
            dropped += e
            total -= e.bytes
        }
        dropped.forEach { File(root, it.id).deleteRecursively() }
        return dropped
    }

    /** Everything except [protect]; returns what went. */
    @Synchronized
    fun clear(protect: String?): List<Entry> {
        val gone = entries().filter { it.id != protect }
        gone.forEach { File(root, it.id).deleteRecursively() }
        return gone
    }

    private fun read(dir: File): Entry? = runCatching {
        val o = JSONObject(File(dir, meta).readText())
        val f = File(dir, o.getString("file"))
        if (!f.isFile) return null
        Entry(dir.name, o.getString("url"), o.optString("title"), o.optString("quality"), f, f.length(), o.getLong("savedAt"), o.getLong("lastUsed"))
    }.getOrNull()

    private fun write(dir: File, e: Entry) {
        val tmp = File(dir, "$meta.tmp")
        tmp.writeText(
            JSONObject().put("url", e.url).put("title", e.title).put("quality", e.quality).put("file", e.file.name)
                .put("savedAt", e.savedAt).put("lastUsed", e.lastUsed).toString()
        )
        if (!tmp.renameTo(File(dir, meta))) { File(dir, meta).delete(); tmp.renameTo(File(dir, meta)) }
    }

    companion object {
        /** One folder per video and quality: the video id when it's a YouTube link, else the whole link. */
        fun id(url: String, quality: String): String {
            val key = videoId(url) ?: url.trim()
            val h = MessageDigest.getInstance("SHA-1").digest("$key|$quality".toByteArray())
            return h.take(10).joinToString("") { "%02x".format(it) }
        }

        private val ID = Regex("""(?:v=|youtu\.be/|/shorts/|/live/|/embed/)([A-Za-z0-9_-]{11})""")
        fun videoId(url: String): String? = ID.find(url)?.groupValues?.get(1)

        /** The cap that fits: what's chosen, but always leaving 1 GB free on the phone. */
        fun effectiveMax(chosenBytes: Long, usedBytes: Long, freeBytes: Long): Long =
            minOf(chosenBytes, (usedBytes + freeBytes - 1_000_000_000L).coerceAtLeast(0L))
    }
}
