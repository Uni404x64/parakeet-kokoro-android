package com.uni404.speechkit.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * What the phone's media library doesn't know about SpeechKit 404's files: the YouTube link,
 * the quality and where a file came from, plus Clip-cache videos that were cleared (kept as a
 * title and link so History can offer to download them again). A small JSON file in the app's
 * own storage; never a copy of any media. Plain JVM, unit tested.
 */
class MediaIndex(private val file: File) {
    data class Saved(val mediaId: Long, val url: String?, val title: String, val quality: String?, val origin: String, val at: Long)
    data class Gone(val url: String, val title: String, val quality: String, val at: Long)

    private var saved = LinkedHashMap<Long, Saved>()
    private var gone = ArrayList<Gone>()
    private var loaded = false

    @Synchronized
    fun saved(): Map<Long, Saved> { load(); return saved.toMap() }

    @Synchronized
    fun gone(): List<Gone> { load(); return gone.toList() }

    @Synchronized
    fun putSaved(s: Saved) { load(); saved[s.mediaId] = s; trimSaved(); save() }

    @Synchronized
    fun removeSaved(mediaId: Long) { load(); if (saved.remove(mediaId) != null) save() }

    /** A cleared Clip-cache video: newest first, one per link and quality, at most 50. */
    @Synchronized
    fun addGone(g: Gone) {
        load()
        gone.removeAll { it.url == g.url && it.quality == g.quality }
        gone.add(0, g)
        while (gone.size > 50) gone.removeAt(gone.size - 1)
        save()
    }

    @Synchronized
    fun removeGone(url: String, quality: String) {
        load()
        if (gone.removeAll { it.url == url && it.quality == quality }) save()
    }

    private fun trimSaved() {
        // Bounded: the oldest metadata goes first (the files themselves are untouched).
        while (saved.size > 2000) saved.remove(saved.keys.first())
    }

    private fun load() {
        if (loaded) return
        loaded = true
        if (!file.exists()) return
        val o = runCatching { JSONObject(file.readText()) }.getOrNull()
        if (o == null) {
            // Unreadable: set it aside rather than overwrite it, and start fresh.
            runCatching { file.renameTo(File(file.path + ".damaged-" + System.currentTimeMillis())) }
            return
        }
        o.optJSONArray("saved")?.let { a ->
            for (i in 0 until a.length()) runCatching {
                val s = a.getJSONObject(i)
                val id = s.getLong("id")
                saved[id] = Saved(id, s.optString("url").ifBlank { null }, s.optString("title"), s.optString("quality").ifBlank { null }, s.optString("origin"), s.optLong("at"))
            }
        }
        o.optJSONArray("gone")?.let { a ->
            for (i in 0 until a.length()) runCatching {
                val g = a.getJSONObject(i)
                gone += Gone(g.getString("url"), g.optString("title"), g.optString("quality"), g.optLong("at"))
            }
        }
    }

    private fun save() {
        val o = JSONObject()
        o.put("saved", JSONArray().also { a ->
            saved.values.forEach { s ->
                a.put(JSONObject().put("id", s.mediaId).put("url", s.url ?: "").put("title", s.title)
                    .put("quality", s.quality ?: "").put("origin", s.origin).put("at", s.at))
            }
        })
        o.put("gone", JSONArray().also { a ->
            gone.forEach { g -> a.put(JSONObject().put("url", g.url).put("title", g.title).put("quality", g.quality).put("at", g.at)) }
        })
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            FileOutputStream(tmp).use { it.write(o.toString().toByteArray(Charsets.UTF_8)); it.flush(); it.fd.sync() }
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }
    }
}
