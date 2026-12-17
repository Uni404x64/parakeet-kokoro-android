package com.uni404.speechkit.engine

import java.io.File

/**
 * Kokoro's English dictionary, loaded in Kotlin so we can tell ahead of time
 * which words it would skip. The dictionary has base words ("dog", "minute")
 * but often not their forms ("dogs", "minutes", "that's"), so [derive] builds
 * those from the base word the way English inflects them. Derived words are
 * written to an extra lexicon file that Kokoro loads after the main one.
 */
class Lexicon(file: File) {
    private val map = HashMap<String, String>(200_000)

    init {
        file.forEachLine { line ->
            val sp = line.indexOf(' ')
            if (sp > 0 && !line.startsWith("#")) map[line.substring(0, sp)] = line.substring(sp + 1).trim()
        }
    }

    fun has(word: String) = map.containsKey(word)

    fun phones(word: String): String? = map[word] ?: derive(word, 0)

    /** Phonemes for an inflected form of a known word, or null. */
    fun derive(w: String, depth: Int = 0): String? {
        if (depth > 1 || w.length < 3) return null
        fun base(s: String): String? = map[s] ?: derive(s, depth + 1)

        // contractions and possessives
        CONTRACTIONS.forEach { (suffix, add) ->
            if (w.endsWith(suffix) && w.length > suffix.length) base(w.dropLast(suffix.length))?.let { return "$it $add" }
        }
        if (w.endsWith("'s") || w.endsWith("s'")) base(w.dropLast(2))?.let { return it + sSuffix(it) }

        if (w.endsWith("ies") && w.length > 4) base(w.dropLast(3) + "y")?.let { return "$it z" }
        if (w.endsWith("es") && w.length > 3 && SIBILANT_END.any { w.dropLast(2).endsWith(it) }) {
            base(w.dropLast(2))?.let { return "$it ᵻ z" }
        }
        if (w.endsWith("s") && !w.endsWith("ss") && w.length > 3) base(w.dropLast(1))?.let { return it + sSuffix(it) }

        if (w.endsWith("ied") && w.length > 4) base(w.dropLast(3) + "y")?.let { return "$it d" }
        if (w.endsWith("ed") && w.length > 4) {
            val stem = w.dropLast(2)
            (base(stem) ?: base(stem + "e") ?: undouble(stem)?.let { base(it) })?.let { return it + edSuffix(it) }
        }
        if (w.endsWith("ing") && w.length > 5) {
            val stem = w.dropLast(3)
            (base(stem) ?: base(stem + "e") ?: undouble(stem)?.let { base(it) })?.let { return "$it ɪ ŋ" }
        }
        if (w.endsWith("ly") && w.length > 5) base(w.dropLast(2))?.let { return "$it l i" }
        if (w.endsWith("ness") && w.length > 6) base(w.dropLast(4))?.let { return "$it n ə s" }
        return null
    }

    private fun undouble(stem: String): String? =
        if (stem.length > 2 && stem.last() == stem[stem.length - 2] && stem.last() !in "aeiou") stem.dropLast(1) else null

    private fun last(p: String) = p.trimEnd().substringAfterLast(' ')

    private fun sSuffix(p: String) = when (last(p)) {
        in SIBILANT_PH -> " ᵻ z"
        in VOICELESS_PH -> " s"
        else -> " z"
    }

    private fun edSuffix(p: String) = when (last(p)) {
        "t", "d", "ɾ" -> " ᵻ d"
        in VOICELESS_PH, "s", "ʃ", "ʧ" -> " t"
        else -> " d"
    }

    companion object {
        private val SIBILANT_END = listOf("s", "x", "z", "ch", "sh")
        private val SIBILANT_PH = setOf("s", "z", "ʃ", "ʒ", "ʧ", "ʤ")
        private val VOICELESS_PH = setOf("p", "t", "k", "f", "θ")
        private val CONTRACTIONS = listOf("n't" to "n t", "'re" to "ɹ", "'ll" to "l", "'ve" to "v", "'d" to "d", "'m" to "m")

        private val cache = HashMap<String, Lexicon>()

        @Synchronized
        fun get(file: File): Lexicon = cache.getOrPut(file.absolutePath) { Lexicon(file) }
    }
}
