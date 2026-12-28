package com.uni404.speechkit.engine

import android.content.Context
import android.util.Log
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream

/**
 * The YouTube downloader's runtime, built in CI from upstream sources only
 * (scripts/build-ytdlp-runtime.sh): python.org's CPython for Android started by a small
 * launcher, the official yt-dlp release, QuickJS-NG and an LGPL FFmpeg. The programs live
 * in the APK's native library folder (the only place Android lets an app start programs
 * from); the Python standard library and yt-dlp are unpacked into the app's files once.
 */
object YtRuntime {
    /** What a run printed and how it ended. */
    class Response(val out: String, val err: String, val code: Int)

    /** A run that exited with an error; [message] is yt-dlp's (or ffmpeg's) own output. */
    class RunException(message: String, val code: Int) : Exception(message)

    /**
     * One run of a program. [cancelled] belongs to this run, not to its name: names like
     * "speechkit-yt" are reused, and a Cancel must never stop the next download.
     */
    private class ActiveRun(val process: Process) { @Volatile var cancelled = false }

    private val running = ConcurrentHashMap<String, ActiveRun>()

    /** Guards [activeLive] and every swap of the live yt-dlp file. */
    private val liveLock = Any()
    /** yt-dlp runs using the live file right now (the app and a share action can overlap). */
    private var activeLive = 0
    /** One yt-dlp update at a time. */
    private val updateLock = Any()
    private const val TAG = "YtRuntime"

    fun home(ctx: Context) = File(ctx.applicationContext.noBackupFilesDir, "ytrt")
    private fun lib(ctx: Context, name: String) = File(ctx.applicationContext.applicationInfo.nativeLibraryDir, name)
    fun ytdlpFile(ctx: Context) = File(home(ctx), "yt-dlp")
    fun bin(ctx: Context) = File(home(ctx), "bin")

    @Volatile private var ready = false
    val isReady get() = ready

    /**
     * Unpacks the standard library when the APK's copy is newer than what's on disk, puts
     * the bundled yt-dlp in place unless a newer one was downloaded since, and points
     * bin/ at this install's programs (their folder moves with every app update).
     */
    @Synchronized
    fun ensure(ctx: Context) {
        val app = ctx.applicationContext
        val home = home(app).apply { mkdirs() }
        val bundled = app.assets.open("ytrt/VERSIONS").bufferedReader().use { it.readText() }
        val marker = File(home, "VERSIONS")
        val py = File(home, "py")
        val current = marker.exists() && marker.readText() == bundled && File(py, "lib").isDirectory && ytdlpFile(app).exists()
        if (!current) {
            py.deleteRecursively()
            unzipAsset(app, "ytrt/python.zip", File(py, "lib"))
            // The newer of the bundled yt-dlp and one that -U downloaded earlier stays.
            val have = versionOf(File(home, "yt-dlp.version"))
            val ship = bundledYtdlpVersion(bundled)
            if (!ytdlpFile(app).exists() || newer(ship, have)) {
                val tmp = File(home, "yt-dlp.bundled.tmp")
                copyBundled(app, tmp)
                install(app, tmp, ship, now = !ytdlpFile(app).exists())
            }
            marker.writeText(bundled)
            // youtubedl-android's unpacked runtime from older builds (a few hundred MB).
            File(app.noBackupFilesDir, "youtubedl-android").deleteRecursively()
        }
        linkPrograms(app)
        caBundle(app)
        ready = true
    }

    private fun copyBundled(app: Context, to: File) {
        app.assets.open("ytrt/yt-dlp").use { i -> to.outputStream().use { i.copyTo(it) } }
    }

    private fun pendingFile(ctx: Context) = File(home(ctx), "yt-dlp.pending")
    private fun pendingVersion(ctx: Context) = File(home(ctx), "yt-dlp.pending.version")
    private fun versionFile(ctx: Context) = File(home(ctx), "yt-dlp.version")

    /**
     * Puts [src] (a whole, checked yt-dlp) in place of the live one: at once if no yt-dlp run
     * is using it (or [now]), otherwise when the last run ends, since Python re-opens the
     * file by its path while it runs. Every swap is a rename, never a write into the live file.
     */
    private fun install(app: Context, src: File, version: String, now: Boolean = false) = synchronized(liveLock) {
        pendingVersion(app).writeText(version)
        if (!src.renameTo(pendingFile(app))) throw IOException("Couldn't stage the new yt-dlp")
        applyPendingLocked(app, force = now)
    }

