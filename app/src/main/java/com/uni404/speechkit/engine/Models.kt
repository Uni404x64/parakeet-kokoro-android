package com.uni404.speechkit.engine

import android.content.Context
import android.os.Build
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * One downloadable model pack. Everything lives in filesDir/models/<dir> and
 * is downloaded once, then the app runs fully offline.
 */
data class ModelPack(
    val id: String,
    val title: String,
    val url: String,
    val dir: String,
    /** Files (relative to [dir]) that must exist for the pack to count as installed. */
    val required: List<String>,
    /** Only extract tar entries whose name passes this filter (saves space). */
    val keep: (String) -> Boolean = { true },
    val approxMb: Int,
    /** Raw file download (not a tarball). */
    val rawFileName: String? = null,
    /**
     * SHA-256 of the file at [url], computed from the real upstream file by the Checksums
     * workflow (.github/workflows/hashes.yml). A download that doesn't match is thrown away.
     */
    val sha256: String,
)

object Models {
    private const val GH = "https://github.com/k2-fsa/sherpa-onnx/releases/download"

    /**
     * Standard voices: int8, small, the default. Runs on any phone, but the
     * int8 math adds some hiss above 9 kHz and thins the mids.
     */
    val KOKORO = ModelPack(
        id = "kokoro",
        title = "Kokoro voices, lighter",
        url = "$GH/tts-models/kokoro-int8-multi-lang-v1_0.tar.bz2",
        dir = "kokoro-int8-multi-lang-v1_0",
        required = listOf("model.int8.onnx", "voices.bin", "tokens.txt", "lexicon-us-en.txt"),
        // espeak-ng-data and dict are not used by sherpa-onnx 2.x Kokoro; skip ~40 MB
        keep = { !it.contains("/espeak-ng-data/") && !it.contains("/dict/") },
        approxMb = 130,
        sha256 = "72c347230107ef8a31098ec4d468a605244beef5f1ed00db97efa13518800653",
    )

    /**
     * High-quality voices: the full-precision model. Clean audio, and in CI
     * on ARM it ran faster than int8 at 4 threads, but it's a bigger download
     * and uses about 350 MB more memory. Optional, from Settings.
     * Compared by .github/workflows/tts-check.yml.
     */
    val KOKORO_HQ = ModelPack(
        id = "kokoro_hq",
        title = "Kokoro voices, high quality",
        url = "$GH/tts-models/kokoro-multi-lang-v1_0.tar.bz2",
        dir = "kokoro-multi-lang-v1_0",
        required = listOf("model.onnx", "voices.bin", "tokens.txt", "lexicon-us-en.txt"),
        keep = { !it.contains("/espeak-ng-data/") && !it.contains("/dict/") },
        approxMb = 350,
        sha256 = "60703707bc05ccd48d60e1eb723f38b07d6e474795a0b6a588d7220400e0f7a4",
    )

    /** The Kokoro pack to use: high quality when chosen and installed, otherwise whichever is there. */
    fun kokoro(ctx: Context, wantHq: Boolean): ModelPack = when {
        wantHq && isInstalled(ctx, KOKORO_HQ) -> KOKORO_HQ
        isInstalled(ctx, KOKORO) -> KOKORO
        isInstalled(ctx, KOKORO_HQ) -> KOKORO_HQ
        else -> KOKORO
    }

    fun kokoroModelFile(p: ModelPack) = p.required.first()

    val PARAKEET = ModelPack(
        id = "parakeet",
        title = "Parakeet (speech to text)",
        url = "$GH/asr-models/sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8.tar.bz2",
        dir = "sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8",
        required = listOf("encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt"),
        keep = { !it.contains("/test_wavs/") },
        approxMb = 460,
        sha256 = "6fc4426b54aa549a0019b8a75b8dea59164e71790a37ac56a045ad57f915f714",
    )

