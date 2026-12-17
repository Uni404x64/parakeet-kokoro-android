package com.uni404.speechkit.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.SystemClock
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Streams float PCM to the speaker on its own thread, so Kokoro can keep
 * generating the next sentence while the current one plays. Takes audio
 * focus, so a call or another app pauses it instead of talking over it.
 */
class Player(ctx: Context, private val sampleRate: Int) {
    private val queue = LinkedBlockingQueue<FloatArray>()
    private val END = FloatArray(0)
    @Volatile private var stopped = false
    @Volatile var paused = false
        private set
    @Volatile private var framesWritten = 0L

    /** Called (on a background thread) when another app took the audio and we paused. */
    var onFocusPause: (() -> Unit)? = null
    var onFinished: (() -> Unit)? = null

    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val am = ctx.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attrs)
        .setOnAudioFocusChangeListener { change ->
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> if (!paused && !stopped) { pause(); onFocusPause?.invoke() }
            }
        }
        .build()

    private val track: AudioTrack = AudioTrack.Builder()
        .setAudioAttributes(attrs)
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
        am.requestAudioFocus(focus)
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
                    framesWritten += n
                }
            }
            if (!stopped) drain()
        } catch (_: InterruptedException) {
        } finally {
            runCatching { track.stop() }
            track.release()
            am.abandonAudioFocusRequest(focus)
            onFinished?.invoke()
        }
    }.apply { name = "kokoro-player" }

    /** Wait until the speaker has actually played everything we wrote, so the last word isn't clipped. */
    private fun drain() {
        val target = framesWritten.toInt()
        var lastPos = -1
        var stuckSince = SystemClock.elapsedRealtime()
        while (!stopped) {
            val pos = track.playbackHeadPosition
            if (pos >= target) break
            if (paused) { Thread.sleep(50); stuckSince = SystemClock.elapsedRealtime(); continue }
            if (pos != lastPos) { lastPos = pos; stuckSince = SystemClock.elapsedRealtime() }
            else if (SystemClock.elapsedRealtime() - stuckSince > 1500) break
            Thread.sleep(20)
        }
    }

    fun start() = thread.start()
    fun enqueue(samples: FloatArray) { if (!stopped && samples.isNotEmpty()) queue.put(samples) }
    fun finish() = queue.put(END)
    fun pause() { paused = true; runCatching { track.pause() } }
    fun resume() { paused = false; am.requestAudioFocus(focus); runCatching { track.play() } }
    fun stop() { stopped = true; queue.clear(); queue.offer(END); runCatching { track.pause(); track.flush() } }
}
