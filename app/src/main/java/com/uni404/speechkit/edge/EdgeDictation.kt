package com.uni404.speechkit.edge

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.uni404.speechkit.CrashLog
import com.uni404.speechkit.SpeechKitApp
import com.uni404.speechkit.audio.MicReads
import com.uni404.speechkit.audio.MicSetup
import com.uni404.speechkit.audio.MicStoppedException
import com.uni404.speechkit.data.Prefs
import com.uni404.speechkit.engine.Engine
import com.uni404.speechkit.engine.Transcriber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * One Edge Drawer dictation: the mic opens right away and its audio queues up while Parakeet
 * loads, so the first words are never lost. Parakeet's finished pieces come out at each pause
 * ([onSegment]) and a grey preview of the words still being spoken every ~1.3 s ([onDraft]).
 * Text is passed on exactly as Parakeet gives it: nothing is censored or taken back.
 * Every callback runs on the main thread.
 */
class EdgeDictation(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val onSegment: (String) -> Unit,
    private val onDraft: (String) -> Unit,
    private val onLevel: (Float) -> Unit,
    private val onStatus: (String) -> Unit,
    /** At the very end: seconds of audio skipped while Parakeet caught up, and an error if it failed. */
    private val onDone: (lostSec: Int, error: String?) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val stopRequested = AtomicBoolean(false)
    private val dropped = AtomicInteger()
    private val draftRunning = AtomicBoolean(false)
    /** Whole seconds of audio read so far, all exactly zero (Android silencing us). */
    @Volatile var silentMs = 0L; private set
    @Volatile var heardSound = false; private set
    /** A Bluetooth mic is still being switched on; silence now doesn't mean Android is holding the mic back. */
    @Volatile var connecting = false; private set
    /** Which mic is in use, for diagnostics. */
    @Volatile var micRoute: String = "not open"; private set
    /** The mic gave errors and reopening it didn't help; the words before that are kept. */
    @Volatile var micStopped = false; private set
    private var job: Job? = null
    val active: Boolean get() = job?.isActive == true

    fun start() {
        val engine = SpeechKitApp.engine(ctx)
        val threshold = Engine.vadThreshold(Prefs(ctx).micNoise)
        if (!engine.asrLoaded) EdgeIdle.loadedByEdge = true
        EdgeIdle.cancel()
        // About 32 s of 32 ms chunks; if Parakeet falls far behind, the oldest audio goes first and is counted.
        val audio = Channel<FloatArray>(1000, BufferOverflow.DROP_OLDEST) { dropped.addAndGet(it.size) }
        job = scope.launch(Dispatchers.Default) {
            val rec = launch(Dispatchers.IO) { record(audio) }
            var t: Transcriber? = null
            var error: String? = null
            try {
                // Loads Parakeet if needed; the mic keeps queueing meanwhile.
                t = Transcriber(engine, live = true, vadThreshold = threshold) { seg -> ui { onSegment(seg.text) } }
                val tr: Transcriber = t
                ui { onStatus("Listening…") }
                var lastDraft = 0L
                for (chunk in audio) {
                    tr.accept(chunk)
                    val now = SystemClock.elapsedRealtime()
                    if (tr.speechNow && now - lastDraft >= DRAFT_EVERY_MS && !engine.decoding && draftRunning.compareAndSet(false, true)) {
                        val pcm = tr.draftAudio()
                        if (pcm == null) draftRunning.set(false) else {
                            lastDraft = now
                            val gen = tr.commits
                            scope.launch(Dispatchers.Default) {
                                try {
                                    val d = runCatching { engine.recognize(pcm) }.getOrNull()?.trim().orEmpty()
                                    // Stale once newer text was committed: the final words are already out.
                                    if (d.isNotEmpty() && gen == tr.commits) ui { onDraft(d) }
                                } finally { draftRunning.set(false) }
                            }
                        }
                    }
                }
                tr.finish()
                t = null
            } catch (c: CancellationException) {
                t?.cancel()
                throw c
            } catch (e: Throwable) {
                t?.cancel()
                rec.cancel()
                CrashLog.error(ctx, "Edge Drawer dictation", e)
                error = e.message ?: e.javaClass.simpleName
            } finally {
                val lost = dropped.get() / MicSetup.RATE
                val err = error
                ui { onDraft(""); onLevel(0f); onDone(lost, err) }
                EdgeIdle.schedule(ctx)
            }
        }
    }

    /** Stop listening; what's still being said is finished and passed on. */
    fun stop() { stopRequested.set(true) }

    /** Drop everything now (the service is going away). */
    fun cancel() {
        stopRequested.set(true)
        job?.cancel()
    }

    @SuppressLint("MissingPermission") // checked before every start
    private suspend fun record(audio: Channel<FloatArray>) {
        var mic: MicSetup.Mic? = null
        var cb: AudioManager.AudioRecordingCallback? = null
        try {
            val opened = MicSetup.open(ctx)
            mic = opened
            opened.note?.let { n -> ui { onStatus(n) } }
            connecting = opened.connecting
            micRoute = opened.route
            val first: AudioRecord = opened.record
            first.startRecording()
            check(first.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "the mic didn't start. Another app may be using it." }
            fun watch(r: AudioRecord) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
                val c = object : AudioManager.AudioRecordingCallback() {
                    override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                        val mine = configs.firstOrNull { it.clientAudioSessionId == r.audioSessionId } ?: return
                        if (mine.isClientSilenced) onStatus("Mic held by another app (or a call).")
                    }
                }
                r.registerAudioRecordingCallback(ContextCompat.getMainExecutor(ctx), c)
                cb = c
            }
            watch(first)
            // Zeros wait a moment (a call keeps the dictation open); an error reopens the mic once.
            val reads = MicReads {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) cb?.let { c -> runCatching { mic?.record?.unregisterAudioRecordingCallback(c) } }
                cb = null
                mic?.close()
                mic = null
                val m = MicSetup.open(ctx)
                mic = m
                m.record.startRecording()
                if (m.record.recordingState != AudioRecord.RECORDSTATE_RECORDING) return@MicReads false
                watch(m.record)
                true
            }
            val buf = FloatArray(512)
            var lastUi = 0L
            while (currentCoroutineContext().isActive && !stopRequested.get()) {
                val live = mic ?: break
                val n = reads.read { live.record.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING) }
                if (n <= 0) continue
                audio.trySend(buf.copyOf(n))
                var peak = 0f
                for (i in 0 until n) { val a = abs(buf[i]); if (a > peak) peak = a }
                connecting = live.connecting
                micRoute = live.route
                live.takeChange()?.let { n -> ui { onStatus(n) } }
                // While a Bluetooth mic is switching on, its silence (or the phone mic it's
                // replacing) says nothing yet: no level, and no count toward "Android silenced us".
                if (!connecting) {
                    if (peak > 0f) heardSound = true else if (!heardSound) silentMs += n * 1000L / MicSetup.RATE
                }
                val now = SystemClock.elapsedRealtime()
                if (now - lastUi > 80) {
                    lastUi = now
                    val level = if (connecting) 0f else sqrt(peak).coerceIn(0f, 1f)
                    ui { onLevel(level) }
                }
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: MicStoppedException) {
            // Not a failure of the dictation: Parakeet finishes what it heard and it's put in as usual.
            CrashLog.error(ctx, "Edge Drawer mic", t)
            micStopped = true
        } catch (t: Throwable) {
            CrashLog.error(ctx, "Edge Drawer mic", t)
            ui { onStatus("Mic problem: ${t.message ?: t.javaClass.simpleName}") }
        } finally {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) cb?.let { c -> runCatching { mic?.record?.unregisterAudioRecordingCallback(c) } }
            mic?.close()
            audio.close() // Parakeet reads what's left, then the last words come out
        }
    }

    private fun ui(block: () -> Unit) {
        val wrapped: () -> Unit = { try { block() } catch (t: Throwable) { runCatching { CrashLog.error(ctx, "Edge Drawer UI", t) } } }
        if (Looper.myLooper() == Looper.getMainLooper()) wrapped() else main.post(wrapped)
    }

    companion object {
        private const val DRAFT_EVERY_MS = 1300L
    }
}
