package com.uni404.speechkit.engine.g2p

import java.io.BufferedReader
import java.text.Normalizer

/**
 * Misaki's English dictionary lookup, ported line for line from hexgrad/misaki en.py
 * (Apache-2.0), the front end Kokoro was trained on. Gold entries first, then silver;
 * readings that depend on the part of speech ("read", "record", "live", "lead", "close")
 * pick the one for the tagger's tag. Also -s, -ed and -ing forms, letter-by-letter names,
 * and the little words whose sound depends on the next word (the, a, to, in).
 *
 * Numbers never get here: TextNormalizer turns them into words first.
 */
class MisakiLexicon(val british: Boolean, gold: BufferedReader, silver: BufferedReader) {
    /** A dictionary value: plain phonemes, or phonemes per tag (a null means "none for this tag"). */
    private val golds = load(gold)
    private val silvers = load(silver)

    /** Readings by the part of speech they need. */
    class Tagged(val byTag: Map<String, String?>) { val default: String? get() = byTag["DEFAULT"] }

    private fun load(r: BufferedReader): HashMap<String, Any> {
        val m = HashMap<String, Any>(200_000)
        r.useLines { lines ->
            for (l in lines) {
                val tab = l.indexOf('\t')
                if (tab <= 0) continue
                val k = l.substring(0, tab)
                val v = l.substring(tab + 1)
                m[k] = if (v.startsWith("@")) {
                    Tagged(v.substring(1).split(';').associate { p ->
                        val eq = p.indexOf('=')
                        p.substring(0, eq) to p.substring(eq + 1).ifEmpty { null }
                    })
                } else v
            }
        }
        return m
    }

    /**
     * Misaki's grow_dictionary without building it: a lowercase word also answers for its
     * Capitalized form and the other way round, unless the dictionary has that form itself.
     */
    private fun get(d: HashMap<String, Any>, w: String): Any? {
        d[w]?.let { return it }
        if (w.length < 2) return null
        val lower = w.lowercase()
        return when {
            w == lower -> capitalize(w).takeIf { it != w }?.let { d[it] }
            w == capitalize(lower) -> d[lower]
            else -> null
        }
    }

    fun gold(w: String) = get(golds, w)
    fun silver(w: String) = get(silvers, w)
    fun inGold(w: String) = gold(w) != null
    private fun inDict(w: String) = gold(w) != null || silver(w) != null

    /** Phonemes and how sure (4 gold, 3 silver or derived, 2 built from parts). */
    data class Hit(val ps: String, val rating: Int)

    class Ctx(val futureVowel: Boolean? = null, val futureTo: Boolean = false)

    // -------------------------------------------------------------- lookup

    private fun getNNP(word: String): Hit? {
        val sb = StringBuilder()
        for (c in word) {
            if (!c.isLetter()) continue
            val p = gold(c.uppercaseChar().toString()) as? String ?: return null
            sb.append(p)
        }
        val ps = applyStress(sb.toString(), 0.0) ?: return null
        val i = ps.lastIndexOf(SECONDARY)
        val out = if (i < 0) ps else ps.substring(0, i) + PRIMARY + ps.substring(i + 1)
        return Hit(out, 3)
    }

