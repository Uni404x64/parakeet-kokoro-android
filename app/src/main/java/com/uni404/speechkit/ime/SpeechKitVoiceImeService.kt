package com.uni404.speechkit.ime

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.uni404.speechkit.CrashLog
import com.uni404.speechkit.MainActivity
import com.uni404.speechkit.R
import com.uni404.speechkit.SessionWork
import com.uni404.speechkit.SpeechKitApp
import com.uni404.speechkit.data.Prefs
import com.uni404.speechkit.engine.Engine
import com.uni404.speechkit.engine.Transcriber
import com.uni404.speechkit.jobs.JobRunner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Voice-only keyboard: one big mic button, and Parakeet types what you say into the app you're in.
 *
 * Kept apart from the rest of SpeechKit 404 on purpose. It shares the loaded Parakeet with the
 * app but never waits on it: if a share job is transcribing, it says so and does nothing.
 * The mic is open only while this keyboard is on screen (no foreground service), and every
 * path here catches its own errors, logs them to Copy diagnostics and shows them on the status
 * line, so a problem never takes the keyboard (or the app sharing its process) down.
 */
class SpeechKitVoiceImeService : InputMethodService() {

    companion object {
        /** A dictation is running; the idle unload checks it. */
        @Volatile var listening = false
            private set
        private const val RATE = 16000
        private const val TAP_MAX_MS = 5 * 60_000L
    }

    private val main = Handler(Looper.getMainLooper())
    private val errors = CoroutineExceptionHandler { _, t -> report("Keyboard", t) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + errors)

    private var session: Job? = null
    @Volatile private var stopRequested = false
    private var lastCommit = ""
    private val dropped = AtomicInteger()

    // Views (null until the keyboard is first shown)
    private var statusView: TextView? = null
    private var badgeView: TextView? = null
    private var levelView: View? = null
    private var micButton: ImageButton? = null
    private var enterButton: Button? = null
    private var statusAction: (() -> Unit)? = null

    // ------------------------------------------------------------------ lifecycle

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onCreateInputView(): View = try {
        buildView()
    } catch (t: Throwable) {
        CrashLog.error(applicationContext, "Voice keyboard view", t)
        TextView(this).apply {
            text = "Voice keyboard couldn't start: ${t.message}"
            setPadding(32, 48, 32, 48)
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        try {
            VoiceIme.cancelIdleUnload()
            enterButton?.text = Spacing.enterLabel(Spacing.enterAction(info?.imeOptions ?: 0))
            if (restarting && session?.isActive == true) return // same field, keep listening
            lastCommit = ""
            showBadge()
            val problem = readiness()
            if (problem != null) showProblem(problem) else ready()
            setMicUi(false)
        } catch (t: Throwable) {
            report("Keyboard start", t)
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        try {
            stopNow()
            VoiceIme.scheduleIdleUnload(this)
        } catch (t: Throwable) {
            report("Keyboard hide", t)
        }
        super.onFinishInputView(finishingInput)
    }

    override fun onWindowHidden() {
        try { stopNow() } catch (t: Throwable) { report("Keyboard hide", t) }
        super.onWindowHidden()
    }

    override fun onDestroy() {
        try {
            stopNow()
            main.removeCallbacksAndMessages(null)
            scope.cancel()
            VoiceIme.scheduleIdleUnload(this)
        } catch (t: Throwable) {
            runCatching { CrashLog.error(applicationContext, "Voice keyboard destroy", t) }
        }
        super.onDestroy()
    }

    // ------------------------------------------------------------------ view

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    private fun buildView(): View {
        val v = layoutInflater.inflate(R.layout.ime_voice, null)
        statusView = v.findViewById<TextView>(R.id.ime_status).apply {
            setOnClickListener { safe("Status tap") { statusAction?.invoke() } }
        }
        badgeView = v.findViewById(R.id.ime_badge)
        levelView = v.findViewById<View>(R.id.ime_level).apply { pivotX = 0f; scaleX = 0f }
        micButton = v.findViewById<ImageButton>(R.id.ime_mic).apply {
            setOnClickListener { tick(it); safe("Mic") { if (session?.isActive == true) stop() else start() } }
        }
        v.findViewById<Button>(R.id.ime_switch).apply {
            setOnClickListener { tick(it); safe("Switch keyboard") { switchBack() } }
            setOnLongClickListener { safe("Keyboard picker") { picker() }; true }
        }
        v.findViewById<Button>(R.id.ime_space).setOnClickListener { tick(it); safe("Space") { currentInputConnection?.commitText(" ", 1) } }
        v.findViewById<Button>(R.id.ime_undo).setOnClickListener { tick(it); safe("Undo") { undo() } }
        enterButton = v.findViewById<Button>(R.id.ime_enter).apply {
            setOnClickListener { tick(it); safe("Enter") { sendKeyChar('\n') } }
        }
        val repeat = object : Runnable {
            override fun run() { safe("Delete") { deleteOne() }; main.postDelayed(this, 60) }
        }
        v.findViewById<Button>(R.id.ime_delete).setOnTouchListener { b, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    b.isPressed = true; tick(b); safe("Delete") { deleteOne() }
                    main.postDelayed(repeat, 400); true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    b.isPressed = false; main.removeCallbacks(repeat); true
                }
                else -> false
            }
        }
        return v
    }

