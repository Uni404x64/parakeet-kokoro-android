package com.uni404.speechkit.edge

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.uni404.speechkit.CrashLog
import com.uni404.speechkit.SessionWork
import com.uni404.speechkit.SpeechKitApp
import com.uni404.speechkit.audio.MicSetup
import com.uni404.speechkit.data.HistoryItem
import com.uni404.speechkit.engine.Models
import com.uni404.speechkit.jobs.JobRunner
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Edge Dictation: the Edge Tab on the edge of the screen, drawn as an accessibility overlay so
 * it sits above any app and keyboard.
 *
 * - Tap the tab: it listens and glows with your voice. Tap again: the words go into the text box
 *   that was focused when you started (where the cursor is), or onto the clipboard if there was
 *   none. A tick and a short "Typed:" or "Copied:" line confirm it. Every dictation is also saved
 *   to History, so the Edge Drawer has it if Parakeet misheard.
 * - Swipe the tab out: the Edge Drawer (History's transcripts) to copy or insert.
 * - Hold and drag the tab up or down to move it.
 *
 * It reads only the focused text box, only to put dictation in it, and never touches password
 * boxes. Every path catches its own errors and logs them to Copy diagnostics, so a problem here
 * never takes the app (which shares this process) down.
 */
class SpeechKitEdgeService : AccessibilityService() {

    companion object {
        @Volatile var instance: SpeechKitEdgeService? = null; private set
        /** Android has the service bound and the tab is up. */
        @Volatile var running = false; private set
        /** A dictation is running; the idle unload checks it. */
        @Volatile var listening = false; private set
        @Volatile var lastEvent: String = "not started"; private set

        @Volatile var lastMic: String = "none yet"; private set

        fun status(): String = "Edge Drawer: ${if (running) "running" else "not running"}, $lastEvent; mic $lastMic; ${EdgeMicService.status()}"
    }

    private val main = Handler(Looper.getMainLooper())
    private val errors = CoroutineExceptionHandler { _, t -> report("Edge Drawer", t) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + errors)
    private lateinit var wm: WindowManager
    private lateinit var prefs: EdgePrefs
    // A fresh one per connection: a destroyed lifecycle can never be started again.
    private var owner = OverlayOwner()
    val ui = EdgeUiState()

    private var handle: HandleView? = null
    private var handleLp: WindowManager.LayoutParams? = null
    private var flash: EdgeFlash? = null
    private var drawer: OverlayFrame? = null
    private var drawerLp: WindowManager.LayoutParams? = null

    // One dictation at a time.
    private var dictation: EdgeDictation? = null
    private var route: EdgeRoute? = null
    private var target: AccessibilityNodeInfo? = null
    /** A tab dictation that started with no text box may still move to one you tap into before stopping. */
    private var lateAllowed = false
    private val heard = ArrayList<String>()
    private var continueId: Long? = null
    private var continueBase = ""
    private var stopAt = 0L
    /** When this dictation started, and how many finished pieces it has: the draft-file gate. */
    private var startedAt = 0L
    private var chunks = 0
    /** Why the mic couldn't be used, shown when the dictation ends. */
    private var failMsg: String? = null
    /** The text box that was focused when the drawer opened, for Insert. */
    private var drawerTarget: AccessibilityNodeInfo? = null
    /** Web Fetch: runs in here, so closing the drawer doesn't stop it. */
    private var fetch: com.uni404.speechkit.edge.fetch.WebFetch? = null

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> main.post { safe("Settings") { layoutHandle() } } }

    // ------------------------------------------------------------------ lifecycle

    override fun onServiceConnected() {
        super.onServiceConnected()
        try {
            instance = this
            wm = getSystemService(WindowManager::class.java)
            prefs = EdgePrefs(this)
            owner = OverlayOwner().also { it.start() }
            flash = EdgeFlash(this, wm)
            addHandle()
            handle?.pulse()
            recoverDraft()
            rescueChanged() // also deletes a rescue file older than 24 hours
            prefs.sp.registerOnSharedPreferenceChangeListener(prefListener)
            running = true
            lastEvent = "tab shown"
            refreshFocus()
        } catch (t: Throwable) {
            report("Start", t)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Only to light the tab up when a text box is focused; debounced.
        main.removeCallbacks(focusCheck)
        main.postDelayed(focusCheck, 120)
    }

    private val focusCheck = Runnable { safe("Focus") { refreshFocus() } }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        teardown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    private fun teardown() {
        if (!running && instance == null) return
        runCatching {
            dictation?.cancel()
            dictation = null
            listening = false
            EdgeMicService.stop(this)
            runCatching { prefs.sp.unregisterOnSharedPreferenceChangeListener(prefListener) }
            listOfNotNull(handle, drawer).forEach { v -> runCatching { wm.removeViewImmediate(v) } }
            flash?.remove()
            handle = null; flash = null; drawer = null
            runCatching { fetch?.destroy() }
            fetch = null
            owner.stop()
            scope.cancel()
            main.removeCallbacksAndMessages(null)
        }
        running = false
        instance = null
        lastEvent = "stopped"
        EdgeIdle.schedule(this)
    }

    // ------------------------------------------------------------------ the tab

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun overlayParams(w: Int, h: Int, flags: Int) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT,
    )

    private fun addHandle() {
        val v = HandleView(this)
        val lp = overlayParams(0, 0, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
        handle = v; handleLp = lp
        layoutHandle(add = true)
    }

    private val padX get() = dp(14)
    private val padY get() = dp(8)

    private fun layoutHandle(add: Boolean = false) {
        val v = handle ?: return
        val lp = handleLp ?: return
        // The window is the tab plus room for its glow (inward, above and below).
        lp.width = dp(prefs.widthDp) + padX
        lp.height = dp(prefs.heightDp) + 2 * padY
        lp.gravity = (if (prefs.right) Gravity.END else Gravity.START) or Gravity.TOP
        lp.x = 0
        lp.y = (prefs.y * resources.displayMetrics.heightPixels).toInt() - padY
        v.right = prefs.right
        v.tabW = dp(prefs.widthDp).toFloat()
        v.tabH = dp(prefs.heightDp).toFloat()
        v.glowX = padX.toFloat()
        v.glowY = padY.toFloat()
        v.idleAlpha = prefs.idleAlpha
        if (add) wm.addView(v, lp) else runCatching { wm.updateViewLayout(v, lp) }
        v.refreshExclusion()
        v.invalidate()
    }

    /** What the tab shows, from what's going on. */
    private fun tabState() {
        val h = handle ?: return
        h.state = when {
            dictation != null && stopAt != 0L -> EdgeTab.State.FINISHING
            listening && !micLive -> EdgeTab.State.CONNECTING
            listening -> EdgeTab.State.LISTENING
            ui.fieldFocused -> EdgeTab.State.LIT
            else -> EdgeTab.State.IDLE
        }
    }

    /** The mic has delivered real sound for this dictation. */
    private var micLive = false

    /** Lights the tab up while a normal, non-password text box has focus. */
    private fun refreshFocus() {
        val t = focusedTextBox()
        val usable = t != null && EdgeRoute.usable(targetInfo(t))
        ui.fieldFocused = usable
        tabState()
    }

    /** The focused input in another app (never our own windows). */
    private fun focusedTextBox(): AccessibilityNodeInfo? = runCatching {
        findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.packageName?.toString() != packageName }
    }.getOrNull()

    private fun targetInfo(n: AccessibilityNodeInfo?): EdgeRoute.Target? =
        n?.let { EdgeRoute.Target(editable = it.isEditable, password = it.isPassword) }

    private inner class HandleView(ctx: Context) : EdgeTab(ctx) {
        private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
        // A clear swipe toward the middle opens the drawer; a slightly sloppy tap doesn't.
        private val swipeOut = 28 * ctx.resources.displayMetrics.density
        private var downX = 0f
        private var downRawY = 0f
        private var startY = 0
        private var mode = 0 // 0 undecided, 1 moving the tab, 2 swiped out
        private var holdStarted = false
        private val holdStart = Runnable { safe("Hold") { if (mode == 0) { holdStarted = true; tick(); startDictation(fromDrawer = false) } } }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            try {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = e.rawX; downRawY = e.rawY; startY = handleLp?.y ?: 0
                        mode = 0; holdStarted = false
                        if (prefs.talkMode == EdgePrefs.MODE_HOLD && !listening) main.postDelayed(holdStart, 180)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - downX
                        val dy = e.rawY - downRawY
                        val inward = if (right) -dx else dx
                        if (mode == 0 && inward > swipeOut && inward > abs(dy) * 1.5f) {
                            mode = 2
                            main.removeCallbacks(holdStart)
                            if (holdStarted) { holdStarted = false; stopDictation() }
                            openDrawer()
                        } else if (mode == 0 && abs(dy) > slop && abs(dy) > abs(dx) && !holdStarted) {
                            mode = 1
                            main.removeCallbacks(holdStart)
                        }
                        if (mode == 1) {
                            val lp = handleLp ?: return true
                            val h = resources.displayMetrics.heightPixels
                            lp.y = (startY + dy.toInt()).coerceIn((h * 0.05f).toInt() - padY, (h * 0.9f).toInt() - padY)
                            runCatching { wm.updateViewLayout(this, lp) }
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        main.removeCallbacks(holdStart)
                        when {
                            mode == 1 -> {
                                handleLp?.let { prefs.y = (it.y + padY).toFloat() / resources.displayMetrics.heightPixels }
                                refreshExclusion()
                            }
                            mode == 2 -> {}
                            prefs.talkMode == EdgePrefs.MODE_HOLD -> if (holdStarted) stopDictation() else { tick(); toggleDictation() }
                            else -> { tick(); toggleDictation() }
                        }
                        mode = 0; holdStarted = false
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        main.removeCallbacks(holdStart)
                        if (holdStarted) stopDictation()
                        mode = 0; holdStarted = false
                    }
                }
            } catch (t: Throwable) {
                report("Tab", t)
            }
            return true
        }

        fun tick() = runCatching { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }

        /** A done tick, or a short buzz when it didn't work. */
        fun result(ok: Boolean) = runCatching {
            val c = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (ok) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.REJECT
            } else HapticFeedbackConstants.LONG_PRESS
            performHapticFeedback(c)
        }
    }

    // ------------------------------------------------------------------ dictation

    private fun toggleDictation() { if (listening) stopDictation() else startDictation(fromDrawer = false) }

    /** What stops a dictation from starting, in words, or null. */
    private fun readiness(): String? {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            return "Allow the mic in SpeechKit 404."
        if (!(Models.isInstalled(this, Models.PARAKEET) && Models.isInstalled(this, Models.VAD)))
            return "Download the models in SpeechKit 404."
        if (JobRunner.busy) return "Parakeet is busy. Try again soon."
        if (SessionWork.state.value.mic) return "SpeechKit 404 is already listening in the app."
        return null
    }

    /**
     * Starts listening. From the tab: into the focused text box if there's a usable one, else the
     * clipboard. From the drawer's mic: always the clipboard and the shelf.
     */
    fun startDictation(fromDrawer: Boolean, continueNote: HistoryItem? = null) {
        if (listening) return
        readiness()?.let { showMessage(it); handle?.result(false); return }
        val t = if (fromDrawer || continueNote != null) null else focusedTextBox()
        val r = EdgeRoute(targetInfo(t))
        route = r
        target = t?.takeIf { r.dest == EdgeRoute.Dest.FIELD }
        lateAllowed = !fromDrawer && continueNote == null && r.dest == EdgeRoute.Dest.NOTE
        heard.clear()
        continueId = continueNote?.id
        continueBase = continueNote?.text.orEmpty()
        stopAt = 0L
        startedAt = SystemClock.elapsedRealtime()
        chunks = 0
        failMsg = null
        micLive = false
        flash?.dismiss()
        listening = true
        ui.reset()
        ui.listening = true
        ui.inDrawer = fromDrawer
        ui.dest = r.dest
        ui.shown = continueBase.takeLast(160)
        ui.status = "Starting…"
        tabState()
        lastEvent = "listening (${r.dest.name.lowercase()})"

        val d = EdgeDictation(
            this, scope,
            onSegment = { seg -> safe("Text") { onSegment(seg) } },
            onDraft = { ui.draft = it },
            onLevel = { lv ->
                ui.level = lv
                // Red once real sound arrives (a faint room is enough); amber until then.
                if (lv > 0.01f && !micLive && listening) { micLive = true; tabState() }
                handle?.level = lv
            },
            onStatus = { st ->
                ui.status = st
                dictation?.let { lastMic = it.micRoute }
                // Moving to the phone mic is worth a word beside the tab; the rest only show in the drawer.
                if (st == MicSetup.FELL_BACK && !ui.inDrawer) flashLine(st, error = true)
            },
            onDone = { lost, err -> safe("Finish") { onDone(lost, err) } },
        )
        dictation = d
        d.start() // the mic opens now; audio waits for Parakeet
        scope.launch { holdMic(d) }
    }

    /**
     * Gets Android's OK to keep the mic while another app is on screen: a microphone foreground
     * service started from the tap. If Android refuses, or the mic comes back silent, start it
     * from an invisible screen once. If that fails too, say so plainly.
     */
    private suspend fun holdMic(d: EdgeDictation) {
        var viaScreen = false
        var ok = EdgeMicService.start(this)
        if (!ok && d.active) {
            viaScreen = true
            lastEvent = "mic service refused from the tab; trying the invisible screen"
            ok = EdgeMicService.startViaScreen(this)
        }
        if (!ok) {
            lastEvent = "mic service refused: ${EdgeMicService.lastError ?: "no reason given"}"
            failMic("Android blocked the mic.")
            return
        }
        // A Bluetooth mic can take a few seconds to switch on: wait for it (MicSetup gives up and
        // moves to the phone mic after 4 s), so a slow start isn't mistaken for a blocked mic.
        var waited = 0L
        while (d.active && (d.connecting || d.micRoute == "not open") && waited < MicSetup.BT_WAIT_MS + 1500) { delay(100); waited += 100 }
        // Silent audio (every sample exactly zero) means Android is still holding the mic back.
        delay(1600)
        if (d.active && !d.heardSound && d.silentMs >= 1200) {
            if (!viaScreen) {
                lastEvent = "mic silenced from the tab; trying the invisible screen"
                EdgeMicService.stop(this)
                if (EdgeMicService.startViaScreen(this)) {
                    delay(1600)
                    if (!d.active || d.heardSound) { lastEvent = "listening via the invisible screen"; return }
                }
            }
            lastEvent = "mic stayed silent"
            failMic("Android blocked the mic.")
        } else if (d.active) {
            lastEvent = if (viaScreen) "listening via the invisible screen" else "listening from the tab"
        }
    }

    private fun failMic(why: String) {
        failMsg = "$why Try again, or use Start talking."
        ui.status = failMsg
        ui.failed = true
        dictation?.cancel()
    }

    /** Late focus: started with no text box, and one is focused now. Moves the words there. */
    private fun checkLateFocus(r: EdgeRoute) {
        if (!lateAllowed) return
        val now = focusedTextBox() ?: return
        val moved = r.lateFocus(targetInfo(now)) ?: return
        lateAllowed = false
        target = now
        lastEvent = "late focus: words go to the text box focused after starting"
        ui.dest = r.commitMoved(moved) { inject(target, it) }
    }

    private fun onSegment(text: String) {
        val r = route ?: return
        ui.draft = ""
        if (prefs.talkMode == EdgePrefs.MODE_CONTINUOUS) checkLateFocus(r)
        if (prefs.talkMode == EdgePrefs.MODE_CONTINUOUS) {
            val where = r.commit(text) { inject(target, it) }
            ui.dest = where
            ui.lost = r.lostTarget
        } else {
            heard += text
        }
        chunks++
        keepDraft(r)
        ui.shown = (ui.shown + " " + text).trim().takeLast(160)
    }

    // ------------------------------------------------------------------ surviving a kill

    /** Past the gate (15 s or 2 pieces), rewrite the draft file with everything heard so far. */
    private fun keepDraft(r: EdgeRoute) {
        if (!EdgeDraft.worthKeeping(SystemClock.elapsedRealtime() - startedAt, chunks)) return
        val so = EdgeText.append(r.all, EdgeText.join(heard))
        val full = if (continueBase.isBlank()) so else EdgeText.append(continueBase, so)
        if (full.isBlank()) return
        EdgeDraft.write(this, EdgeDraft.Draft(android.os.Process.myPid(), System.currentTimeMillis(), continueId, full))
    }

    /**
     * A draft file left behind means the last dictation never finished: Android killed the app,
     * or it crashed. Save it to History (top of the Edge Drawer) and say what happened, honestly.
     */
    private fun recoverDraft() {
        val d = EdgeDraft.read(this) ?: run { EdgeDraft.delete(this); return }
        if (!com.uni404.speechkit.data.Prefs(this).saveHistory) {
            // Save new is off: never History. The words wait in the rescue file instead.
            scope.launch {
                val notified = withContext(Dispatchers.IO) { runCatching { EdgeRescue.save(this@SpeechKitEdgeService, d.text) }.getOrDefault(false) }
                EdgeDraft.delete(this@SpeechKitEdgeService)
                lastEvent = "cut-off dictation kept outside History"
                rescueChanged()
                if (!notified) flashLine("Dictation cut off. Open the Edge Drawer to copy it.", error = false)
            }
            return
        }
        scope.launch {
            val verdict = withContext(Dispatchers.IO) { EdgeAutopsy.verdict(this@SpeechKitEdgeService, d) }
            val item = withContext(Dispatchers.IO) {
                runCatching { SpeechKitApp.history(this@SpeechKitEdgeService).put(d.continueId, "edge", "Edge dictation (recovered)", d.text) }
                    .onFailure { CrashLog.error(this@SpeechKitEdgeService, "Edge draft recovery", it) }.getOrNull()
            }
            if (item == null) return@launch // keep the file; the next start tries again
            EdgeDraft.delete(this@SpeechKitEdgeService)
            lastEvent = "recovered a dictation: $verdict"
            val line = EdgeAutopsy.message(verdict)
            EdgeRecoveryReceiver.notify(this@SpeechKitEdgeService, item.id, line)
            flashLine("Recovered your last dictation. It's in the Edge Drawer.", error = false)
        }
    }

    /** The recovery notification's Continue: keep talking onto that saved dictation. */
    fun continueRecovered(id: Long) = main.post {
        safe("Continue") {
            scope.launch {
                val item = withContext(Dispatchers.IO) {
                    runCatching { SpeechKitApp.history(this@SpeechKitEdgeService).all().firstOrNull { it.id == id } }.getOrNull()
                }
                if (item == null) { showMessage("That dictation isn't in History any more."); return@launch }
                startDictation(fromDrawer = false, continueNote = item)
            }
        }
    }

    /** Stop listening; the last words are finished and put in. */
    fun stopDictation() {
        val d = dictation ?: return
        if (stopAt != 0L) return
        stopAt = SystemClock.elapsedRealtime()
        ui.listening = false
        ui.status = "Finishing…"
        tabState()
        d.stop()
    }

    fun stopFromNotification() = main.post { safe("Stop") { stopDictation() } }

    private fun onDone(lostSec: Int, error: String?) {
        val r = route
        dictation?.let { lastMic = it.micRoute }
        val micGone = dictation?.micStopped == true
        dictation = null
        listening = false
        stopAt = 0L
        micLive = false
        ui.listening = false
        ui.level = 0f
        handle?.level = 0f
        tabState()
        EdgeMicService.stop(this)
        if (r != null && error == null && failMsg == null) checkLateFocus(r)
        lateAllowed = false
        if (r != null && heard.isNotEmpty()) {
            val where = r.commit(EdgeText.join(heard)) { inject(target, it) }
            ui.dest = where
            heard.clear()
        }
        ui.lost = r?.lostTarget == true
        val fail = failMsg
        when {
            fail != null -> { showMessage(fail); handle?.result(false); saveHeard(r) }
            error != null -> { showMessage("Parakeet stopped: $error"); handle?.result(false); saveHeard(r) }
            r == null || r.all.isBlank() -> {
                showMessage(if (micGone) "The mic stopped." else "Didn't catch that.")
                handle?.result(false)
            }
            else -> finish(r, lostSec, micGone)
        }
        failMsg = null
        target = null
        EdgeDraft.delete(this)
        lastEvent = "idle"
    }

    /**
     * A dictation that stopped on an error still keeps what it heard: in History, or with
     * Save new off, in the rescue file behind a "Dictation cut off" notification.
     */
    private fun saveHeard(r: EdgeRoute?) {
        val text = r?.all?.takeIf { it.isNotBlank() } ?: return
        val full = if (continueBase.isBlank()) text else EdgeText.append(continueBase, text)
        val id = continueId
        scope.launch(Dispatchers.IO) {
            if (!com.uni404.speechkit.data.Prefs(this@SpeechKitEdgeService).saveHistory) {
                runCatching { EdgeRescue.save(this@SpeechKitEdgeService, full) }
                    .onFailure { CrashLog.error(this@SpeechKitEdgeService, "Edge dictation rescue", it) }
                rescueChanged()
                return@launch
            }
            runCatching { SpeechKitApp.history(this@SpeechKitEdgeService).put(id, "edge", "Edge dictation", full) }
                .onFailure { CrashLog.error(this@SpeechKitEdgeService, "Edge dictation save", it) }
        }
    }

    /** The rescue line in the Edge Drawer: shown only when notifications can't carry it. */
    fun rescueChanged() {
        scope.launch {
            val show = withContext(Dispatchers.IO) {
                runCatching { EdgeRescue.read(this@SpeechKitEdgeService) != null && !EdgeRescue.canNotify(this@SpeechKitEdgeService) }.getOrDefault(false)
            }
            ui.rescue = show
        }
    }

    /**
     * The end of a dictation that heard something: what didn't go into a text box goes on the
     * clipboard, everything is saved to History (the Edge Drawer's list), and a tick and a short
     * line say where it went.
     */
    private fun finish(r: EdgeRoute, lostSec: Int, micGone: Boolean = false) {
        // Keep talking (from the drawer) adds to the last dictation; the clipboard gets all of it.
        val clip = if (continueBase.isBlank()) r.note else EdgeText.append(continueBase, r.note)
        val copied = r.keepNote && copy(clip)
        val line = when {
            r.lostTarget && copied -> "Text box closed. Copied: " + EdgeText.preview(r.note)
            r.keepNote && !copied -> "Couldn't copy it. It's in the Edge Drawer: " + EdgeText.preview(r.note)
            r.keepNote -> "Copied: " + EdgeText.preview(r.note)
            else -> "Typed: " + EdgeText.preview(r.all)
        }.let { if (micGone) "The mic stopped. $it" else it } + if (lostSec > 0) " (skipped ${lostSec}s while Parakeet caught up)" else ""
        handle?.result(true)
        ui.status = line
        ui.failed = false
        if (!ui.inDrawer) flashLine(line, error = false)
        val full = if (continueBase.isBlank()) r.all else EdgeText.append(continueBase, r.all)
        val id = continueId
        scope.launch {
            val item = withContext(Dispatchers.IO) {
                runCatching {
                    if (!com.uni404.speechkit.data.Prefs(this@SpeechKitEdgeService).saveHistory) null
                    else SpeechKitApp.history(this@SpeechKitEdgeService).put(id, "edge", "Edge dictation", full)
                }.onFailure { CrashLog.error(this@SpeechKitEdgeService, "Edge dictation save", it) }.getOrNull()
            }
            ui.endNote = item
            if (drawer != null) loadShelf()
        }
    }

    fun continueNote() = safe("Continue") {
        val item = ui.endNote ?: return@safe
        startDictation(fromDrawer = ui.inDrawer, continueNote = item)
    }

    // ------------------------------------------------------------------ putting text in

    /**
     * Puts [text] into [node] at its cursor (replacing a selection), with spacing. First by
     * setting the text box's text; if the app ignores that, by pasting it. Never into a password
     * box. False if it couldn't, so the caller keeps the text as a note.
     */
    private fun inject(node: AccessibilityNodeInfo?, text: String): Boolean {
        val n = node ?: return false
        if (!n.refresh()) return false
        if (n.isPassword || !n.isEditable) return false
        val existing = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && n.isShowingHintText) "" else n.text?.toString().orEmpty()
        val s = EdgeText.splice(existing, n.textSelectionStart, n.textSelectionEnd, text)
        if (s.inserted.isEmpty()) return true
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, s.text) }
        if (n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            n.refresh()
            val now = n.text?.toString().orEmpty()
            // Some apps (web pages, custom boxes) say yes but keep their old text: paste instead.
            if (now != existing || existing.isEmpty() && now.isNotEmpty()) {
                val sel = Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, s.cursor)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, s.cursor)
                }
                n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel)
                return true
            }
        }
        return paste(n, s.inserted)
    }

    /** The fallback: put [chunk] on the clipboard, paste it, then put back what was there if we could read it. */
    private fun paste(n: AccessibilityNodeInfo, chunk: String): Boolean {
        val cm = getSystemService(ClipboardManager::class.java)
        // Readable only while one of our windows has focus; otherwise it can't be put back.
        // A clip marked sensitive (a copied password) is never stashed or put back: restoring it
        // would show it unmasked in Android's clipboard preview.
        val before = runCatching { cm.primaryClip }.getOrNull()?.takeUnless { EdgeClip.isSensitive(it.description) }
        cm.setPrimaryClip(ClipData.newPlainText("SpeechKit 404", chunk))
        if (!n.isFocused) n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val ok = n.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        if (before != null) main.postDelayed({ runCatching { cm.setPrimaryClip(before) } }, 700)
        return ok
    }

    private fun copy(text: String): Boolean = runCatching {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("SpeechKit 404", text))
    }.isSuccess

    // ------------------------------------------------------------------ the flash line

    /** Adds a Compose overlay only once its root has its owners (else it would crash on attach). */
    private fun addOverlay(root: View, lp: WindowManager.LayoutParams) {
        check(OverlayWindows.ready(root)) { "overlay window has no lifecycle owner" }
        wm.addView(root, lp)
    }

    /** A brief line beside the tab, gone by itself. */
    private fun flashLine(text: String, error: Boolean) = safe("Message") {
        val y = (handleLp?.y ?: 0) + padY
        flash?.show(text, error, prefs.right, dp(prefs.widthDp) + dp(8), y)
    }

    /** Why something didn't work: on the drawer's card if the dictation is in there, else beside the tab. */
    private fun showMessage(text: String) {
        ui.status = text
        ui.failed = true
        if (drawer == null || !ui.inDrawer) flashLine(text, error = true)
    }

    // ------------------------------------------------------------------ the drawer

    fun openDrawer() = safe("Drawer") {
        if (drawer != null) return@safe
        // Remember the text box before the drawer can take focus from it.
        drawerTarget = focusedTextBox()?.takeIf { EdgeRoute.usable(targetInfo(it)) }
        ui.canInsert = drawerTarget != null
        ui.query = ""; ui.searching = false; ui.expanded = null; ui.deleteAsk = null
        ui.drawerOpen = true
        flash?.dismiss()
        if (!listening) { ui.status = null; ui.failed = false; ui.inDrawer = false }
        val frame = OverlayWindows.drawer(this, owner, onClose = { closeDrawer() }, right = prefs.right) {
            EdgeDrawer(
                ui,
                right = prefs.right,
                alpha = com.uni404.speechkit.data.Prefs(this).alphaSheets,
                onClose = { closeDrawer() },
                onMic = { if (listening) stopDictation() else startDictation(fromDrawer = true) },
                onSearch = { focusable(true) },
                onClipboard = { grabClipboard() },
                onCopy = { item -> if (copy(item.text)) closeDrawer() },
                onInsert = { item -> insertFromDrawer(item) },
                onPin = { item -> shelfOp { it.setPinned(item.id, !item.pinned) } },
                onDelete = { item -> shelfOp { it.delete(item.id) } },
                onContinue = { continueNote() },
                onRescueCopy = { scope.launch { withContext(Dispatchers.IO) { EdgeRescue.copy(this@SpeechKitEdgeService) }; rescueChanged() } },
                onRescueDismiss = { scope.launch { withContext(Dispatchers.IO) { EdgeRescue.delete(this@SpeechKitEdgeService) }; ui.rescue = false } },
                onFetch = { toggleFetch() },
                fetchActions = fetchActions,
            )
        }
        val lp = overlayParams(
            minOf(dp(360), (resources.displayMetrics.widthPixels * 0.88f).toInt()), WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        )
        lp.gravity = (if (prefs.right) Gravity.END else Gravity.START) or Gravity.TOP
        addOverlay(frame, lp)
        drawer = frame; drawerLp = lp
        loadShelf()
        rescueChanged()
    }

    fun closeDrawer() = safe("Drawer") {
        drawer?.let { runCatching { wm.removeView(it) } }
        drawer = null
        ui.drawerOpen = false
        ui.searching = false
        if (listening && ui.inDrawer) {
            // A dictation started in the drawer keeps going; the tab shows it, and the line comes at the end.
            ui.inDrawer = false
        }
    }

    /**
     * The drawer only takes focus when it must (typing a search, reading the clipboard), so the
     * app's keyboard stays put otherwise.
     */
    private fun focusable(on: Boolean, search: Boolean = true) {
        val v = drawer ?: return
        val lp = drawerLp ?: return
        lp.flags = if (on) lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        else lp.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        runCatching { wm.updateViewLayout(v, lp) }
        if (on && search) ui.searching = true
    }

    /**
     * Android shares the clipboard only with the app that has focus, so the drawer takes focus
     * for a moment and reads it. Null if it's empty or couldn't be read.
     */
    private suspend fun readClip(): ClipData? {
        val v = drawer ?: return null
        val wasSearching = ui.searching
        val wasFocusable = ui.searching || ui.fetch.editing
        focusable(true, search = false)
        var waited = 0
        while (!v.hasWindowFocus() && waited < 1200) { delay(50); waited += 50 }
        val clip = runCatching { getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 } }.getOrNull()
        ui.searching = wasSearching
        if (!wasFocusable) focusable(false)
        return clip
    }

    /**
     * + Clipboard: Android shares the clipboard only with the app that has focus, so the drawer
     * takes focus for a moment, reads it, and saves it to the shelf.
     */
    private fun grabClipboard() {
        scope.launch {
            drawer ?: return@launch
            val text = runCatching { readClip()?.getItemAt(0)?.coerceToText(this@SpeechKitEdgeService)?.toString() }.getOrNull()?.trim()
            if (text.isNullOrEmpty()) { ui.shelfNote = "Clipboard is empty."; return@launch }
            shelfOp { it.add("clip", "Clipboard", text) }
            ui.shelfNote = "Added from the clipboard."
        }
    }

    private fun insertFromDrawer(item: HistoryItem) {
        val t = drawerTarget
        closeDrawer()
        // Let the text box get focus back before putting text in.
        main.postDelayed({
            safe("Insert") {
                if (!inject(t, item.text)) {
                    copy(item.text)
                    showMessage("Couldn't insert. Copied instead.")
                }
            }
        }, 200)
    }

    // ------------------------------------------------------------------ Web Fetch

    private fun webFetch(): com.uni404.speechkit.edge.fetch.WebFetch = fetch
        ?: com.uni404.speechkit.edge.fetch.WebFetch(this, wm, scope, ui.fetch, drawerOpen = { drawer != null }, tell = { flashLine(it, error = false) })
            .also { fetch = it }

    private fun toggleFetch() {
        val f = ui.fetch
        f.open = !f.open
        if (!f.open && f.editing) { f.editing = false; focusable(false) }
    }

    private val fetchActions = object : FetchActions {
        override fun copyPrompt() {
            ui.fetch.note = if (copy(com.uni404.speechkit.edge.fetch.FetchText.PROMPT)) "AI prompt copied. Paste it into your AI chat." else "Couldn't copy the prompt."
        }

        override fun edit() {
            ui.searching = false
            focusable(true, search = false)
            ui.fetch.editing = true
        }

        override fun paste() {
            scope.launch {
                val text = runCatching { readClip()?.getItemAt(0)?.coerceToText(this@SpeechKitEdgeService)?.toString() }.getOrNull()
                if (text.isNullOrBlank()) { ui.fetch.note = "Clipboard is empty."; return@launch }
                ui.fetch.input = text
                extract()
            }
        }

        override fun extract() {
            val f = ui.fetch
            if (f.editing) { f.editing = false; focusable(false) }
            val plan = com.uni404.speechkit.edge.fetch.FetchPlan.parse(f.input)
            f.plan = plan
            f.note = when {
                plan.isEmpty() -> "No links or fetch requests found."
                plan.none { it.allowed } -> "Every link here is blocked; see why below."
                else -> null
            }
        }

        override fun clearPlan() { ui.fetch.plan = emptyList(); ui.fetch.input = ""; ui.fetch.note = null }
        override fun start() = webFetch().start(ui.fetch.plan)
        override fun cancel() { fetch?.cancel() }
        override fun show() { fetch?.show() }
        override fun skip() { fetch?.skip() }
        override fun pasteAll() = pasteBundle()

        override fun copyPart(part: Int) {
            val b = ui.fetch.bundle ?: return
            val parts = FetchActions.copyParts(b)
            val ok = copy(parts.getOrElse(part) { return })
            ui.fetch.pasteStuck = ui.fetch.pasteStuck && !ok
            ui.fetch.note = when {
                !ok -> "Couldn't copy it."
                parts.size == 1 -> "Copied ${b.length} characters."
                else -> "Copied part ${part + 1} of ${parts.size}."
            }
        }

        override fun clearBundle() { ui.fetch.bundle = null; ui.fetch.bundleItems = 0; ui.fetch.pasteStuck = false; ui.fetch.note = null; ui.fetch.log = emptyList() }
    }

    /**
     * Paste All: the bundle goes into the text box the drawer was opened from, as a paste. The
     * clipboard is read first (while the drawer has focus) and put back once at the end, not
     * after each piece. Never a password box, and nothing is sent.
     */
    private fun pasteBundle() {
        val f = ui.fetch
        val text = f.bundle ?: return
        if (f.pasting) return
        val t = drawerTarget
        if (t == null) { f.note = "Open the Edge Drawer from a text box to paste into it. Copy works anywhere."; return }
        f.pasting = true; f.pasteStuck = false; f.note = null
        scope.launch {
            val cm = getSystemService(ClipboardManager::class.java)
            val original = readClip()?.takeUnless { EdgeClip.isSensitive(it.description) }
            closeDrawer()
            delay(250)
            val why = try { pasteInto(t, text) } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (e: Throwable) {
                CrashLog.error(this@SpeechKitEdgeService, "Edge Fetch paste", e); e.message ?: "error"
            } finally {
                original?.let { o -> runCatching { cm.setPrimaryClip(o) } }
                f.pasting = false
            }
            if (why == null) {
                f.note = "Pasted ${text.length} characters. Nothing was sent."
                flashLine("Pasted ${text.length} characters. Check it, then send it yourself.", error = false)
            } else {
                f.pasteStuck = true
                f.note = "Check if it pasted. $why"
                flashLine("Check if it pasted. Copy is in the Edge Drawer's Fetch view.", error = true)
            }
        }
    }

    private fun boxLength(n: AccessibilityNodeInfo): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && n.isShowingHintText) 0 else n.text?.length ?: 0

    /** Null when it went in; else why it stopped. Never retries a piece. */
    private suspend fun pasteInto(n: AccessibilityNodeInfo, text: String): String? {
        if (!n.refresh()) return "The text box is gone."
        if (n.isPassword || !n.isEditable) return "That isn't a text box SpeechKit pastes into."
        val cm = getSystemService(ClipboardManager::class.java)
        suspend fun grew(before: Int, ms: Long): Boolean = withTimeoutOrNull(ms) {
            var r: Boolean? = null
            while (r == null) {
                delay(100)
                r = if (!n.refresh()) false else if (boxLength(n) > before) true else null
            }
            r
        } ?: false
        fun pasteOnce(chunk: String): Boolean {
            cm.setPrimaryClip(ClipData.newPlainText("SpeechKit 404", chunk))
            if (!n.isFocused) n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            return n.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }
        if (text.length <= FetchActions.ONE_GO) {
            val before = boxLength(n)
            val ok = try { pasteOnce(text) } catch (e: RuntimeException) { null } // too big for the clipboard: in pieces below
            if (ok == false) return "The app didn't take the paste."
            if (ok == true) {
                grew(before, 1500) // give the app time to read the clipboard before it's put back
                return null
            }
        }
        val parts = com.uni404.speechkit.edge.fetch.FetchText.chunks(text, FetchActions.CHUNK)
        for ((i, part) in parts.withIndex()) {
            if (!n.refresh() || n.isPassword) return "The text box changed after part $i of ${parts.size}."
            val focused = focusedTextBox()
            if (focused != null && focused != n) return "The text box changed after part $i of ${parts.size}."
            val before = boxLength(n)
            val ok = try { pasteOnce(part) } catch (e: RuntimeException) { return "Part ${i + 1} of ${parts.size} was too big for the clipboard." }
            if (!ok) return "The app didn't take part ${i + 1} of ${parts.size}."
            val g = grew(before, if (i == parts.lastIndex) 1500 else 1000)
            if (g != true && i < parts.lastIndex) return "Part ${i + 1} of ${parts.size} didn't show up in the text box."
        }
        return null
    }

    private fun loadShelf() {
        scope.launch {
            val items = withContext(Dispatchers.IO) {
                runCatching { SpeechKitApp.history(this@SpeechKitEdgeService).all() }.getOrDefault(emptyList())
            }
            ui.items = items
        }
    }

    private fun shelfOp(op: (com.uni404.speechkit.data.History) -> Unit) {
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching { op(SpeechKitApp.history(this@SpeechKitEdgeService)) }
                    .onFailure { CrashLog.error(this@SpeechKitEdgeService, "Edge Drawer shelf", it) }
            }
            ui.deleteAsk = null
            loadShelf()
        }
    }

    // ------------------------------------------------------------------ safety

    private fun safe(where: String, block: () -> Unit) {
        try { block() } catch (t: Throwable) { report(where, t) }
    }

    private fun report(where: String, t: Throwable) {
        runCatching { CrashLog.error(applicationContext, "Edge Drawer: $where", t) }
        lastEvent = "$where failed: ${t.message ?: t.javaClass.simpleName}"
        runCatching { ui.status = "$where failed: ${t.message ?: t.javaClass.simpleName}" }
    }
}

