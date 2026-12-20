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
    /** hexgrad's overall grade for this voice (how much good training audio it had), or null. */
    val grade: String? get() = if (recipe != null) null else Voices.GRADES[code]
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

    /**
     * Overall grades from hexgrad's VOICES.md for Kokoro v1.0: estimates of the quality and
     * amount of each voice's training audio. A is best; most voices are C or D.
     */
    val GRADES: Map<String, String> = mapOf(
        "af_heart" to "A", "af_bella" to "A-", "af_nicole" to "B-", "af_aoede" to "C+", "af_kore" to "C+",
        "af_sarah" to "C+", "af_alloy" to "C", "af_nova" to "C", "af_sky" to "C-", "af_jessica" to "D", "af_river" to "D",
        "am_fenrir" to "C+", "am_michael" to "C+", "am_puck" to "C+", "am_echo" to "D", "am_eric" to "D", "am_liam" to "D",
        "am_onyx" to "D", "am_santa" to "D-", "am_adam" to "F+",
        "bf_emma" to "B-", "bf_isabella" to "C", "bf_alice" to "D", "bf_lily" to "D",
        "bm_fable" to "C", "bm_george" to "C", "bm_lewis" to "D+", "bm_daniel" to "D",
    )

    private val GRADE_ORDER = listOf("A", "A-", "B+", "B", "B-", "C+", "C", "C-", "D+", "D", "D-", "F+", "F")
    private fun gradeRank(v: Voice) = v.grade?.let { GRADE_ORDER.indexOf(it) } ?: 99

    /** English first, since the bundled lexicons are English and Chinese; best-graded voices first. */
    val BY_LANGUAGE: Map<String, List<Voice>> =
        ALL.groupBy { it.language }.toList()
            .sortedBy { (lang, _) -> listOf("American English", "British English", "Chinese").indexOf(lang).let { if (it < 0) 99 else it } }
            .associate { (lang, list) -> lang to list.sortedWith(compareBy({ gradeRank(it) }, { it.sid })) }

    /** Your own voices (Voice lab), loaded at start. */
    @Volatile var custom: List<Voice> = emptyList()

    const val CUSTOM_BASE = 1000

    fun byId(id: Int): Voice =
        if (id >= CUSTOM_BASE) custom.firstOrNull { it.id == id } ?: ALL[3] else ALL.getOrElse(id) { ALL[3] }

    fun sidOf(code: String): Int? = CODES.indexOf(code).takeIf { it >= 0 }

    /** A voice by what someone would type in a script: your own voice's name, a code, or a name. */
    fun byName(raw: String): Voice? {
        val n = raw.trim()
        if (n.isEmpty()) return null
        custom.firstOrNull { it.name.equals(n, true) }?.let { return it }
        sidOf(n.lowercase())?.let { return ALL[it] }
        val named = ALL.filter { it.name.equals(n, true) }
        return named.firstOrNull { it.english } ?: named.firstOrNull()
    }

    /** Voices that can go in a mix: the American and British ones. */
    val MIXABLE: List<Voice> get() = ALL.filter { it.english }

    /** A Voice for [recipe]; accent and the classic fallback come from its first voice. */
    fun of(recipe: VoiceRecipe, id: Int): Voice {
        val first = ALL.getOrElse(recipe.parts.firstOrNull()?.first ?: 3) { ALL[3] }
        return Voice(first.sid, first.code, recipe, id)
    }
}
