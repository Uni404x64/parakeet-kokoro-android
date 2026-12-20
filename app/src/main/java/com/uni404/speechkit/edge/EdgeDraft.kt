package com.uni404.speechkit.edge

import android.app.ApplicationExitInfo
import android.content.Context
import java.io.File

/**
 * Keeps a long Edge dictation safe if Android kills the app mid-way. Once a dictation has run
 * [MIN_MS] or has [MIN_CHUNKS] finished pieces, each new piece rewrites one small file with
 * everything heard so far. It's a plain write with no fsync: the kernel's page cache outlives
 * a killed app, and a normal finish deletes the file at once, so short-lived pages rarely
 * reach flash. The next time the service starts, a leftover file is saved to History.
 */
object EdgeDraft {
    const val MIN_MS = 15_000L
    const val MIN_CHUNKS = 2

    data class Draft(val pid: Int, val updatedAt: Long, val continueId: Long?, val text: String)

    private fun file(ctx: Context) = File(ctx.applicationContext.filesDir, "edge-draft.txt")

    /** Whether a dictation this far along should be kept on disk. */
    fun worthKeeping(elapsedMs: Long, chunks: Int): Boolean = elapsedMs >= MIN_MS || chunks >= MIN_CHUNKS

    fun format(d: Draft): String = "pid=${d.pid}\nupdated=${d.updatedAt}\ncontinue=${d.continueId ?: ""}\n${d.text}"

    fun parse(raw: String): Draft? {
        val lines = raw.split('\n', limit = 4)
        if (lines.size < 4) return null
        fun v(i: Int, key: String) = lines[i].removePrefix("$key=").takeIf { lines[i].startsWith("$key=") }
        val pid = v(0, "pid")?.toIntOrNull() ?: return null
        val at = v(1, "updated")?.toLongOrNull() ?: return null
        val cont = v(2, "continue")?.toLongOrNull()
        val text = lines[3].trim()
        return if (text.isEmpty()) null else Draft(pid, at, cont, text)
    }

    fun write(ctx: Context, d: Draft) { runCatching { file(ctx).writeText(format(d)) } }

    fun read(ctx: Context): Draft? = runCatching { file(ctx).takeIf { it.exists() }?.readText()?.let(::parse) }.getOrNull()

    fun delete(ctx: Context) { runCatching { file(ctx).delete() } }
}

/** Why the last process died, from Android's own record (Android 11+), told honestly. */
object EdgeAutopsy {
    sealed class Verdict {
        /** Android killed the app; [tag] names how (LMK, Freezer, Memory Limiter…). */
        data class OsKill(val tag: String) : Verdict()
        object AppCrash : Verdict()
        object Unknown : Verdict()
    }

    /**
     * Sorts one exit record. Memory Limiter has no public constant in compileSdk 36, so it's
     * matched by its description. A crash of the app itself is never blamed on Android.
     */
    fun classify(reason: Int, status: Int, description: String?): Verdict = when {
        reason == ApplicationExitInfo.REASON_LOW_MEMORY -> Verdict.OsKill("LMK")
        reason == ApplicationExitInfo.REASON_SIGNALED && status == 9 -> Verdict.OsKill("LMK")
        // A compile-time constant (compileSdk 36 has it), so the check is safe on older phones too.
        reason == ApplicationExitInfo.REASON_FREEZER -> Verdict.OsKill("Freezer")
        reason == ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> Verdict.OsKill("too much battery or CPU")
        reason == ApplicationExitInfo.REASON_CRASH || reason == ApplicationExitInfo.REASON_CRASH_NATIVE -> Verdict.AppCrash
        reason == ApplicationExitInfo.REASON_OTHER && description?.contains("MemoryLimiter", ignoreCase = true) == true -> Verdict.OsKill("Memory Limiter")
        else -> Verdict.Unknown
    }

    /** The exit record of the process that wrote [d], by its PID, else the first one after the draft's last write. */
    fun verdict(ctx: Context, d: EdgeDraft.Draft): Verdict {
        if (android.os.Build.VERSION.SDK_INT < 30) return Verdict.Unknown
        return runCatching {
            val am = ctx.getSystemService(android.app.ActivityManager::class.java)
            val infos = am.getHistoricalProcessExitReasons(ctx.packageName, 0, 5)
            val info = infos.firstOrNull { it.pid == d.pid } ?: infos.firstOrNull { it.timestamp >= d.updatedAt }
            info?.let { classify(it.reason, it.status, it.description) } ?: Verdict.Unknown
        }.getOrDefault(Verdict.Unknown)
    }

    /** The recovery notification's line. */
    fun message(v: Verdict): String = when (v) {
        is Verdict.OsKill -> "Your Android tried to assassinate me (${v.tag}). Saved what you had. Tap Continue to keep going."
        Verdict.AppCrash -> "SpeechKit crashed mid-dictation. Saved what you had to History."
        Verdict.Unknown -> "Your last dictation was cut off. Saved what you had to History."
    }
}
