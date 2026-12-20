package com.uni404.speechkit.engine

/** Splits a long phoneme string into pieces Kokoro can say in one pass, at the gentlest break. */
object KokoroPhonemes {
    private val BREAKS = listOf("!.?…", ":;", ",—", " ")

    fun split(ps: String, max: Int = KokoroOrt.MAX_TOKENS): List<String> = ranges(ps, max).map { ps.substring(it) }

    /** The same pieces as [split], as ranges into [ps] (without their edge spaces). */
    fun ranges(ps: String, max: Int = KokoroOrt.MAX_TOKENS): List<IntRange> {
        val out = ArrayList<IntRange>()
        var from = 0
        while (true) {
            while (from < ps.length && ps[from].isWhitespace()) from++
            var to = ps.length
            while (to > from && ps[to - 1].isWhitespace()) to--
            if (from >= to) return out
            if (to - from <= max) { out += from until to; return out }
            var cut = -1
            for (set in BREAKS) {
                // the last break that leaves a decent first piece
                val i = (from + max - 1 downTo from + max / 4).firstOrNull { ps[it] in set }
                if (i != null) { cut = if (set == " ") i else i + 1; break }
            }
            if (cut < 0) cut = from + max
            var end = cut
            while (end > from && ps[end - 1].isWhitespace()) end--
            out += from until end
            from = cut
        }
    }
}
