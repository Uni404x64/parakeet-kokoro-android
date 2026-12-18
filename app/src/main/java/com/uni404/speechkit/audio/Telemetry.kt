package com.uni404.speechkit.audio

import android.os.SystemClock
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Live audio numbers for the HUD strip, its popover and the background.
 *
 * Audio threads write plain @Volatile numbers (no allocation, no Compose state). While a
 * source is live, one coroutine on the main thread copies them into Compose state about 30
 * times a second. The HUD reads that state only inside draw code, so a meter moving never
 * recomposes the screen. When every source has gone quiet for a moment the copier stops.
 */
class Telemetry(private val scope: CoroutineScope) {
    enum class Source { NONE, MIC, KOKORO, CLIP }

    // ------------------------------------------------ written by audio threads
    @Volatile var src = Source.NONE
    @Volatile private var liveUntil = 0L
    @Volatile var rawLevel = 0f
    @Volatile var rawDb = -90f
    @Volatile var rawPitchHz = 0f
    @Volatile var rawClipAt = 0L
    @Volatile var rawGate = -1f          // -1 off, 1 speech held, 0..1 silence left before the chunk is cut
    @Volatile var rawCommitAt = 0L       // when the speech detector last cut a chunk
    @Volatile var rawBuffered = 0f       // Kokoro: seconds rendered ahead of the speaker
    @Volatile var rawQuiet = false       // Clip: the probed spot is inside a silence
    @Volatile var vadSpeech = false      // set by the Parakeet side
    @Volatile var micName: String? = null

    // ------------------------------------------------ published for the UI (~30 fps)
    /** Smoothed loudness, 0..1 (-60 dBFS .. 0 dBFS). */
    val level = mutableFloatStateOf(0f)
    /** 1 right after the input clipped, fading to 0 over half a second. */
    val clip = mutableFloatStateOf(0f)
    /** Voice pitch around 160 Hz mapped to -1 (deep) .. +1 (high); eases to 0 when unvoiced. */
    val pitchShift = mutableFloatStateOf(0f)
    val gate = mutableFloatStateOf(-1f)
    /** 1 right after a chunk was cut and sent to Parakeet, fading out. */
    val commit = mutableFloatStateOf(0f)
    val buffered = mutableFloatStateOf(0f)
    val quiet = mutableStateOf(false)
    val source = mutableStateOf(Source.NONE)
    /** For the popover (which recomposes; it's only open on a tap). */
    val db = mutableFloatStateOf(-90f)
    val pitchHz = mutableFloatStateOf(0f)

    private val running = AtomicBoolean(false)
    private var shift = 0f

    /** Marks [s] live for the next [holdMs]; starts the copier if it was asleep. Cheap to call often. */
    fun poke(s: Source, holdMs: Long = 400) {
        src = s
        liveUntil = SystemClock.elapsedRealtime() + holdMs
        if (visible && running.compareAndSet(false, true)) scope.launch(Dispatchers.Main) { pump() }
    }

    /**
     * False while the app is off screen: the HUD isn't drawn, so the 30 fps pump stops too.
     * Audio capture, the speech detector and Parakeet keep running; only the display pauses.
     */
    @Volatile var visible = true

    /** Drops [s] at once (if it's the current one). */
    fun end(s: Source) {
        if (src == s) { liveUntil = 0L; rawLevel = 0f; rawGate = -1f; rawBuffered = 0f }
    }

