package com.uni404.speechkit.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.nio.channels.FileChannel

/**
 * Kokoro run straight on ONNX Runtime, the same 1.28.2 runtime sherpa-onnx ships, so there
 * is still one copy of it in the app. sherpa-onnx's generate(text) hides the model's three
 * real inputs; here we own them:
 *  - tokens: Misaki phonemes mapped through tokens.txt, with a 0 at each end
 *  - style: one 256-float row of the voice, picked by phoneme count (dims 0-127 shape the
 *    timbre, 128-255 the delivery)
 *  - speed
 * and get back 24 kHz audio plus how many 25 ms frames each token lasted (for word timings).
 */
class KokoroOrt(model: File, voices: File, tokens: File, threads: Int) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val inTokens: String
    private val inStyle: String
    private val inSpeed: String
    private val vocab = HashMap<Char, Long>()
    private val styles: FloatBuffer
    val speakers: Int

    init {
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads.coerceIn(1, 8))
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        session = env.createSession(model.absolutePath, opts)
        val names = session.inputNames.toList()
        inTokens = names.firstOrNull { it.contains("token") || it.contains("input_ids") } ?: names[0]
        inStyle = names.firstOrNull { it.contains("style") || it == "ref_s" } ?: names[1]
        inSpeed = names.firstOrNull { it.contains("speed") } ?: names[2]

        tokens.forEachLine { l ->
            val sp = l.lastIndexOf(' ')
            if (sp < 0) return@forEachLine
            val sym = l.substring(0, sp)
            val id = l.substring(sp + 1).trim().toLongOrNull() ?: return@forEachLine
            // the space token's line is a space, then its id
            val c = if (sym.isEmpty()) ' ' else if (sym.length == 1) sym[0] else return@forEachLine
            vocab[c] = id
        }

        RandomAccessFile(voices, "r").use { f ->
            val map = f.channel.map(FileChannel.MapMode.READ_ONLY, 0, f.length())
            styles = map.order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        }
        speakers = styles.capacity() / (ROWS * DIM)
    }

    /**
     * Token ids for [phonemes], plus for each id after the leading 0 the index of the
     * character it came from (symbols Kokoro doesn't have are dropped).
     */
    fun idsWithSource(phonemes: String): Pair<LongArray, IntArray> {
        val ids = ArrayList<Long>(phonemes.length + 2)
        val src = ArrayList<Int>(phonemes.length)
        ids += 0L
        for ((i, c) in phonemes.withIndex()) vocab[c]?.let { ids += it; src += i }
        ids += 0L
        return ids.toLongArray() to src.toIntArray()
    }

    /** Token ids for a phoneme string; symbols Kokoro doesn't have are dropped. */
    fun ids(phonemes: String): LongArray {
        val out = ArrayList<Long>(phonemes.length + 2)
        out += 0L
        for (c in phonemes) vocab[c]?.let { out += it }
        out += 0L
        return out.toLongArray()
    }

    /**
     * The voice's style row for an utterance of [count] phonemes. Kokoro's own pipeline uses
     * row count-1; [rowShift] nudges it later (calmer, slower rows) or earlier, and [minRow]
     * keeps very short lines off the rushed low rows.
     */
    fun style(sid: Int, count: Int, minRow: Int = 0, rowShift: Int = 0): FloatArray = row(sid, rowFor(count, minRow, rowShift))

    /** Lively minus flat voices' delivery half, per row (see [VoiceStyle.LIVELY]). Built once. */
    private val animateDelta: Array<FloatArray> by lazy {
        val lively = VoiceStyle.LIVELY.mapNotNull { Voices.sidOf(it) }
        val flat = VoiceStyle.FLAT.mapNotNull { Voices.sidOf(it) }
        Array(ROWS) { r ->
            val d = FloatArray(VoiceStyle.HALF)
            for (sid in lively) { val v = row(sid, r); for (i in d.indices) d[i] += v[VoiceStyle.HALF + i] / lively.size }
            for (sid in flat) { val v = row(sid, r); for (i in d.indices) d[i] -= v[VoiceStyle.HALF + i] / flat.size }
            d
        }
    }

    /** One voice's 256 numbers at [row]. */
    fun row(sid: Int, row: Int): FloatArray {
        val out = FloatArray(DIM)
        val dup = styles.duplicate()
        dup.position((sid.coerceIn(0, speakers - 1) * ROWS + row.coerceIn(0, ROWS - 1)) * DIM)
        dup.get(out)
        return out
    }

    /** The row Kokoro uses for [count] phonemes, with the short-line floor and a shift. */
    fun rowFor(count: Int, minRow: Int, shift: Int) = (count - 1 + shift).coerceAtLeast(minRow).coerceIn(0, ROWS - 1)

    /** The style for any voice, built-in or your own, for [count] phonemes. */
    fun styleFor(voice: Voice, count: Int, minRow: Int): FloatArray {
        val recipe = voice.recipe ?: return style(voice.sid, count, minRow)
        val r = rowFor(count, minRow, recipe.shift)
        return VoiceStyle.style(recipe, { sid -> row(sid, r) }) { m ->
            val d = animateDelta[r]
            for (i in d.indices) m[VoiceStyle.HALF + i] += recipe.animate * d[i]
            m
        }
    }

    class Out(val audio: FloatArray, val frames: LongArray)

    /** One utterance: at most [MAX_TOKENS] ids including the two zeros. */
    @Synchronized
    fun run(ids: LongArray, style: FloatArray, speed: Float): Out {
        require(ids.size <= MAX_TOKENS + 2) { "Too many phonemes for one Kokoro pass: ${ids.size}" }
        OnnxTensor.createTensor(env, LongBuffer.wrap(ids), longArrayOf(1, ids.size.toLong())).use { t ->
            OnnxTensor.createTensor(env, FloatBuffer.wrap(style), longArrayOf(1, DIM.toLong())).use { s ->
                OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(speed)), longArrayOf(1)).use { sp ->
                    session.run(mapOf(inTokens to t, inStyle to s, inSpeed to sp)).use { r ->
                        val a = (r.get(0) as OnnxTensor).floatBuffer
                        val audio = FloatArray(a.remaining()).also { a.get(it) }
                        val frames = if (r.size() > 1) {
                            val d = (r.get(1) as OnnxTensor).longBuffer
                            LongArray(d.remaining()).also { d.get(it) }
                        } else LongArray(0)
                        return Out(audio, frames)
                    }
                }
            }
        }
    }

    override fun close() { runCatching { session.close() } }

    companion object {
        const val SAMPLE_RATE = 24000
        /** Audio samples per duration frame. */
        const val FRAME = 600
        const val ROWS = 510
        const val DIM = 256
        /** Kokoro's context is 512 positions: 510 phonemes plus the two zeros. */
        const val MAX_TOKENS = 510
    }
}