    private fun tick(v: View) = runCatching { v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }

    private fun status(text: String, action: (() -> Unit)? = null) = onMain {
        statusAction = action
        statusView?.text = text
    }

    private fun ready() = status(
        if (VoiceIme.mode(this) == VoiceIme.MODE_CONTINUOUS) "Ready. Tap the mic; text goes in at each pause."
        else "Ready. Tap the mic, talk, tap again."
    )

    private fun setMicUi(on: Boolean) = onMain {
        micButton?.setImageResource(if (on) R.drawable.ic_ime_stop else R.drawable.ic_stat_session)
        micButton?.contentDescription = if (on) "Stop" else "Talk"
        micButton?.isActivated = on
        if (!on) levelView?.scaleX = 0f
    }

    private fun showBadge() = runCatching {
        val e = SpeechKitApp.engine(applicationContext)
        val npu = if (e.asrLoaded) e.asrBackend.name == "NPU" else e.wantNpu()
        onMain { badgeView?.text = if (npu) "NPU" else "CPU" }
    }

    // ------------------------------------------------------------------ checks

    private class Problem(val text: String, val openApp: Boolean)

    private fun readiness(): Problem? {
        val ctx = applicationContext
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            return Problem("Mic permission needed. Tap here to open SpeechKit 404.", true)
        if (!VoiceIme.modelsReady(ctx))
            return Problem("Models not downloaded. Tap here to open the app.", true)
        // Non-blocking checks only: never wait on the shared Parakeet.
        if (JobRunner.busy)
            return Problem("Parakeet busy with a background job. Try again when it's done.", false)
        if (SessionWork.state.value.mic)
            return Problem("SpeechKit 404 is already listening in the app.", false)
        return null
    }

    private fun showProblem(p: Problem) = status(p.text, if (p.openApp) ({ openApp() }) else null)

    private fun openApp() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // ------------------------------------------------------------------ dictation

    private fun start() {
        readiness()?.let { showProblem(it); return }
        val ctx = applicationContext
        val engine = SpeechKitApp.engine(ctx)
        val continuous = VoiceIme.mode(ctx) == VoiceIme.MODE_CONTINUOUS
        val threshold = Engine.vadThreshold(Prefs(ctx).micNoise)
        if (!engine.asrLoaded) VoiceIme.loadedByKeyboard = true
        VoiceIme.cancelIdleUnload()
        stopRequested = false
        dropped.set(0)
        listening = true
        setMicUi(true)
        status(if (engine.asrLoaded) "Listening…" else "Listening… (loading Parakeet)")

        // About 32 s of 32 ms chunks; if Parakeet falls behind, the oldest audio goes first.
        val audio = Channel<FloatArray>(1000, BufferOverflow.DROP_OLDEST) { dropped.addAndGet(it.size) }
        val heard = ArrayList<String>()
        session = scope.launch {
            launch(Dispatchers.IO) { record(audio, continuous) }
            var t: Transcriber? = null
            try {
                t = Transcriber(engine, live = continuous, vadThreshold = threshold) { seg ->
                    if (continuous) onMain { commit(seg.text) } else synchronized(heard) { heard += seg.text }
                }
                showBadge()
                if (isActive && !stopRequested) status(if (continuous) "Listening… text goes in at each pause." else "Listening… tap to finish.")
                for (chunk in audio) t.accept(chunk)
                if (!continuous) status("Transcribing…")
                t.finish()
                t = null
                val lost = dropped.get() / RATE
                val text = synchronized(heard) { Spacing.join(heard) }
                onMain {
                    if (!continuous) {
                        if (text.isEmpty()) status("Didn't catch anything. Tap the mic and try again.")
                        else commit(text)
                    }
                    finishUi(lost)
                    if (!continuous && text.isNotEmpty() && VoiceIme.returnPrev(this@SpeechKitVoiceImeService)) safe("Switch back") { switchBack() }
                }
            } catch (c: CancellationException) {
                t?.cancel()
                throw c
            } catch (e: Throwable) {
                t?.cancel()
                report("Transcribe", e)
                onMain { setMicUi(false) }
            } finally {
                listening = false
            }
        }
    }