    private fun specialCase(word: String, tag: String?, stress: Double?, ctx: Ctx): Hit? {
        if (word in SYMBOLS) return lookup(SYMBOLS.getValue(word), null, null, ctx)
        val inner = word.trim('.')
        if ('.' in inner && word.replace(".", "").all { it.isLetter() } && word.replace(".", "").isNotEmpty() &&
            word.split('.').maxOf { it.length } < 3
        ) return getNNP(word)
        when (word) {
            "a", "A" -> return Hit(if (tag == "DT") "ɐ" else "ˈA", 4)
            "am", "Am", "AM" -> return when {
                tag?.startsWith("NN") == true -> getNNP(word)
                ctx.futureVowel == null || word != "am" || (stress != null && stress > 0) -> (gold("am") as? String)?.let { Hit(it, 4) }
                else -> Hit("ɐm", 4)
            }
            "an", "An", "AN" -> return if (word == "AN" && tag?.startsWith("NN") == true) getNNP(word) else Hit("ɐn", 4)
            "I" -> if (tag == "PRP") return Hit("${SECONDARY}I", 4)
            "by", "By", "BY" -> if (parentTag(tag) == "ADV") return Hit("bˈI", 4)
        }
        if (word == "to" || word == "To" || (word == "TO" && (tag == "TO" || tag == "IN"))) {
            val p = when (ctx.futureVowel) { null -> gold("to") as? String ?: "tu"; false -> "tə"; true -> "tʊ" }
            return Hit(p, 4)
        }
        if (word == "in" || word == "In" || (word == "IN" && tag != "NNP")) {
            val s = if (ctx.futureVowel == null || tag != "IN") PRIMARY.toString() else ""
            return Hit(s + "ɪn", 4)
        }
        if (word == "the" || word == "The" || (word == "THE" && tag == "DT")) {
            return Hit(if (ctx.futureVowel == true) "ði" else "ðə", 4)
        }
        if (tag == "IN" && VS.matches(word)) return lookup("versus", null, null, ctx)
        if (word == "used" || word == "Used" || word == "USED") {
            val u = gold("used") as? Tagged ?: return null
            return Hit((if ((tag == "VBD" || tag == "JJ") && ctx.futureTo) u.byTag["VBD"] else u.default) ?: return null, 4)
        }
        return null
    }

    fun isKnown(word: String, tag: String?): Boolean {
        if (inDict(word) || word in SYMBOLS) return true
        if (!isAlpha(word) || !word.all { it.code in LEXICON_ORDS }) return false
        if (word.length == 1) return true
        if (word == word.uppercase() && gold(word.lowercase()) != null) return true
        return word.substring(1) == word.substring(1).uppercase()
    }

    fun lookup(word0: String, tag0: String?, stress: Double?, ctx: Ctx?): Hit? {
        var word = word0
        var tag = tag0
        var isNNP: Boolean? = null
        if (word == word.uppercase() && gold(word) == null) {
            word = word.lowercase()
            isNNP = tag == "NNP"
        }
        var v: Any? = gold(word)
        var rating = 4
        if (v == null && isNNP != true) { v = silver(word); rating = 3 }
        var ps: String? = when (v) {
            is String -> v
            is Tagged -> {
                if (ctx != null && ctx.futureVowel == null && v.byTag.containsKey("None")) tag = "None"
                else if (tag !in v.byTag) tag = parentTag(tag)
                if (v.byTag.containsKey(tag)) v.byTag[tag] else v.default
            }
            else -> null
        }
        if (ps == null || (isNNP == true && PRIMARY !in ps)) {
            getNNP(word)?.let { return it }
        }
        ps = applyStress(ps ?: return null, stress) ?: return null
        return Hit(ps, rating)
    }

    private fun s(stem: String?): String? = when {
        stem.isNullOrEmpty() -> null
        stem.last() in "ptkfθ" -> stem + "s"
        stem.last() in "szʃʒʧʤ" -> stem + (if (british) "ɪ" else "ᵻ") + "z"
        else -> stem + "z"
    }

    fun stemS(word: String, tag: String?, stress: Double?, ctx: Ctx?): Hit? {
        if (word.length < 3 || !word.endsWith("s")) return null
        val stem = when {
            !word.endsWith("ss") && isKnown(word.dropLast(1), tag) -> word.dropLast(1)
            (word.endsWith("'s") || (word.length > 4 && word.endsWith("es") && !word.endsWith("ies"))) && isKnown(word.dropLast(2), tag) -> word.dropLast(2)
            word.length > 4 && word.endsWith("ies") && isKnown(word.dropLast(3) + "y", tag) -> word.dropLast(3) + "y"
            else -> return null
        }
        val h = lookup(stem, tag, stress, ctx) ?: return null
        return s(h.ps)?.let { Hit(it, h.rating) }
    }