    val VAD = ModelPack(
        id = "vad",
        title = "Silero VAD (splits speech)",
        url = "$GH/asr-models/silero_vad.onnx",
        dir = "silero-vad",
        required = listOf("silero_vad.onnx"),
        approxMb = 2,
        sha256 = "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6",
        rawFileName = "silero_vad.onnx",
    )

    /** Snapdragon 8 Elite (SM8750, Galaxy S25 series) NPU build of Parakeet. 20 s max per chunk. */
    const val NPU_CHUNK_SECONDS = 20
    val PARAKEET_NPU_SM8750 = ModelPack(
        id = "parakeet_npu",
        title = "Parakeet NPU pack (Snapdragon 8 Elite)",
        url = "$GH/asr-models-qnn-binary-2/sherpa-onnx-qnn-SM8750-binary-parakeet-tdt-0.6b-v2-${NPU_CHUNK_SECONDS}s-transducer.tar.bz2",
        dir = "sherpa-onnx-qnn-SM8750-binary-parakeet-tdt-0.6b-v2-${NPU_CHUNK_SECONDS}s-transducer",
        required = listOf("encoder.bin", "decoder.bin", "joiner.bin", "tokens.txt"),
        keep = { !it.contains("/test_wavs/") },
        approxMb = 420,
        sha256 = "0e6e0f834bec0b86e6231937a714e5bc7f7d927b2ccd77f4270255714761782c",
    )

    val CORE = listOf(KOKORO, PARAKEET, VAD)

    fun root(ctx: Context) = File(ctx.filesDir, "models").apply { mkdirs() }
    fun dir(ctx: Context, p: ModelPack) = File(root(ctx), p.dir)
    fun path(ctx: Context, p: ModelPack, f: String) = File(dir(ctx, p), f).absolutePath

    fun isInstalled(ctx: Context, p: ModelPack) =
        p.required.all { File(dir(ctx, p), it).let { f -> f.exists() && f.length() > 0 } }

    val ALL = listOf(KOKORO, KOKORO_HQ, PARAKEET, VAD, PARAKEET_NPU_SM8750)

    /** Where a pack's download collects; the name carries the checksum, so a changed pack never resumes an old file. */
    fun partFile(ctx: Context, p: ModelPack) = File(ctx.cacheDir, partName(p))
    fun partName(p: ModelPack) = "${p.id}-${p.sha256.take(12)}.part"

    /**
     * Clears leftovers from an install that died halfway (app killed, phone rebooted):
     * unpack folders go, but a download that can still be resumed is kept.
     */
    fun cleanLeftovers(ctx: Context) {
        val resumable = ALL.filterNot { isInstalled(ctx, it) }.map { partName(it) }.toSet()
        Download.cleanLeftovers(root(ctx), ctx.cacheDir, resumable)
    }

    /** Core packs still to download. Either Kokoro pack counts as having voices. */
    fun missingCore(ctx: Context) = CORE.filterNot {
        isInstalled(ctx, it) || (it == KOKORO && isInstalled(ctx, KOKORO_HQ))
    }

    fun coreReady(ctx: Context) = missingCore(ctx).isEmpty()

    /** True on Snapdragon 8 Elite phones (S25 Ultra reports SM8750). */
    fun isSm8750(): Boolean {
        val soc = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL ?: "" else ""
        // "sun" is Qualcomm's board name for the 8 Elite
        return soc.contains("SM8750", true) || (Build.BOARD ?: "").equals("sun", true)
    }

    fun deviceSoc(): String =
        if (Build.VERSION.SDK_INT >= 31) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else Build.HARDWARE

