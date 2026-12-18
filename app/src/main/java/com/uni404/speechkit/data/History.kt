package com.uni404.speechkit.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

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

/** Past transcripts, kept in one JSON file in the app's private storage. */
class History(ctx: Context) {
    private val file = File(ctx.filesDir, "history.json")

    @Synchronized
    fun all(): List<HistoryItem> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                HistoryItem(o.getLong("id"), o.getLong("time"), o.getString("kind"), o.optString("title"), o.getString("text"))
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun add(kind: String, title: String, text: String): HistoryItem? {
        if (text.isBlank()) return null
        val now = System.currentTimeMillis()
        val item = HistoryItem(now, now, kind, title.take(200), text)
        save(listOf(item) + all().take(499))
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
        val arr = JSONArray()
        items.forEach {
            arr.put(JSONObject().put("id", it.id).put("time", it.time).put("kind", it.kind).put("title", it.title).put("text", it.text))
        }
        val tmp = File(file.path + ".tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(file)
    }
}
