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
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.content.ContextCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.uni404.speechkit.CrashLog
import com.uni404.speechkit.SessionWork
import com.uni404.speechkit.SpeechKitApp
import com.uni404.speechkit.data.HistoryItem
import com.uni404.speechkit.engine.Models
import com.uni404.speechkit.jobs.JobRunner
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * The Edge Drawer: a slim tab on the edge of the screen, drawn as an accessibility overlay so it
 * sits above any app and keyboard.
 *
 * - Tap the tab: dictate with Parakeet. If a normal text box is focused, the words go into it
 *   (where the cursor is); otherwise they become a note saved to History. The choice is locked
 *   when you start, and the pill's Field ↔ Note badge flips it.
 * - Swipe the tab out: the transcript shelf (History's transcripts) to copy or insert.
 * - Drag the tab up or down to move it.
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

        fun status(): String = "Edge Drawer: ${if (running) "running" else "not running"}, $lastEvent; ${EdgeMicService.status()}"
    }

    private val main = Handler(Looper.getMainLooper())
    private val errors = CoroutineExceptionHandler { _, t -> report("Edge Drawer", t) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + errors)
    private lateinit var wm: WindowManager
    private lateinit var prefs: EdgePrefs
    private val owner = OverlayOwner()
    val ui = EdgeUiState()

    private var handle: HandleView? = null
    private var handleLp: WindowManager.LayoutParams? = null
    private var pill: View? = null
    private var pillLp: WindowManager.LayoutParams? = null
    private var drawer: DrawerFrame? = null
    private var drawerLp: WindowManager.LayoutParams? = null

    // One dictation at a time.
    private var dictation: EdgeDictation? = null
    private var route: EdgeRoute? = null
    private var target: AccessibilityNodeInfo? = null
    private val heard = ArrayList<String>()
    private var continueId: Long? = null
    private var continueBase = ""
    private var stopAt = 0L
    /** The text box that was focused when the drawer opened, for Insert. */
    private var drawerTarget: AccessibilityNodeInfo? = null

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> main.post { safe("Settings") { layoutHandle() } } }

    // ------------------------------------------------------------------ lifecycle

    override fun onServiceConnected() {
        super.onServiceConnected()
        try {
            instance = this
            wm = getSystemService(WindowManager::class.java)
            prefs = EdgePrefs(this)
            owner.start()
            addHandle()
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
            listOfNotNull(handle, pill, drawer).forEach { v -> runCatching { wm.removeViewImmediate(v) } }
            handle = null; pill = null; drawer = null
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

    private fun layoutHandle(add: Boolean = false) {
        val v = handle ?: return
        val lp = handleLp ?: return
        lp.width = dp(prefs.widthDp + 14) // a wider touch area than the visible bar
        lp.height = dp(prefs.heightDp)
        lp.gravity = (if (prefs.right) Gravity.END else Gravity.START) or Gravity.TOP
        lp.x = 0
        lp.y = (prefs.y * resources.displayMetrics.heightPixels).toInt()
        v.right = prefs.right
        v.barWidth = dp(prefs.widthDp).toFloat()
        v.idleAlpha = prefs.idleAlpha
        if (add) wm.addView(v, lp) else runCatching { wm.updateViewLayout(v, lp) }
        v.invalidate()
        layoutPill()
    }

    /** Lights the tab up while a normal, non-password text box has focus. */
    private fun refreshFocus() {
        val t = focusedTextBox()
        val usable = t != null && EdgeRoute.usable(targetInfo(t))
        handle?.let { if (it.lit != usable) { it.lit = usable; it.invalidate() } }
        ui.fieldFocused = usable
    }

    /** The focused input in another app (never our own windows). */
    private fun focusedTextBox(): AccessibilityNodeInfo? = runCatching {
        findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.packageName?.toString() != packageName }
    }.getOrNull()

    private fun targetInfo(n: AccessibilityNodeInfo?): EdgeRoute.Target? =
        n?.let { EdgeRoute.Target(editable = it.isEditable, password = it.isPassword) }

    private inner class HandleView(ctx: Context) : View(ctx) {
        var right = true
        var barWidth = 30f
        var idleAlpha = 0.4f
        var lit = false
        var level = 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var downRawY = 0f
        private var startY = 0
        private var mode = 0 // 0 undecided, 1 moving the tab, 2 swiped out
        private var holdStarted = false
        private val holdStart = Runnable { safe("Hold") { if (mode == 0) { holdStarted = true; tick(); startDictation(fromDrawer = false) } } }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            // Keeps Android's Back swipe (and Samsung's Edge panel) off the tab.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) systemGestureExclusionRects = listOf(Rect(0, 0, width, height))
        }

        override fun onDraw(canvas: Canvas) {
            val on = listening
            paint.color = when {
                on -> 0xFFFF5252.toInt()
                lit -> 0xFF8AB4F8.toInt()
                else -> 0xFFFFFFFF.toInt()
            }
            paint.alpha = ((if (on || lit) 0.95f else idleAlpha) * 255).toInt()
            val left = if (right) width - barWidth else 0f
            val r = barWidth / 2f
            canvas.drawRoundRect(RectF(left, 0f, left + barWidth, height.toFloat()), r, r, paint)
            if (on && level > 0f) {
                // A level bar inside the tab while listening.
                paint.color = 0xFFFFFFFF.toInt(); paint.alpha = 220
                val h = height * level.coerceIn(0f, 1f)
                canvas.drawRoundRect(RectF(left + barWidth * 0.3f, (height - h) / 2f, left + barWidth * 0.7f, (height + h) / 2f), r, r, paint)
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            try {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = e.rawX; downY = e.y; downRawY = e.rawY; startY = handleLp?.y ?: 0
                        mode = 0; holdStarted = false
                        if (prefs.talkMode == EdgePrefs.MODE_HOLD && !listening) main.postDelayed(holdStart, 180)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - downX
                        val dy = e.rawY - downRawY
                        val inward = if (right) -dx else dx
                        if (mode == 0 && inward > slop * 2 && inward > abs(dy)) {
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
                            lp.y = (startY + dy.toInt()).coerceIn((h * 0.05f).toInt(), (h * 0.9f).toInt())
                            runCatching { wm.updateViewLayout(this, lp) }
                            layoutPill()
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        main.removeCallbacks(holdStart)
                        when {
                            mode == 1 -> handleLp?.let { prefs.y = it.y.toFloat() / resources.displayMetrics.heightPixels }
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

        private fun tick() = runCatching { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
    }

    // ------------------------------------------------------------------ dictation

    private fun toggleDictation() { if (listening) stopDictation() else startDictation(fromDrawer = false) }

    /** What stops a dictation from starting, in words, or null. */
    private fun readiness(): String? {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            return "Mic permission needed. Open SpeechKit 404 once and allow the mic."
        if (!(Models.isInstalled(this, Models.PARAKEET) && Models.isInstalled(this, Models.VAD)))
            return "Download the models in SpeechKit 404 first."
        if (JobRunner.busy) return "Parakeet is busy with a share action. Try again when it's done."
        if (SessionWork.state.value.mic) return "SpeechKit 404 is already listening in the app."
        return null
    }

    /**
     * Starts listening. From the tab: into the focused text box if there's a usable one, else a
     * note. From the drawer's mic: always a note, which lands on the shelf.
     */
    fun startDictation(fromDrawer: Boolean, continueNote: HistoryItem? = null) {
        if (listening) return
        readiness()?.let { showMessage(it); return }
        val t = if (fromDrawer || continueNote != null) null else focusedTextBox()
        val r = EdgeRoute(targetInfo(t))
        route = r
        target = t?.takeIf { r.dest == EdgeRoute.Dest.FIELD }
        heard.clear()
        continueId = continueNote?.id
        continueBase = continueNote?.text.orEmpty()
        stopAt = 0L
        listening = true
        ui.reset()
        ui.listening = true
        ui.inDrawer = fromDrawer
        ui.dest = r.dest
        ui.shown = continueBase.takeLast(160)
        ui.status = "Starting…"
        handle?.invalidate()
        if (!fromDrawer) showPill()
        lastEvent = "listening (${r.dest.name.lowercase()})"

        val d = EdgeDictation(
            this, scope,
            onSegment = { seg -> safe("Text") { onSegment(seg) } },
            onDraft = { ui.draft = it },
            onLevel = { lv -> ui.level = lv; handle?.let { h -> h.level = lv; h.invalidate() } },
            onStatus = { ui.status = it },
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
            failMic("Android didn't let SpeechKit 404 use the mic from the edge tab.")
            return
        }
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
            failMic("Android kept the mic silent for the edge tab.")
        } else if (d.active) {
            lastEvent = if (viaScreen) "listening via the invisible screen" else "listening from the tab"
        }
    }

    private fun failMic(why: String) {
        dictation?.cancel()
        ui.status = "$why Open SpeechKit 404 and use Start talking, or try the tab again. Copy diagnostics has the details."
        ui.failed = true
    }

    private fun onSegment(text: String) {
        val r = route ?: return
        ui.draft = ""
        if (prefs.talkMode == EdgePrefs.MODE_CONTINUOUS) {
            val where = r.commit(text) { inject(target, it) }
            ui.dest = where
            ui.lost = r.lostTarget
        } else {
            heard += text
        }
        ui.shown = (ui.shown + " " + text).trim().takeLast(160)
    }

    /** Stop listening; the last words are finished and put in. */
    fun stopDictation() {
        val d = dictation ?: return
        if (stopAt != 0L) return
        stopAt = SystemClock.elapsedRealtime()
        ui.listening = false
        ui.status = "Finishing…"
        d.stop()
    }

    fun stopFromNotification() = main.post { safe("Stop") { stopDictation() } }

    private fun onDone(lostSec: Int, error: String?) {
        val r = route
        dictation = null
        listening = false
        ui.listening = false
        ui.level = 0f
        handle?.let { it.level = 0f; it.invalidate() }
        EdgeMicService.stop(this)
        if (r != null && heard.isNotEmpty()) {
            val where = r.commit(EdgeText.join(heard)) { inject(target, it) }
            ui.dest = where
            heard.clear()
        }
        ui.lost = r?.lostTarget == true
        val failed = ui.failed
        when {
            error != null -> ui.status = "Parakeet stopped: $error"
            failed -> {}
            r == null || r.all.isBlank() -> ui.status = "Didn't catch anything. Tap the tab and try again."
            r.keepNote -> saveNote(r)
            else -> {
                ui.status = if (lostSec > 0) "Done. Skipped ${lostSec}s while Parakeet caught up." else "Done."
                if (!ui.inDrawer) main.postDelayed({ safe("Pill") { if (!listening) hidePill() } }, 1500)
            }
        }
        target = null
        lastEvent = "idle"
    }

    /** A note (or text a text box couldn't take): into History, onto the clipboard if set, with the Copy strip. */
    private fun saveNote(r: EdgeRoute) {
        val full = if (continueBase.isBlank()) r.note else EdgeText.append(continueBase, r.note)
        val id = continueId
        val lost = r.lostTarget
        scope.launch {
            val item = withContext(Dispatchers.IO) {
                runCatching { SpeechKitApp.history(this@SpeechKitEdgeService).put(id, "edge", "Edge note", full) }
                    .onFailure { CrashLog.error(this@SpeechKitEdgeService, "Edge Drawer note save", it) }.getOrNull()
            }
            val copied = prefs.autoCopy && copy(full)
            ui.endNote = item
            ui.status = buildString {
                append(if (lost) "The text box went away, so it's saved as a note in History." else "Saved to History.")
                if (copied) append(" Copied.")
            }
            if (ui.inDrawer) loadShelf()
        }
    }

    fun flipDest() = safe("Field or note") {
        val r = route ?: return@safe
        val now = focusedTextBox()
        val d = r.flip(targetInfo(now))
        target = now.takeIf { d == EdgeRoute.Dest.FIELD }
        ui.dest = d
    }

    fun continueNote() = safe("Continue") {
        val item = ui.endNote ?: return@safe
        startDictation(fromDrawer = ui.inDrawer, continueNote = item)
    }

    fun closePill() = safe("Close") { if (!listening) hidePill() else stopDictation() }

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
        val before = runCatching { cm.primaryClip }.getOrNull()
        cm.setPrimaryClip(ClipData.newPlainText("SpeechKit 404", chunk))
        if (!n.isFocused) n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val ok = n.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        if (before != null) main.postDelayed({ runCatching { cm.setPrimaryClip(before) } }, 700)
        return ok
    }

    private fun copy(text: String): Boolean = runCatching {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("SpeechKit 404", text))
    }.isSuccess

    // ------------------------------------------------------------------ the pill

    private fun composeWindow(content: @androidx.compose.runtime.Composable () -> Unit): ComposeView =
        ComposeView(this).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent(content)
        }

    private fun showPill() {
        if (pill != null) return
        val v = composeWindow {
            EdgePill(
                ui,
                onStop = { stopDictation() },
                onFlip = { flipDest() },
                onCopy = { ui.endNote?.let { if (copy(it.text)) ui.status = "Copied." } },
                onContinue = { continueNote() },
                onClose = { closePill() },
            )
        }
        val lp = overlayParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        )
        pill = v; pillLp = lp
        layoutPill(add = true)
    }

    private fun layoutPill(add: Boolean = false) {
        val v = pill ?: return
        val lp = pillLp ?: return
        lp.gravity = (if (prefs.right) Gravity.END else Gravity.START) or Gravity.TOP
        lp.x = dp(prefs.widthDp + 18)
        lp.y = (handleLp?.y ?: 0) - dp(8)
        if (add) runCatching { wm.addView(v, lp) }.onFailure { report("Pill", it); pill = null }
        else runCatching { wm.updateViewLayout(v, lp) }
    }

    private fun hidePill() {
        pill?.let { runCatching { wm.removeView(it) } }
        pill = null
        ui.reset()
    }

    private fun showMessage(text: String) {
        ui.reset()
        ui.status = text
        ui.failed = true
        showPill()
        main.postDelayed({ safe("Pill") { if (!listening) hidePill() } }, 5000)
    }

    // ------------------------------------------------------------------ the drawer

    /** A root that closes the drawer on Back and on a tap outside it. */
    private inner class DrawerFrame(ctx: Context) : FrameLayout(ctx) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) { closeDrawer(); return true }
            return super.dispatchKeyEvent(event)
        }

        // Caught before the content sees it: an outside tap carries no position, so it could land on the cards.
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) { closeDrawer(); return true }
            return super.dispatchTouchEvent(event)
        }
    }

    fun openDrawer() = safe("Drawer") {
        if (drawer != null) return@safe
        // Remember the text box before the drawer can take focus from it.
        drawerTarget = focusedTextBox()?.takeIf { EdgeRoute.usable(targetInfo(it)) }
        ui.canInsert = drawerTarget != null
        ui.query = ""; ui.searching = false; ui.expanded = null; ui.deleteAsk = null
        ui.drawerOpen = true
        if (!listening) hidePill()
        val frame = DrawerFrame(this)
        frame.addView(composeWindow {
            EdgeDrawer(
                ui,
                right = prefs.right,
                onClose = { closeDrawer() },
                onMic = { if (listening) stopDictation() else startDictation(fromDrawer = true) },
                onSearch = { focusable(true) },
                onClipboard = { grabClipboard() },
                onCopy = { item -> if (copy(item.text)) closeDrawer() },
                onInsert = { item -> insertFromDrawer(item) },
                onPin = { item -> shelfOp { it.setPinned(item.id, !item.pinned) } },
                onDelete = { item -> shelfOp { it.delete(item.id) } },
                onContinue = { continueNote() },
            )
        })
        val lp = overlayParams(
            minOf(dp(360), (resources.displayMetrics.widthPixels * 0.88f).toInt()), WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        )
        lp.gravity = (if (prefs.right) Gravity.END else Gravity.START) or Gravity.TOP
        wm.addView(frame, lp)
        drawer = frame; drawerLp = lp
        loadShelf()
    }

    fun closeDrawer() = safe("Drawer") {
        drawer?.let { runCatching { wm.removeView(it) } }
        drawer = null
        ui.drawerOpen = false
        ui.searching = false
        if (listening && ui.inDrawer) {
            // A note started in the drawer keeps going; show it on the pill instead.
            ui.inDrawer = false
            showPill()
        }
    }

    /**
     * The drawer only takes focus when it must (typing a search, reading the clipboard), so the
     * app's keyboard stays put otherwise.
     */
    private fun focusable(on: Boolean) {
        val v = drawer ?: return
        val lp = drawerLp ?: return
        lp.flags = if (on) lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        else lp.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        runCatching { wm.updateViewLayout(v, lp) }
        if (on) ui.searching = true
    }

    /**
     * + Clipboard: Android shares the clipboard only with the app that has focus, so the drawer
     * takes focus for a moment, reads it, and saves it to the shelf.
     */
    private fun grabClipboard() {
        scope.launch {
            val v = drawer ?: return@launch
            val wasSearching = ui.searching
            focusable(true)
            ui.searching = wasSearching
            var waited = 0
            while (!v.hasWindowFocus() && waited < 1200) { delay(50); waited += 50 }
            val text = runCatching {
                getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }
                    ?.getItemAt(0)?.coerceToText(this@SpeechKitEdgeService)?.toString()
            }.getOrNull()?.trim()
            if (!wasSearching) focusable(false)
            if (text.isNullOrEmpty()) { ui.shelfNote = "The clipboard is empty, or Android didn't share it."; return@launch }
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
                    showMessage("Couldn't put it in that text box, so it's copied instead.")
                }
            }
        }, 200)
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

/** What the pill and the drawer show. Compose state, changed on the main thread only. */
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
