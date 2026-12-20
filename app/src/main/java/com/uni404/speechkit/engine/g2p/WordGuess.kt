package com.uni404.speechkit.engine.g2p

import com.uni404.speechkit.engine.g2p.MisakiLexicon.Companion.PRIMARY
import com.uni404.speechkit.engine.g2p.MisakiLexicon.Companion.SECONDARY
import com.uni404.speechkit.engine.g2p.MisakiLexicon.Companion.VOWELS
import com.uni404.speechkit.engine.g2p.MisakiLexicon.Hit

/**
 * The last resort for a word Misaki has no entry for, in three tries:
 *  1. known parts: a prefix or suffix on a known word (downloader = download + er,
 *     unshareable = un + share + able), rating 2
 *  2. two known words glued together (keyboardist, speechkit), rating 2
 *  3. English spelling rules, rating 1: a guess, and the word stays underlined so a
 *     pronunciation can be added
 * Misaki itself uses espeak-ng or a neural model here; neither ships in the app.
 */
class WordGuess(private val lex: MisakiLexicon) {

    fun guess(raw: String): Hit? {
        val w = raw.lowercase().filter { it.isLetter() || it == '\'' }.trim('\'')
        if (w.isEmpty() || w.any { it !in 'a'..'z' && it != '\'' }) return null
        EXTRA[w]?.let { return Hit(dialect(it), 3) }
        parts(w, 0)?.let { return Hit(it, 2) }
        compound(w)?.let { return Hit(it, 2) }
        return Hit(rules(w), 1)
    }

    /** Readable from a known word plus a prefix or suffix, or two known words. */
    fun knowsParts(raw: String): Boolean {
        val w = raw.lowercase()
        if (w.isEmpty() || w.any { it !in 'a'..'z' }) return false
        return w in EXTRA || parts(w, 0) != null || compound(w) != null
    }

    private fun known(w: String): String? =
        lex.word(w, null, null, MisakiLexicon.Ctx())?.ps?.takeIf { it.isNotEmpty() }

    private fun stemOf(stem: String, depth: Int): String? {
        if (stem.length < 3) return null
        known(stem)?.let { return it }
        if (stem.last() != 'e') known(stem + "e")?.let { return it }
        if (stem.length > 3 && stem.last() == stem[stem.length - 2] && stem.last() !in "aeiou") known(stem.dropLast(1))?.let { return it }
        if (stem.endsWith("i")) known(stem.dropLast(1) + "y")?.let { return it }
        return if (depth < 1) parts(stem, depth + 1) else null
    }

    private fun parts(w: String, depth: Int): String? {
        for ((suf, ps, shift) in SUFFIXES) {
            if (w.length > suf.length + 2 && w.endsWith(suf)) {
                val stem = stemOf(w.dropLast(suf.length), depth) ?: continue
                val s = if (shift) applyStressShift(stem) else stem
                return s + dialect(ps)
            }
        }
        for ((pre, ps) in PREFIXES) {
            if (w.length > pre.length + 2 && w.startsWith(pre)) {
                val rest = stemOf(w.substring(pre.length), depth) ?: continue
                return dialect(ps) + rest
            }
        }
        return null
    }

    /** A suffix like -ity or -ization takes the main stress, so the word's own drops to secondary. */
    private fun applyStressShift(ps: String) = MisakiLexicon.applyStress(ps, -1.0) ?: ps

    private fun compound(w: String): String? {
        if (w.length < 6) return null
        for (cut in w.length - 3 downTo 3) {
            val a = known(w.substring(0, cut)) ?: continue
            val b = known(w.substring(cut)) ?: continue
            return a + (MisakiLexicon.applyStress(b, -1.0) ?: b)
        }
        return null
    }

    // ------------------------------------------------------------ spelling rules