    /**
     * Download + extract. [progress] gets the current stage and how far
     * through it we are (0..1, or -1 when the size is unknown).
     * Downloads to a .part file and unpacks into a temp folder, then swaps the
     * finished folder in, so a dropped connection or a crash never leaves a
     * half-installed model behind.
     */
    fun install(ctx: Context, p: ModelPack, progress: (InstallStage, Float) -> Unit) {
        val root = root(ctx)
        val tmp = partFile(ctx, p)
        val staging = File(root, ".staging-${p.id}")
        try {
            // Resumes a .part from an earlier try; throws ChecksumMismatch (and deletes it) if damaged.
            Download.fetch(p.url, tmp, p.sha256, Download.Opener { u, from -> openHttp(u, from) }) { done, total ->
                progress(InstallStage.DOWNLOADING, if (total > 0) done.toFloat() / total else -1f)
            }
            progress(InstallStage.UNPACKING, 0f)
            staging.deleteRecursively()
            staging.mkdirs()
            val stagedDir = File(staging, p.dir)
            if (p.rawFileName != null) {
                stagedDir.mkdirs()
                tmp.copyTo(File(stagedDir, p.rawFileName), overwrite = true)
            } else {
                extractTarBz2(tmp, staging, p.keep) { f -> progress(InstallStage.UNPACKING, f) }
            }
            progress(InstallStage.FINISHING, 1f)
            check(p.required.all { File(stagedDir, it).let { f -> f.exists() && f.length() > 0 } }) {
                "${p.title}: files missing after extract"
            }
            File(stagedDir, COMPLETE).writeText(p.url)
            val target = dir(ctx, p)
            target.deleteRecursively()
            check(stagedDir.renameTo(target)) { "${p.title}: couldn't move the model into place" }
            // Installed: the download isn't needed any more. On a failure it stays for the next try.
            tmp.delete()
        } finally {
            staging.deleteRecursively()
        }
    }

    private const val COMPLETE = ".complete"

    enum class InstallStage(val label: String) {
        DOWNLOADING("Downloading"), UNPACKING("Unpacking"), FINISHING("Finishing up")
    }

    fun remove(ctx: Context, p: ModelPack) {
        dir(ctx, p).deleteRecursively()
    }

    /** HTTP for [Download]: follows redirects by hand, sending the Range header on every hop. */
    private fun openHttp(url: String, from: Long): Download.Response {
        var u = URL(url)
        var redirects = 0
        while (true) {
            val conn = u.openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 20_000
            conn.readTimeout = 60_000
            if (from > 0) conn.setRequestProperty("Range", "bytes=$from-")
            val code = conn.responseCode
            if (code in 300..399 && redirects < 8) {
                u = URL(u, conn.getHeaderField("Location"))
                conn.disconnect()
                redirects++
                continue
            }
            val start = conn.getHeaderField("Content-Range")
                ?.let { Regex("""bytes (\d+)-""").find(it)?.groupValues?.get(1)?.toLongOrNull() }
            val body = if (code == 200 || code == 206) conn.inputStream else null
            return Download.Response(code, conn.contentLengthLong, body, start) { conn.disconnect() }
        }
    }

    /** Counts compressed bytes read, so unpacking can show real progress. */
    private class CountingStream(inner: java.io.InputStream, val onRead: (Long) -> Unit) : java.io.FilterInputStream(inner) {
        var count = 0L
        override fun read(): Int = super.read().also { if (it >= 0) { count++; onRead(count) } }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) { count += it; onRead(count) } }
    }

    private fun extractTarBz2(file: File, dest: File, keep: (String) -> Boolean, progress: (Float) -> Unit) {
        val canonicalDest = dest.canonicalPath + File.separator
        val total = file.length().coerceAtLeast(1)
        var last = 0L
        val counting = CountingStream(file.inputStream()) { n ->
            if (n - last > 1L shl 20) { last = n; progress(n.toFloat() / total) }
        }
        TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(counting, 1 shl 16))).use { tar ->
            while (true) {
                val e = tar.nextEntry ?: break
                if (!keep(e.name)) continue
                val out = File(dest, e.name)
                // never write outside the models folder
                if (!out.canonicalPath.startsWith(canonicalDest)) continue
                if (e.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    FileOutputStream(out).use { tar.copyTo(it, 1 shl 16) }
                }
            }
        }
    }
}
