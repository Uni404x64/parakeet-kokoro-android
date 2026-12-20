package com.uni404.speechkit.engine

/**
 * Kokoro v1.0 speaker table (sid order matches voices.bin). A voice of your own has a
 * [recipe] and an [id] from 1000 up; its [sid] is the first voice in its mix, which the
 * classic reader falls back to.
 */
data class Voice(val sid: Int, val code: String, val recipe: VoiceRecipe? = null, val id: Int = sid) {
    val name: String = recipe?.name ?: code.substringAfter('_').replaceFirstChar { it.uppercase() }
    val female: Boolean = code.getOrNull(1) == 'f'
    val british: Boolean = code.startsWith("b")
    /** American or British English, the voices Misaki reads for. */
    val english: Boolean = code[0] == 'a' || code[0] == 'b'
    val language: String = when (code[0]) {
        'a' -> "American English"
        'b' -> "British English"
        'e' -> "Spanish"
        'f' -> "French"
        'h' -> "Hindi"
        'i' -> "Italian"
        'j' -> "Japanese"
        'p' -> "Portuguese"
        'z' -> "Chinese"
        else -> "Other"
    }
    val label: String get() = if (recipe != null) "$name · mix" else "$name · ${if (female) "F" else "M"}"
}

object Voices {
    private val CODES = listOf(
        "af_alloy", "af_aoede", "af_bella", "af_heart", "af_jessica", "af_kore", "af_nicole", "af_nova",
        "af_river", "af_sarah", "af_sky", "am_adam", "am_echo", "am_eric", "am_fenrir", "am_liam",
        "am_michael", "am_onyx", "am_puck", "am_santa", "bf_alice", "bf_emma", "bf_isabella", "bf_lily",
        "bm_daniel", "bm_fable", "bm_george", "bm_lewis", "ef_dora", "em_alex", "ff_siwis", "hf_alpha",
        "hf_beta", "hm_omega", "hm_psi", "if_sara", "im_nicola", "jf_alpha", "jf_gongitsune", "jf_nezumi",
        "jf_tebukuro", "jm_kumo", "pf_dora", "pm_alex", "pm_santa", "zf_xiaobei", "zf_xiaoni", "zf_xiaoxiao",
        "zf_xiaoyi", "zm_yunjian", "zm_yunxi", "zm_yunxia", "zm_yunyang", "em_santa",
    )
    val ALL: List<Voice> = CODES.mapIndexed { i, c -> Voice(i, c) }

    /** English first, since the bundled lexicons are English and Chinese. */
    val BY_LANGUAGE: Map<String, List<Voice>> =
        ALL.groupBy { it.language }.toList()
            .sortedBy { (lang, _) -> listOf("American English", "British English", "Chinese").indexOf(lang).let { if (it < 0) 99 else it } }
            .toMap()

    /** Your own voices (Voice lab), loaded at start. */
    @Volatile var custom: List<Voice> = emptyList()

    const val CUSTOM_BASE = 1000

    fun byId(id: Int): Voice =
        if (id >= CUSTOM_BASE) custom.firstOrNull { it.id == id } ?: ALL[3] else ALL.getOrElse(id) { ALL[3] }

    fun sidOf(code: String): Int? = CODES.indexOf(code).takeIf { it >= 0 }

    /** Voices that can go in a mix: the American and British ones. */
    val MIXABLE: List<Voice> get() = ALL.filter { it.english }

    /** A Voice for [recipe]; accent and the classic fallback come from its first voice. */
    fun of(recipe: VoiceRecipe, id: Int): Voice {
        val first = ALL.getOrElse(recipe.parts.firstOrNull()?.first ?: 3) { ALL[3] }
        return Voice(first.sid, first.code, recipe, id)
    }
}
