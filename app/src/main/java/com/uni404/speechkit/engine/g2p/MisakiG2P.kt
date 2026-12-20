package com.uni404.speechkit.engine.g2p

import com.uni404.speechkit.engine.g2p.MisakiLexicon.Companion.PRIMARY
import com.uni404.speechkit.engine.g2p.MisakiLexicon.Companion.applyStress
import com.uni404.speechkit.engine.g2p.MisakiLexicon.Companion.stressWeight

/**
 * English text to Kokoro phonemes, the way Kokoro's own pipeline does it (Misaki's G2P,
 * ported from hexgrad/misaki en.py), with NLTK's tagger standing in for spaCy's. Words come
 * back with their phonemes too, so later steps can time each word.
 *
 * [fallback] handles a word Misaki has no entry for (Misaki uses espeak-ng or a neural
 * model there); it returns phonemes and a rating: 2 built from known parts, 1 a guess.
 */
class MisakiG2P(
    val lexicon: MisakiLexicon,
    private val tagger: PosTagger,
    private val fallback: (String) -> MisakiLexicon.Hit?,
) {
    /** The guesser behind [fallback], so the text box can ask whether a word needs it. */
    var guess: WordGuess? = null

    /** Kokoro can say [word] from the dictionary or from known parts, without guessing. */
    fun knows(word: String): Boolean = lexicon.knows(word) || guess?.knowsParts(word) == true

    /** A word or punctuation mark and what Kokoro will say for it. */
    class Word(val text: String, val phonemes: String, val rating: Int, val whitespace: String)

    class Result(
        val phonemes: String,
        val words: List<Word>,
        /** For each character of [phonemes], the index in [words] it came from (-1 for a space). */
        val owner: IntArray = IntArray(0),
    ) {
        /** Words read from spelling rules alone; worth a pronunciation fix. */
        val guessed: List<String> get() = words.filter { it.rating == 1 }.map { it.text }
    }

    /** An inline [word](/phonemes/) or [word](+1) from the text box, by its placeholder word. */
    class Override(val text: String, val phonemes: String? = null, val stress: Double? = null)

    private class Tok(val text: String, var tag: String? = null) {
        var phonemes: String? = null
        var rating = 0
        var stress: Double? = null
        var prespace = false
    }

    /** One whitespace-separated item: punctuation, an override, or a word made of subtokens. */
    private class Item(val parts: List<Tok>, val punct: Boolean, var whitespace: String = "") {
        val text get() = parts.joinToString("") { it.text }
    }

    fun phonemize(text: String, overrides: Map<String, Override> = emptyMap()): Result {
        val items = tokenize(text, overrides)
        tag(items)
        var ctx = MisakiLexicon.Ctx()
        for (it in items.asReversed()) {
            if (it.punct) { ctx = context(ctx, it.parts[0].phonemes, it.text); continue }
            val w = it.parts
            if (w.size == 1) {
                val tk = w[0]
                if (tk.phonemes == null) {
                    val h = lexicon.word(tk.text, tk.tag, tk.stress, ctx) ?: fallback(tk.text)
                    tk.phonemes = h?.ps ?: ""
                    tk.rating = h?.rating ?: 0
                }
                ctx = context(ctx, tk.phonemes, tk.text)
                continue
            }
            var left = 0
            var right = w.size
            var useFallback = false
            while (left < right) {
                val span = w.subList(left, right)
                val h = if (span.any { it.phonemes != null }) null else {
                    val merged = span.joinToString("") { it.text }
                    val stresses = span.mapNotNull { it.stress }.toSet()
                    lexicon.word(merged, span[0].tag, stresses.singleOrNull(), ctx)
                }
                if (h != null) {
                    w[left].phonemes = h.ps; w[left].rating = h.rating
                    for (x in w.subList(left + 1, right)) { x.phonemes = ""; x.rating = h.rating }
                    ctx = context(ctx, h.ps, span.joinToString("") { it.text })
                    right = left; left = 0
                } else if (left + 1 < right) {
                    left++
                } else {
                    right--
                    val tk = w[right]
                    if (tk.phonemes == null) {
                        if (tk.text.all { it in SUBTOKEN_JUNKS }) { tk.phonemes = ""; tk.rating = 3 }
                        else { useFallback = true; break }
                    }
                    left = 0
                }
            }
            if (useFallback) {
                val h = fallback(it.text)
                w[0].phonemes = h?.ps ?: ""; w[0].rating = h?.rating ?: 0
                for (x in w.drop(1)) { x.phonemes = ""; x.rating = w[0].rating }
                ctx = context(ctx, w[0].phonemes, it.text)
            } else resolve(w)
        }
        val words = items.map { item ->
            val sb = StringBuilder()
            for (tk in item.parts) {
                val p = tk.phonemes ?: ""
                if (tk.prespace && sb.isNotEmpty() && !sb.last().isWhitespace() && p.isNotEmpty()) sb.append(' ')
                sb.append(p)
            }
            // Kokoro v1.0 uses Misaki's flap and glottal-stop symbols T and t
            val ps = sb.toString().replace('ɾ', 'T').replace('ʔ', 't')
            Word(item.text, ps, item.parts.minOf { it.rating }, item.whitespace)
        }
        val out = StringBuilder()
        val owner = ArrayList<Int>()
        for ((wi, wd) in words.withIndex()) {
            out.append(wd.phonemes); repeat(wd.phonemes.length) { owner += wi }
            if (wd.whitespace.isNotEmpty() && out.isNotEmpty() && !out.last().isWhitespace()) { out.append(' '); owner += -1 }
        }
        // trim like String.trim, keeping the owners in step
        var a = 0; var b = out.length
        while (a < b && out[a].isWhitespace()) a++
        while (b > a && out[b - 1].isWhitespace()) b--
        return Result(out.substring(a, b), words, owner.subList(a, b).toIntArray())
    }

    // ------------------------------------------------------------ tokens

    private fun tokenize(text: String, overrides: Map<String, Override>): List<Item> {
        val items = ArrayList<Item>()
        for (m in CHUNK.findAll(text)) {
            val chunk = m.groupValues[1]
            val ws = m.groupValues[2]
            val start = items.size
            val core0 = chunk.trim { !it.isLetter() }
            val ov = overrides[core0] ?: overrides[core0.lowercase()]
            if (ov != null) {
                // keep punctuation stuck to the placeholder
                val core = chunk.trim { !it.isLetter() }
                val at = chunk.indexOf(core)
                addPuncts(items, chunk.substring(0, at))
                val t = Tok(ov.text)
                if (ov.phonemes != null) { t.phonemes = ov.phonemes; t.rating = 5 } else t.stress = ov.stress
                items += Item(listOf(t), punct = false)
                addPuncts(items, chunk.substring(at + core.length))
            } else {
                var group = ArrayList<Tok>()
                fun flush() { if (group.isNotEmpty()) { items += Item(group, punct = false); group = ArrayList() } }
                // U.S., e.g., a.m. stay one word, as spaCy keeps them
                val abbrev = ABBREV.find(chunk)?.value
                val subs = (abbrev?.let { a -> SUBTOKEN.findAll(a).map { it.value }.toList() } ?: emptyList()) +
                    SUBTOKEN.findAll(chunk.substring(abbrev?.length ?: 0)).map { it.value }
                for ((k, s) in subs.withIndex()) {
                    val inAbbrev = abbrev != null && subs.take(k + 1).sumOf { it.length } <= abbrev.length
                    // Mr., Dr., etc. are dictionary words with their dot
                    val dotWord = s == "." && group.isNotEmpty() && lexicon.inGold(group.joinToString("") { it.text } + ".")
                    val p = if (inAbbrev || dotWord) null else punctPhonemes(s, standalone = chunk == s)
                    if (p != null) { flush(); items += Item(listOf(Tok(s).also { it.phonemes = p; it.rating = 4 }), punct = true) }
                    else group += Tok(s)
                }
                flush()
            }
            if (items.size > start) items.last().whitespace = ws
        }
        return items
    }

    private fun addPuncts(items: MutableList<Item>, s: String) {
        for (c in s) punctPhonemes(c.toString(), false)?.let { items += Item(listOf(Tok(c.toString()).also { t -> t.phonemes = it; t.rating = 4 }), punct = true) }
    }

    /** Punctuation Kokoro hears (it shapes the melody), or null for a word part. */
    private fun punctPhonemes(s: String, standalone: Boolean): String? {
        if (s.any { it.isLetterOrDigit() }) return null
        if (standalone && (s == "-" || s == "–" || s == "--")) return "—"
        if (s.all { it in "-_'‘’" }) return null
        return s.map { c -> when (c) { '(' , '[', '{' -> '('; ')', ']', '}' -> ')'; else -> c } }
            .filter { it in PUNCTS || it == '(' || it == ')' }.joinToString("").ifEmpty { null }
    }

    private fun tag(items: List<Item>) {
        val toks = ArrayList<String>()
        val owner = ArrayList<Int>()
        var quoteOpen = false
        for ((i, it) in items.withIndex()) {
            if (it.punct) {
                var t = it.text
                if (t == "\"") { t = if (quoteOpen) "''" else "``"; quoteOpen = !quoteOpen }
                toks += t; owner += i; continue
            }
            val m = CONTRACTION.matchEntire(it.text)
            if (m != null) { toks += m.groupValues[1]; owner += i; toks += m.groupValues[2]; owner += -1 }
            else { toks += it.text; owner += i }
        }
        val tags = runCatching { tagger.tag(toks) }.getOrNull()?.toMutableList() ?: return
        imperatives(toks, tags)
        for (k in tags.indices) {
            val o = owner[k]
            if (o >= 0) items[o].parts.forEach { if (it.tag == null) it.tag = tags[k] }
        }
    }

    /**
     * The tagger learned from newspaper text, which has few commands, so it reads "Record your
     * voice" or "Close the door" as a noun or adverb. A heteronym that opens a sentence and
     * is followed by the, your, it and the like is a verb.
     */
    private fun imperatives(toks: List<String>, tags: MutableList<String>) {
        for (k in toks.indices) {
            val start = k == 0 || toks[k - 1] in SENTENCE_ENDS
            if (!start || k + 1 >= toks.size || tags[k + 1] !in OBJECT_TAGS) continue
            val v = lexicon.gold(toks[k].lowercase()) as? MisakiLexicon.Tagged ?: continue
            if (v.byTag.keys.any { it == "VERB" || it.startsWith("VB") }) tags[k] = "VB"
        }
    }

    /** Misaki's token_context: does the next sound start with a vowel, and is the next word "to". */
    private fun context(ctx: MisakiLexicon.Ctx, ps: String?, text: String): MisakiLexicon.Ctx {
        var vowel = ctx.futureVowel
        if (!ps.isNullOrEmpty()) {
            for (c in ps) {
                if (c in NON_QUOTE_PUNCTS) { vowel = null; break }
                if (c in MisakiLexicon.VOWELS) { vowel = true; break }
                if (c in MisakiLexicon.CONSONANTS) { vowel = false; break }
            }
        }
        val futureTo = text == "to" || text == "To" || text == "TO"
        return MisakiLexicon.Ctx(vowel, futureTo)
    }

    /** Misaki's resolve_tokens: how the pieces of one written word join and share stress. */
    private fun resolve(tokens: List<Tok>) {
        val text = tokens.joinToString("") { it.text }
        val classes = text.filter { it !in SUBTOKEN_JUNKS }.map { if (it.isLetter()) 0 else if (it.isDigit()) 1 else 2 }.toSet()
        val prespace = ' ' in text || '/' in text || classes.size > 1
        for ((i, tk) in tokens.withIndex()) {
            if (tk.phonemes == null) {
                if (i == tokens.lastIndex && tk.text.length == 1 && tk.text[0] in NON_QUOTE_PUNCTS) { tk.phonemes = tk.text; tk.rating = 3 }
                else if (tk.text.all { it in SUBTOKEN_JUNKS }) { tk.phonemes = ""; tk.rating = 3 }
            } else if (i > 0) tk.prespace = prespace
        }
        if (prespace) return
        data class S(val primary: Boolean, val weight: Int, val i: Int)
        val idx = tokens.withIndex().filter { !it.value.phonemes.isNullOrEmpty() }
            .map { S(PRIMARY in it.value.phonemes!!, stressWeight(it.value.phonemes), it.index) }
        if (idx.size == 2 && tokens[idx[0].i].text.length == 1) {
            val t = tokens[idx[1].i]; t.phonemes = applyStress(t.phonemes, -0.5); return
        }
        if (idx.size < 2 || idx.count { it.primary } <= (idx.size + 1) / 2) return
        val sorted = idx.sortedWith(compareBy<S>({ if (it.primary) 1 else 0 }, { it.weight }, { it.i }))
        for (s in sorted.take(idx.size / 2)) { val t = tokens[s.i]; t.phonemes = applyStress(t.phonemes, -0.5) }
    }

    companion object {
        private val CHUNK = Regex("(\\S+)(\\s*)")
        private val ABBREV = Regex("^(?:\\p{L}{1,3}\\.){2,}")
        /** Misaki's subtokenize regex. */
        private val SUBTOKEN = Regex(
            "^['‘’]+|\\p{Lu}(?=\\p{Lu}\\p{Ll})|(?:^-)?(?:\\d?[,.]?\\d)+|[-_]+|['‘’]{2,}|" +
                "\\p{L}*?(?:['‘’]\\p{L})*?\\p{Ll}(?=\\p{Lu})|\\p{L}+(?:['‘’]\\p{L})*|[^-_\\p{L}'‘’\\d]|['‘’]+$"
        )
        private val SENTENCE_ENDS = setOf(".", "!", "?", "``", "''", ":", ";", "—")
        private val OBJECT_TAGS = setOf("DT", "PRP", "PRP$", "PDT", "CD")
        private val CONTRACTION = Regex("(?i)(.+?)(n't|'s|'re|'ll|'ve|'d|'m)")
        private const val SUBTOKEN_JUNKS = "',-._‘’/"
        private const val PUNCTS = ";:,.!?—…\"“”"
        private val NON_QUOTE_PUNCTS = ";:,.!?—…".toSet()
    }
}
