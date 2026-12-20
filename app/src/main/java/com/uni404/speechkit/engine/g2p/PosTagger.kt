package com.uni404.speechkit.engine.g2p

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.InputStream

/**
 * Penn Treebank part-of-speech tags (NN, VBD, JJ...) for English words, so Misaki can tell
 * "I read it yesterday" (VBD, rɛd) from "I like to read" (VB, rid). A Kotlin port of NLTK's
 * averaged-perceptron tagger, running its published weights (MIT, from textblob-aptagger).
 * The features and tie-breaks match NLTK exactly, so tags match NLTK's for the same tokens.
 */
class PosTagger(input: InputStream) {
    private val classes: Array<String>
    private val tagdict = HashMap<String, Int>()
    /** feature -> (class indexes, weights in thousandths, so sums are exact) */
    private val weights: HashMap<String, Pair<ShortArray, IntArray>>

    init {
        DataInputStream(BufferedInputStream(input, 1 shl 16)).use { d ->
            classes = Array(d.readInt()) { d.readUTF() }
            repeat(d.readInt()) { tagdict[d.readUTF()] = d.readShort().toInt() }
            val n = d.readInt()
            weights = HashMap(n * 2)
            repeat(n) {
                val f = d.readUTF()
                val c = d.readShort().toInt()
                val cl = ShortArray(c); val w = IntArray(c)
                for (i in 0 until c) { cl[i] = d.readShort(); w[i] = d.readInt() }
                weights[f] = cl to w
            }
        }
    }

    /** One tag per token, for one sentence's tokens. */
    fun tag(tokens: List<String>): List<String> {
        val context = ArrayList<String>(tokens.size + 4)
        context += START; tokens.mapTo(context) { normalize(it) }; context += END
        var prev = START[0]; var prev2 = START[1]
        val out = ArrayList<String>(tokens.size)
        val scores = IntArray(classes.size)
        for ((i0, word) in tokens.withIndex()) {
            val tag = tagdict[word]?.let { classes[it] } ?: run {
                val i = i0 + 2
                scores.fill(0)
                fun add(f: String) { weights[f]?.let { (cl, w) -> for (k in cl.indices) scores[cl[k].toInt()] += w[k] } }
                add("bias")
                add("i suffix " + word.takeLast(3))
                add("i pref1 " + (word.firstOrNull()?.toString() ?: ""))
                add("i-1 tag $prev")
                add("i-2 tag $prev2")
                add("i tag+i-2 tag $prev $prev2")
                add("i word " + context[i])
                add("i-1 tag+i word $prev " + context[i])
                add("i-1 word " + context[i - 1])
                add("i-1 suffix " + context[i - 1].takeLast(3))
                add("i-2 word " + context[i - 2])
                add("i+1 word " + context[i + 1])
                add("i+1 suffix " + context[i + 1].takeLast(3))
                add("i+2 word " + context[i + 2])
                // NLTK: max by (score, label), so a tie goes to the later label alphabetically
                var best = 0
                for (k in 1 until classes.size) {
                    if (scores[k] > scores[best] || (scores[k] == scores[best] && classes[k] > classes[best])) best = k
                }
                classes[best]
            }
            out += tag
            prev2 = prev; prev = tag
        }
        return out
    }

    companion object {
        private val START = listOf("-START-", "-START2-")
        private val END = listOf("-END-", "-END2-")

        fun normalize(w: String): String = when {
            '-' in w && w.firstOrNull() != '-' -> "!HYPHEN"
            w.length == 4 && w.all { it.isDigit() } -> "!YEAR"
            w.firstOrNull()?.isDigit() == true -> "!DIGITS"
            else -> w.lowercase()
        }
    }
}
