package com.uni404.speechkit.data

import android.content.Context
import android.content.SharedPreferences

/** Everything the app remembers between launches. Stored on the phone only. */
class Prefs(ctx: Context) {
    val sp: SharedPreferences = ctx.getSharedPreferences("speechkit", Context.MODE_PRIVATE)

    var voiceId: Int
        get() = sp.getInt("voice", 3) // af_heart
        set(v) = sp.edit().putInt("voice", v).apply()

    var speed: Float
        get() = sp.getFloat("speed", 1.0f)
        set(v) = sp.edit().putFloat("speed", v).apply()

    var threads: Int
        get() = sp.getInt("threads", 4)
        set(v) = sp.edit().putInt("threads", v).apply()

    /** User wants Parakeet on the NPU when the NPU pack is installed. */
    var useNpu: Boolean
        get() = sp.getBoolean("use_npu", true)
        set(v) = sp.edit().putBoolean("use_npu", v).apply()

    /**
     * Set right before the NPU engine starts and cleared once it is up.
     * If the app dies in between, the next launch sees it still set and
     * falls back to the CPU automatically.
     */
    var npuStarting: Boolean
        get() = sp.getBoolean("npu_starting", false)
        set(v) = sp.edit().putBoolean("npu_starting", v).commit().let { }

    var npuCrashed: Boolean
        get() = sp.getBoolean("npu_crashed", false)
        set(v) = sp.edit().putBoolean("npu_crashed", v).apply()

    var lastText: String
        get() = sp.getString("last_text", "") ?: ""
        set(v) = sp.edit().putString("last_text", v).apply()

    var saveHistory: Boolean
        get() = sp.getBoolean("save_history", true)
        set(v) = sp.edit().putBoolean("save_history", v).apply()

    var saveFormat: String
        get() = sp.getString("save_format", "MP3") ?: "MP3"
        set(v) = sp.edit().putString("save_format", v).apply()

    /** Use the high-quality Kokoro model when it's downloaded. */
    var kokoroHq: Boolean
        get() = sp.getBoolean("kokoro_hq", false)
        set(v) = sp.edit().putBoolean("kokoro_hq", v).apply()

    /** Read English voices with Misaki + Kokoro's raw model (on), or sherpa-onnx's reader. */
    var naturalReader: Boolean
        get() = sp.getBoolean("natural_reader", true)
        set(v) = sp.edit().putBoolean("natural_reader", v).apply()

    /** EQ, leveling, de-esser, compressor and limiter on Kokoro's voice. */
    var studioPolish: Boolean
        get() = sp.getBoolean("studio_polish", true)
        set(v) = sp.edit().putBoolean("studio_polish", v).apply()

    /** Say symbols in code, paths and links (slash, dot, underscore) and keep Markdown as written. */
    var readVerbatim: Boolean
        get() = sp.getBoolean("read_verbatim", false)
        set(v) = sp.edit().putBoolean("read_verbatim", v).apply()

    /** Very short lines borrow a longer line's style row, so they don't sound flat. */
    var steadyShortLines: Boolean
        get() = sp.getBoolean("steady_short_lines", true)
        set(v) = sp.edit().putBoolean("steady_short_lines", v).apply()

    /** Voice id that reads "quoted speech" (dialogue), or -1 to read quotes in the main voice. */
    var quoteVoice: Int
        get() = sp.getInt("quote_voice", -1)
        set(v) = sp.edit().putInt("quote_voice", v).apply()

    /** The voice other apps get from Android's text-to-speech, or -1 for the app's own voice. */
    var systemVoice: Int
        get() = sp.getInt("system_voice", -1)
        set(v) = sp.edit().putInt("system_voice", v).apply()

    /** Minutes the system voice keeps Kokoro loaded after it last spoke; 0 keeps it loaded. */
    var ttsIdleMinutes: Int
        get() = sp.getInt("tts_idle_minutes", 5)
        set(v) = sp.edit().putInt("tts_idle_minutes", v).apply()

