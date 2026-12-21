package com.uni404.speechkit.engine

import android.content.Context
import java.io.File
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

    private val running = ConcurrentHashMap<String, Process>()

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
                app.assets.open("ytrt/yt-dlp").use { i -> ytdlpFile(app).outputStream().use { i.copyTo(it) } }
                File(home, "yt-dlp.version").writeText(ship)
            }
            marker.writeText(bundled)
            // youtubedl-android's unpacked runtime from older builds (a few hundred MB).
            File(app.noBackupFilesDir, "youtubedl-android").deleteRecursively()
        }
        ready = true
        linkPrograms(app)
        caBundle(app)
    }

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
        if (sb.isNotEmpty()) out.writeText(sb.toString())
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

    /** Records the version yt-dlp reports after a self-update, so an older bundled copy never replaces it. */
    fun noteYtdlpVersion(ctx: Context, v: String) {
        if (v.isNotBlank() && v != "?") File(home(ctx), "yt-dlp.version").writeText(v.substringAfter('@').trim())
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
     * comes. [proc] names the run so [cancel] can stop it. Throws [RunException] on failure.
     */
    fun ytdlp(ctx: Context, args: List<String>, proc: String? = null, onLine: ((String) -> Unit)? = null): Response {
        ensure(ctx)
        val app = ctx.applicationContext
        val cmd = listOf(lib(app, "libpylaunch.so").absolutePath, ytdlpFile(app).absolutePath,
            "--ignore-config", "--no-cache-dir",
            "--ffmpeg-location", bin(app).absolutePath,
            "--js-runtimes", "quickjs:" + File(bin(app), "qjs").absolutePath,
        ) + args
        return run(app, cmd, proc, onLine)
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
        if (proc != null) running.put(proc, p)?.let { old -> if (old !== p) killTree(old) }
        try {
            p.outputStream.close()
            val err = StringBuilder()
            val errReader = Thread {
                p.errorStream.bufferedReader().forEachLine { l ->
                    synchronized(err) { if (err.length < 64_000) err.append(l).append('\n') }
                    onLine?.invoke(l)
                }
            }.apply { isDaemon = true; start() }
            val out = StringBuilder()
            p.inputStream.bufferedReader().forEachLine { l ->
                if (out.length < 256_000) out.append(l).append('\n')
                onLine?.invoke(l)
            }
            val code = p.waitFor()
            errReader.join(2000)
            val e = synchronized(err) { err.toString() }
            if (code != 0) throw RunException(e.ifBlank { out.takeLast(2000).toString() }.ifBlank { "exited with code $code" }, code)
            return Response(out.toString(), e, code)
        } finally {
            if (proc != null) running.remove(proc, p)
        }
    }

    /** Stops the run named [proc] and anything it started (FFmpeg while merging). */
    fun cancel(proc: String) { running.remove(proc)?.let { killTree(it) } }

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