    private suspend fun pump() {
        try {
            while (true) {
                val now = SystemClock.elapsedRealtime()
                val live = now < liveUntil
                val s = if (live) src else Source.NONE
                if (source.value != s) source.value = s
                level.floatValue = if (live) rawLevel else level.floatValue * 0.7f
                clip.floatValue = (1f - (now - rawClipAt) / 500f).coerceIn(0f, 1f)
                commit.floatValue = (1f - (now - rawCommitAt) / 700f).coerceIn(0f, 1f)
                val hz = rawPitchHz
                val target = if (live && hz > 0f) (ln(hz / 160f) / ln(2f) / 1.3f).coerceIn(-1f, 1f) else 0f
                shift += (target - shift) * (if (target == 0f) 0.05f else 0.2f)
                pitchShift.floatValue = shift
                gate.floatValue = if (live) rawGate else -1f
                buffered.floatValue = if (live) rawBuffered else 0f
                if (quiet.value != (live && rawQuiet)) quiet.value = live && rawQuiet
                db.floatValue = rawDb
                pitchHz.floatValue = hz
                if (!visible) break
                if (!live && level.floatValue < 0.01f && abs(shift) < 0.01f && clip.floatValue == 0f && commit.floatValue == 0f) break
                delay(33)
            }
        } finally {
            level.floatValue = 0f
            running.set(false)
            // A poke that landed while stopping would otherwise be lost.
            if (visible && SystemClock.elapsedRealtime() < liveUntil && running.compareAndSet(false, true)) scope.launch(Dispatchers.Main) { pump() }
        }
    }

    /** Clip: loudness of the source at the playhead or a trim handle, from its envelope peak. */
    fun probeClip(peak: Float) {
        val dbv = if (peak > 1e-5f) 20f * log10(peak) else -100f
        rawDb = dbv
        rawLevel = ((dbv + 60f) / 60f).coerceIn(0f, 1f)
        rawQuiet = dbv < SILENCE_DB
        rawPitchHz = 0f
        poke(Source.CLIP, 900)
    }

    companion object {
        /** Below this a Clip spot counts as silence (a clean place to cut). */
        const val SILENCE_DB = -42f
    }
}

/**
 * Loudness, clipping and a voice pitch estimate for a stream of float PCM. All buffers are
 * allocated once; [process] allocates nothing. Pitch is a plain autocorrelation over the last
 * ~32 ms, searched only in the 85-450 Hz speaking range.
 */
class LevelMeter(private val rate: Int) {
    private val win = rate / 32
    private val ring = FloatArray(win)
    private val lin = FloatArray(win)
    private var pos = 0
    private val lagMin = rate / 450
    private val lagMax = minOf(rate / 85, win - 2)
    private var smooth = 0f
    private var hz = 0f

    /** Last results, read right after [process]. */
    var target = 0f; private set
    var db = -90f; private set
    var peak = 0f; private set
    var pitch = 0f; private set

    fun process(buf: FloatArray, off: Int, n: Int) {
        var sum = 0.0
        var pk = 0f
        for (i in off until off + n) {
            val v = buf[i]
            sum += v * v
            val a = abs(v)
            if (a > pk) pk = a
            ring[pos] = v
            pos = if (pos + 1 == win) 0 else pos + 1
        }
        peak = pk
        val rms = if (n > 0) sqrt(sum / n).toFloat() else 0f
        db = if (rms > 1e-6f) 20f * log10(rms) else -120f
        target = ((db + 60f) / 60f).coerceIn(0f, 1f)
        smooth = if (target > smooth) smooth + (target - smooth) * 0.6f else smooth * 0.82f + target * 0.18f
        pitch = if (db > -50f) estimatePitch() else 0f
        if (pitch > 0f) hz = if (hz == 0f) pitch else hz * 0.7f + pitch * 0.3f
        else hz *= 0.9f
        if (hz < 60f) hz = 0f
    }

    val level: Float get() = smooth
    val pitchHz: Float get() = hz

    private fun estimatePitch(): Float {
        // unroll the ring once so the inner loop has no modulo
        var j = pos
        for (i in 0 until win) { lin[i] = ring[j]; j = if (j + 1 == win) 0 else j + 1 }
        var e0 = 0f
        for (i in 0 until win) e0 += lin[i] * lin[i]
        if (e0 <= 1e-6f) return 0f
        var best = 0f
        var bestLag = 0
        for (lag in lagMin..lagMax) {
            var r = 0f
            val m = win - lag
            for (i in 0 until m) r += lin[i] * lin[i + lag]
            val nr = r / e0 * win / m
            if (nr > best) { best = nr; bestLag = lag }
        }
        return if (best > 0.45f && bestLag > 0) rate.toFloat() / bestLag else 0f
    }
}
