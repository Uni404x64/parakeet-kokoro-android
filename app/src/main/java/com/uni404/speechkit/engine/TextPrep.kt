package com.uni404.speechkit.engine

import android.content.Context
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
    class Prepared(val text: String, val unknown: List<String>, val guessed: List<String>)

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

    @Synchronized
    fun prepare(text: String, british: Boolean): Prepared {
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
