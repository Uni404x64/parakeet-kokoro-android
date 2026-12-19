package com.uni404.speechkit

import android.app.Application
import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SpeechKitApp : Application() {
    // yt-dlp and ffmpeg are unpacked the first time they're needed (YouTube tab or
    // saving MP3/M4A), not at startup, so the app opens fast and people who never
    // use YouTube never pay for it.

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }
}

/**
 * Keeps the last crash's stack trace in a file, so the next launch can show it in Settings
 * with a Copy button. Android's own "closed because this app has a bug" dialog says nothing.
 */
object CrashLog {
    private fun file(ctx: Context) = File(ctx.filesDir, "last-crash.txt")

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())
                file(app).writeText(
                    "SpeechKit 404 build ${BuildConfig.BUILD_NUMBER} (${BuildConfig.GIT_SHA}) crashed $stamp\n" +
                        "Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
                        "Thread: ${thread.name}\n\n" + sw.toString().take(60_000)
                )
            }
            previous?.uncaughtException(thread, e)
        }
    }

    fun read(ctx: Context): String? = runCatching { file(ctx).takeIf { it.exists() }?.readText() }.getOrNull()

    fun clear(ctx: Context) { runCatching { file(ctx).delete() } }
}
