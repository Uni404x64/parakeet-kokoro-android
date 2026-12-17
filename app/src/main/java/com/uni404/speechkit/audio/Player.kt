package com.uni404.speechkit.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Streams float PCM to the speaker on its own thread, so Kokoro can keep
 * generating the next sentence while the current one plays.
 */
class Player(private val sampleRate: Int) {
    private val queue = LinkedBlockingQueue<FloatArray>()
    private val END = FloatArray(0)
    @Volatile private var stopped = false
    @Volatile var paused = false
        private set
    private val track: AudioTrack = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        .setAudioFormat(
            AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
        )
        .setBufferSizeInBytes(
            AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT) * 4
        )
        .setTransferMode(AudioTrack.MODE_STREAM)
        .build()

    private val thread = Thread {
        track.play()
        try {
            while (!stopped) {
                val buf = queue.poll(100, TimeUnit.MILLISECONDS) ?: continue
                if (buf === END) break
                var off = 0
                while (off < buf.size && !stopped) {
                    val n = track.write(buf, off, buf.size - off, AudioTrack.WRITE_BLOCKING)
                    if (n <= 0) break
                    off += n
                }
            }
            if (!stopped) {
                // let the tail drain
                Thread.sleep(250)
            }
        } catch (_: InterruptedException) {
        } finally {
            runCatching { track.stop() }
            track.release()
            onFinished?.invoke()
        }
    }.apply { name = "kokoro-player" }

    var onFinished: (() -> Unit)? = null

    fun start() = thread.start()
    fun enqueue(samples: FloatArray) { if (!stopped && samples.isNotEmpty()) queue.put(samples) }
    fun finish() = queue.put(END)
    fun pause() { paused = true; runCatching { track.pause() } }
    fun resume() { paused = false; runCatching { track.play() } }
    fun stop() { stopped = true; queue.clear(); queue.offer(END); runCatching { track.pause(); track.flush() } }
}
