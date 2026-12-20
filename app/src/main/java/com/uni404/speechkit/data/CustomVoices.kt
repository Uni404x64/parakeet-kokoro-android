package com.uni404.speechkit.data

import com.uni404.speechkit.engine.Voice
import com.uni404.speechkit.engine.VoiceRecipe
import com.uni404.speechkit.engine.Voices
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Voices made in the Voice lab, kept in voices-custom.json. */
class CustomVoices(dir: File) {
    private val file = File(dir, "voices-custom.json")

    @Synchronized
    fun load(): List<Voice> {
        if (!file.exists()) return emptyList()
        return runCatching { parse(file.readText()) }.getOrDefault(emptyList())
    }

    @Synchronized
    fun save(list: List<Voice>) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(write(list))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    companion object {
        fun write(list: List<Voice>): String = JSONArray().apply {
            for (v in list) {
                val r = v.recipe ?: continue
                put(JSONObject().apply {
                    put("id", v.id)
                    put("name", r.name)
                    put("parts", JSONArray().apply { r.parts.forEach { (sid, w) -> put(JSONObject().put("voice", Voices.ALL[sid].code).put("weight", w.toDouble())) } })
                    r.deliverySid?.let { put("delivery", Voices.ALL[it].code) }
                    put("animate", r.animate.toDouble())
                    put("shift", r.shift)
                })
            }
        }.toString(1)

        fun parse(text: String): List<Voice> {
            val a = JSONArray(text)
            return (0 until a.length()).mapNotNull { i ->
                val o = a.getJSONObject(i)
                val ps = o.getJSONArray("parts")
                val parts = (0 until ps.length()).mapNotNull { k ->
                    val p = ps.getJSONObject(k)
                    Voices.sidOf(p.getString("voice"))?.let { it to p.getDouble("weight").toFloat() }
                }
                if (parts.isEmpty()) return@mapNotNull null
                val r = VoiceRecipe(
                    name = o.getString("name"),
                    parts = parts,
                    deliverySid = o.optString("delivery").takeIf { it.isNotEmpty() }?.let { Voices.sidOf(it) },
                    animate = o.optDouble("animate", 0.0).toFloat().coerceIn(-1f, 1f),
                    shift = o.optInt("shift", 0),
                )
                Voices.of(r, o.getInt("id"))
            }
        }
    }
}
