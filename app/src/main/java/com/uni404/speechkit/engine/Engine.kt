package com.uni404.speechkit.engine

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.QnnConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import com.uni404.speechkit.data.Prefs
import java.io.File

private const val TAG = "SpeechKit"

/** Which chip Parakeet ended up on. */
enum class AsrBackend(val label: String) { CPU("CPU"), NPU("NPU (Hexagon)") }

/**
 * Owns the native sherpa-onnx objects. Kept alive for the whole app session
 * so models load once. All calls into one recognizer are serialized.
 */
class Engine(private val ctx: Context, private val prefs: Prefs) {

    // ---------------------------------------------------------------- TTS
    /** The Kokoro pack in use, per the quality setting and what's downloaded. */
    fun kokoroPack() = Models.kokoro(ctx, prefs.kokoroHq)
    val textPrep = TextPrep(ctx) { Models.dir(ctx, kokoroPack()) }
    private var tts: OfflineTts? = null
    private var ttsKey = ""
    /** Held for the whole of every generation, so a reset or voice switch can't free Kokoro mid-sentence. */
    private val ttsLock = Any()

    /**
     * Runs [block] with a ready Kokoro for [voice], holding the lock the whole
     * time. Settings changes wait until the current generation finishes.
     */
    fun <T> withTts(voice: Voice, block: (OfflineTts) -> T): T = synchronized(ttsLock) { block(ttsLocked(voice)) }

