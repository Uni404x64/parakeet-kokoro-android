package com.uni404.speechkit.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

data class HistoryItem(
    val id: Long,
    val time: Long,
    /** "youtube", "file", "live" or "speak" */
    val kind: String,
    val title: String,
    val text: String,
    /** Pinned entries stay at the top of the Edge Drawer's shelf and are never trimmed by the limit. */
    val pinned: Boolean = false,
) {
    val words: Int by lazy { text.split(Regex("\\s+")).count { it.isNotEmpty() } }
}

/**
 * Past transcripts, kept in one JSON file in the app's private storage.
 *
 * Saves are crash-safe: the new list is written to a .tmp file and synced to disk, the last
 * good file is kept as .bak, and the .tmp then replaces the main file in one atomic move.
 * If the main file is ever unreadable, [all] falls back to the .bak and restores it. If both
 * are unreadable, the damaged file is set aside (never overwritten) before anything new is saved.
 */
class History(private val file: File) {
    /** How many unpinned entries to keep; 0 = no limit (the default: text is tiny). */
    @Volatile var cap: Int = 0

    /** Changes after every save, so screens showing History know to read it again. */
    @Volatile var version: Long = 0; private set

    constructor(ctx: Context) : this(File(ctx.filesDir, "history.json"))

    private val bak = File(file.path + ".bak")
    private val tmp = File(file.path + ".tmp")
    /** Highest id handed out or seen, so new ids never collide (see [nextId]). */
    private var lastId = 0L
    /** The main file failed to parse and no backup worked: keep it aside before the next save. */
    private var damaged = false

    @Synchronized
    fun all(): List<HistoryItem> {
        damaged = false
        if (!file.exists() && !bak.exists()) return emptyList()
        parse(file)?.let { return it.also(::seen) }
        // Main file missing or damaged (crash mid-write, storage hiccup): use the last good copy.
        parse(bak)?.let { good ->
            runCatching { bak.copyTo(tmp, overwrite = true); sync(tmp); replace(tmp, file) }
            return good.also(::seen)
        }
        damaged = file.exists() && file.length() > 0
        return emptyList()
    }

    private fun parse(f: File): List<HistoryItem>? {
        if (!f.exists()) return null
        return runCatching {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                HistoryItem(
                    o.getLong("id"), o.getLong("time"), o.getString("kind"), o.optString("title"), o.getString("text"),
                    pinned = o.optBoolean("pinned", false),
                )
            }
        }.getOrNull()
    }

    private fun seen(items: List<HistoryItem>) { items.forEach { if (it.id > lastId) lastId = it.id } }

    /**
     * A new id: the current time in ms (as entries always used, so old ones stay valid), but
     * always above every id seen so far, so two entries in the same millisecond can't collide.
     */
    private fun nextId(now: Long): Long { lastId = maxOf(now, lastId + 1); return lastId }

    @Synchronized
    fun add(kind: String, title: String, text: String): HistoryItem? {
        if (text.isBlank()) return null
        val items = all()
        val now = System.currentTimeMillis()
        val item = HistoryItem(nextId(now), now, kind, title.take(200), text)
        save(trim(listOf(item) + items))
        return item
    }
    /**
     * Add an entry, or replace the text of the one with [id] in place (same time and position),
     * for a dictation that is saved again as it grows. Falls back to adding if [id] is gone.
     */
    @Synchronized
    fun put(id: Long?, kind: String, title: String, text: String): HistoryItem? {
        if (text.isBlank()) return null
        val items = all()
        val i = if (id == null) -1 else items.indexOfFirst { it.id == id }
        if (i < 0) return add(kind, title, text)
        val item = items[i].copy(kind = kind, title = title.take(200), text = text)
        save(items.toMutableList().also { it[i] = item })
        return item
    }

    /** Pin or unpin [id]. */
    @Synchronized
    fun setPinned(id: Long, pinned: Boolean) {
        val items = all()
        val i = items.indexOfFirst { it.id == id }
        if (i < 0 || items[i].pinned == pinned) return
        save(items.toMutableList().also { it[i] = items[i].copy(pinned = pinned) })
    }

    /** Keeps every pinned entry and the newest [cap] others, in their order. */
    private fun trim(items: List<HistoryItem>): List<HistoryItem> {
        val c = cap
        if (c <= 0) return items
        var unpinned = 0
        return items.filter { it.pinned || unpinned++ < c }
    }

    @Synchronized
    fun delete(id: Long) = save(all().filterNot { it.id == id }, forget = true)

    /** Clear all: keeps pinned entries, and leaves no copy of the rest anywhere on disk. */
    @Synchronized
    fun clear() {
        save(all().filter { it.pinned }, forget = true)
        file.parentFile?.listFiles { f -> f.name.startsWith(file.name + ".damaged-") }?.forEach { runCatching { it.delete() } }
    }

    /**
     * Writes [items]. Normally the old file becomes the backup first, so a damaged save can
     * be undone. With [forget] (a delete or Clear all) the backup is rewritten from the new
     * content once the main file is safely replaced, so what was deleted is in neither file.
     */
    private fun save(items: List<HistoryItem>, forget: Boolean = false) {
        if (damaged && file.exists()) {
            // Never overwrite a history file we couldn't read: keep it for recovery by hand.
            runCatching { file.renameTo(File(file.path + ".damaged-" + System.currentTimeMillis())) }
            damaged = false
        }
        val arr = JSONArray()
        items.forEach {
            val o = JSONObject().put("id", it.id).put("time", it.time).put("kind", it.kind).put("title", it.title).put("text", it.text)
            // Only written when set, so the file stays the same for everything that isn't pinned.
            if (it.pinned) o.put("pinned", true)
            arr.put(o)
        }
        FileOutputStream(tmp).use { o ->
            o.write(arr.toString().toByteArray(Charsets.UTF_8))
            o.flush()
            o.fd.sync()
        }
        // The current file was read fine (or there is none): it becomes the backup.
        if (!forget && file.exists() && parse(file) != null) {
            runCatching { file.copyTo(bak, overwrite = true); sync(bak) }
        }
        check(replace(tmp, file)) { "Couldn't save History" }
        if (forget) runCatching { file.copyTo(bak, overwrite = true); sync(bak) }
        version++
    }

    private fun sync(f: File) { runCatching { java.io.RandomAccessFile(f, "rw").use { it.fd.sync() } } }

    /** Move [from] over [to] atomically where the file system allows it. */
    private fun replace(from: File, to: File): Boolean = try {
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        true
    } catch (e: Exception) {
        runCatching { Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING); true }.getOrDefault(false)
    }
}