    private fun ed(stem: String?): String? = when {
        stem.isNullOrEmpty() -> null
        stem.last() in "pkfθʃsʧ" -> stem + "t"
        stem.last() == 'd' -> stem + (if (british) "ɪ" else "ᵻ") + "d"
        stem.last() != 't' -> stem + "d"
        british || stem.length < 2 -> stem + "ɪd"
        stem[stem.length - 2] in US_TAUS -> stem.dropLast(1) + "ɾᵻd"
        else -> stem + "ᵻd"
    }

    fun stemEd(word: String, tag: String?, stress: Double?, ctx: Ctx?): Hit? {
        if (word.length < 4 || !word.endsWith("d")) return null
        val stem = when {
            !word.endsWith("dd") && isKnown(word.dropLast(1), tag) -> word.dropLast(1)
            word.length > 4 && word.endsWith("ed") && !word.endsWith("eed") && isKnown(word.dropLast(2), tag) -> word.dropLast(2)
            else -> return null
        }
        val h = lookup(stem, tag, stress, ctx) ?: return null
        return ed(h.ps)?.let { Hit(it, h.rating) }
    }

    private fun ing(stem: String?): String? = when {
        stem.isNullOrEmpty() -> null
        british -> if (stem.last() in "əː") null else stem + "ɪŋ"
        stem.length > 1 && stem.last() == 't' && stem[stem.length - 2] in US_TAUS -> stem.dropLast(1) + "ɾɪŋ"
        else -> stem + "ɪŋ"
    }

    fun stemIng(word: String, tag: String?, stress: Double?, ctx: Ctx?): Hit? {
        if (word.length < 5 || !word.endsWith("ing")) return null
        val stem = when {
            word.length > 5 && isKnown(word.dropLast(3), tag) -> word.dropLast(3)
            isKnown(word.dropLast(3) + "e", tag) -> word.dropLast(3) + "e"
            word.length > 5 && DOUBLE_ING.containsMatchIn(word) && isKnown(word.dropLast(4), tag) -> word.dropLast(4)
            else -> return null
        }
        val h = lookup(stem, tag, stress, ctx) ?: return null
        return ing(h.ps)?.let { Hit(it, h.rating) }
    }

    fun getWord(word0: String, tag: String?, stress: Double?, ctx: Ctx): Hit? {
        specialCase(word0, tag, stress, ctx)?.let { return it }
        var word = word0
        val wl = word.lowercase()
        if (word.length > 1 && isAlpha(word.replace("'", "")) && word != wl && (tag != "NNP" || word.length > 7) &&
            !inDict(word) && (word == word.uppercase() || word.substring(1) == word.substring(1).lowercase()) &&
            (inDict(wl) || stemS(wl, tag, stress, ctx) != null || stemEd(wl, tag, stress, ctx) != null || stemIng(wl, tag, stress, ctx) != null)
        ) word = wl
        if (isKnown(word, tag)) return lookup(word, tag, stress, ctx)
        if (word.endsWith("s'") && isKnown(word.dropLast(2) + "'s", tag)) return lookup(word.dropLast(2) + "'s", tag, stress, ctx)
        if (word.endsWith("'") && isKnown(word.dropLast(1), tag)) return lookup(word.dropLast(1), tag, stress, ctx)
        stemS(word, tag, stress, ctx)?.let { return it }
        stemEd(word, tag, stress, ctx)?.let { return it }
        stemIng(word, tag, stress ?: 0.5, ctx)?.let { return it }
        return null
    }

    /** One word (or a few glued subtokens) with its tag; [tokenStress] is an inline [word](+1) override. */
    fun word(text: String, tag: String?, tokenStress: Double?, ctx: Ctx): Hit? {
        var w = text.replace('\u2018', '\'').replace('\u2019', '\'')
        w = Normalizer.normalize(w, Normalizer.Form.NFKC)
        val stress = if (w == w.lowercase()) null else if (w == w.uppercase()) CAP_STRESSES.second else CAP_STRESSES.first
        val h = getWord(w, tag, stress, ctx) ?: return null
        return applyStress(h.ps, tokenStress)?.let { Hit(it, h.rating) }
    }

