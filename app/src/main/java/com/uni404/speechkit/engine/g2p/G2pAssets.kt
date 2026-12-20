package com.uni404.speechkit.engine.g2p

import java.io.InputStream

/**
 * Loads Misaki's dictionaries and the tagger (built by CI into assets/g2p) once per
 * dialect and keeps them. [open] reads a file by name; returns null when it isn't there.
 */
class G2pAssets(private val open: (String) -> InputStream?) {
    private var tagger: PosTagger? = null
    private val byDialect = HashMap<Boolean, MisakiG2P>()

    fun present(): Boolean = open("tagger.bin")?.use { true } ?: false

    @Synchronized
    fun g2p(british: Boolean): MisakiG2P? = byDialect[british] ?: run {
        val p = if (british) "gb" else "us"
        val gold = open("${p}_gold.tsv") ?: return null
        val silver = open("${p}_silver.tsv") ?: run { gold.close(); return null }
        val lex = MisakiLexicon(british, gold.bufferedReader(), silver.bufferedReader())
        val tg = tagger ?: (open("tagger.bin") ?: return null).let { PosTagger(it) }.also { tagger = it }
        val guess = WordGuess(lex)
        MisakiG2P(lex, tg) { guess.guess(it) }.also { g ->
            g.guess = guess
            // one dialect at a time: each holds about 30 MB of dictionary
            byDialect.clear()
            byDialect[british] = g
        }
    }
}