    /**
     * Left to right, longest spelling first. Rough, but far better than saying nothing.
     * Stress goes on the first vowel, or the second after an unstressed prefix like be- or de-.
     */
    fun rules(w: String): String {
        val out = ArrayList<String>()
        var i = 0
        val s = w.replace("'", "")
        fun at(k: Int) = s.getOrNull(k)
        fun isV(c: Char?) = c != null && c in "aeiouy"
        while (i < s.length) {
            val rest = s.substring(i)
            val end = i == 0
            // whole-word endings
            when {
                rest == "e" && i > 1 -> { i++; continue }
                rest == "es" && i > 2 && at(i - 1) !in "sxzh".toList() -> { out += "z"; i += 2; continue }
                rest == "ed" && i > 2 -> { out += if (at(i - 1) in listOf('t', 'd')) "ᵻd" else if (at(i - 1) in listOf('p', 'k', 's', 'f', 'x')) "t" else "d"; i += 2; continue }
                rest == "y" && i > 0 -> { out += if (s.count { it in "aeiou" } >= 1 && i > 2) "i" else "I"; i++; continue }
                rest == "le" && i > 0 && !isV(at(i - 1)) -> { out += "ᵊl"; i += 2; continue }
            }
            // magic e: vowel, one consonant, final e
            val c = s[i]
            if (c in "aeiou" && i + 2 == s.length - 1 && s.last() == 'e' && !isV(at(i + 1)) && at(i + 1) != 'r') {
                out += when (c) { 'a' -> "A"; 'e' -> "i"; 'i' -> "I"; 'o' -> "O"; else -> "u" }
                i++; continue
            }
            val hit = RULES.firstOrNull { (g, _) -> rest.startsWith(g) && (g != "y" || !end) }
            if (hit != null) {
                var p = hit.second
                // soft c and g before e, i, y
                if (hit.first == "c" && isV(at(i + 1)) && at(i + 1) in listOf('e', 'i', 'y')) p = "s"
                if (hit.first == "g" && at(i + 1) in listOf('e', 'i', 'y') && i + 1 < s.length - 1) p = "ʤ"
                if (hit.first == "y" && !isV(at(i + 1))) p = "ɪ"
                out += p
                i += hit.first.length
                // one sound for a doubled consonant
                if (hit.first.length == 1 && !isV(c) && at(i) == c) i++
                continue
            }
            if (end && c == 'y') { out += "j"; i++; continue }
            i++
        }
        return dialect(stress(out.joinToString("")))
    }

    private fun stress(ps: String): String {
        val vs = ps.indices.filter { ps[it] in VOWELS }
        if (vs.isEmpty()) return ps
        val target = if (vs.size > 1 && UNSTRESSED_START.any { ps.startsWith(it) }) vs[1] else vs[0]
        // unstressed short vowels after the stressed one become schwa
        val sb = StringBuilder()
        for ((k, ch) in ps.withIndex()) {
            if (k == target) sb.append(PRIMARY)
            sb.append(if (k > target && k in vs && k == vs.last() && ch in "æɛʌɑ" && vs.size > 1) 'ə' else ch)
        }
        return sb.toString()
    }

    /** British voices: Misaki's GB symbols (no r after a vowel, Q for "oh"). */
    private fun dialect(ps: String): String {
        if (!lex.british) return ps
        return ps.replace('O', 'Q').replace("ɜɹ", "ɜː").replace("ɑɹ", "ɑː").replace("ɔɹ", "ɔː")
            .replace("ɛɹ", "ɛə").replace("ɪɹ", "ɪə").replace("əɹ", "ə").replace('ᵻ', 'ɪ').replace('ɾ', 't')
            .replace(Regex("ɹ(?![${VOWELS.joinToString("")}])"), "")
    }