/** What the Edge Drawer shows (and the tab's dictation state). Compose state, changed on the main thread only. */
class EdgeUiState {
    var listening by mutableStateOf(false)
    var inDrawer by mutableStateOf(false)
    var dest by mutableStateOf<EdgeRoute.Dest?>(null)
    var shown by mutableStateOf("")
    var draft by mutableStateOf("")
    var level by mutableFloatStateOf(0f)
    var status by mutableStateOf<String?>(null)
    var failed by mutableStateOf(false)
    var lost by mutableStateOf(false)
    var endNote by mutableStateOf<HistoryItem?>(null)
    /** A cut-off dictation waits in the rescue file and notifications are off. */
    var rescue by mutableStateOf(false)
    /** The Edge Drawer's Fetch view and its last result. */
    val fetch = com.uni404.speechkit.edge.fetch.FetchUi()
    var fieldFocused by mutableStateOf(false)

    var drawerOpen by mutableStateOf(false)
    var items by mutableStateOf<List<HistoryItem>>(emptyList())
    var query by mutableStateOf("")
    var searching by mutableStateOf(false)
    var expanded by mutableStateOf<Long?>(null)
    var deleteAsk by mutableStateOf<Long?>(null)
    var canInsert by mutableStateOf(false)
    var shelfNote by mutableStateOf<String?>(null)

    fun reset() {
        listening = false; dest = null; shown = ""; draft = ""; level = 0f
        status = null; failed = false; lost = false; endNote = null
    }
}