    /** Known to Misaki as it stands or as a regular -s, -ed or -ing form. */
    fun knows(word: String): Boolean {
        val c = Ctx()
        return getWord(word, null, null, c) != null || getWord(word.lowercase(), null, null, c) != null
    }

    companion object {
        const val PRIMARY = 'ˈ'
        const val SECONDARY = 'ˌ'
        private const val STRESSES = "ˌˈ"
        val VOWELS = "AIOQWYaiuæɑɒɔəɛɜɪʊʌᵻ".toSet()
        val CONSONANTS = "bdfhjklmnpstvwzðŋɡɹɾʃʒʤʧθ".toSet()
        private val DIPHTHONGS = "AIOQWYʤʧ".toSet()
        private val US_TAUS = "AIOWYiuæɑəɛɪɹʊʌ".toSet()
        private val CAP_STRESSES = 0.5 to 2.0
        private val SYMBOLS = mapOf("%" to "percent", "&" to "and", "+" to "plus", "@" to "at")
        private val LEXICON_ORDS = (listOf(39, 45) + (65..90) + (97..122)).toSet()
        private val VS = Regex("(?i)vs\\.?")
        private val DOUBLE_ING = Regex("([bcdgklmnprstvxz])\\1ing$|cking$")

        fun stressWeight(ps: String?) = ps?.sumOf { if (it in DIPHTHONGS) 2L else 1L }?.toInt() ?: 0

        /** Python's str.isalpha: non-empty and every character a letter. */
        fun isAlpha(s: String) = s.isNotEmpty() && s.all { it.isLetter() }

        /** Python's str.capitalize. */
        fun capitalize(s: String) = if (s.isEmpty()) s else s.substring(0, 1).uppercase() + s.substring(1).lowercase()

        fun parentTag(tag: String?): String? = when {
            tag == null -> null
            tag.startsWith("VB") -> "VERB"
            tag.startsWith("NN") -> "NOUN"
            tag.startsWith("ADV") || tag.startsWith("RB") -> "ADV"
            tag.startsWith("ADJ") || tag.startsWith("JJ") -> "ADJ"
            else -> tag
        }

        private fun restress(ps: String): String {
            // each stress mark moves to just before the next vowel
            val pos = DoubleArray(ps.length) { it.toDouble() }
            for (i in ps.indices) if (ps[i] in STRESSES) {
                val j = (i until ps.length).firstOrNull { ps[it] in VOWELS } ?: continue
                pos[i] = j - 0.5
            }
            return ps.indices.sortedWith(compareBy({ pos[it] }, { it })).map { ps[it] }.joinToString("")
        }

        /** Misaki's apply_stress: -2 strips stress, -1 demotes, 0.5/1 adds secondary, 2 primary. */
        fun applyStress(ps: String?, stress: Double?): String? {
            if (ps == null) return null
            if (stress == null) return ps
            val hasP = PRIMARY in ps
            val hasAny = ps.any { it in STRESSES }
            val hasVowel = ps.any { it in VOWELS }
            return when {
                stress < -1 -> ps.replace(PRIMARY.toString(), "").replace(SECONDARY.toString(), "")
                stress == -1.0 || ((stress == 0.0 || stress == -0.5) && hasP) ->
                    ps.replace(SECONDARY.toString(), "").replace(PRIMARY, SECONDARY)
                (stress == 0.0 || stress == 0.5 || stress == 1.0) && !hasAny -> if (!hasVowel) ps else restress(SECONDARY + ps)
                stress >= 1 && !hasP && SECONDARY in ps -> ps.replace(SECONDARY, PRIMARY)
                stress > 1 && !hasAny -> if (!hasVowel) ps else restress(PRIMARY + ps)
                else -> ps
            }
        }
    }
}
