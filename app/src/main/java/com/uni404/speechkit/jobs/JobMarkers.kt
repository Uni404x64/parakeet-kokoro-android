package com.uni404.speechkit.jobs

import org.json.JSONObject
import java.io.File

/**
 * A small file per running share job, so a job lost to the app being closed by Android is
 * reported on the next start instead of vanishing (plain JVM, unit tested).
 */
object JobMarkers {
    data class Lost(val id: Long, val kind: String, val title: String)

    private const val NAME = "job.json"

    fun write(dir: File, id: Long, kind: String, title: String, url: String?) {
        runCatching {
            dir.mkdirs()
            File(dir, NAME).writeText(
                JSONObject().put("id", id).put("kind", kind).put("title", title).put("url", url ?: "")
                    .put("started", System.currentTimeMillis()).toString()
            )
        }
    }

    fun updateTitle(dir: File, title: String) {
        runCatching {
            val f = File(dir, NAME)
            if (!f.exists()) return
            f.writeText(JSONObject(f.readText()).put("title", title).toString())
        }
    }

    /** Every marker left under [root] (one folder per job). */
    fun leftOver(root: File): List<Lost> =
        root.listFiles()?.mapNotNull { d ->
            runCatching {
                val o = JSONObject(File(d, NAME).readText())
                Lost(o.getLong("id"), o.optString("kind"), o.optString("title").ifBlank { "a share action" })
            }.getOrNull()
        }.orEmpty()
}
