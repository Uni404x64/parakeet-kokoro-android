package com.uni404.speechkit.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder

/**
 * Decodes any audio/video file Android can open (mp3, m4a, aac, opus, ogg,
 * flac, wav, mp4, webm, mkv...) into 16 kHz mono float samples, streamed in
 * chunks so hour-long files never sit in memory all at once.
 * Uses the phone's own hardware/software decoders, no ffmpeg needed.
 */
object AudioDecoder {
    const val TARGET_RATE = 16000

    class Info(val durationUs: Long)

    /** [startUs]..[endUs] limits decoding to part of the file (endUs < 0 means to the end). */
    fun decode(
        ctx: Context,
        uri: Uri,
        onInfo: (Info) -> Unit = {},
        isCancelled: () -> Boolean = { false },
        onProgress: (Float) -> Unit = {},
        startUs: Long = 0L,
        endUs: Long = -1L,
        onChunk: (FloatArray) -> Unit,
    ) {
        val ex = MediaExtractor()
        ex.setDataSource(ctx, uri, null)
        decodeExtractor(ex, onInfo, isCancelled, onProgress, onChunk, startUs, endUs)
    }

    fun decodePath(
        path: String,
        onInfo: (Info) -> Unit = {},
        isCancelled: () -> Boolean = { false },
        onProgress: (Float) -> Unit = {},
        onChunk: (FloatArray) -> Unit,
    ) {
        val ex = MediaExtractor()
        ex.setDataSource(path)
        decodeExtractor(ex, onInfo, isCancelled, onProgress, onChunk)
    }

    private fun decodeExtractor(
        ex: MediaExtractor,
        onInfo: (Info) -> Unit,
        isCancelled: () -> Boolean,
        onProgress: (Float) -> Unit,
        onChunk: (FloatArray) -> Unit,
        startUs: Long = 0L,
        endUs: Long = -1L,
    ) {
        try {
            val track = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IllegalArgumentException("No audio track in this file")
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val mime = fmt.getString(MediaFormat.KEY_MIME)!!
            val durationUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else -1L
            onInfo(Info(if (endUs > 0) endUs - startUs else if (durationUs > 0) durationUs - startUs else durationUs))
            if (startUs > 0) ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val spanUs = if (endUs > 0) endUs - startUs else if (durationUs > 0) durationUs - startUs else -1L

            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(fmt, null, null, 0)
            codec.start()

            var inRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var pcmFloat = false
            var resampler = Resampler(inRate, TARGET_RATE)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            try {
                while (!outputDone) {
                    if (isCancelled()) break
                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val buf = codec.getInputBuffer(inIdx)!!
                            val n = ex.readSampleData(buf, 0)
                            if (n < 0 || (endUs > 0 && ex.sampleTime > endUs)) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, n, ex.sampleTime, 0)
                                if (spanUs > 0) onProgress(((ex.sampleTime - startUs).toFloat() / spanUs).coerceIn(0f, 1f))
                                ex.advance()
                            }
                        }
                    }
                    val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val of = codec.outputFormat
                            inRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            pcmFloat = of.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                of.getInteger(MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT
                            resampler = Resampler(inRate, TARGET_RATE)
                        }
                        outIdx >= 0 -> {
                            if (info.size > 0) {
                                // Some decoders change rate or channels (HE-AAC, mono/stereo) without a
                                // format-changed event, so check each buffer's own format.
                                runCatching { codec.getOutputFormat(outIdx) }.getOrNull()?.let { of ->
                                    val r = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                    val ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                    if (of.containsKey(MediaFormat.KEY_PCM_ENCODING))
                                        pcmFloat = of.getInteger(MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT
                                    if (ch > 0) channels = ch
                                    if (r > 0 && r != inRate) { inRate = r; resampler = Resampler(inRate, TARGET_RATE) }
                                }
                                val ob = codec.getOutputBuffer(outIdx)!!
                                ob.position(info.offset)
                                ob.limit(info.offset + info.size)
                                ob.order(ByteOrder.nativeOrder())
                                val mono: FloatArray
                                if (pcmFloat) {
                                    val fb = ob.asFloatBuffer()
                                    val frames = fb.remaining() / channels
                                    mono = FloatArray(frames)
                                    for (i in 0 until frames) {
                                        var s = 0f
                                        for (c in 0 until channels) s += fb.get(i * channels + c)
                                        mono[i] = s / channels
                                    }
                                } else {
                                    val sb = ob.asShortBuffer()
                                    val frames = sb.remaining() / channels
                                    mono = FloatArray(frames)
                                    for (i in 0 until frames) {
                                        var s = 0f
                                        for (c in 0 until channels) s += sb.get(i * channels + c)
                                        mono[i] = s / channels / 32768f
                                    }
                                }
                                // Keep only the frames inside the chosen part.
                                val pts = info.presentationTimeUs
                                val from = if (pts < startUs) ((startUs - pts) * inRate / 1_000_000L).toInt().coerceIn(0, mono.size) else 0
                                val to = if (endUs > 0) ((endUs - pts) * inRate / 1_000_000L).toInt().coerceIn(0, mono.size) else mono.size
                                val part = if (from == 0 && to == mono.size) mono else if (to > from) mono.copyOfRange(from, to) else FloatArray(0)
                                val out = if (part.isEmpty()) part else resampler.process(part)
                                if (out.isNotEmpty()) onChunk(out)
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }
                codec.release()
            }
            onProgress(1f)
        } finally {
            ex.release()
        }
    }
}

/** Simple streaming linear-interpolation resampler. Plenty for speech recognition. */
class Resampler(private val inRate: Int, private val outRate: Int) {
    private val step = inRate.toDouble() / outRate
    private var pos = 0.0
    private var prev = 0f
    private var hasPrev = false

    fun process(input: FloatArray): FloatArray {
        if (inRate == outRate) return input
        if (input.isEmpty()) return input
        // virtual signal = [prev] + input, index 0 is prev
        val src = if (hasPrev) FloatArray(input.size + 1).also { it[0] = prev; input.copyInto(it, 1) } else input
        val avail = src.size - 1 - pos
        val n = if (avail > 0) kotlin.math.ceil(avail / step).toInt() else 0
        val out = FloatArray(n)
        var k = 0
        while (k < n && pos + 1 < src.size) {
            val i = pos.toInt()
            val f = (pos - i).toFloat()
            out[k++] = src[i] * (1 - f) + src[i + 1] * f
            pos += step
        }
        pos -= (src.size - 1)
        prev = src[src.size - 1]
        hasPrev = true
        return if (k == n) out else out.copyOf(k)
    }
}