    private fun ttsLocked(voice: Voice): OfflineTts {
        val pack = kokoroPack()
        val files = buildList {
            add(textPrep.mainLexicon(voice.british))
            add(File(Models.dir(ctx, pack), "lexicon-zh.txt"))
            addAll(textPrep.extraLexicons(voice.british))
        }.filter { it.exists() }
        val lexicons = files.joinToString(",") { it.absolutePath }
        // file sizes in the key: new dictionary entries reload Kokoro once
        val key = files.joinToString("|") { "${it.name}:${it.length()}:${it.lastModified()}" } + "|${pack.id}|${prefs.threads}"
        tts?.let { if (key == ttsKey) return it }
        tts?.release()
        tts = null
        val dir = Models.dir(ctx, pack)
        val fsts = listOf("phone-zh.fst", "date-zh.fst", "number-zh.fst")
            .map { File(dir, it) }.filter { it.exists() }.joinToString(",") { it.absolutePath }
        val cfg = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                kokoro = OfflineTtsKokoroModelConfig(
                    model = Models.path(ctx, pack, Models.kokoroModelFile(pack)),
                    voices = Models.path(ctx, pack, "voices.bin"),
                    tokens = Models.path(ctx, pack, "tokens.txt"),
                    lexicon = lexicons,
                ),
                numThreads = prefs.threads,
                provider = "cpu",
            ),
            ruleFsts = fsts,
            maxNumSentences = 1,
        )
        return OfflineTts(config = cfg).also { tts = it; ttsKey = key }
    }

    // ---------------------------------------------------------------- ASR
    private var asr: OfflineRecognizer? = null
    var asrBackend: AsrBackend = AsrBackend.CPU
        private set
    private var asrKey = ""
    private val asrLock = Any()

    /** Parakeet is in memory. Read-only peek, never blocks (the voice keyboard uses it). */
    val asrLoaded: Boolean get() = asr != null
    /** When Parakeet last read audio (elapsedRealtime), so an idle unload never cuts in on use. */
    @Volatile var lastAsrUse = 0L
        private set

    /** Free Parakeet only (Kokoro stays). Waits for a running decode, so never on the main thread. */
    fun releaseAsr() {
        synchronized(asrLock) {
            asr?.release(); asr = null; asrKey = ""
            if (npuFirstDecodePending) { npuFirstDecodePending = false; prefs.npuStarting = false }
        }
    }

    /** The native build in this APK was compiled with Qualcomm QNN support. */
    fun apkHasQnn(): Boolean =
        File(ctx.applicationInfo.nativeLibraryDir, "libQnnHtp.so").exists()

    fun npuEligible(): Boolean =
        apkHasQnn() && Models.isSm8750() && Models.isInstalled(ctx, Models.PARAKEET_NPU_SM8750)

    /** Set when the NPU refused to start this session; we stay on CPU until restart. */
    @Volatile var npuError: String? = null
        private set
    @Volatile private var npuFirstDecodePending = false

    fun wantNpu(): Boolean = prefs.useNpu && !prefs.npuCrashed && npuError == null && npuEligible()

    /** Max seconds of speech per chunk fed to Parakeet. NPU models have a fixed window. */

    fun ensureAsr(): OfflineRecognizer = synchronized(asrLock) { ensureAsrLocked() }

    private fun ensureAsrLocked(): OfflineRecognizer {
        val npu = wantNpu()
        val key = "${if (npu) "npu" else "cpu"}|${prefs.threads}"
        asr?.let { if (key == asrKey) return it }
        asr?.release()
        asr = null

        if (npu) {
            try {
                prefs.npuStarting = true
                OfflineRecognizer.prependAdspLibraryPath(ctx.applicationInfo.nativeLibraryDir)
                val dir = Models.dir(ctx, Models.PARAKEET_NPU_SM8750).absolutePath
                val cfg = OfflineRecognizerConfig(
                    featConfig = FeatureConfig(sampleRate = 16000, featureDim = 128),
                    modelConfig = OfflineModelConfig(
                        transducer = OfflineTransducerModelConfig(
                            qnnConfig = QnnConfig(
                                backendLib = "libQnnHtp.so",
                                systemLib = "libQnnSystem.so",
                                contextBinary = "$dir/encoder.bin,$dir/decoder.bin,$dir/joiner.bin",
                                htpPerfMode = true,
                            ),
                        ),
                        tokens = "$dir/tokens.txt",
                        modelType = "nemo_transducer",
                        provider = "qnn",
                        numThreads = 2,
                    ),
                )
                val r = OfflineRecognizer(config = cfg)
                // npuStarting stays set until the first chunk decodes on the NPU (see recognize)
                npuFirstDecodePending = true
                asr = r
                asrBackend = AsrBackend.NPU
                asrKey = key
                Log.i(TAG, "Parakeet running on the NPU")
                return r
            } catch (t: Throwable) {
                prefs.npuStarting = false
                npuError = t.message ?: t.javaClass.simpleName
                Log.e(TAG, "NPU init failed, using CPU", t)
            }
        }

        val cfg = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = 16000, featureDim = 128),
            modelConfig = OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(
                    encoder = Models.path(ctx, Models.PARAKEET, "encoder.int8.onnx"),
                    decoder = Models.path(ctx, Models.PARAKEET, "decoder.int8.onnx"),
                    joiner = Models.path(ctx, Models.PARAKEET, "joiner.int8.onnx"),
                ),
                tokens = Models.path(ctx, Models.PARAKEET, "tokens.txt"),
                modelType = "nemo_transducer",
                numThreads = prefs.threads,
                provider = "cpu",
            ),
        )
        val r = OfflineRecognizer(config = cfg)
        asr = r
        asrBackend = AsrBackend.CPU
        asrKey = "cpu|${prefs.threads}"
        return r
    }

    /** Text plus Parakeet's tokens and their start times (seconds from the chunk's start). */
    class Recognized(val text: String, val tokens: Array<String>, val timestamps: FloatArray)

    /**
     * Longest single pass Parakeet gets. The NPU model takes a fixed window; on the CPU a
     * whole minute fits, so short videos aren't cut mid-sentence.
     */
    fun passSeconds(): Float = if (asrBackend == AsrBackend.NPU) Models.NPU_CHUNK_SECONDS - 0.2f else 60f

    /** The speech detector's longest part, leaving room for the edge padding. */
    fun vadMaxSeconds(): Float = passSeconds() - 1.2f

    /** Recognize one chunk of 16 kHz mono audio, keeping the token times. */
    fun recognizeTokens(samples: FloatArray): Recognized = synchronized(asrLock) {
        val r = ensureAsrLocked()
        val s = r.createStream()
        decoding = true
        try {
            s.acceptWaveform(samples, 16000)
            r.decode(s)
            if (npuFirstDecodePending) {
                npuFirstDecodePending = false
                prefs.npuStarting = false
            }
            val res = r.getResult(s)
            Recognized(res.text.trim(), res.tokens, res.timestamps)
        } finally {
            decoding = false
            lastAsrUse = android.os.SystemClock.elapsedRealtime()
            s.release()
        }
    }

    /** Recognize one chunk of 16 kHz mono audio. */
    fun recognize(samples: FloatArray): String = synchronized(asrLock) {
        val r = ensureAsrLocked()
        val s = r.createStream()
        decoding = true
        try {
            s.acceptWaveform(samples, 16000)
            r.decode(s)
            if (npuFirstDecodePending) {
                npuFirstDecodePending = false
                prefs.npuStarting = false
            }
            r.getResult(s).text.trim()
        } finally {
            decoding = false
            lastAsrUse = android.os.SystemClock.elapsedRealtime()
            s.release()
        }
    }

    /** True while Parakeet is decoding; live drafts skip a tick rather than wait. */
    @Volatile var decoding = false
        private set

    fun newVad(maxSpeechSeconds: Float, threshold: Float = VAD_THRESHOLD_NORMAL): Vad = Vad(
        config = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = Models.path(ctx, Models.VAD, "silero_vad.onnx"),
                threshold = threshold,
                minSilenceDuration = 0.35f,
                minSpeechDuration = 0.2f,
                windowSize = 512,
                maxSpeechDuration = maxSpeechSeconds,
            ),
            sampleRate = 16000,
            numThreads = 1,
        )
    )

    /**
     * Drop loaded models, e.g. after changing threads or NPU settings.
     * Blocks until running work finishes, so never call it on the main thread.
     */
    fun reset() {
        synchronized(asrLock) {
            asr?.release(); asr = null; asrKey = ""; npuError = null
            if (npuFirstDecodePending) { npuFirstDecodePending = false; prefs.npuStarting = false }
        }
        synchronized(ttsLock) { tts?.release(); tts = null; ttsKey = "" }
    }

    companion object {
        /** Silero thresholds for Settings → Mic noise filter. Normal is what the app always used. */
        const val VAD_THRESHOLD_QUIET = 0.35f
        const val VAD_THRESHOLD_NORMAL = 0.45f
        const val VAD_THRESHOLD_NOISY = 0.70f
        fun vadThreshold(level: Int): Float = when (level) {
            0 -> VAD_THRESHOLD_QUIET
            2 -> VAD_THRESHOLD_NOISY
            else -> VAD_THRESHOLD_NORMAL
        }
    }
}