    private fun applyPendingLocked(app: Context, force: Boolean = false) {
        if (activeLive != 0 && !force) return
        val p = pendingFile(app)
        if (!p.exists()) return
        if (p.renameTo(ytdlpFile(app))) {
            val v = pendingVersion(app)
            if (v.exists()) { versionFile(app).writeText(v.readText()); v.delete() }
        }
    }

    private fun acquireLive(app: Context) = synchronized(liveLock) { applyPendingLocked(app); activeLive++ }
    private fun releaseLive(app: Context) = synchronized(liveLock) { activeLive--; applyPendingLocked(app) }

    /** bin/ffmpeg, bin/ffprobe, bin/qjs: the names yt-dlp looks for, pointing at the APK's programs. */
    private fun linkPrograms(ctx: Context) {
        val bin = bin(ctx).apply { mkdirs() }
        mapOf("ffmpeg" to "libffmpeg.so", "ffprobe" to "libffprobe.so", "qjs" to "libqjs.so").forEach { (name, so) ->
            val link = File(bin, name)
            val target = lib(ctx, so).absolutePath
            val now = runCatching { android.system.Os.readlink(link.absolutePath) }.getOrNull()
            if (now != target) {
                link.delete()
                android.system.Os.symlink(target, link.absolutePath)
            }
        }
    }

    /**
     * Android keeps its trusted certificates one file each, named by an old hash OpenSSL no
     * longer uses, so Python's ssl can't read the folder directly. One bundle file it can.
     */
    private fun caBundle(ctx: Context): File {
        val out = File(home(ctx), "cacert.pem")
        if (out.exists() && System.currentTimeMillis() - out.lastModified() < 7L * 24 * 3600 * 1000) return out
        val seen = HashSet<String>()
        val sb = StringBuilder()
        for (dir in listOf("/apex/com.android.conscrypt/cacerts", "/system/etc/security/cacerts")) {
            File(dir).listFiles()?.sortedBy { it.name }?.forEach { f ->
                if (seen.add(f.name)) runCatching { sb.append(pemOnly(f.readText())) }
            }
        }
        if (sb.isNotEmpty()) {
            // Written beside it and renamed, so a crash mid-write never leaves a cut-off bundle in use.
            val tmp = File(out.parentFile, "cacert.pem.tmp")
            tmp.writeText(sb.toString())
            if (!tmp.renameTo(out)) tmp.delete()
        }
        return out
    }

    /** Just the PEM blocks of an Android cacerts file (it also holds a text dump). */
    internal fun pemOnly(s: String): String =
        Regex("-----BEGIN CERTIFICATE-----[\\s\\S]*?-----END CERTIFICATE-----").findAll(s).joinToString("") { it.value + "\n" }

