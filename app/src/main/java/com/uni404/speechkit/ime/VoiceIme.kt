package com.uni404.speechkit.ime

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.inputmethod.InputMethodManager
import com.uni404.speechkit.CrashLog
import com.uni404.speechkit.SessionWork
import com.uni404.speechkit.SpeechKitApp
import com.uni404.speechkit.engine.Models
import com.uni404.speechkit.jobs.JobRunner
import kotlin.concurrent.thread

/**
 * Settings and checks for the voice keyboard. Kept apart from the rest of the app: its own
 * preferences file, and the keyboard service is switched on and off as a component.
 */
object VoiceIme {
    const val MODE_TAP = 0
    const val MODE_CONTINUOUS = 1

    private fun sp(ctx: Context) = ctx.getSharedPreferences("ime", Context.MODE_PRIVATE)

    fun mode(ctx: Context): Int = sp(ctx).getInt("mode", MODE_TAP)
    fun setMode(ctx: Context, m: Int) = sp(ctx).edit().putInt("mode", m).apply()

    /** Tap to talk only: switch back to the keyboard used before, once the text is in. */
    fun returnPrev(ctx: Context): Boolean = sp(ctx).getBoolean("returnPrev", false)
    fun setReturnPrev(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("returnPrev", on).apply()

    /** Never rename the service class: Android keys the user's keyboard choice to it. */
    fun component(ctx: Context) = ComponentName(ctx, SpeechKitVoiceImeService::class.java)

    fun isOn(ctx: Context): Boolean =
        ctx.packageManager.getComponentEnabledSetting(component(ctx)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    fun set(ctx: Context, on: Boolean) {
        ctx.packageManager.setComponentEnabledSetting(
            component(ctx),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            PackageManager.DONT_KILL_APP,
        )
    }

    /** Ticked in Android's own keyboard list (Settings → Keyboards). */
    fun enabledInAndroid(ctx: Context): Boolean = runCatching {
        val imm = ctx.getSystemService(InputMethodManager::class.java)
        imm.enabledInputMethodList.any { it.component == component(ctx) }
    }.getOrDefault(false)

    fun modelsReady(ctx: Context): Boolean =
        Models.isInstalled(ctx, Models.PARAKEET) && Models.isInstalled(ctx, Models.VAD)

    // ------------------------------------------------------------------ idle unload
    // Lives in the process, not the service: Android tears the keyboard service down each time
    // you switch back to your normal keyboard, and Parakeet shouldn't be freed on every switch.

    private const val IDLE_MS = 150_000L
    private val main = Handler(Looper.getMainLooper())
    /** Parakeet was loaded by the keyboard, not by the app or a share job. */
    @Volatile var loadedByKeyboard = false
    private val idle = Runnable { tryUnload() }

    fun cancelIdleUnload() = main.removeCallbacks(idle)

    @Volatile private var appCtx: Context? = null

    fun scheduleIdleUnload(ctx: Context) {
        appCtx = ctx.applicationContext
        main.removeCallbacks(idle)
        if (loadedByKeyboard) main.postDelayed(idle, IDLE_MS)
    }

    private fun tryUnload() {
        val ctx = appCtx ?: return
        try {
            if (!loadedByKeyboard) return
            val engine = SpeechKitApp.engine(ctx)
            if (!engine.asrLoaded) { loadedByKeyboard = false; return }
            // The app on screen owns it from here: never pull Parakeet out from under it.
            if (SessionWork.appVisible) { loadedByKeyboard = false; return }
            val recent = SystemClock.elapsedRealtime() - engine.lastAsrUse < IDLE_MS - 10_000
            if (SessionWork.state.value.any || JobRunner.busy || engine.decoding || recent || SpeechKitVoiceImeService.listening) {
                main.postDelayed(idle, IDLE_MS) // in use: look again later
                return
            }
            loadedByKeyboard = false
            thread(name = "ime-unload", isDaemon = true) {
                runCatching { engine.releaseAsr() }.onFailure { CrashLog.error(ctx, "Voice keyboard unload", it) }
            }
        } catch (t: Throwable) {
            CrashLog.error(ctx, "Voice keyboard unload", t)
        }
    }
}
