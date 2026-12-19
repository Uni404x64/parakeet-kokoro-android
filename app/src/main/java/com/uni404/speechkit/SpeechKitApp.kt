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
        com.uni404.speechkit.jobs.JobRunner.init(this)
    }

    companion object {
        @Volatile private var engine: com.uni404.speechkit.engine.Engine? = null
        @Volatile private var history: com.uni404.speechkit.data.History? = null

        /** One Engine for the whole app, so the screen and background share actions never load Parakeet twice. */
        fun engine(ctx: Context): com.uni404.speechkit.engine.Engine =
            engine ?: synchronized(this) {
                engine ?: com.uni404.speechkit.engine.Engine(ctx.applicationContext, com.uni404.speechkit.data.Prefs(ctx.applicationContext)).also { engine = it }
            }

        /** One History, so its file is only ever written under one lock. */
        @Volatile private var mediaIndex: com.uni404.speechkit.data.MediaIndex? = null
        /** The small metadata file for History → Media (links, quality, cleared cache videos). */
        fun mediaIndex(ctx: Context): com.uni404.speechkit.data.MediaIndex =
            mediaIndex ?: synchronized(this) {
                mediaIndex ?: com.uni404.speechkit.data.MediaIndex(java.io.File(ctx.applicationContext.filesDir, "media-meta.json")).also { mediaIndex = it }
            }

        fun history(ctx: Context): com.uni404.speechkit.data.History =
            history ?: synchronized(this) {
                history ?: com.uni404.speechkit.data.History(ctx.applicationContext).also {
                    it.cap = com.uni404.speechkit.data.Prefs(ctx.applicationContext).historyCap
                    history = it
                }
            }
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

    private fun errorFile(ctx: Context) = File(ctx.filesDir, "errors.txt")

    /**
     * Something outside the app failed but was handled (a file, the mic, the network, a model):
     * keep a short record for Copy diagnostics. Newest last, about the last 30 KB.
     */
    @Synchronized
    fun error(ctx: Context, where: String, e: Throwable) {
        runCatching {
            val f = errorFile(ctx.applicationContext)
            val stamp = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date())
            val cause = generateSequence(e) { it.cause }.take(3).joinToString(" <- ") { "${it.javaClass.simpleName}: ${it.message}" }
            val line = "$stamp $where: $cause\n    at ${e.stackTrace.take(3).joinToString(" / ")}\n"
            val old = if (f.exists()) f.readText() else ""
            f.writeText((old + line).takeLast(30_000))
        }
        android.util.Log.w("SpeechKit", "handled: $where", e)
    }

    /** The last few handled errors, newest last, for diagnostics. */
    fun recentErrors(ctx: Context, max: Int = 5): List<String> = runCatching {
        errorFile(ctx).readLines().filter { it.isNotBlank() && !it.startsWith("    at ") }.takeLast(max)
    }.getOrDefault(emptyList())

    fun read(ctx: Context): String? = runCatching { file(ctx).takeIf { it.exists() }?.readText() }.getOrNull()

    fun clear(ctx: Context) { runCatching { file(ctx).delete() } }
}