    companion object {
        /** Words Kokoro's sherpa-onnx dictionary had that Misaki's doesn't. */
        private val EXTRA = mapOf("kokoro" to "kˈOkəɹO", "misaki" to "misˈɑki")
        private val UNSTRESSED_START = listOf("bᵻ", "bɪ", "dᵻ", "dɪ", "ɹᵻ", "ɐ", "ə")

        /** Suffix, its sound (US), and whether it takes the main stress. Longest first. */
        private val SUFFIXES = listOf(
            Triple("ization", "əzˈAʃən", true), Triple("isation", "əzˈAʃən", true),
            Triple("ations", "ˈAʃənz", true), Triple("ation", "ˈAʃən", true),
            Triple("ments", "mənts", false), Triple("ment", "mənt", false),
            Triple("nesses", "nəsᵻz", false), Triple("ness", "nəs", false),
            Triple("lessly", "ləsli", false), Triple("less", "ləs", false),
            Triple("fully", "fəli", false), Triple("ful", "fəl", false),
            Triple("ability", "əbˈɪlᵻɾi", true), Triple("able", "əbᵊl", false), Triple("ible", "əbᵊl", false),
            Triple("izing", "ˌIzɪŋ", false), Triple("ized", "ˌIzd", false), Triple("izes", "ˌIzᵻz", false), Triple("ize", "ˌIz", false),
            Triple("ising", "ˌIzɪŋ", false), Triple("ised", "ˌIzd", false), Triple("ise", "ˌIz", false),
            Triple("ists", "ɪsts", false), Triple("ist", "ɪst", false), Triple("isms", "ˌɪzəmz", false), Triple("ism", "ˌɪzəm", false),
            Triple("ships", "ʃˌɪps", false), Triple("ship", "ʃˌɪp", false), Triple("hood", "hˌʊd", false), Triple("dom", "dəm", false),
            Triple("wise", "wˌIz", false), Triple("like", "lˌIk", false), Triple("ward", "wəɹd", false), Triple("wards", "wəɹdz", false),
            Triple("ity", "ᵻɾi", true), Triple("ish", "ɪʃ", false), Triple("ly", "li", false),
            Triple("ers", "əɹz", false), Triple("er", "əɹ", false), Triple("ors", "əɹz", false), Triple("or", "əɹ", false),
            Triple("y", "i", false),
        )

        private val PREFIXES = listOf(
            "counter" to "kˈWntəɹ", "under" to "ˌʌndəɹ", "super" to "sˌupəɹ", "inter" to "ˌɪntəɹ", "hyper" to "hˌIpəɹ",
            "cyber" to "sˌIbəɹ", "micro" to "mˌIkɹO", "multi" to "mˌʌlti", "trans" to "tɹˌænz", "over" to "ˌOvəɹ",
            "anti" to "ˌænti", "auto" to "ˌɔɾO", "semi" to "sˌɛmi", "tele" to "tˌɛlə", "self" to "sˌɛlf", "mega" to "mˌɛɡə",
            "post" to "pˌOst", "non" to "nˌɑn", "out" to "ˌWt", "sub" to "sˌʌb", "dis" to "dˌɪs", "mis" to "mˌɪs",
            "pre" to "pɹˌi", "bio" to "bˌIO", "un" to "ˌʌn", "re" to "ɹˌi", "co" to "kˌO", "de" to "dˌi",
        )

        /** Spelling to sound, longest spelling first within each start letter. */
        private val RULES: List<Pair<String, String>> = listOf(
            "tion" to "ʃən", "sion" to "ʒən", "ture" to "ʧəɹ", "eigh" to "A", "ough" to "O", "augh" to "ɔ",
            "igh" to "I", "tch" to "ʧ", "dge" to "ʤ", "air" to "ɛɹ", "ear" to "ɪɹ", "eer" to "ɪɹ", "oar" to "ɔɹ", "our" to "Wəɹ",
            "sch" to "sk", "chr" to "kɹ", "que" to "k",
            "ch" to "ʧ", "sh" to "ʃ", "th" to "θ", "ph" to "f", "wh" to "w", "ck" to "k", "ng" to "ŋ", "qu" to "kw",
            "kn" to "n", "wr" to "ɹ", "gn" to "n", "mb" to "m", "gh" to "", "ee" to "i", "ea" to "i", "oo" to "u",
            "ou" to "W", "ow" to "O", "ai" to "A", "ay" to "A", "oa" to "O", "oi" to "Y", "oy" to "Y", "au" to "ɔ",
            "aw" to "ɔ", "ei" to "A", "ey" to "A", "ie" to "i", "ue" to "u", "ew" to "u", "ui" to "u",
            "ar" to "ɑɹ", "or" to "ɔɹ", "er" to "əɹ", "ir" to "ɜɹ", "ur" to "ɜɹ",
            "a" to "æ", "e" to "ɛ", "i" to "ɪ", "o" to "ɑ", "u" to "ʌ", "y" to "I",
            "b" to "b", "c" to "k", "d" to "d", "f" to "f", "g" to "ɡ", "h" to "h", "j" to "ʤ", "k" to "k",
            "l" to "l", "m" to "m", "n" to "n", "p" to "p", "q" to "k", "r" to "ɹ", "s" to "s", "t" to "t",
            "v" to "v", "w" to "w", "x" to "ks", "z" to "z",
        )
    }
}