    private fun unzipAsset(ctx: Context, asset: String, into: File) {
        val root = into.canonicalFile
        into.mkdirs()
        ctx.assets.open(asset).use { raw ->
            ZipInputStream(raw.buffered()).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val f = File(into, e.name).canonicalFile
                    if (!f.path.startsWith(root.path + File.separator)) continue // never outside the folder
                    if (e.isDirectory) f.mkdirs()
                    else { f.parentFile?.mkdirs(); f.outputStream().use { z.copyTo(it) } }
                }
            }
        }
    }

    internal fun bundledYtdlpVersion(versions: String): String =
        versions.lines().firstOrNull { it.startsWith("yt-dlp=") }?.substringAfter('=')?.trim().orEmpty()

    private fun versionOf(f: File) = f.takeIf { it.exists() }?.readText()?.trim().orEmpty()

    /** yt-dlp versions are dates like 2026.12.12, compared part by part. */
    internal fun newer(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    private fun env(ctx: Context, pb: ProcessBuilder) {
        val app = ctx.applicationContext
        val e = pb.environment()
        e["PYTHONHOME"] = File(home(app), "py").absolutePath
        e["PYTHONDONTWRITEBYTECODE"] = "1"
        e["PYTHONIOENCODING"] = "utf-8"
        e["PYTHONUTF8"] = "1"
        e["LANG"] = "C.UTF-8"
        e["HOME"] = home(app).absolutePath
        e["TMPDIR"] = app.cacheDir.absolutePath
        e["SSL_CERT_FILE"] = File(home(app), "cacert.pem").absolutePath
        e["LD_LIBRARY_PATH"] = app.applicationInfo.nativeLibraryDir
        e["PATH"] = bin(app).absolutePath + ":" + (e["PATH"] ?: "/system/bin")
    }

    /**
     * Runs yt-dlp with [args]. Each line it prints, on either stream, goes to [onLine] as it
     * comes. [proc] names the run so [cancel] can stop it; a cancelled run throws
     * [CancellationException]. Throws [RunException] on failure. If yt-dlp itself is broken
     * (it fails even --version), the copy from the APK goes back once and the run is retried.
     */
    fun ytdlp(ctx: Context, args: List<String>, proc: String? = null, onLine: ((String) -> Unit)? = null): Response {
        ensure(ctx)
        val app = ctx.applicationContext
        acquireLive(app)
        try {
            return try {
                runScript(app, ytdlpFile(app), args, proc, onLine)
            } catch (e: RunException) {
                if (!repairIfBroken(app)) throw e
                runScript(app, ytdlpFile(app), args, proc, onLine)
            }
        } finally {
            releaseLive(app)
        }
    }

    private fun runScript(app: Context, script: File, args: List<String>, proc: String?, onLine: ((String) -> Unit)?): Response {
        val cmd = listOf(lib(app, "libpylaunch.so").absolutePath, script.absolutePath,
            "--ignore-config", "--no-cache-dir",
            "--ffmpeg-location", bin(app).absolutePath,
            "--js-runtimes", "quickjs:" + File(bin(app), "qjs").absolutePath,
        ) + args
        return run(app, cmd, proc, onLine)
    }

    /**
     * After a failed run: if yt-dlp can't even say its version, its file is broken (a cut-off
     * update, a full disk), so the APK's copy replaces it. A network error, a 403 or a dead link
     * leaves --version working, so a newer yt-dlp is never swapped for the older bundled one.
     */
    private fun repairIfBroken(app: Context): Boolean {
        val ok = runCatching { runScript(app, ytdlpFile(app), listOf("--version"), null, null) }.isSuccess
        if (ok) return false
        Log.w(TAG, "yt-dlp won't start; restoring the copy from the APK")
        val tmp = File(home(app), "yt-dlp.repair.tmp")
        return runCatching {
            copyBundled(app, tmp)
            // The file is broken for every run, so it's swapped even while others use it.
            install(app, tmp, bundledYtdlpVersion(app.assets.open("ytrt/VERSIONS").bufferedReader().use { it.readText() }), now = true)
        }.onFailure { tmp.delete() }.isSuccess
    }

    /**
     * yt-dlp's own -U (it checks the release's SHA-256 sums), run on a copy so a cut-off
     * download or a Cancel never touches the live file. The copy must then start
     * (--version) before it's swapped in. One update at a time. Returns -U's output and the
     * version now in use (or about to be, once a running download ends).
     */
    fun updateYtdlp(ctx: Context, proc: String?): Pair<Response, String> {
        ensure(ctx)
        val app = ctx.applicationContext
        synchronized(updateLock) {
            val stage = File(home(app), "yt-dlp.staging")
            stage.delete()
            try {
                synchronized(liveLock) { ytdlpFile(app).copyTo(stage, overwrite = true) }
                val r = runScript(app, stage, listOf("-U"), proc, null)
                val v = runScript(app, stage, listOf("--version"), proc, null).out.lines()
                    .firstOrNull { it.isNotBlank() }?.trim() ?: throw RunException("The updated yt-dlp didn't start", 1)
                if ((r.out + r.err).contains("Updated yt-dlp", ignoreCase = true)) install(app, stage, v.substringAfter('@'))
                else stage.delete()
                return r to v
            } catch (t: Throwable) {
                stage.delete()
                throw t
            }
        }
    }

    /** Runs FFmpeg with [args] (after -hide_banner -nostdin -y). */
    fun ffmpeg(ctx: Context, args: List<String>, proc: String? = null): Response {
        val app = ctx.applicationContext
        return run(app, listOf(lib(app, "libffmpeg.so").absolutePath, "-hide_banner", "-nostdin", "-y") + args, proc, null)
    }

    private fun run(ctx: Context, cmd: List<String>, proc: String?, onLine: ((String) -> Unit)?): Response {
        val pb = ProcessBuilder(cmd).directory(ctx.cacheDir)
        env(ctx, pb)
        val p = pb.start()
        val me = ActiveRun(p)
        if (proc != null) running.put(proc, me)?.let { old -> old.cancelled = true; killTree(old.process) }
        // stdout and stderr are read on two threads; callers get one line at a time.
        val lineLock = Any()
        fun emit(l: String) { if (onLine != null) synchronized(lineLock) { onLine(l) } }
        try {
            p.outputStream.close()
            val err = StringBuilder()
            val errReader = Thread {
                // destroy() closes the streams, which wakes this read with an IOException on
                // Android 15+; neither that nor the callback may escape this thread (it would
                // take the whole app down).
                try {
                    p.errorStream.bufferedReader().forEachLine { l ->
                        if (YtRuntime.percent(l) == null) synchronized(err) { if (err.length < 64_000) err.append(l).append('\n') }
                        try { emit(l) } catch (t: Throwable) { Log.w(TAG, "line callback failed", t) }
                    }
                } catch (_: IOException) {
                } catch (t: Throwable) {
                    Log.w(TAG, "stderr reader stopped", t)
                }
            }.apply { isDaemon = true; start() }
            val out = StringBuilder()
            try {
                p.inputStream.bufferedReader().forEachLine { l ->
                    // Progress lines are passed on but not kept, so a long download can't push
                    // the final FILE= line out of the buffer.
                    if (percent(l) == null && out.length < 256_000) out.append(l).append('\n')
                    emit(l)
                }
            } catch (e: IOException) {
                if (!me.cancelled) throw e
            }
            val code = p.waitFor()
            errReader.join(2000)
            if (me.cancelled) throw CancellationException("Cancelled")
            val e = synchronized(err) { err.toString() }
            if (code != 0) throw RunException(e.ifBlank { out.takeLast(2000).toString() }.ifBlank { "exited with code $code" }, code)
            return Response(out.toString(), e, code)
        } finally {
            if (proc != null) running.remove(proc, me)
        }
    }

    /** Stops the run named [proc] and anything it started (FFmpeg while merging). */
    fun cancel(proc: String) { running.remove(proc)?.let { it.cancelled = true; killTree(it.process) } }

    private fun killTree(p: Process) {
        val pid = runCatching { pidOf(p) }.getOrNull()
        if (pid != null) childrenOf(pid).forEach { runCatching { android.os.Process.killProcess(it) } }
        p.destroy()
    }

    private fun pidOf(p: Process): Int =
        p.javaClass.getDeclaredField("pid").apply { isAccessible = true }.getInt(p)

    /** Every process under [pid], from /proc (deepest first). */
    private fun childrenOf(pid: Int): List<Int> {
        val parent = HashMap<Int, Int>()
        File("/proc").listFiles()?.forEach { d ->
            val n = d.name.toIntOrNull() ?: return@forEach
            val stat = runCatching { File(d, "stat").readText() }.getOrNull() ?: return@forEach
            parentFromStat(stat)?.let { parent[n] = it }
        }
        val out = mutableListOf<Int>()
        fun walk(p: Int) { parent.filter { it.value == p }.keys.forEach { c -> walk(c); out += c } }
        walk(pid)
        return out
    }

    /** /proc/N/stat: "N (name) S PPID ..."; the name may hold spaces and brackets. */
    internal fun parentFromStat(stat: String): Int? =
        stat.substringAfterLast(')').trim().split(' ').getOrNull(1)?.toIntOrNull()

    /** "[download]  42.3% of ..." -> 42.3, or null for any other line. */
    internal fun percent(line: String): Float? =
        Regex("""^\[download\]\s+(\d+(?:\.\d+)?)%""").find(line.trim())?.groupValues?.get(1)?.toFloatOrNull()
}
