package com.uni404.speechkit.engine

/** Splits a long phoneme string into pieces Kokoro can say in one pass, at the gentlest break. */
object KokoroPhonemes {
    private val BREAKS = listOf("!.?…", ":;", ",—", " ")

    fun split(ps: String, max: Int = KokoroOrt.MAX_TOKENS): List<String> {
        val t = ps.trim()
        if (t.isEmpty()) return emptyList()
        if (t.length <= max) return listOf(t)
        for (set in BREAKS) {
            // the last break that leaves a decent first piece
            val i = (max - 1 downTo max / 4).firstOrNull { t[it] in set }
            if (i != null) {
                val cut = if (set == " ") i else i + 1
                return listOf(t.substring(0, cut).trim()) + split(t.substring(cut), max)
            }
        }
        return listOf(t.substring(0, max)) + split(t.substring(max), max)
    }
}
