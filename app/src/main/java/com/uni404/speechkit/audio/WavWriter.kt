package com.uni404.speechkit.audio

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Writes 16-bit mono WAV straight to disk as audio arrives, so an hour of
 * speech never has to sit in memory. The header sizes are filled in on [close].
 */
class WavWriter(val file: File, private val sampleRate: Int) : AutoCloseable {
    private val raf = RandomAccessFile(file, "rw").apply { setLength(0); write(ByteArray(44)) }
    private var dataBytes = 0L
    private var buf = ByteBuffer.allocate(0).order(ByteOrder.LITTLE_ENDIAN)

    val seconds: Float get() = dataBytes / 2f / sampleRate

    fun write(samples: FloatArray) {
        if (buf.capacity() < samples.size * 2) buf = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        buf.clear()
        for (s in samples) buf.putShort((s.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        raf.write(buf.array(), 0, samples.size * 2)
        dataBytes += samples.size * 2
    }

    override fun close() {
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt((36 + dataBytes).toInt()).put("WAVE".toByteArray())
        h.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(sampleRate)
            .putInt(sampleRate * 2).putShort(2).putShort(16)
        h.put("data".toByteArray()).putInt(dataBytes.toInt())
        raf.seek(0)
        raf.write(h.array())
        raf.close()
    }
}
