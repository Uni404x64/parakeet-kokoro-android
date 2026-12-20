package com.uni404.speechkit.engine

import android.content.Context
import com.uni404.speechkit.engine.g2p.MisakiG2P
import java.io.File

/**
 * Gets text ready for Kokoro: number/acronym cleanup, the user's own
 * pronunciations, and extra dictionary entries for word forms Kokoro's
 * dictionary lacks.
 *
 * The user's file is lexicon-custom.txt. One entry per line:
 *   Uni = you knee          (say it like these words)
 *   Uni || j u n i          (exact phonemes, Kokoro dictionary style)
 */
class TextPrep(private val ctx: Context, private val kokoroDir: () -> File) {
    class Prepared(
        val text: String,
        val unknown: List<String>,
        val guessed: List<String>,
        /** Placeholder or custom word -> what Misaki should say for it (natural reader only). */
        val overrides: Map<String, MisakiG2P.Override> = emptyMap(),
        /** [pause 1s] placeholders and their seconds (natural reader only). */
        val pauses: Map<String, Float> = emptyMap(),
        /** Dialogue voice switches: placeholder -> voice id, or Dialogue.MAIN / BACK. */
        val voices: Map<String, Int> = emptyMap(),
    )

    val customFile = File(ctx.filesDir, "lexicon-custom.txt")
    private val kokoroCustom = File(ctx.filesDir, "lexicon-custom.kokoro.txt")

    fun autoFile(british: Boolean) = File(ctx.filesDir, if (british) "lexicon-auto-gb.txt" else "lexicon-auto-us.txt")

    fun mainLexicon(british: Boolean) =
        File(kokoroDir(), if (british) "lexicon-gb-en.txt" else "lexicon-us-en.txt")

    /** Extra lexicon files for Kokoro, in load order (later wins). */
    fun extraLexicons(british: Boolean): List<File> = buildList {
        autoFile(british).takeIf { it.length() > 0 }?.let(::add)
        kokoroCustom.takeIf { it.length() > 0 }?.let(::add)
    }

    fun customText(): String = if (customFile.exists()) customFile.readText() else DEFAULT_CUSTOM

    @Synchronized
    fun saveCustom(text: String) {
        customFile.writeText(text)
        val lines = parse(text).filter { it.phonemes != null }
        if (lines.isEmpty()) kokoroCustom.delete()
        else kokoroCustom.writeText(lines.joinToString("\n", postfix = "\n") { "${it.word.lowercase()} || ${it.phonemes}" })
    }

    fun addSoundsLike(word: String, soundsLike: String) {
        val cur = customText().trimEnd()
        saveCustom("$cur\n$word = $soundsLike\n")
    }

    private class Entry(val word: String, val soundsLike: String?, val phonemes: String?)

    private fun parse(text: String): List<Entry> = text.lines().mapNotNull { raw ->
        val l = raw.trim()
        if (l.isEmpty() || l.startsWith("#")) return@mapNotNull null
        when {
            "||" in l -> Entry(l.substringBefore("||").trim(), null, l.substringAfter("||").trim().ifEmpty { return@mapNotNull null })
            "=" in l -> Entry(l.substringBefore("=").trim(), l.substringAfter("=").trim().ifEmpty { return@mapNotNull null }, null)
            else -> null
        }?.takeIf { it.word.isNotEmpty() }
    }

    /**
     * The natural reader's prep: the same number and symbol cleanup, but words are checked
     * against Misaki, and inline [word](/phonemes/) or [word](+1) marks and your exact-phoneme
     * entries go straight to Misaki instead of a dictionary file.
     */
    @Synchronized
    fun prepareNatural(text: String, g2p: MisakiG2P, verbatim: Boolean = false, quoteVoice: Voice? = null): Prepared {
        val entries = parse(customText())
        val subs = entries.filter { it.soundsLike != null }.associate { it.word to it.soundsLike!! }
        val overrides = HashMap<String, MisakiG2P.Override>()
        for (e in entries) e.phonemes?.let { overrides[e.word.lowercase()] = MisakiG2P.Override(e.word, phonemes = it.replace(" ", "")) }
        val marked = InlineMarks.extract(text)
        overrides.putAll(marked.overrides)
        val dialogue = Dialogue.mark(marked.text, Voices::byName, quoteVoice)
        // headings and list items get their own pauses; Markdown's symbols aren't read (unless verbatim)
        val shaped = if (verbatim) dialogue.text else TextPacker.structure(dialogue.text)
        val r = TextNormalizer.normalize(
            shaped, { w -> w in overrides || InlineMarks.isPlaceholder(w) || g2p.knows(w) }, subs,
            keepCaps = true, verbatim = verbatim,
        )
        return Prepared(r.text, r.unknown, r.guessed, overrides, marked.pauses, dialogue.voices)
    }

    @Synchronized
    fun prepare(text0: String, british: Boolean): Prepared {
        // the classic reader can't take inline phonemes; it reads the marked word as written
        val text = InlineMarks.strip(text0)
        val entries = parse(customText())
        val subs = entries.filter { it.soundsLike != null }.associate { it.word to it.soundsLike!! }
        val customWords = entries.filter { it.phonemes != null }.map { it.word.lowercase() }.toSet()
        val lexFile = mainLexicon(british)
        if (!lexFile.exists()) return Prepared(text, emptyList(), emptyList())
        val lex = Lexicon.get(lexFile)
        val auto = autoFile(british)
        val autoWords = loadAutoWords(auto)
        val newEntries = LinkedHashMap<String, String>()
        val known: (String) -> Boolean = { w ->
            lex.has(w) || w in customWords || w in autoWords || w in newEntries ||
                (lex.derive(w)?.also { newEntries[w] = it } != null)
        }
        val r = TextNormalizer.normalize(text, known, subs)
        if (newEntries.isNotEmpty()) {
            auto.appendText(newEntries.entries.joinToString("\n", postfix = "\n") { "${it.key} ${it.value}" })
            autoWords.addAll(newEntries.keys)
        }
        return Prepared(r.text, r.unknown, r.guessed)
    }

    private val autoCache = HashMap<String, MutableSet<String>>()

    private fun loadAutoWords(f: File): MutableSet<String> = autoCache.getOrPut(f.name) {
        HashSet<String>().also { s -> if (f.exists()) f.forEachLine { l -> l.substringBefore(' ').takeIf { it.isNotEmpty() }?.let(s::add) } }
    }

    companion object {
        const val DEFAULT_CUSTOM = """# How Kokoro should say words it doesn't know. One per line.
# Say it like these words:
#   Uni = you knee
# Or give exact phonemes (Kokoro dictionary style):
#   Uni || j ˈ u n i
"""
    }
}
