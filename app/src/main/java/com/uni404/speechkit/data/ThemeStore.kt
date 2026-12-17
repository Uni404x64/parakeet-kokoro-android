package com.uni404.speechkit.data

import android.content.Context
import org.json.JSONObject

/** Every knob on the Style tab. Colors are 0xAARRGGBB. */
data class ThemeSpec(
    val name: String = "Midnight",
    val dark: Boolean = true,
    val background: Long = 0xFF0B0F14,
    val surface: Long = 0xFF151B23,
    val accent: Long = 0xFF38BDF8,
    val onAccent: Long = 0xFF0B0F14,
    val text: Long = 0xFFE6EDF3,
    val textMuted: Long = 0xFF8B98A5,
    val transcriptText: Long = 0xFFE6EDF3,
    val fontScale: Float = 1.0f,
    val transcriptFontSize: Float = 17f,
    val cornerRadius: Float = 16f,
    val monoTranscript: Boolean = false,
) {
    fun toJson(): String = JSONObject()
        .put("name", name).put("dark", dark)
        .put("background", background).put("surface", surface)
        .put("accent", accent).put("onAccent", onAccent)
        .put("text", text).put("textMuted", textMuted).put("transcriptText", transcriptText)
        .put("fontScale", fontScale.toDouble()).put("transcriptFontSize", transcriptFontSize.toDouble())
        .put("cornerRadius", cornerRadius.toDouble()).put("monoTranscript", monoTranscript)
        .toString()

    companion object {
        fun fromJson(s: String): ThemeSpec = runCatching {
            val o = JSONObject(s)
            val d = ThemeSpec()
            ThemeSpec(
                name = o.optString("name", d.name),
                dark = o.optBoolean("dark", d.dark),
                background = o.optLong("background", d.background),
                surface = o.optLong("surface", d.surface),
                accent = o.optLong("accent", d.accent),
                onAccent = o.optLong("onAccent", d.onAccent),
                text = o.optLong("text", d.text),
                textMuted = o.optLong("textMuted", d.textMuted),
                transcriptText = o.optLong("transcriptText", d.transcriptText),
                fontScale = o.optDouble("fontScale", d.fontScale.toDouble()).toFloat(),
                transcriptFontSize = o.optDouble("transcriptFontSize", d.transcriptFontSize.toDouble()).toFloat(),
                cornerRadius = o.optDouble("cornerRadius", d.cornerRadius.toDouble()).toFloat(),
                monoTranscript = o.optBoolean("monoTranscript", d.monoTranscript),
            )
        }.getOrDefault(ThemeSpec())

        val PRESETS = listOf(
            ThemeSpec(),
            ThemeSpec(
                name = "AMOLED", background = 0xFF000000, surface = 0xFF0D0D0D, accent = 0xFF00E5A8,
                onAccent = 0xFF000000, text = 0xFFF2F2F2, textMuted = 0xFF808080, transcriptText = 0xFFF2F2F2,
            ),
            ThemeSpec(
                name = "404 Red", background = 0xFF120A0C, surface = 0xFF1E1114, accent = 0xFFFF3B5C,
                onAccent = 0xFF120A0C, text = 0xFFF5E6E9, textMuted = 0xFF9E7F86, transcriptText = 0xFFFFD6DD,
            ),
            ThemeSpec(
                name = "Synthwave", background = 0xFF140B24, surface = 0xFF22123A, accent = 0xFFFF7AE0,
                onAccent = 0xFF140B24, text = 0xFFF3E8FF, textMuted = 0xFFA38BC2, transcriptText = 0xFF7DF9FF,
            ),
            ThemeSpec(
                name = "Terminal", background = 0xFF050805, surface = 0xFF0C140C, accent = 0xFF39FF14,
                onAccent = 0xFF050805, text = 0xFFB8FFB0, textMuted = 0xFF5E8F58, transcriptText = 0xFF39FF14,
                monoTranscript = true,
            ),
            ThemeSpec(
                name = "Paper", dark = false, background = 0xFFF7F5F0, surface = 0xFFFFFFFF, accent = 0xFF2563EB,
                onAccent = 0xFFFFFFFF, text = 0xFF1C1C1C, textMuted = 0xFF6B6B6B, transcriptText = 0xFF1C1C1C,
            ),
        )
    }
}

class ThemeStore(ctx: Context) {
    private val sp = ctx.getSharedPreferences("speechkit_theme", Context.MODE_PRIVATE)

    fun load(): ThemeSpec = sp.getString("current", null)?.let { ThemeSpec.fromJson(it) } ?: ThemeSpec()
    fun save(t: ThemeSpec) = sp.edit().putString("current", t.toJson()).apply()

    /** Themes the user saved under their own name. */
    fun saved(): List<ThemeSpec> = sp.getStringSet("saved_names", emptySet())!!.sorted().mapNotNull { n ->
        sp.getString("saved_$n", null)?.let { ThemeSpec.fromJson(it) }
    }

    fun saveAs(t: ThemeSpec) {
        val names = sp.getStringSet("saved_names", emptySet())!!.toMutableSet().apply { add(t.name) }
        sp.edit().putStringSet("saved_names", names).putString("saved_${t.name}", t.toJson()).apply()
    }

    fun deleteSaved(name: String) {
        val names = sp.getStringSet("saved_names", emptySet())!!.toMutableSet().apply { remove(name) }
        sp.edit().putStringSet("saved_names", names).remove("saved_$name").apply()
    }
}
