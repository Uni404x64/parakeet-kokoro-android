package com.uni404.speechkit.edge

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.uni404.speechkit.CrashLog
import com.uni404.speechkit.SessionWork
import com.uni404.speechkit.SpeechKitApp
import com.uni404.speechkit.jobs.JobRunner
import kotlin.concurrent.thread

/**
 * Frees Parakeet about 2.5 minutes after the Edge Drawer last used it, but only if the Edge
 * Drawer is what loaded it, and never while the app is on screen, a session or share job runs,
 * or it was used recently. (Moved over from the retired voice keyboard.)
 */
object EdgeIdle {
    private const val IDLE_MS = 150_000L
    private val main = Handler(Looper.getMainLooper())
    /** Parakeet was loaded by the Edge Drawer, not by the app or a share job. */
    @Volatile var loadedByEdge = false
    @Volatile private var appCtx: Context? = null
    private val idle = Runnable { tryUnload() }

    fun cancel() = main.removeCallbacks(idle)

    fun schedule(ctx: Context) {
        appCtx = ctx.applicationContext
        main.removeCallbacks(idle)
        if (loadedByEdge) main.postDelayed(idle, IDLE_MS)
    }

    private fun tryUnload() {
        val ctx = appCtx ?: return
        try {
            if (!loadedByEdge) return
            val engine = SpeechKitApp.engine(ctx)
            if (!engine.asrLoaded) { loadedByEdge = false; return }
            // The app on screen owns it from here: never pull Parakeet out from under it.
            if (SessionWork.appVisible) { loadedByEdge = false; return }
            val recent = SystemClock.elapsedRealtime() - engine.lastAsrUse < IDLE_MS - 10_000
            if (SessionWork.state.value.any || JobRunner.busy || engine.decoding || recent || SpeechKitEdgeService.listening) {
                main.postDelayed(idle, IDLE_MS) // in use: look again later
                return
            }
            loadedByEdge = false
            thread(name = "edge-unload", isDaemon = true) {
                runCatching { engine.releaseAsr() }.onFailure { CrashLog.error(ctx, "Edge Drawer unload", it) }
            }
        } catch (t: Throwable) {
            CrashLog.error(ctx, "Edge Drawer unload", t)
        }
    }
}
