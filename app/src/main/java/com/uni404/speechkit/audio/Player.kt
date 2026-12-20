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
class Player(ctx: Context, private val sampleRate: Int, private val tel: Telemetry? = null) {
    private val queue = LinkedBlockingQueue<FloatArray>()
    private val END = FloatArray(0)
    @Volatile private var stopped = false
    @Volatile var paused = false
        private set
    @Volatile private var framesWritten = 0L
    @Volatile private var framesQueued = 0L

    // HUD meter. A slice's level is shown when the speaker actually reaches it, not when it's
    // written (the track buffers a few hundred ms ahead). Fixed rings, nothing allocated per slice.
    private val meter = LevelMeter(sampleRate)
    private val ringEnd = LongArray(64)
    private val ringLevel = FloatArray(64)
    private val ringPitch = FloatArray(64)
    private var ringHead = 0
    private var ringCount = 0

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

    /** Set if playback stopped because the audio output failed. */
    @Volatile var failure: Exception? = null
        private set

    private val thread = Thread {
        am.requestAudioFocus(focus)
        track.play()
        try {
            while (!stopped) {
                val buf = queue.poll(30, TimeUnit.MILLISECONDS)
                if (buf == null) { report(); continue }
                if (buf === END) break
                var off = 0
                while (off < buf.size && !stopped) {
                    // ~21 ms slices, so the meter moves smoothly
                    val len = minOf(SLICE, buf.size - off)
                    if (tel != null) meter.process(buf, off, len)
                    val n = track.write(buf, off, len, AudioTrack.WRITE_BLOCKING)
                    if (n <= 0) break
                    off += n
                    framesWritten += n
                    if (tel != null) { push(framesWritten, meter.level, meter.pitchHz); report() }
                }
            }
            if (!stopped) drain()
            tel?.end(Telemetry.Source.KOKORO)
        } catch (_: InterruptedException) {
        } catch (e: Exception) {
            // The audio output went away (device change, dead track): stop this playback
            // instead of taking the app down with the playback thread.
            failure = e
            android.util.Log.w("SpeechKit", "playback stopped", e)
        } finally {
            runCatching { track.stop() }
            track.release()
            am.abandonAudioFocusRequest(focus)
            onFinished?.invoke()
        }
    }.apply { name = "kokoro-player" }

    private fun push(end: Long, level: Float, pitch: Float) {
        val i = (ringHead + ringCount) % ringEnd.size
        ringEnd[i] = end; ringLevel[i] = level; ringPitch[i] = pitch
        if (ringCount < ringEnd.size) ringCount++ else ringHead = (ringHead + 1) % ringEnd.size
    }

    /** Publishes the level at the speaker's position and how far rendering is ahead of it. */
    private fun report() {
        val t = tel ?: return
        if (paused) { t.rawLevel = 0f; t.poke(Telemetry.Source.KOKORO); return }
        val head = runCatching { track.playbackHeadPosition.toLong() and 0xFFFFFFFFL }.getOrDefault(0L)
        while (ringCount > 1 && ringEnd[ringHead] < head) { ringHead = (ringHead + 1) % ringEnd.size; ringCount-- }
        val playing = ringCount > 0 && head < ringEnd[ringHead] + SLICE
        t.rawLevel = if (playing) ringLevel[ringHead] else 0f
        t.rawPitchHz = if (playing) ringPitch[ringHead] else 0f
        t.rawDb = if (playing && t.rawLevel > 0f) t.rawLevel * 60f - 60f else -90f
        t.rawBuffered = (framesQueued - head).coerceAtLeast(0L) / sampleRate.toFloat()
        t.poke(Telemetry.Source.KOKORO)
    }

    /** Wait until the speaker has actually played everything we wrote, so the last word isn't clipped. */
    private fun drain() {
        val target = framesWritten.toInt()
        var lastPos = -1
        var stuckSince = SystemClock.elapsedRealtime()
        while (!stopped) {
            val pos = track.playbackHeadPosition
            if (pos >= target) break
            if (paused) { Thread.sleep(50); stuckSince = SystemClock.elapsedRealtime(); continue }
            report()
            if (pos != lastPos) { lastPos = pos; stuckSince = SystemClock.elapsedRealtime() }
            else if (SystemClock.elapsedRealtime() - stuckSince > 1500) break
            Thread.sleep(20)
        }
    }

    /** Samples the speaker has actually played so far (for word highlighting). */
    fun playedSamples(): Long = runCatching { track.playbackHeadPosition.toLong() and 0xFFFFFFFFL }.getOrDefault(0L)

    fun start() = thread.start()
    fun enqueue(samples: FloatArray) { if (!stopped && samples.isNotEmpty()) { framesQueued += samples.size; queue.put(samples) } }
    fun finish() = queue.put(END)
    fun pause() { paused = true; runCatching { track.pause() } }
    fun resume() { paused = false; am.requestAudioFocus(focus); runCatching { track.play() } }
    fun stop() { stopped = true; queue.clear(); queue.offer(END); runCatching { track.pause(); track.flush() }; tel?.end(Telemetry.Source.KOKORO) }

    private companion object { const val SLICE = 512 }
}
