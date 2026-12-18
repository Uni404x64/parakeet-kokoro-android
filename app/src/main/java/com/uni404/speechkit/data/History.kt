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
                HistoryItem(o.getLong("id"), o.getLong("time"), o.getString("kind"), o.optString("title"), o.getString("text"))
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
        save(listOf(item) + items.take(499))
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

    @Synchronized
    fun delete(id: Long) = save(all().filterNot { it.id == id })

    @Synchronized
    fun clear() = save(emptyList())

    private fun save(items: List<HistoryItem>) {
        if (damaged && file.exists()) {
            // Never overwrite a history file we couldn't read: keep it for recovery by hand.
            runCatching { file.renameTo(File(file.path + ".damaged-" + System.currentTimeMillis())) }
            damaged = false
        }
        val arr = JSONArray()
        items.forEach {
            arr.put(JSONObject().put("id", it.id).put("time", it.time).put("kind", it.kind).put("title", it.title).put("text", it.text))
        }
        FileOutputStream(tmp).use { o ->
            o.write(arr.toString().toByteArray(Charsets.UTF_8))
            o.flush()
            o.fd.sync()
        }
        // The current file was read fine (or there is none): it becomes the backup.
        if (file.exists() && parse(file) != null) {
            runCatching { file.copyTo(bak, overwrite = true); sync(bak) }
        }
        check(replace(tmp, file)) { "Couldn't save History" }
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
