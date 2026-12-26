package com.uni404.speechkit.engine

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.GenerationConfig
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
import com.uni404.speechkit.audio.Seams
import com.uni404.speechkit.audio.StudioPolish
import com.uni404.speechkit.data.Prefs
import com.uni404.speechkit.engine.g2p.G2pAssets
import com.uni404.speechkit.engine.g2p.MisakiG2P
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
    fun <T> withTts(voice: Voice, block: (OfflineTts) -> T): T =
        synchronized(ttsLock) { try { block(ttsLocked(voice)) } finally { lastTtsUse = System.currentTimeMillis() } }

    /** When Kokoro last made audio, for the system voice's idle unload. */
    @Volatile var lastTtsUse = 0L
        private set

    /** Kokoro's files are on the phone (the pack the quality setting picks). */
    fun ttsInstalled(): Boolean = Models.isInstalled(ctx, kokoroPack())

    /**
     * Frees Kokoro (either reader) if it hasn't spoken for [idleMs]; it loads again on the
     * next request. Waits for a generation in progress. Returns true if it freed anything.
     */
    fun releaseTtsIfIdle(idleMs: Long): Boolean = synchronized(ttsLock) {
        if (System.currentTimeMillis() - lastTtsUse < idleMs || (tts == null && ort == null)) return false
        tts?.release(); tts = null; ttsKey = ""
        ort?.close(); ort = null; ortKey = ""
        true
    }

    // ------------------------------------------------- natural reader (Misaki + direct ORT)
    /** Misaki's dictionaries and tagger, built into the APK by CI. */
    val g2pAssets = G2pAssets { name -> runCatching { ctx.assets.open("g2p/$name") }.getOrNull() }
    private val g2pPresent by lazy { g2pAssets.present() }
    private var ort: KokoroOrt? = null
    private var ortKey = ""

    /** Set when Kokoro's raw model wouldn't load on ONNX Runtime; the classic reader takes over until restart. */
    @Volatile var naturalError: String? = null
        private set

    /** English voices read with Misaki and Kokoro's raw model, unless Settings says classic. */
    fun natural(voice: Voice): Boolean = prefs.naturalReader && voice.english && g2pPresent && naturalError == null

    /** Misaki for [voice]'s accent (loads about a second the first time). */
    fun g2p(voice: Voice): MisakiG2P? = if (g2pPresent) g2pAssets.g2p(voice.british) else null

    /** Gets text ready for [voice]'s reader. */
    fun prepareText(text: String, voice: Voice): TextPrep.Prepared {
        val g = if (natural(voice)) g2p(voice) else null
        val quote = prefs.quoteVoice.takeIf { it >= 0 }?.let { Voices.byId(it) }
        return if (g != null) textPrep.prepareNatural(text, g, prefs.readVerbatim, quote) else textPrep.prepare(text, voice.british)
    }

    /**
     * The pieces Kokoro reads one at a time, each with the pause that follows it. The natural
     * reader packs sentences to 160-260 characters; the classic reader keeps its old 600.
     */
    fun pieces(prepared: TextPrep.Prepared, voice: Voice): List<TextPacker.Piece> =
        if (natural(voice)) TextPacker.pack(prepared.text, prepared.pauses, voices = prepared.voices)
        else classicChunks(prepared.text).map { TextPacker.Piece(it, 0) }

    /** Studio polish for one reading, or null when it's off. */
    fun newPolish(): StudioPolish? = if (prefs.studioPolish) StudioPolish(KokoroOrt.SAMPLE_RATE) else null

    private fun classicChunks(text: String, max: Int = 600): List<String> {
        val out = ArrayList<String>()
        for (para in text.split(Regex("\\n\\s*\\n+")).map { it.trim() }.filter { it.isNotEmpty() }) {
            if (para.length <= max) { out += para; continue }
            val sentences = para.split(Regex("(?<=[.!?;:])\\s+"))
            val sb = StringBuilder()
            fun flush() { if (sb.isNotBlank()) out += sb.toString().trim(); sb.clear() }
            for (s in sentences) {
                if (s.length > max) {
                    flush()
                    // very long sentence: break at commas, then hard at spaces
                    var rest = s
                    while (rest.length > max) {
                        val cut = rest.lastIndexOf(", ", max).takeIf { it > max / 3 }?.plus(1)
                            ?: rest.lastIndexOf(' ', max).takeIf { it > 0 } ?: max
                        out += rest.substring(0, cut).trim()
                        rest = rest.substring(cut).trim()
                    }
                    if (rest.isNotEmpty()) sb.append(rest).append(' ')
                } else {
                    if (sb.length + s.length > max) flush()
                    sb.append(s).append(' ')
                }
            }
            flush()
        }
        return out
    }

    fun ttsSampleRate(voice: Voice): Int =
        if (natural(voice)) KokoroOrt.SAMPLE_RATE else withTts(voice) { it.sampleRate() }

    private fun ortLocked(): KokoroOrt {
        val pack = kokoroPack()
        val key = "${pack.id}|${prefs.threads}"
        ort?.let { if (key == ortKey) return it }
        ort?.close(); ort = null
        // one Kokoro in memory at a time
        tts?.release(); tts = null; ttsKey = ""
        val k = KokoroOrt(
            File(Models.path(ctx, pack, Models.kokoroModelFile(pack))),
            File(Models.path(ctx, pack, "voices.bin")),
            File(Models.path(ctx, pack, "tokens.txt")),
            prefs.threads,
        )
        return k.also { ort = it; ortKey = key }
    }

    /**
     * Says one piece, handing audio to [onAudio] as it's ready; [onAudio] returns false to stop.
     * Natural reader: each Kokoro pass is cut to its speech, then the piece's pause follows
     * (faint room tone with Studio polish, silence without), and every word's time goes to
     * [timeline]. [polish] runs on both readers. A piece marked for another voice (dialogue)
     * is read in that voice.
     */
    fun speakPiece(
        voice: Voice, prepared: TextPrep.Prepared, piece: TextPacker.Piece, speed: Float,
        polish: StudioPolish?,
        timeline: SpeechTimeline? = null,
        onAudio: (FloatArray) -> Boolean,
    ) {
        val pv = piece.voiceId?.let { Voices.byId(it) } ?: voice
        fun emit(a: FloatArray): Boolean { timeline?.advance(a.size); return onAudio(a) }
        val g = if (natural(pv)) g2p(pv) else null
        if (g == null) {
            // inline marks back to their plain words for sherpa-onnx
            val plain = prepared.overrides.entries.fold(piece.text) { t, (k, v) -> if (InlineMarks.isPlaceholder(k)) t.replace(k, v.text) else t }
            withTts(pv) { tts ->
                // The return value repeats the whole chunk's audio; the callback already has it.
                tts.generateWithConfigAndCallback(plain, GenerationConfig(sid = pv.sid, speed = speed)) { samples ->
                    val a = samples.copyOf()
                    if (emit(polish?.process(a) ?: a)) 1 else 0
                }
            }
            if (piece.pauseMs > 0) emit(Seams.pause((piece.pauseMs / speed.coerceAtLeast(0.25f)).toInt(), KokoroOrt.SAMPLE_RATE, polish != null))
            return
        }
        val r = g.phonemize(piece.text, prepared.overrides)
        timeline?.breakSentence()
        val texts = r.words.map { it.text }
        val parts = KokoroPhonemes.ranges(r.phonemes)
        val rate = KokoroOrt.SAMPLE_RATE
        for ((i, range) in parts.withIndex()) {
            val ps = r.phonemes.substring(range)
            var src = IntArray(0)
            val out = synchronized(ttsLock) {
                val k = try { ortLocked() } catch (t: Throwable) {
                    // never leave the user with no voice: say this piece the classic way
                    Log.e(TAG, "Kokoro on ONNX Runtime failed to load, using sherpa-onnx", t)
                    naturalError = t.message ?: t.javaClass.simpleName
                    ort?.close(); ort = null; ortKey = ""
                    null
                } ?: return speakPiece(voice, prepared, piece, speed, polish, timeline, onAudio)
                val (ids, s) = k.idsWithSource(ps)
                src = s
                try {
                    if (ids.size <= 2) null else k.run(ids, k.styleFor(pv, ids.size - 2, if (prefs.steadyShortLines) MIN_ROW else 0), speed)
                } finally { lastTtsUse = System.currentTimeMillis() }
            } ?: continue
            val f = out.frames
            val cut = Seams.speech(
                out.audio, rate,
                padLead = (f.firstOrNull() ?: 0L).toInt() * KokoroOrt.FRAME,
                padTail = (f.lastOrNull() ?: 0L).toInt() * KokoroOrt.FRAME,
            )
            val speech = if (cut.first == 0 && cut.last == out.audio.size - 1) out.audio
            else out.audio.copyOfRange(cut.first, cut.last + 1).also { Seams.fade(it, rate) }
            timeline?.addPass(texts, r.owner, range.first, src, f, cut.first, timeline.samples)
            if (!emit(polish?.process(speech) ?: speech)) return
            val pauseMs = if (i < parts.lastIndex) TextPacker.PAUSE_CLAUSE else piece.pauseMs
            val gap = Seams.pause((pauseMs / speed.coerceAtLeast(0.25f)).toInt(), rate, roomTone = polish != null)
            if (gap.isNotEmpty() && !emit(gap)) return
        }
    }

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
        // one Kokoro in memory at a time
        ort?.close(); ort = null; ortKey = ""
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
        synchronized(ttsLock) { tts?.release(); tts = null; ttsKey = ""; ort?.close(); ort = null; ortKey = ""; naturalError = null }
    }

    companion object {
        /**
         * Short lines read with at least this style row. Kokoro's lowest rows come from very
         * short training lines and sound flat: "Okay, let's go" had 2.2 semitones of pitch
         * movement at its own row and 2.8 from row 20 up.
         */
        const val MIN_ROW = 32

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