    /** Background canvas: 0 off, 1 neural net, 2 matrix rain, 3 phosphor scope. */
    var bgEffect: Int
        get() = sp.getInt("bg_effect", 1)
        set(v) = sp.edit().putInt("bg_effect", v).apply()

    var bgIntensity: Float
        get() = sp.getFloat("bg_intensity", 0.5f)
        set(v) = sp.edit().putFloat("bg_intensity", v).apply()

    /** Panel opacity (Settings → Appearance): cards, bars and sheets, 0.1 to 1. 1 is the normal look. */
    var alphaCards: Float
        get() = sp.getFloat("alpha_cards", 1f)
        set(v) = sp.edit().putFloat("alpha_cards", v.coerceIn(0.1f, 1f)).apply()
    var alphaBars: Float
        get() = sp.getFloat("alpha_bars", 1f)
        set(v) = sp.edit().putFloat("alpha_bars", v.coerceIn(0.1f, 1f)).apply()
    var alphaSheets: Float
        get() = sp.getFloat("alpha_sheets", 1f)
        set(v) = sp.edit().putFloat("alpha_sheets", v.coerceIn(0.1f, 1f)).apply()

    /** Background pulses with the mic or Kokoro's voice. */
    var bgReactive: Boolean
        get() = sp.getBoolean("bg_reactive", true)
        set(v) = sp.edit().putBoolean("bg_reactive", v).apply()

    /** Mic noise filter for dictation: 0 quiet room, 1 normal, 2 noisy room. */
    var micNoise: Int
        get() = sp.getInt("mic_noise", 1)
        set(v) = sp.edit().putInt("mic_noise", v).apply()

    /** Which mic dictation records from: 0 Auto, 1 phone mic only, 2 Bluetooth headset. */
    var micSource: Int
        get() = sp.getInt("mic_source", 0)
        set(v) = sp.edit().putInt("mic_source", v).apply()

    /** Music and videos while dictating: 0 lower their volume, 1 pause them, 2 leave them alone. */
    var mediaWhileDictating: Int
        get() = sp.getInt("media_dictating", 0)
        set(v) = sp.edit().putInt("media_dictating", v).apply()

    /** Unpinned transcripts History keeps; 0 = no limit (the default). */
    var historyCap: Int
        get() = sp.getInt("history_cap", 0)
        set(v) = sp.edit().putInt("history_cap", v).apply()

    /** Clip: a trim handle let go next to a quiet spot moves onto it. */
    var clipSnap: Boolean
        get() = sp.getBoolean("clip_snap", true)
        set(v) = sp.edit().putBoolean("clip_snap", v).apply()

    /** Video quality for YouTube downloads: Clip's picker and Share > Save video both use it. */
    var clipQuality: com.uni404.speechkit.engine.YouTube.Quality
        get() = runCatching { com.uni404.speechkit.engine.YouTube.Quality.valueOf(sp.getString("clip_quality", null) ?: "P1080") }
            .getOrDefault(com.uni404.speechkit.engine.YouTube.Quality.P1080)
        set(v) = sp.edit().putString("clip_quality", v.name).apply()

    /** Settings → Engine → Clip cache: how long loaded YouTube videos stay. 24 hours by default. */
    var clipKeep: ClipCache.Keep
        get() = runCatching { ClipCache.Keep.valueOf(sp.getString("clip_keep", null) ?: "DAY") }.getOrDefault(ClipCache.Keep.DAY)
        set(v) = sp.edit().putString("clip_keep", v.name).apply()

    /** Clip cache size cap in GB (1, 2, 5 or a custom number). 2 GB by default. */
    var clipCacheGb: Float
        get() = sp.getFloat("clip_cache_gb", 2f)
        set(v) = sp.edit().putFloat("clip_cache_gb", v).apply()
}