    private fun finishUi(lostSec: Int) {
        setMicUi(false)
        if (lostSec > 0) status("Done. Skipped ${lostSec}s of audio while Parakeet caught up.")
        else if (statusView?.text?.startsWith("Didn't") != true) ready()
    }

    /** Stop listening and type what was heard. */
    private fun stop() {
        stopRequested = true
        setMicUi(false)
        status(if (VoiceIme.mode(this) == VoiceIme.MODE_CONTINUOUS) "Finishing…" else "Transcribing…")
    }

    /** The keyboard is going away: drop the dictation and let go of the mic right now. */
    private fun stopNow() {
        stopRequested = true
        session?.cancel()
        session = null
        listening = false
        setMicUi(false)
    }

    @SuppressLint("MissingPermission") // checked in readiness() before every start
    private suspend fun record(audio: Channel<FloatArray>, continuous: Boolean) {
        var rec: AudioRecord? = null
        var cb: AudioManager.AudioRecordingCallback? = null
        try {
            val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            rec = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, maxOf(min, RATE * 4 * 2),
            )
            if (rec.state != AudioRecord.STATE_INITIALIZED) { micBusy(); return }
            rec.startRecording()
            if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) { micBusy(); return }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val r = rec
                val c = object : AudioManager.AudioRecordingCallback() {
                    override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                        val mine = configs.firstOrNull { it.clientAudioSessionId == r.audioSessionId } ?: return
                        if (mine.isClientSilenced) status("Mic held by another app.")
                        else if (listening && !stopRequested) status("Listening…")
                    }
                }
                r.registerAudioRecordingCallback(ContextCompat.getMainExecutor(this), c)
                cb = c
            }
            val started = SystemClock.elapsedRealtime()
            val buf = FloatArray(512)
            var lastUi = 0L
            while (kotlinx.coroutines.currentCoroutineContext().isActive && !stopRequested) {
                val n = rec.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING)
                if (n <= 0) continue
                audio.trySend(buf.copyOf(n))
                val now = SystemClock.elapsedRealtime()
                if (now - lastUi > 80) {
                    lastUi = now
                    var peak = 0f
                    for (i in 0 until n) { val a = abs(buf[i]); if (a > peak) peak = a }
                    val level = sqrt(peak).coerceIn(0f, 1f)
                    onMain { levelView?.scaleX = level }
                }
                if (!continuous && now - started > TAP_MAX_MS) {
                    status("Five minutes is the limit per tap. Transcribing…")
                    break
                }
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            report("Mic", t)
        } finally {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) cb?.let { c -> runCatching { rec?.unregisterAudioRecordingCallback(c) } }
            runCatching { rec?.stop() }
            runCatching { rec?.release() }
            audio.close() // Parakeet reads what's left, then the result goes in
            onMain { levelView?.scaleX = 0f }
        }
    }

    private fun micBusy() = status("Mic held by another app. Close it, then tap the mic again.")

    // ------------------------------------------------------------------ typing

    private fun commit(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        val ic = currentInputConnection ?: run { status("The text box closed before the text was ready."); return }
        val out = Spacing.prefix(ic.getTextBeforeCursor(1, 0), text) + text
        if (ic.commitText(out, 1)) lastCommit = out
    }

    private fun undo() {
        val ic = currentInputConnection ?: return
        val last = lastCommit
        if (last.isEmpty()) { status("Nothing to undo."); return }
        if (Spacing.canUndo(ic.getTextBeforeCursor(last.length, 0), last)) {
            ic.deleteSurroundingText(last.length, 0)
            lastCommit = ""
            status("Removed the last dictation.")
        } else {
            lastCommit = ""
            status("Can't undo: the text changed since.")
        }
    }

    private fun deleteOne() {
        val ic = currentInputConnection ?: return
        if (!ic.getSelectedText(0).isNullOrEmpty()) ic.commitText("", 1)
        else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    private fun switchBack() {
        val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            switchToPreviousInputMethod()
        } else {
            @Suppress("DEPRECATION")
            getSystemService(InputMethodManager::class.java)
                .switchToLastInputMethod(window?.window?.attributes?.token)
        }
        if (!ok) picker()
    }

    private fun picker() = getSystemService(InputMethodManager::class.java).showInputMethodPicker()

    // ------------------------------------------------------------------ safety

    private fun onMain(block: () -> Unit) {
        val wrapped: () -> Unit = {
            try { block() } catch (t: Throwable) { runCatching { CrashLog.error(applicationContext, "Voice keyboard UI", t) } }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) wrapped() else main.post(wrapped)
    }

    private fun safe(where: String, block: () -> Unit) {
        try { block() } catch (t: Throwable) { report(where, t) }
    }

    private fun report(where: String, t: Throwable) {
        runCatching { CrashLog.error(applicationContext, "Voice keyboard: $where", t) }
        status("$where failed: ${t.message ?: t.javaClass.simpleName}")
    }
}
