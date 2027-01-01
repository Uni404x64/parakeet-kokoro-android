package com.uni404.speechkit

import android.annotation.SuppressLint
import android.app.Application
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.uni404.speechkit.audio.AudioDecoder
import com.uni404.speechkit.audio.Exporter
import com.uni404.speechkit.audio.Player
import com.uni404.speechkit.audio.SaveFormat
import com.uni404.speechkit.audio.WavWriter
import com.uni404.speechkit.data.History
import com.uni404.speechkit.data.HistoryItem
import com.uni404.speechkit.data.Prefs
import com.uni404.speechkit.data.ThemeSpec
import com.uni404.speechkit.data.ThemeStore
import com.uni404.speechkit.engine.AsrBackend
import com.uni404.speechkit.engine.Engine
import com.uni404.speechkit.engine.ModelPack
import com.uni404.speechkit.engine.Models
import com.uni404.speechkit.engine.Segment
import com.uni404.speechkit.engine.TextFormat
import com.uni404.speechkit.clip.ClipOut
import com.uni404.speechkit.clip.ClipPart
import com.uni404.speechkit.clip.ClipTools
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import com.uni404.speechkit.engine.Transcriber
import com.uni404.speechkit.engine.Voice
import com.uni404.speechkit.engine.Voices
import com.uni404.speechkit.engine.YouTube
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The three workspaces on the bottom switcher. History and Settings are corner sheets. */
enum class Mode(val label: String) { SPEAK("Speak"), CLIP("Clip"), TEXT("Text") }

/** Where the text in the shared stage buffer came from, so new transcript parts land there. */
enum class TextSource { NONE, FILE, YOUTUBE, LIVE }

/** One transcription run (file or YouTube). Only written on the main thread. */
class TranscriptState {
    var running by mutableStateOf(false)
    var phase by mutableStateOf("")
    var progress by mutableStateOf(0f)
    var title by mutableStateOf("")
    val segments = mutableStateListOf<Segment>()
    var error by mutableStateOf<String?>(null)
    var backend by mutableStateOf<AsrBackend?>(null)
    var seconds by mutableStateOf(0f)
    var audioSeconds by mutableStateOf(0f)
    /** YouTube only: the audio track yt-dlp picked, for the diagnostic line. */
    var track: YouTube.Track? = null
    fun reset() {
        running = false; phase = ""; progress = 0f; title = ""; segments.clear(); error = null; backend = null
        seconds = 0f; audioSeconds = 0f; track = null
    }
}

/** GENERATING = making a file with no playback. */
enum class SpeakState { IDLE, LOADING, PLAYING, PAUSED, GENERATING }

/** Silence the speech detector waits for before it cuts a chunk (Engine.newVad uses 0.35 s). */
private const val VAD_MIN_SILENCE_MS = 350f
/** How often dictation decodes the words still being spoken, for the live draft. */
private const val DRAFT_EVERY_MS = 1300L
/** How often a running dictation is saved to History. */
private const val CHECKPOINT_MS = 45_000L
/**
 * Seconds of mic audio that may wait for Parakeet. Parakeet reads up to 15 s of speech in one
 * go, so a slow phone can briefly fall that far behind; 30 s is about 2 MB.
 */
private const val LIVE_QUEUE_SEC = 30

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    val prefs = Prefs(app)
    val history = SpeechKitApp.history(app)
    private val themeStore = ThemeStore(app)
    val engine = SpeechKitApp.engine(app)

    /**
     * Last line of defence for background work: anything a job didn't handle itself is logged
     * for diagnostics and shown as a short message instead of closing the app.
     */
    private val errors = kotlinx.coroutines.CoroutineExceptionHandler { _, e -> reportError("Background task", e) }
    /** viewModelScope plus [errors]; every job in this class starts here. */
    private val scope: kotlinx.coroutines.CoroutineScope get() = viewModelScope + errors

    /** Log a handled failure for Copy diagnostics and, unless [quiet], tell the user in one line. */
    fun reportError(where: String, e: Throwable, message: String? = null, quiet: Boolean = false) {
        if (e is CancellationException) return
        CrashLog.error(ctx, where, e)
        if (!quiet) ui { toast = message ?: "$where failed: ${e.message?.take(120) ?: e.javaClass.simpleName}" }
    }

    /** Run on the main thread (state writes from worker threads go through here). */
    private fun ui(block: () -> Unit) { scope.launch(Dispatchers.Main) { block() } }

    // ------------------------------------------------------------ general
    var mode by mutableStateOf(Mode.SPEAK)
    var showHistory by mutableStateOf(false)
    var showTelemetry by mutableStateOf(false)
    /** Live audio numbers for the HUD strip, popover and background. */
    val telemetry = com.uni404.speechkit.audio.Telemetry(viewModelScope)
    /** Which chip runs the current speech job, for the HUD badge, and whether it fell back from the NPU. */
    val backendBadge: Pair<String, Boolean>?
        get() = when {
            speakState != SpeakState.IDLE -> "CPU" to false // Kokoro has no NPU path
            (liveRunning && !liveStarting) || yt.running || files.running ->
                (if (engine.asrBackend == AsrBackend.NPU) "NPU" else "CPU") to (npuError != null || engine.npuError != null)
            else -> null
        }

    /** Plain-text diagnostics for bug reports (the popover's Copy button). */
    fun diagnostics(): String {
        val t = telemetry
        return buildString {
            appendLine("SpeechKit 404 · build ${BuildConfig.BUILD_NUMBER} · ${BuildConfig.GIT_SHA}")
            appendLine("Phone: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, Android ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT}), SoC ${if (android.os.Build.VERSION.SDK_INT >= 31) android.os.Build.SOC_MODEL else "?"}")
            lastCrash?.lineSequence()?.firstOrNull()?.let { appendLine("Last crash: $it (full trace in Settings)") }
            CrashLog.recentErrors(ctx).takeIf { it.isNotEmpty() }?.let { e -> appendLine("Recent handled errors:"); e.forEach { appendLine("  $it") } }
            appendLine(SpeechForegroundService.status())
            appendLine(com.uni404.speechkit.jobs.JobRunner.status())
            appendLine(com.uni404.speechkit.edge.SpeechKitEdgeService.status())
            appendLine("Clip cache: keep ${clipKeep.label}, cap %.1f GB, using %.0f MB".format(clipCacheGb, clipCacheUsed / 1e6))
            appendLine("Mode: ${mode.label}; source: ${t.source.value}")
            appendLine("Input: %.1f dBFS, pitch %s".format(t.db.floatValue, if (t.pitchHz.floatValue > 0f) "%.0f Hz".format(t.pitchHz.floatValue) else "none"))
            appendLine("Mic: ${t.micName ?: "not recording"}")
            if (liveDroppedSec > 0f) appendLine("Live audio dropped (phone fell behind): %.1f s".format(liveDroppedSec))
            appendLine("Mic noise filter: ${listOf("quiet room", "normal", "noisy room")[micNoise]} (speech threshold ${Engine.vadThreshold(micNoise)})")
            appendLine("Parakeet: ${engine.asrBackend.label}; NPU wanted ${prefs.useNpu}, eligible ${engine.npuEligible()}${(npuError ?: engine.npuError)?.let { "; NPU error: $it" } ?: ""}")
            appendLine("Kokoro: CPU, ${prefs.threads} threads; buffered %.1f s".format(t.buffered.floatValue))
            appendLine("Last speed: ${lastRtf ?: "none yet"}")
            append("Busy: ${pillText ?: "idle"}")
        }
    }

    /** The last job's speed, for the diagnostics popover. */
    var lastRtf by mutableStateOf<String?>(null)
    /** History's "Save new" switch. Off means nothing lands there by itself. */
    var saveHistoryOn by mutableStateOf(prefs.saveHistory)
        private set
    fun setSaveHistory(on: Boolean) { saveHistoryOn = on; prefs.saveHistory = on }
    var showSettings by mutableStateOf(false)
    var theme by mutableStateOf(themeStore.load())
        private set
    var savedThemes by mutableStateOf(themeStore.saved())
        private set
    var toast by mutableStateOf<String?>(null)
    /** Stack trace of the last crash, if the app crashed since it was last cleared. */
    var lastCrash by mutableStateOf(CrashLog.read(app))
        private set
    fun clearLastCrash() { CrashLog.clear(ctx); lastCrash = null }
    var transcriptView by mutableStateOf(0) // 0 plain, 1 paragraphs, 2 timestamps
        private set
    fun setView(i: Int) { transcriptView = i; syncStage() }

    // ------------------------------------------------------------ HUD
    /** Background canvas: 0 off, 1 neural net, 2 matrix rain. */
    var bgEffect by mutableStateOf(prefs.bgEffect)
        private set
    var bgIntensity by mutableStateOf(prefs.bgIntensity)
        private set
    fun setBackground(effect: Int) { bgEffect = effect; prefs.bgEffect = effect }
    fun setBackgroundIntensity(v: Float, commit: Boolean) { bgIntensity = v; if (commit) prefs.bgIntensity = v }
    var bgReactive by mutableStateOf(prefs.bgReactive)
        private set
    fun setBackgroundReactive(on: Boolean) { bgReactive = on; prefs.bgReactive = on }
    /** Panel opacity: how much the background shows through cards, bars and sheets. */
    var surfaceAlpha by mutableStateOf(com.uni404.speechkit.ui.SurfaceAlpha(prefs.alphaCards, prefs.alphaBars, prefs.alphaSheets))
        private set
    /** While a slider moves only the screen changes; [commit] saves it. */
    fun setSurfaceAlpha(a: com.uni404.speechkit.ui.SurfaceAlpha, commit: Boolean) {
        surfaceAlpha = a
        if (commit) { prefs.alphaCards = a.cards; prefs.alphaBars = a.bars; prefs.alphaSheets = a.sheets }
    }

    /**
     * Work that isn't real time (exports, downloads, file transcription, making a file): the
     * background holds still and dims so it never competes. Live mic and reading aloud aren't
     * heavy, so the background can move with them.
     */
    val heavyJob: Boolean
        get() = files.running || yt.running || clipBusy || downloading || saving || speakState == SpeakState.GENERATING

    /** A short "done" note shown in the status pill for a few seconds. */
    var pillFlash by mutableStateOf<String?>(null)
        private set
    private var flashJob: Job? = null
    fun flash(msg: String) {
        pillFlash = msg
        flashJob?.cancel()
        flashJob = scope.launch { kotlinx.coroutines.delay(5000); pillFlash = null }
    }

    /** Text for the top status pill while something runs, or null when idle. */
    val pillText: String?
        get() {
            fun job(st: TranscriptState): String {
                val pct = (st.progress * 100).toInt()
                return when (val b = st.backend) {
                    null -> if (st.progress > 0f) "Downloading $pct%" else "Fetching video"
                    else -> "${if (b == AsrBackend.NPU) "NPU" else "CPU"} · $pct%"
                }
            }
            return when {
                downloading -> "Downloading models"
                speakState == SpeakState.GENERATING -> "Making audio ${(speakProgress * 100).toInt()}%"
                speakState == SpeakState.LOADING -> "Warming up Kokoro"
                speakState == SpeakState.PLAYING -> "Speaking"
                speakState == SpeakState.PAUSED -> "Paused"
                yt.running -> job(yt)
                files.running -> job(files)
                clipLoading -> if (clipLoadProgress < 0f) "Fetching video" else "Downloading ${(clipLoadProgress * 100).toInt()}%"
                clipExportLabel != null -> "${clipExportLabel}… ${(clipExportProgress * 100).toInt()}%"
                liveRunning -> if (liveStarting) "Loading Parakeet" else if (liveSilenced) "Mic paused by a call or another app" else if (liveSpeech) "Hearing speech" else "Listening…"
                saving -> "Saving audio"
                else -> pillFlash
            }
        }

    // ------------------------------------------------------------ stage text
    /** What the Text view is showing, and where new transcript parts go. */
    var textSource by mutableStateOf(TextSource.NONE)
        private set

    fun activeSegments(): List<Segment> = when (textSource) {
        TextSource.FILE -> files.segments
        TextSource.YOUTUBE -> yt.segments
        TextSource.LIVE -> liveSegments
        TextSource.NONE -> emptyList()
    }

    /** Running transcription that feeds the stage text, if any. */
    val textJobRunning: Boolean
        get() = when (textSource) {
            TextSource.FILE -> files.running
            TextSource.YOUTUBE -> yt.running
            TextSource.LIVE -> liveRunning
            TextSource.NONE -> false
        }

    /** Rewrites the shared text from the transcript, in the chosen view. */
    fun syncStage() { if (textSource != TextSource.NONE) updateSpeakText(textOf(activeSegments())) }

    /** Typing in the text box: the text is the user's now, so transcripts stop rewriting it. */
    fun editStage(t: String) {
        if (!textJobRunning) textSource = TextSource.NONE
        updateSpeakText(t)
    }

    /** Text view's Clear. */
    fun clearStage() {
        if (textJobRunning) return
        if (textSource == TextSource.LIVE) liveSegments.clear()
        textSource = TextSource.NONE
        updateSpeakText("")
    }

    private fun startSource(src: TextSource) {
        textSource = src
        updateSpeakText("")
        mode = Mode.TEXT
    }

    fun saveStageToHistory() {
        if (speakText.isBlank()) return
        val title = when (textSource) {
            TextSource.FILE -> files.title.ifBlank { "File" }
            TextSource.YOUTUBE -> yt.title.ifBlank { "YouTube" }
            TextSource.LIVE -> "Dictation"
            TextSource.NONE -> "Text"
        }
        val kind = when (textSource) { TextSource.FILE -> "file"; TextSource.YOUTUBE -> "youtube"; TextSource.LIVE -> "live"; TextSource.NONE -> "speak" }
        addHistory(kind, title, speakText)
        toast = "Saved to History"
    }

    val busy: Boolean get() = speakState != SpeakState.IDLE || files.running || yt.running || liveRunning || clipBusy
    var settingsBusy by mutableStateOf(false)
        private set

    init {
        // The NPU crash guard: if the last NPU start never finished, the app died in it.
        if (prefs.npuStarting) {
            prefs.npuStarting = false
            prefs.npuCrashed = true
        }
        scope.launch(Dispatchers.IO) {
            runCatching { Models.cleanLeftovers(ctx) }.onFailure { reportError("Cleanup", it, quiet = true) }
            // A Clip download from a past run can't be reopened, so free the space.
            runCatching { ClipTools.cacheDir(ctx).deleteRecursively() }
            val items = history.all()
            withContext(Dispatchers.Main) { historyItems = items }
        }
    }

    private fun sessionWork(): SessionWork.Work {
        val playing = speakState == SpeakState.LOADING || speakState == SpeakState.PLAYING
        val pct = if (downloading && downloadProgress.isNotEmpty())
            (downloadProgress.sumOf { it.fraction.coerceIn(0f, 1f).toDouble() } / downloadProgress.size * 100).toInt()
        else -1
        return SessionWork.Work(
            // Clip's player has its own media notification (media/ClipMedia), so it isn't listed here.
            mic = liveRunning, play = playing || wavPlaying, download = downloading,
            micSilenced = liveSilenced, downloadPct = pct,
            media = null,
        )
    }

    /** The notification's Stop: end dictation and any reading aloud. Downloads keep going. */
    private fun stopEverythingAudible() {
        if (liveRunning) stopLive()
        if (speakState != SpeakState.IDLE && speakState != SpeakState.GENERATING) stopSpeak()
        pauseWav()
        clipPlayer?.pause()
    }

    /** Swiped out of Recents: save the dictation so far right now, then stop everything. */
    private fun onSwipedAway() {
        checkpointLive(blocking = true)
        stopEverythingAudible()
    }

    // ------------------------------------------------------------ models
    var modelsReady by mutableStateOf(Models.coreReady(app))
    /** One row per model: name, what it's doing right now, and how far (-1 = size unknown). */
    data class DownloadRow(val title: String, val stage: String, val fraction: Float)
    val downloadProgress = mutableStateListOf<DownloadRow>()
    var downloading by mutableStateOf(false)
    var downloadError by mutableStateOf<String?>(null)
    var npuPackInstalled by mutableStateOf(Models.isInstalled(app, Models.PARAKEET_NPU_SM8750))

    /** First-run download. [hq] picks the High quality voice model instead of Standard. */
    fun downloadCore(withNpu: Boolean = false, hq: Boolean = false) = downloadPacks(
        Models.missingCore(ctx).map { if (hq && it == Models.KOKORO) Models.KOKORO_HQ else it } +
            if (withNpu && npuOffered) listOf(Models.PARAKEET_NPU_SM8750) else emptyList()
    ) { ok ->
        if (ok && withNpu) { prefs.useNpu = true; useNpu = true }
        if (ok && hq) { prefs.kokoroHq = true; kokoroHq = true }
    }

    /** Phone memory in GB, used to suggest a voice model at setup. */
    val phoneRamGb: Float by lazy {
        val mi = android.app.ActivityManager.MemoryInfo()
        (getApplication<Application>().getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(mi)
        mi.totalMem / 1_073_741_824f
    }

    /** This phone and build can use the NPU pack and it isn't installed yet. */
    val npuOffered: Boolean
        get() = Models.isSm8750() && engine.apkHasQnn() && !Models.isInstalled(ctx, Models.PARAKEET_NPU_SM8750)

    // Kokoro quality: standard (int8) or high quality (full precision)
    var kokoroHq by mutableStateOf(prefs.kokoroHq)
        private set
    var kokoroStdInstalled by mutableStateOf(Models.isInstalled(app, Models.KOKORO))
        private set
    var kokoroHqInstalled by mutableStateOf(Models.isInstalled(app, Models.KOKORO_HQ))
        private set

    /** English voices use Misaki and Kokoro's raw model; off is the old sherpa-onnx reader. */
    var naturalReader by mutableStateOf(prefs.naturalReader)
        private set

    fun chooseNaturalReader(on: Boolean) {
        if (on == naturalReader) return
        naturalReader = on
        prefs.naturalReader = on
        engineChange {}
        scanWords(0)
    }

    // ---- word timings: the reader view, tap a word to jump, .srt subtitles
    /** Each word of the last reading and when it's said (natural reader only). */
    var timedWords by mutableStateOf<List<com.uni404.speechkit.engine.SpeechTimeline.TimedWord>>(emptyList())
        private set
    /** Which text/voice/speed [timedWords] belong to, once the reading finished. */
    private var timedKey: String? = null

    /** The words match the text box as it stands (or the reading is still going). */
    val wordsCurrent: Boolean get() = timedWords.isNotEmpty() &&
        (if (speakState != SpeakState.IDLE) timedKey == null else timedKey != null && timedKey == lastWavKey && audioIsCurrent)

    /** Where playback is now, live or in the finished audio, in ms. */
    fun readerPositionMs(): Int = player?.let { (it.playedSamples() * 1000 / com.uni404.speechkit.engine.KokoroOrt.SAMPLE_RATE).toInt() } ?: wavPosMs

    /** Tap a word: play the finished audio from there. While still reading, there's no file to jump in yet. */
    fun playFromWord(w: com.uni404.speechkit.engine.SpeechTimeline.TimedWord) {
        if (speakState != SpeakState.IDLE || lastWav == null) { toast = "You can jump to a word once the reading finishes"; return }
        seekWav(w.startMs)
        if (!wavPlaying) toggleWavPlay()
    }

    fun suggestedSrtName(): String = suggestedFileName().substringBeforeLast('.') + ".srt"

    /** Writes subtitles for the last reading, timed to its audio file. */
    fun saveSrt(dest: Uri) {
        val text = com.uni404.speechkit.engine.SpeechTimeline.srt(timedWords)
        scope.launch(Dispatchers.IO) {
            val msg = runCatching { ctx.contentResolver.openOutputStream(dest)!!.use { it.write(text.toByteArray()) }; "Saved subtitles" }
                .getOrElse { "Couldn't save subtitles: ${it.message?.take(200)}" }
            withContext(Dispatchers.Main) { toast = msg }
        }
    }

    /** The voice for "quoted speech", or -1 for the main voice. */
    var quoteVoice by mutableStateOf(prefs.quoteVoice)
        private set
    fun chooseQuoteVoice(id: Int) { quoteVoice = id; prefs.quoteVoice = id }

    // ---- Android's text-to-speech (tts.KokoroTtsService)
    /** The voice other apps get, or -1 for the app's own voice. */
    var systemVoice by mutableStateOf(prefs.systemVoice)
        private set
    fun chooseSystemVoice(id: Int) { systemVoice = id; prefs.systemVoice = id }
    /** Minutes Kokoro stays loaded after the system voice last spoke; 0 = always. */
    var ttsIdleMinutes by mutableStateOf(prefs.ttsIdleMinutes)
        private set
    fun chooseTtsIdleMinutes(m: Int) { ttsIdleMinutes = m; prefs.ttsIdleMinutes = m }
    /** A Settings page to open straight away (Android's TTS settings button), by SettingsGroup name. */
    var settingsStartGroup by mutableStateOf<String?>(null)

    /** Very short lines use a longer line's style row (livelier, less flat). */
    var steadyShortLines by mutableStateOf(prefs.steadyShortLines)
        private set
    fun chooseSteadyShortLines(on: Boolean) { steadyShortLines = on; prefs.steadyShortLines = on }

    // ---- Voice lab: your own voices
    private val customStore = com.uni404.speechkit.data.CustomVoices(app.filesDir)
    val customVoices = androidx.compose.runtime.mutableStateListOf<Voice>().apply {
        addAll(runCatching { customStore.load() }.getOrDefault(emptyList()).also { Voices.custom = it })
    }

    /** Saves [recipe] as a new voice, or over [replaceId], and picks it. */
    fun saveCustomVoice(recipe: com.uni404.speechkit.engine.VoiceRecipe, replaceId: Int? = null) {
        val id = replaceId ?: ((customVoices.maxOfOrNull { it.id } ?: (Voices.CUSTOM_BASE - 1)) + 1)
        val v = Voices.of(recipe, id)
        val i = customVoices.indexOfFirst { it.id == id }
        if (i >= 0) customVoices[i] = v else customVoices.add(v)
        Voices.custom = customVoices.toList()
        val snapshot = customVoices.toList()
        scope.launch(Dispatchers.IO) { runCatching { customStore.save(snapshot) } }
        setVoice(id)
    }

    fun deleteCustomVoice(id: Int) {
        val v = customVoices.firstOrNull { it.id == id } ?: return
        customVoices.remove(v)
        Voices.custom = customVoices.toList()
        val snapshot = customVoices.toList()
        scope.launch(Dispatchers.IO) { runCatching { customStore.save(snapshot) } }
        if (voiceId == id) setVoice(v.sid)
    }

    /** Hear a voice from the lab before saving it. */
    fun previewRecipe(recipe: com.uni404.speechkit.engine.VoiceRecipe) = sampleVoice(Voices.of(recipe, -1))

    /** EQ, leveling and a limiter on Kokoro's voice; takes effect on the next reading. */
    var studioPolish by mutableStateOf(prefs.studioPolish)
        private set
    fun chooseStudioPolish(on: Boolean) { studioPolish = on; prefs.studioPolish = on }

    /** Say code and link symbols out loud, keep Markdown as written (natural reader). */
    var readVerbatim by mutableStateOf(prefs.readVerbatim)
        private set
    fun chooseReadVerbatim(on: Boolean) { readVerbatim = on; prefs.readVerbatim = on; scanWords(0) }

    private fun refreshKokoro() {
        kokoroStdInstalled = Models.isInstalled(ctx, Models.KOKORO)
        kokoroHqInstalled = Models.isInstalled(ctx, Models.KOKORO_HQ)
        kokoroHq = prefs.kokoroHq
    }

    /** Switch voice quality. Downloads the high-quality model first if it isn't here yet. */
    fun chooseKokoroHq(on: Boolean) {
        val pack = if (on) Models.KOKORO_HQ else Models.KOKORO
        if (!Models.isInstalled(ctx, pack)) {
            downloadPacks(listOf(pack)) { ok -> if (ok) { prefs.kokoroHq = on; kokoroHq = on; engineChange {} } }
            return
        }
        prefs.kokoroHq = on
        kokoroHq = on
        engineChange {}
    }

    /** Deletes one Kokoro model to free space. The other one has to be there. */
    fun removeKokoro(hq: Boolean) {
        val pack = if (hq) Models.KOKORO_HQ else Models.KOKORO
        val other = if (hq) Models.KOKORO else Models.KOKORO_HQ
        if (!Models.isInstalled(ctx, other)) return
        prefs.kokoroHq = !hq
        engineChange {
            engine.reset()
            Models.remove(ctx, pack)
            ui { refreshKokoro() }
        }
    }

    fun downloadNpuPack() = downloadPacks(listOf(Models.PARAKEET_NPU_SM8750))

    fun removeNpuPack() = engineChange {
        Models.remove(ctx, Models.PARAKEET_NPU_SM8750)
        ui { npuPackInstalled = false }
    }

    private fun downloadPacks(packs: List<ModelPack>, after: ((Boolean) -> Unit)? = null) {
        if (downloading || packs.isEmpty()) return
        downloading = true
        downloadError = null
        downloadProgress.clear()
        packs.forEach { downloadProgress.add(DownloadRow(it.title, "Waiting", 0f)) }
        scope.launch(Dispatchers.IO) {
            var ok = false
            try {
                packs.forEachIndexed { i, p ->
                    var lastKey = ""
                    ui { downloadProgress[i] = DownloadRow(p.title, "Starting", -1f) }
                    Models.install(ctx, p) { stage, f ->
                        val key = "${stage.name}:${(f * 200).toInt()}"
                        if (key != lastKey) { lastKey = key; ui { downloadProgress[i] = DownloadRow(p.title, stage.label, f) } }
                    }
                    withContext(Dispatchers.Main) { downloadProgress[i] = DownloadRow(p.title, "Done", 1f) }
                }
                ok = true
            } catch (t: Throwable) {
                if (t !is CancellationException) CrashLog.error(ctx, "Model download", t)
                withContext(Dispatchers.Main) { downloadError = t.message ?: t.toString() }
            } finally {
                val installed = Models.isInstalled(ctx, Models.PARAKEET_NPU_SM8750)
                if (installed) engine.reset()
                withContext(Dispatchers.Main + NonCancellable) {
                    downloading = false
                    modelsReady = Models.coreReady(ctx)
                    npuPackInstalled = installed
                    refreshKokoro()
                    after?.invoke(ok)
                }
            }
        }
    }

    // ------------------------------------------------------------ speak
    var speakText by mutableStateOf(prefs.lastText)
    var voiceId by mutableStateOf(prefs.voiceId)
    var speed by mutableStateOf(prefs.speed)
    var speakState by mutableStateOf(SpeakState.IDLE)
    var speakStatus by mutableStateOf("")
    var speakProgress by mutableStateOf(0f)
    var lastWav by mutableStateOf<File?>(null)
    /** Words Kokoro has no pronunciation for, from the last run. */
    val unknownWords = mutableStateListOf<String>()
    /** Words read by splitting them into known pieces (e.g. "termux" as "ter mux"). */
    val guessedWords = mutableStateListOf<String>()
    var saveFormat by mutableStateOf(runCatching { SaveFormat.valueOf(prefs.saveFormat) }.getOrDefault(SaveFormat.MP3))
    var saving by mutableStateOf(false)
        private set
    private var player: Player? = null
    private var speakJob: Job? = null
    @Volatile private var stopSpeaking = false

    fun setVoice(id: Int) { val accentChanged = Voices.byId(id).british != Voices.byId(voiceId).british; voiceId = id; prefs.voiceId = id; if (accentChanged) scanWords(0) }
    fun setSpeedValue(v: Float) { speed = v }
    fun commitSpeed() { prefs.speed = speed }
    fun updateSpeakText(t: String) { speakText = t; prefs.lastText = t; scanWords() }

    // ---- words Kokoro doesn't know, found while typing (underlined in the text box)
    private var scanJob: Job? = null

    /** Looks for unknown words a moment after typing stops. */
    fun scanWords(delayMs: Long = 700) {
        scanJob?.cancel()
        val text = speakText
        scanJob = scope.launch(Dispatchers.Default) {
            kotlinx.coroutines.delay(delayMs)
            if (text.isBlank()) { ui { unknownWords.clear(); guessedWords.clear() }; return@launch }
            val r = runCatching { engine.prepareText(text, Voices.byId(voiceId)) }.getOrNull() ?: return@launch
            ui {
                if (speakText != text) return@ui
                unknownWords.clear(); unknownWords.addAll(r.unknown.distinctBy { it.lowercase() })
                guessedWords.clear(); guessedWords.addAll(r.guessed.distinctBy { it.lowercase() })
            }
        }
    }

    /** Says [soundsLike] in the current voice, so a fix can be heard before saving. */
    fun previewSaying(soundsLike: String) {
        if (soundsLike.isBlank()) return
        if (speakState != SpeakState.IDLE) stopSpeak()
        runSpeech(soundsLike, Voices.byId(voiceId), RunKind.SAMPLE)
    }

    // ---- one Save button: makes the file (without playing) if needed, then asks where
    private var lastWavKey: String? = null
    private var pendingSave = false
    /** Goes up by one each time the screen should open the "save as" picker. */
    var saveRequest by mutableStateOf(0)
        private set

    private fun audioKey(text: String, sid: Int, sp: Float) = "${text.trim().hashCode()}|${text.length}|$sid|$sp"

    /** True when the last audio matches the text, voice and speed on screen. */
    val audioIsCurrent: Boolean get() = lastWav?.exists() == true && lastWavKey == audioKey(speakText, voiceId, speed)

    fun saveAs(f: SaveFormat) {
        setSaveFormatValue(f)
        if (audioIsCurrent) { saveRequest++; return }
        val text = speakText.trim()
        if (text.isEmpty() || speakState != SpeakState.IDLE) return
        pendingSave = true
        runSpeech(text, Voices.byId(voiceId), RunKind.FILE)
    }

    // ---- playback of the finished audio with a seek bar
    private var wavPlayer: android.media.MediaPlayer? = null
    private var wavTick: Job? = null
    var wavPlaying by mutableStateOf(false)
        private set
    var wavPosMs by mutableStateOf(0)
        private set
    var wavDurMs by mutableStateOf(0)
        private set

    private fun ensureWavPlayer(): android.media.MediaPlayer? {
        wavPlayer?.let { return it }
        val f = lastWav ?: return null
        return runCatching {
            android.media.MediaPlayer().apply {
                setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build()
                )
                setDataSource(f.absolutePath)
                prepare()
                setOnCompletionListener { wavPlaying = false; wavPosMs = wavDurMs; wavTick?.cancel() }
            }
        }.getOrNull()?.also { wavPlayer = it; wavDurMs = it.duration }
    }

    /** Length of the last audio in ms, read without starting playback. */
    fun loadWavInfo() { if (lastWav != null && wavDurMs == 0) ensureWavPlayer() }

    fun toggleWavPlay() {
        if (speakState != SpeakState.IDLE) stopSpeak()
        val mp = ensureWavPlayer() ?: return
        if (mp.isPlaying) { mp.pause(); wavPlaying = false; wavTick?.cancel(); return }
        if (wavPosMs >= wavDurMs - 50) { mp.seekTo(0); wavPosMs = 0 }
        mp.start(); wavPlaying = true
        wavTick?.cancel()
        wavTick = scope.launch {
            while (true) { wavPlayer?.let { if (it.isPlaying) wavPosMs = it.currentPosition }; kotlinx.coroutines.delay(200) }
        }
    }

    fun pauseWav() { wavPlayer?.let { if (it.isPlaying) it.pause() }; wavPlaying = false; wavTick?.cancel() }

    /** Drag on the seek bar: move the position shown. */
    fun scrubWav(ms: Int) { wavPosMs = ms }
    /** Let go of the seek bar: jump there. */
    fun seekWav(ms: Int) { ensureWavPlayer()?.seekTo(ms); wavPosMs = ms }

    fun releaseWavPlayer() {
        wavTick?.cancel()
        wavPlayer?.runCatching { stop(); release() }
        wavPlayer = null
        wavPlaying = false; wavPosMs = 0; wavDurMs = 0
    }
    fun setSaveFormatValue(f: SaveFormat) { saveFormat = f; prefs.saveFormat = f.name }

    /** Read the text aloud (and keep a copy), or with [fileOnly] just make the audio file. */
    fun speak(fileOnly: Boolean = false) {
        val text = speakText.trim()
        if (text.isEmpty() || speakState != SpeakState.IDLE) return
        runSpeech(text, Voices.byId(voiceId), if (fileOnly) RunKind.FILE else RunKind.READ)
    }

    /** Plays a short line in [v]'s voice. Doesn't touch the text box or the saved audio. */
    fun sampleVoice(v: Voice) {
        if (speakState != SpeakState.IDLE) stopSpeak()
        pauseWav()
        val line = "Hi, I'm ${v.name}. This is how my voice sounds."
        runSpeech(line, v, RunKind.SAMPLE)
    }

    private enum class RunKind { READ, FILE, SAMPLE }

    @Volatile private var runId = 0

    private fun runSpeech(text: String, voice: Voice, kind: RunKind) {
        val myId = ++runId
        fun stopped() = stopSpeaking || myId != runId
        fun mine(block: () -> Unit) = ui { if (myId == runId) block() }
        stopSpeaking = false
        speakState = if (kind == RunKind.FILE) SpeakState.GENERATING else SpeakState.LOADING
        speakStatus = if (kind == RunKind.SAMPLE) "Playing a sample of ${voice.name}…" else "Warming up Kokoro…"
        speakProgress = 0f
        val speedNow = speed
        val wavKey = audioKey(text, voice.sid, speedNow)
        if (kind != RunKind.SAMPLE) releaseWavPlayer() else pauseWav()
        speakJob = scope.launch(Dispatchers.Default) {
            var wav: WavWriter? = null
            var p: Player? = null
            var generationDone = false
            try {
                val prepared = engine.prepareText(text, voice)
                if (kind != RunKind.SAMPLE) mine {
                    unknownWords.clear(); unknownWords.addAll(prepared.unknown)
                    guessedWords.clear(); guessedWords.addAll(prepared.guessed)
                }
                val chunks = engine.pieces(prepared, voice)
                val polish = engine.newPolish()
                val sampleRate = engine.ttsSampleRate(voice)
                if (kind != RunKind.FILE) {
                    p = Player(ctx, sampleRate, telemetry).also { pl ->
                        withContext(Dispatchers.Main) { if (myId == runId) player = pl }
                        pl.onFocusPause = { mine { if (player === pl) speakState = SpeakState.PAUSED } }
                        pl.onFinished = {
                            pl.failure?.let { reportError("Playback", it, "Playback stopped: the audio output failed. Tap Read it to try again.") }
                            mine {
                                if (player === pl) {
                                    player = null
                                    if (generationDone || stopSpeaking) speakState = SpeakState.IDLE
                                }
                            }
                        }
                        pl.start()
                    }
                }
                if (kind != RunKind.SAMPLE) {
                    val dir = File(ctx.cacheDir, "audio").apply { mkdirs() }
                    dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(4)?.forEach { it.delete() }
                    wav = WavWriter(File(dir, "speechkit-${stamp()}.wav"), sampleRate)
                }
                val t0 = SystemClock.elapsedRealtime()
                var lastUi = 0L
                var playing = false
                val timeline = if (kind != RunKind.SAMPLE) com.uni404.speechkit.engine.SpeechTimeline(sampleRate) else null
                if (timeline != null) mine { timedWords = emptyList(); timedKey = null }
                for ((i, chunk) in chunks.withIndex()) {
                    if (stopped()) break
                    engine.speakPiece(voice, prepared, chunk, speedNow, polish, timeline) { copy ->
                        wav?.write(copy)
                        p?.let { pl ->
                            pl.enqueue(copy)
                            if (!playing) { playing = true; mine { if (speakState == SpeakState.LOADING) speakState = SpeakState.PLAYING } }
                        }
                        !stopped()
                    }
                    val now = SystemClock.elapsedRealtime()
                    if (kind != RunKind.SAMPLE && (now - lastUi > 250 || i == chunks.lastIndex)) {
                        lastUi = now
                        val frac = (i + 1f) / chunks.size
                        val secs = wav?.seconds ?: 0f
                        val ws = timeline?.words()
                        mine {
                            if (ws != null) timedWords = ws
                            speakProgress = frac
                            if (!stopSpeaking) speakStatus = if (kind == RunKind.FILE) "Making the file… %.0f%% (%s so far)".format(frac * 100, TextFormat.clock(secs))
                            else "Speaking with ${voice.name}"
                        }
                    }
                }
                generationDone = true
                p?.finish()
                val w = wav
                wav = null
                w?.close()
                val genSec = (SystemClock.elapsedRealtime() - t0) / 1000f
                val keep = w != null && !stopped() && w.seconds > 0f
                if (w != null && !keep) w.file.delete()
                withContext(Dispatchers.Main) {
                    if (myId != runId) return@withContext
                    if (keep && w != null) {
                        lastWav = w.file
                        lastWavKey = wavKey
                        timeline?.let { timedWords = it.words(); timedKey = wavKey }
                        if (pendingSave && kind == RunKind.FILE) { pendingSave = false; saveRequest++ }
                        lastRtf = "Kokoro on CPU, %.1fx realtime".format(w.seconds / genSec.coerceAtLeast(0.01f))
                        speakStatus = "Made %s of audio in %.1fs (%.1fx realtime)".format(
                            TextFormat.clock(w.seconds), genSec, w.seconds / genSec.coerceAtLeast(0.01f)
                        )
                        flash("Made %s (%.1fx)".format(TextFormat.clock(w.seconds), w.seconds / genSec.coerceAtLeast(0.01f)))
                    }
                    if (player == null || kind == RunKind.FILE) speakState = SpeakState.IDLE
                    if (kind == RunKind.SAMPLE && !stopSpeaking) speakStatus = ""
                    if (!keep && kind == RunKind.FILE) pendingSave = false
                }
            } catch (t: Throwable) {
                if (t !is CancellationException) CrashLog.error(ctx, "Kokoro speech", t)
                runCatching { wav?.close() }
                wav?.file?.delete()
                p?.stop()
                withContext(Dispatchers.Main + NonCancellable) {
                    if (myId == runId) {
                        if (t !is CancellationException) speakStatus = "Kokoro error: ${t.message}"
                        speakState = SpeakState.IDLE
                        player = null
                    }
                }
            }
        }
    }

    /**
     * Cuts long text into pieces of about [max] characters at paragraph, then
     * sentence, then comma breaks, so each Kokoro call stays small.
     */
    private fun stamp() = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

    fun suggestedFileName(): String = "speechkit-${stamp()}.${saveFormat.ext}"

    fun pauseOrResume() {
        val p = player ?: return
        if (p.paused) { p.resume(); speakState = SpeakState.PLAYING } else { p.pause(); speakState = SpeakState.PAUSED }
    }

    fun stopSpeak() {
        stopSpeaking = true
        runId++
        player?.stop()
        player = null
        speakState = SpeakState.IDLE
        speakStatus = "Stopped"
    }

    fun shareWav(): Intent? {
        val f = lastWav ?: return null
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
        return Intent(Intent.ACTION_SEND).apply {
            type = "audio/wav"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** Writes the last audio to [dest] (picked by the user) in the chosen format. */
    fun saveAudio(dest: Uri) {
        val f = lastWav ?: return
        val fmt = saveFormat
        saving = true
        scope.launch(Dispatchers.IO) {
            val msg = runCatching { Exporter.export(ctx, f, fmt, dest); "Saved ${fmt.label}" }
                .getOrElse { "Couldn't save: ${it.message?.take(200)}" }
            withContext(Dispatchers.Main) { saving = false; toast = msg }
        }
    }

    // ------------------------------------------------------------ pronunciations
    var customLexicon by mutableStateOf("")
        private set

    fun loadCustomLexicon() {
        scope.launch(Dispatchers.IO) {
            val t = runCatching { engine.textPrep.customText() }
                .getOrElse { reportError("Loading pronunciations", it, "Couldn't read your pronunciations"); return@launch }
            withContext(Dispatchers.Main) { customLexicon = t }
        }
    }

    fun saveCustomLexicon(text: String) {
        customLexicon = text
        scope.launch(Dispatchers.IO) {
            runCatching { engine.textPrep.saveCustom(text) }
                .onFailure { reportError("Saving pronunciations", it, "Couldn't save pronunciations: ${it.message}"); return@launch }
            withContext(Dispatchers.Main) { toast = "Pronunciations saved"; scanWords(0) }
        }
    }

    fun addSoundsLike(word: String, soundsLike: String) {
        if (word.isBlank() || soundsLike.isBlank()) return
        unknownWords.removeAll { it.equals(word, true) }; guessedWords.removeAll { it.equals(word, true) }
        scope.launch(Dispatchers.IO) {
            val t = runCatching {
                engine.textPrep.addSoundsLike(word.trim(), soundsLike.trim())
                engine.textPrep.customText()
            }.getOrElse { reportError("Saving pronunciation", it, "Couldn't save that pronunciation: ${it.message}"); return@launch }
            withContext(Dispatchers.Main) { customLexicon = t; toast = "Kokoro will say \"$word\" like \"$soundsLike\"" }
        }
    }

    // ------------------------------------------------------------ files
    val files = TranscriptState()
    private var filesJob: Job? = null

    fun transcribeUri(uri: Uri, title: String? = null) {
        if (files.running) return
        files.reset()
        files.running = true
        files.title = title ?: displayName(uri)
        startSource(TextSource.FILE)
        files.phase = "Loading Parakeet…"
        filesJob = scope.launch(Dispatchers.Default) {
            runTranscription(files, "file") { tr, isCancelled, progress ->
                AudioDecoder.decode(
                    ctx, uri,
                    onInfo = { info -> if (info.durationUs > 0) ui { files.audioSeconds = info.durationUs / 1e6f } },
                    isCancelled = isCancelled,
                    onProgress = progress,
                ) { tr.accept(it) }
            }
        }
    }

    fun cancelFiles() { filesJob?.cancel() }

    // ------------------------------------------------------------ youtube
    val yt = TranscriptState()
    var ytUrl by mutableStateOf("")
    var ytVersion by mutableStateOf("")
    var ytUpdating by mutableStateOf(false)
    private var ytJob: Job? = null
    @Volatile private var ytCancelled = false

    fun transcribeYouTube() {
        val url = ytUrl.trim()
        if (url.isEmpty() || yt.running) return
        yt.reset()
        yt.running = true
        startSource(TextSource.YOUTUBE)
        yt.phase = if (YouTube.isReady) "Fetching video info…" else "Setting up the YouTube downloader…"
        ytCancelled = false
        ytJob = scope.launch(Dispatchers.Default) {
            var file: File? = null
            try {
                var lastPct = -2
                if (!YouTube.isReady) YouTube.init(ctx)
                ui { if (yt.running) yt.phase = "Checking yt-dlp is up to date…" }
                val checked = YouTube.updateIfStale(ctx)
                // A Cancel while the update check ran stops here, before any download starts.
                if (ytCancelled) throw CancellationException()
                currentCoroutineContext().ensureActive()
                if (checked) refreshYtVersion()
                ui { if (yt.running) yt.phase = "Fetching video info…" }
                val onProgress: (Float, String) -> Unit = { p, _ ->
                    val pct = if (p <= 0f) -1 else (p * 100).toInt()
                    if (pct != lastPct) {
                        lastPct = pct
                        ui {
                            if (yt.running) {
                                yt.phase = if (pct < 0) "Fetching video info…" else "Downloading audio $pct%"
                                yt.progress = (p * 0.25f).coerceAtLeast(0f)
                            }
                        }
                    }
                }
                val res = try {
                    YouTube.downloadAudio(ctx, url, onProgress)
                } catch (first: Throwable) {
                    // YouTube may have changed something since the last check: update yt-dlp
                    // once and try again before giving up.
                    if (ytCancelled || first is CancellationException || checked) throw first
                    ui { if (yt.running) yt.phase = "Download failed, updating yt-dlp and trying again…" }
                    YouTube.updateQuietly(ctx)
                    if (ytCancelled) throw CancellationException()
                    currentCoroutineContext().ensureActive()
                    refreshYtVersion()
                    YouTube.downloadAudio(ctx, url, onProgress)
                }
                file = res.file
                if (ytCancelled) throw CancellationException()
                withContext(Dispatchers.Main) { yt.title = res.title; yt.track = res.track }
                runTranscription(yt, "youtube", progressBase = 0.25f) { tr, isCancelled, progress ->
                    AudioDecoder.decodePath(
                        res.file.absolutePath,
                        onInfo = { info -> if (info.durationUs > 0) ui { yt.audioSeconds = info.durationUs / 1e6f } },
                        isCancelled = { isCancelled() || ytCancelled },
                        onProgress = progress,
                    ) { tr.accept(it) }
                }
            } catch (t: Throwable) {
                if (t !is CancellationException) CrashLog.error(ctx, "YouTube transcript", t)
                withContext(Dispatchers.Main + NonCancellable) {
                    yt.running = false
                    yt.error = if (ytCancelled || t is CancellationException) "Cancelled"
                    else "YouTube download failed: ${YouTube.explain(t)}"
                }
            } finally {
                file?.delete()
            }
        }
    }

    fun cancelYouTube() { ytCancelled = true; YouTube.cancel(); ytJob?.cancel() }

    fun clearYouTube() { if (!yt.running) { yt.reset(); ytUrl = "" } }

    fun refreshYtVersion() {
        scope.launch(Dispatchers.IO) {
            val v = runCatching { YouTube.version(ctx) }.getOrElse { reportError("Reading yt-dlp version", it, quiet = true); return@launch }
            withContext(Dispatchers.Main) { ytVersion = v }
        }
    }

    fun updateYtDlp() {
        if (ytUpdating) return
        ytUpdating = true
        scope.launch(Dispatchers.IO) {
            val msg = runCatching { YouTube.update(ctx, proc = null) }.getOrElse { CrashLog.error(ctx, "yt-dlp update", it); "Update failed: ${it.message}" }
            val v = runCatching { YouTube.version(ctx) }.getOrDefault(ytVersion)
            withContext(Dispatchers.Main) { toast = msg; ytVersion = v; ytUpdating = false }
        }
    }

    // ------------------------------------------------------------ shared transcription runner
    private suspend fun runTranscription(
        st: TranscriptState,
        kind: String,
        progressBase: Float = 0f,
        offsetSec: Float = 0f,
        feed: (Transcriber, () -> Boolean, (Float) -> Unit) -> Unit,
    ) {
        val t0 = SystemClock.elapsedRealtime()
        var tr: Transcriber? = null
        try {
            val job = currentCoroutineContext()[Job]
            withContext(Dispatchers.Main) { st.phase = "Loading Parakeet…" }
            tr = Transcriber(engine, offsetSec) { seg -> ui { st.segments.add(seg); if (st === sourceState()) syncStage() } }
            withContext(Dispatchers.Main) {
                st.backend = engine.asrBackend
                st.phase = "Transcribing on ${engine.asrBackend.label}…"
                npuError = engine.npuError
            }
            var lastStep = -1
            val progress: (Float) -> Unit = { f ->
                val step = (f * 200).toInt()
                if (step != lastStep) { lastStep = step; ui { if (st.running) st.progress = progressBase + f * (1f - progressBase) } }
            }
            feed(tr, { job?.isActive == false }, progress)
            if (job?.isActive == false) throw CancellationException()
            withContext(Dispatchers.Main) { st.phase = "Finishing…" }
            tr.finish()
            val track = withContext(Dispatchers.Main) { st.track }
            val stats = tr.summary() + (track?.let { ", track: ${it.describe()}" } ?: "") + ", build ${BuildConfig.BUILD_NUMBER}"
            val foreignTrack = track?.lang != null && !track.english
            val gotText = tr.textParts > 0
            val heardNothing = tr.peak < 0.001f
            tr = null
            val elapsed = (SystemClock.elapsedRealtime() - t0) / 1000f
            withContext(Dispatchers.Main) {
                st.seconds = elapsed
                st.progress = 1f
                st.running = false
                val speedup = if (st.audioSeconds > 0) " (%.1fx realtime)".format(st.audioSeconds / elapsed.coerceAtLeast(0.01f)) else ""
                st.phase = "Done in %.1fs on %s%s".format(elapsed, engine.asrBackend.label, speedup)
                if (st.audioSeconds > 0) lastRtf = "Parakeet on %s, %.1fx realtime".format(engine.asrBackend.label, st.audioSeconds / elapsed.coerceAtLeast(0.01f))
                flash(if (gotText) "Transcribed in %.1fs".format(elapsed) else "No speech found")
                // Segments are queued to the main thread in order, so they are all in by now.
                android.util.Log.i("SpeechKit", "$kind: engine $stats; box has ${st.segments.size} parts, ${TextFormat.plain(st.segments).length} chars")
                if (!gotText) st.error =
                    if (heardNothing) "Audio was silent."
                    else if (foreignTrack) "No English audio track (${track?.lang})."
                    else "No speech found."
            }
            if (saveHistoryOn) {
                val text = withContext(Dispatchers.Main) { TextFormat.paragraphs(st.segments.toList()) to st.title }
                addHistory(kind, text.second, text.first)
            }
        } catch (t: Throwable) {
            if (t !is CancellationException) CrashLog.error(ctx, "Transcription", t)
            tr?.cancel()
            withContext(Dispatchers.Main + NonCancellable) {
                st.running = false
                st.error = if (t is CancellationException) "Cancelled" else "Transcription failed: ${t.message}"
                if (t is CancellationException && st.segments.isNotEmpty()) st.phase = "Stopped early, kept what was done"
            }
        }
    }

    private fun sourceState(): TranscriptState? = when (textSource) {
        TextSource.FILE -> files; TextSource.YOUTUBE -> yt; else -> null
    }

    fun textOf(segments: List<Segment>): String = when (transcriptView) {
        1 -> TextFormat.paragraphs(segments)
        2 -> TextFormat.timestamped(segments)
        else -> TextFormat.plain(segments)
    }

    // ------------------------------------------------------------ live dictation
    var liveRunning by mutableStateOf(false)
    var liveSpeech by mutableStateOf(false)
    var liveLevel by mutableStateOf(0f)
    var liveStarting by mutableStateOf(false)
    val liveSegments = mutableStateListOf<Segment>()
    var liveError by mutableStateOf<String?>(null)
    private var liveRecJob: Job? = null
    private var micCallback: android.media.AudioManager.AudioRecordingCallback? = null
    /** Audio the live queue had to drop because Parakeet fell behind (see startLive). */
    private val liveDroppedSamples = java.util.concurrent.atomic.AtomicLong(0)
    var liveDroppedSec by mutableStateOf(0f)
        private set
    /** A phone call or another app has taken the mic; audio resumes when it's handed back. */
    var liveSilenced by mutableStateOf(false)
        private set
    // Checkpoints: the dictation so far is saved to one History entry, updated in place.
    private var liveFirstNew = 0
    @Volatile private var liveHistoryId: Long? = null
    private var liveSavedCount = 0

    /**
     * Save the running dictation to History (one entry per session, updated in place) so a
     * dead battery or a killed app never loses it. Main thread; [blocking] writes right away.
     */
    private fun checkpointLive(blocking: Boolean = false) {
        if (!saveHistoryOn) return
        val said = liveSegments.drop(liveFirstNew)
        if (said.isEmpty() || said.size == liveSavedCount) return
        liveSavedCount = said.size
        val text = TextFormat.paragraphs(said)
        val write = {
            val item = history.put(liveHistoryId, "live", "Dictation", text)
            if (item != null) liveHistoryId = item.id
            val items = history.all()
            ui { historyItems = items }
        }
        if (blocking) runCatching { write() } else scope.launch(Dispatchers.IO) { runCatching { write() } }
    }

    /** Words of the speech part still being spoken, decoded early; replaced when it's committed. */
    var liveDraftText by mutableStateOf("")
        private set
    /** Settings → Engine → Mic noise filter: 0 quiet room, 1 normal, 2 noisy room. Used from the next Start talking. */
    var micNoise by mutableStateOf(prefs.micNoise)
        private set
    fun chooseMicNoise(level: Int) { micNoise = level.coerceIn(0, 2); prefs.micNoise = micNoise }
    /** Single flight: a draft decode never stacks on another one. */
    private val draftRunning = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * The mic and Parakeet run separately: the mic never waits on the
     * model, so nothing is dropped while a long chunk is decoding.
     */
    @SuppressLint("MissingPermission")
    fun startLive() {
        if (liveRunning) return
        if (com.uni404.speechkit.edge.SpeechKitEdgeService.listening) {
            liveError = "The Edge Drawer is listening. Stop it first (tap the edge tab), then Start talking."
            return
        }
        if (textSource != TextSource.LIVE) { liveSegments.clear(); startSource(TextSource.LIVE) }
        liveError = null
        liveRunning = true
        liveStarting = true
        val offset = liveSegments.lastOrNull()?.endSec?.plus(1f) ?: 0f
        val firstNew = liveSegments.size
        liveFirstNew = firstNew
        liveHistoryId = null
        liveSavedCount = 0
        liveSilenced = false
        // Bounded: if Parakeet ever falls far behind (a slow phone, hours in), the oldest
        // audio goes instead of memory growing until the app dies. Dropped audio is counted
        // and shown, never lost silently. 32 ms per chunk, so this holds LIVE_QUEUE_SEC.
        liveDroppedSamples.set(0)
        liveDroppedSec = 0f
        val audio = Channel<FloatArray>(
            capacity = (LIVE_QUEUE_SEC * 16000 / 512),
            onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST,
            onUndeliveredElement = { chunk -> if (liveRunning) liveDroppedSamples.addAndGet(chunk.size.toLong()) },
        )
        // Checkpoint every 45 s while dictating, only when something new was committed.
        val checkpoints = scope.launch {
            while (true) { kotlinx.coroutines.delay(CHECKPOINT_MS); checkpointLive() }
        }

        // Parakeet side
        scope.launch(Dispatchers.Default) {
            var tr: Transcriber? = null
            try {
                tr = Transcriber(engine, offset, live = true, vadThreshold = Engine.vadThreshold(micNoise)) { seg ->
                    ui { liveDraftText = ""; liveSegments.add(seg); if (textSource == TextSource.LIVE) syncStage() }
                }
                val trLive: Transcriber = tr
                ui { liveStarting = false; npuError = engine.npuError }
                var lastSpeech = false
                var cuts = 0
                var lastDraft = 0L
                for (chunk in audio) {
                    tr.accept(chunk)
                    val s = tr.speechNow
                    telemetry.vadSpeech = s
                    if (s != lastSpeech) { lastSpeech = s; ui { liveSpeech = s; if (!s) liveDraftText = "" } }
                    // a cut at a quiet spot inside long speech: flash the meter like a normal commit
                    if (tr.forcedCuts != cuts) { cuts = tr.forcedCuts; telemetry.rawCommitAt = SystemClock.elapsedRealtime() }
                    // live draft: every ~1.3 s while speech is open, never stacked, skipped while Parakeet is busy
                    val now = SystemClock.elapsedRealtime()
                    if (s && now - lastDraft >= DRAFT_EVERY_MS && !engine.decoding && draftRunning.compareAndSet(false, true)) {
                        val pcm = tr.draftAudio()
                        if (pcm == null) draftRunning.set(false)
                        else {
                            lastDraft = now
                            val gen = tr.commits
                            scope.launch(Dispatchers.Default) {
                                try {
                                    val t = runCatching { engine.recognize(pcm) }.getOrNull()?.trim().orEmpty()
                                    // drop it if text was committed meanwhile: the final words are already in
                                    if (t.isNotEmpty() && gen == trLive.commits) ui { if (liveRunning) liveDraftText = t }
                                } finally { draftRunning.set(false) }
                            }
                        }
                    }
                }
                tr.finish()
                tr = null
            } catch (t: Throwable) {
                tr?.cancel()
                audio.cancel()
                liveRecJob?.cancel()
                if (t !is CancellationException) { CrashLog.error(ctx, "Live transcription", t); ui { liveError = "Transcription error: ${t.message}" } }
            } finally {
                withContext(Dispatchers.Main + NonCancellable) {
                    liveRunning = false; liveStarting = false; liveSpeech = false; liveLevel = 0f; liveDraftText = ""
                    liveSilenced = false
                    checkpoints.cancel()
                    // Each talking session lands in History on its own, like a finished file:
                    // the final save updates the entry the checkpoints made.
                    checkpointLive()
                }
            }
        }

        // mic side
        liveRecJob = scope.launch(Dispatchers.IO) {
            var rec: AudioRecord? = null
            var mic: com.uni404.speechkit.audio.MicSetup.Mic? = null
            try {
                // Settings → Engine: which mic, and what music and videos do meanwhile.
                val opened = com.uni404.speechkit.audio.MicSetup.open(ctx)
                mic = opened
                opened.note?.let { n -> ui { toast = n } }
                if (opened.connecting) ui { toast = "Connecting the Bluetooth mic…" }
                val firstRec = opened.record
                rec = firstRec
                firstRec.startRecording()
                check(firstRec.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "the mic didn't start. Another app may be using it." }
                // A phone call or another app taking the mic silences us (Android 10+): show it,
                // keep the session open, and carry on when the mic comes back.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val r = firstRec
                    val cb = object : android.media.AudioManager.AudioRecordingCallback() {
                        override fun onRecordingConfigChanged(configs: MutableList<android.media.AudioRecordingConfiguration>) {
                            val mine = configs.firstOrNull { it.clientAudioSessionId == r.audioSessionId } ?: return
                            val silenced = mine.isClientSilenced
                            ui { if (liveRunning) liveSilenced = silenced }
                        }
                    }
                    r.registerAudioRecordingCallback(ContextCompat.getMainExecutor(ctx), cb)
                    micCallback = cb
                }
                telemetry.micName = runCatching {
                    firstRec.routedDevice?.let { d -> "${d.productName}".ifBlank { "Mic" } + micKind(d.type) }
                }.getOrNull()
                val tel = telemetry
                val meter = com.uni404.speechkit.audio.LevelMeter(16000)
                val buf = FloatArray(512) // 32 ms: the meter updates about 30 times a second
                var lastUi = 0L
                var quietMs = 0
                var floor = -60f
                var wasSpeech = false
                var wasConnecting = opened.connecting
                // Zeros wait a moment (a call keeps the session open); an error reopens the mic once.
                val reads = com.uni404.speechkit.audio.MicReads {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) micCallback?.let { cb -> runCatching { rec?.unregisterAudioRecordingCallback(cb) } }
                    micCallback = null
                    mic?.close()
                    rec = null
                    val m = com.uni404.speechkit.audio.MicSetup.open(ctx)
                    mic = m
                    val r = m.record
                    rec = r
                    r.startRecording()
                    if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) return@MicReads false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val cb = object : android.media.AudioManager.AudioRecordingCallback() {
                            override fun onRecordingConfigChanged(configs: MutableList<android.media.AudioRecordingConfiguration>) {
                                val mine = configs.firstOrNull { it.clientAudioSessionId == r.audioSessionId } ?: return
                                val silenced = mine.isClientSilenced
                                ui { if (liveRunning) liveSilenced = silenced }
                            }
                        }
                        r.registerAudioRecordingCallback(ContextCompat.getMainExecutor(ctx), cb)
                        micCallback = cb
                    }
                    true
                }
                while (isActive) {
                    val live = rec ?: break
                    val n = reads.read { live.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING) }
                    if (n <= 0) continue
                    val m = mic ?: break
                    // Bluetooth settled (connected, or moved to the phone mic): say so, and name the mic again.
                    m.takeChange()?.let { n2 -> ui { toast = n2 } }
                    if (wasConnecting && !m.connecting) {
                        wasConnecting = false
                        telemetry.micName = runCatching {
                            live.routedDevice?.let { d -> "${d.productName}".ifBlank { "Mic" } + micKind(d.type) }
                        }.getOrNull() ?: m.route
                    }
                    val chunk = buf.copyOf(n)
                    if (audio.trySend(chunk).isFailure) break
                    // HUD meter: level, clipping, pitch, and the speech detector's countdown
                    meter.process(buf, 0, n)
                    val now = SystemClock.elapsedRealtime()
                    tel.rawLevel = meter.level
                    tel.rawDb = meter.db
                    tel.rawPitchHz = meter.pitchHz
                    if (meter.peak >= 0.98f) tel.rawClipAt = now
                    floor = if (meter.db < floor) meter.db else floor + 0.05f
                    val quiet = meter.db < maxOf(floor + 8f, -55f)
                    val speech = tel.vadSpeech
                    if (speech) {
                        quietMs = if (quiet) quietMs + n * 1000 / 16000 else 0
                        tel.rawGate = (1f - quietMs / (VAD_MIN_SILENCE_MS)).coerceIn(0f, 1f)
                    } else {
                        if (wasSpeech) tel.rawCommitAt = now
                        quietMs = 0
                        tel.rawGate = -1f
                    }
                    wasSpeech = speech
                    tel.poke(com.uni404.speechkit.audio.Telemetry.Source.MIC)
                    if (now - lastUi > 80) {
                        lastUi = now
                        val peak = meter.peak
                        val dropped = liveDroppedSamples.get() / 16000f
                        ui { liveLevel = peak; if (dropped != liveDroppedSec) liveDroppedSec = dropped }
                    }
                }
            } catch (t: com.uni404.speechkit.audio.MicStoppedException) {
                CrashLog.error(ctx, "Mic", t)
                ui { liveError = com.uni404.speechkit.audio.MicReads.STOPPED }
            } catch (t: Throwable) {
                if (t !is CancellationException) { CrashLog.error(ctx, "Mic", t); ui { liveError = "Mic error: ${t.message}" } }
            } finally {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    micCallback?.let { cb -> runCatching { rec?.unregisterAudioRecordingCallback(cb) } }
                }
                micCallback = null
                val m = mic
                if (m != null) m.close() else { runCatching { rec?.stop() }; rec?.release() }
                telemetry.vadSpeech = false
                telemetry.end(com.uni404.speechkit.audio.Telemetry.Source.MIC)
                audio.close() // Parakeet finishes what's queued, then stops
            }
        }
    }

    fun stopLive() { liveRecJob?.cancel() }

    private fun micKind(type: Int): String = when (type) {
        android.media.AudioDeviceInfo.TYPE_BUILTIN_MIC -> " (built-in)"
        android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO, android.media.AudioDeviceInfo.TYPE_BLE_HEADSET -> " (Bluetooth)"
        android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET, android.media.AudioDeviceInfo.TYPE_USB_HEADSET,
        android.media.AudioDeviceInfo.TYPE_USB_DEVICE -> " (wired/USB)"
        else -> ""
    }

    fun clearLive() { if (!liveRunning) liveSegments.clear() }


    // ------------------------------------------------------------ history
    var historyItems by mutableStateOf<List<HistoryItem>>(emptyList())
        private set

    private fun addHistory(kind: String, title: String, text: String) {
        scope.launch(Dispatchers.IO) {
            runCatching { history.add(kind, title, text) }.onFailure { e -> ui { toast = "Couldn't save to History: ${e.message}" } }
            val items = history.all()
            withContext(Dispatchers.Main) { historyItems = items }
        }
    }

    private fun historyOp(op: () -> Unit) {
        scope.launch(Dispatchers.IO) {
            runCatching { op() }.onFailure { e -> ui { toast = "Couldn't update History: ${e.message}" } }
            val items = history.all()
            withContext(Dispatchers.Main) { historyItems = items }
        }
    }

    /** Re-read History (share actions add to it while the app is closed). */
    fun refreshHistory() {
        scope.launch(Dispatchers.IO) {
            val items = runCatching { history.all() }.getOrNull() ?: return@launch
            withContext(Dispatchers.Main) { historyItems = items }
        }
    }

    /** A History entry to hand to Android's share sheet (from a notification's Share button). */
    var shareRequest by mutableStateOf<String?>(null)

    fun deleteHistory(item: HistoryItem) = historyOp { history.delete(item.id) }
    fun clearHistory() = historyOp { history.clear() }

    fun speakFromHistory(item: HistoryItem) = speakFromHistoryText(item.text)

    fun speakFromHistoryText(text: String) {
        if (textJobRunning) { toast = "Wait for the running transcript to finish"; return }
        textSource = TextSource.NONE
        updateSpeakText(text)
        mode = Mode.SPEAK
        showHistory = false
    }

    /** History entry into the shared text, shown in the Text view. */
    fun loadHistoryText(text: String) {
        if (textJobRunning) { toast = "Wait for the running transcript to finish"; return }
        textSource = TextSource.NONE
        updateSpeakText(text)
        mode = Mode.TEXT
        showHistory = false
    }

    // ------------------------------------------------------------ theme
    /** Shows a change right away without writing it to storage (for sliders and drags). */
    fun previewTheme(t: ThemeSpec) { theme = t }
    /** Saves whatever is on screen now. */
    fun commitTheme() { themeStore.save(theme) }
    fun applyTheme(t: ThemeSpec) { theme = t; themeStore.save(t) }
    fun saveThemeAs(name: String) {
        val t = theme.copy(name = name.ifBlank { "My theme" })
        applyTheme(t)
        themeStore.saveAs(t)
        savedThemes = themeStore.saved()
        toast = "Saved \"${t.name}\""
    }
    fun deleteSavedTheme(name: String) { themeStore.deleteSaved(name); savedThemes = themeStore.saved() }

    // ------------------------------------------------------------ engine settings
    var threads by mutableStateOf(prefs.threads)
    var useNpu by mutableStateOf(prefs.useNpu)
    var npuCrashed by mutableStateOf(prefs.npuCrashed)
    var npuError by mutableStateOf<String?>(null)
        private set

    /** Engine changes wait for running work, so they run off the main thread. */
    private fun engineChange(block: () -> Unit) {
        if (settingsBusy) return
        settingsBusy = true
        scope.launch(Dispatchers.IO) {
            try { block(); engine.reset() } finally {
                withContext(Dispatchers.Main + NonCancellable) { settingsBusy = false; npuError = engine.npuError }
            }
        }
    }

    fun setThreadCount(n: Int) { if (n == prefs.threads) return; threads = n; prefs.threads = n; engineChange {} }
    fun setNpu(on: Boolean) {
        useNpu = on; prefs.useNpu = on
        if (on) { prefs.npuCrashed = false; npuCrashed = false }
        engineChange {}
    }

    // ------------------------------------------------------------ incoming shares
    fun handleIntent(intent: Intent?) {
        intent ?: return
        // The settings button in Android's text-to-speech settings (the TtsSettings alias).
        if (intent.component?.className?.endsWith(".TtsSettings") == true) {
            showSettings = true
            settingsStartGroup = "VOICES"
            return
        }
        when (intent.action) {
            SpeechForegroundService.ACTION_OPEN -> {
                // From the running-session notification: show the mode that's running, touch nothing else.
                intent.getStringExtra(SpeechForegroundService.EXTRA_MODE)
                    ?.let { m -> Mode.entries.firstOrNull { it.name == m } }?.let { mode = it }
            }
            com.uni404.speechkit.jobs.JobRunner.ACTION_OPEN_HISTORY, com.uni404.speechkit.jobs.JobRunner.ACTION_SHARE_HISTORY -> {
                // From a finished share-action notification: it carries only the History id.
                val id = intent.getLongExtra(com.uni404.speechkit.jobs.JobRunner.EXTRA_HISTORY_ID, -1L)
                val share = intent.action == com.uni404.speechkit.jobs.JobRunner.ACTION_SHARE_HISTORY
                scope.launch(Dispatchers.IO) {
                    val item = runCatching { history.all().firstOrNull { it.id == id } }.getOrNull()
                    val items = runCatching { history.all() }.getOrDefault(emptyList())
                    withContext(Dispatchers.Main) {
                        historyItems = items
                        when {
                            item == null -> toast = "That transcript isn't in History any more."
                            share -> shareRequest = item.text
                            else -> loadHistoryText(item.text)
                        }
                    }
                }
            }
            com.uni404.speechkit.jobs.JobRunner.ACTION_OPEN_MEDIA -> {
                // A "Video saved" / "MP3 saved" notification: open that file in Clip.
                val uri = intent.data ?: return
                val title = intent.getStringExtra(com.uni404.speechkit.jobs.JobRunner.EXTRA_TITLE).orEmpty()
                mode = Mode.CLIP
                scope.launch(Dispatchers.IO) {
                    val readable = runCatching { ctx.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false }.getOrDefault(false)
                    withContext(Dispatchers.Main) {
                        if (!readable) { toast = "That file isn't there any more."; return@withContext }
                        if (clipBusy) { toast = "Clip is busy. Try again when it's done."; return@withContext }
                        loadClip(uri, title.ifBlank { uri.lastPathSegment.orEmpty().substringBeforeLast('.') }, downloaded = false)
                    }
                }
            }
            Intent.ACTION_SEND -> {
                val type = intent.type ?: ""
                val direct = intent.getStringExtra(MainActivity.EXTRA_DIRECT)
                if (direct == MainActivity.DIRECT_READ) {
                    // Share action "Read aloud": into Speak and straight to reading.
                    val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() } ?: return
                    editStage(text)
                    mode = Mode.SPEAK
                    if (modelsReady) { if (speakState != SpeakState.IDLE) stopSpeak(); speak() }
                    return
                }
                if (direct == MainActivity.DIRECT_CLIP && type.startsWith("text/")) {
                    // Share action "Open in Clip": skip the Load / Transcribe question.
                    val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
                    ytUrl = com.uni404.speechkit.jobs.Links.youTubeUrl(text) ?: extractUrl(text)
                    sharedLink = null
                    mode = Mode.CLIP
                    loadYouTubeClip()
                    return
                }
                if (type.startsWith("text/")) {
                    val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
                    if (looksLikeYouTube(text)) {
                        // Clip asks what to do with it: load it for clipping or transcribe now.
                        ytUrl = extractUrl(text)
                        sharedLink = ytUrl
                        mode = Mode.CLIP
                    } else {
                        editStage(text)
                        mode = Mode.SPEAK
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val uri = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                    else intent.getParcelableExtra(Intent.EXTRA_STREAM)
                    uri?.let { openSharedFile(it) }
                }
            }
            // "Open with" from a file manager: someone wants to see it, so it plays in Watch mode.
            Intent.ACTION_VIEW -> intent.data?.let { openSharedFile(it, watch = true) }
        }
    }

    // ------------------------------------------------------------ clip editor
    /** A YouTube link shared in, waiting for "clip it" or "transcribe it". */
    var sharedLink by mutableStateOf<String?>(null)

    /** The loaded source. It stays loaded through any number of saves until Unload. */
    var clipSource by mutableStateOf<Uri?>(null)
        private set
    var clipTitle by mutableStateOf("")
        private set
    var clipHasVideo by mutableStateOf(false)
        private set
    var clipDurationMs by mutableStateOf(0L)
        private set
    var clipIn by mutableStateOf(0L)
        private set
    var clipOut by mutableStateOf(0L)
        private set
    /** Which handle the nudge buttons move: true = In. */
    var clipNudgeIn by mutableStateOf(true)
    var clipLoop by mutableStateOf(false)
    private var clipSnapState by mutableStateOf(prefs.clipSnap)
    /** Snap a let-go trim handle onto a quiet spot nearby (Clip → Fine adjust). */
    var clipSnap: Boolean
        get() = clipSnapState
        set(v) { clipSnapState = v; prefs.clipSnap = v }
    var clipOutFormat by mutableStateOf(ClipOut.MP4)
    // Saved, so it survives a restart and Share > Save video uses the same choice (build 71 reset it every launch).
    private var clipQualityState by mutableStateOf(prefs.clipQuality)
    var clipQuality: YouTube.Quality
        get() = clipQualityState
        set(v) { clipQualityState = v; prefs.clipQuality = v }
    val clipMarks = mutableStateListOf<ClipPart>()
    var clipFrames by mutableStateOf<List<androidx.compose.ui.graphics.ImageBitmap>>(emptyList())
        private set
    var clipWave by mutableStateOf<FloatArray?>(null)
        private set
    /**
     * Sharper frames for a zoomed-in Clip timeline, made on demand for the part on screen.
     * Keyed by (level, index) from TimelineMath; [clipTileVersion] changes when new ones land.
     */
    private val clipTiles = object : LinkedHashMap<Long, androidx.compose.ui.graphics.ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Long, androidx.compose.ui.graphics.ImageBitmap>?) = size > 160
    }
    var clipTileVersion by mutableIntStateOf(0)
        private set
    private var clipTileJob: Job? = null
    // One retriever per source, only ever touched on this one thread.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val clipTileThread = Dispatchers.IO.limitedParallelism(1)
    private var clipTileRetriever: android.media.MediaMetadataRetriever? = null
    private var clipTileUri: Uri? = null

    fun clipTile(level: Int, index: Int): androidx.compose.ui.graphics.ImageBitmap? =
        synchronized(clipTiles) { clipTiles[(level.toLong() shl 32) or index.toLong()] }

    /** Makes the frames for [indexes] at [level] that aren't made yet. A newer request replaces this one. */
    fun requestClipTiles(level: Int, indexes: IntRange) {
        val uri = clipSource ?: return
        if (!clipHasVideo || level <= 0 || indexes.isEmpty()) return
        val dur = clipDurationMs
        clipTileJob?.cancel()
        clipTileJob = scope.launch(clipTileThread + kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
            reportError("Clip zoom frames", e, quiet = true)
        }) {
            if (clipTileUri != uri) {
                runCatching { clipTileRetriever?.release() }
                clipTileRetriever = android.media.MediaMetadataRetriever().also { it.setDataSource(ctx, uri) }
                clipTileUri = uri
                synchronized(clipTiles) { clipTiles.clear() }
            }
            val r = clipTileRetriever ?: return@launch
            for (i in indexes) {
                if (!kotlinx.coroutines.currentCoroutineContext().isActive) return@launch
                val key = (level.toLong() shl 32) or i.toLong()
                if (synchronized(clipTiles) { clipTiles.containsKey(key) }) continue
                val tUs = com.uni404.speechkit.clip.TimelineMath.tileFrameMs(dur, level, i) * 1000L
                val bmp = ClipTools.frameAt(r, tUs, 96) ?: continue
                synchronized(clipTiles) { clipTiles[key] = bmp }
                withContext(Dispatchers.Main) { if (clipSource == uri) clipTileVersion++ }
            }
        }
    }

    private fun dropClipTiles() {
        clipTileJob?.cancel()
        synchronized(clipTiles) { clipTiles.clear() }
        scope.launch(clipTileThread) {
            runCatching { clipTileRetriever?.release() }
            clipTileRetriever = null
            clipTileUri = null
        }
    }
    /** Fine loudness of the loaded source, for the HUD's silence meter (not drawn directly). */
    @Volatile private var clipEnv: ClipTools.Loudness? = null

    /** Clip: show the source's loudness at [ms] (playhead, scrub or trim handle) in the HUD strip. */
    fun clipProbe(ms: Long) {
        val l = clipEnv ?: return
        val i = (ms / l.stepMs).toInt()
        if (i < 0 || i >= l.env.size) return
        // the loudest of the slice and its neighbours, so a cut never lands on a word's edge unseen
        var pk = l.env[i]
        if (i > 0) pk = maxOf(pk, l.env[i - 1])
        if (i + 1 < l.env.size) pk = maxOf(pk, l.env[i + 1])
        telemetry.probeClip(pk)
    }

    /** Downloading a video for Clip: progress 0..1, or -1 while yt-dlp starts. */
    var clipLoading by mutableStateOf(false)
        private set
    var clipLoadProgress by mutableStateOf(-1f)
        private set
    var clipError by mutableStateOf<String?>(null)
    /** Export progress: label like "Exporting clip 2/3" and 0..1. */
    var clipExportLabel by mutableStateOf<String?>(null)
        private set
    var clipExportProgress by mutableStateOf(0f)
        private set
    private var clipCounter = 1
    private var clipJob: Job? = null
    private var clipPreviewJob: Job? = null

    /** The preview player, made when a source loads and released on Unload. */
    var clipPlayer by mutableStateOf<ExoPlayer?>(null)
        private set
    /** The preview player is playing (from its listener). Keeps the screen on for video and
     *  the app alive with the screen off, through the session notification. */
    var clipPlaying by mutableStateOf(false)
        private set
    /** Width / height of the loaded video as it shows, pixel shape included. */
    var clipVideoAspect by mutableStateOf(16f / 9f)
        private set
    /** Watch mode: the file plays full screen with big controls, ignoring In and Out. */
    var clipWatching by mutableStateOf(false)

    val clipBusy: Boolean get() = clipLoading || clipExportLabel != null

    // ------------------------------------------------------------ clip cache + History → Media
    /** Settings → Engine → Clip cache: YouTube videos loaded in Clip, kept so they reopen at once. */
    val clipCache = com.uni404.speechkit.data.ClipCache(File(app.cacheDir, "clip_cache"))
    private val mediaIndex = SpeechKitApp.mediaIndex(app)
    var clipKeep by mutableStateOf(prefs.clipKeep)
        private set
    var clipCacheGb by mutableStateOf(prefs.clipCacheGb)
        private set
    var clipCacheUsed by mutableStateOf(0L)
        private set
    /** Set when free space holds the cap below what's chosen, e.g. "Limited to 1.4 GB by free space". */
    var clipCacheNote by mutableStateOf<String?>(null)
        private set
    var mediaItems by mutableStateOf<List<com.uni404.speechkit.data.MediaLibrary.Item>>(emptyList())
        private set
    var mediaLoaded by mutableStateOf(false)
        private set
    /** Android's own "allow delete?" prompt for a file this install didn't save (Android 10+). */
    var mediaDeleteAsk by mutableStateOf<android.content.IntentSender?>(null)
    private var mediaDeletePending: com.uni404.speechkit.data.MediaLibrary.Item? = null

    fun chooseClipKeep(k: com.uni404.speechkit.data.ClipCache.Keep) {
        clipKeep = k; prefs.clipKeep = k
        refreshClipCache()
    }

    fun chooseClipCacheGb(gb: Float) {
        val v = gb.coerceIn(0.25f, 1000f)
        clipCacheGb = v; prefs.clipCacheGb = v
        refreshClipCache()
    }

    fun refreshClipCache() {
        scope.launch(Dispatchers.IO) {
            pruneClipCache()
            val used = clipCache.usedBytes()
            ui { clipCacheUsed = used }
        }
    }

    fun clearClipCache() {
        scope.launch(Dispatchers.IO) {
            val gone = clipCache.clear(protect = loadedCacheId())
            gone.forEach { rememberGone(it) }
            val used = clipCache.usedBytes()
            ui { clipCacheUsed = used; toast = if (gone.isEmpty()) "Nothing to clear" else "Cleared ${gone.size} cached video${if (gone.size == 1) "" else "s"}" }
            refreshMediaNow()
        }
    }

    /** The cache entry loaded in Clip right now, which pruning must never remove. */
    private fun loadedCacheId(): String? =
        clipSource?.takeIf { it.scheme == "file" }?.path?.let { clipCache.idOf(File(it)) }

    private fun rememberGone(e: com.uni404.speechkit.data.ClipCache.Entry) {
        mediaIndex.addGone(com.uni404.speechkit.data.MediaIndex.Gone(e.url, e.title, e.quality, System.currentTimeMillis()))
    }

    /** Applies the retention and size settings. Call on IO. */
    private fun pruneClipCache() {
        runCatching {
            val keep = prefs.clipKeep
            val chosen = (prefs.clipCacheGb * 1_000_000_000.0).toLong()
            val used = clipCache.usedBytes()
            val free = runCatching { android.os.StatFs(ctx.cacheDir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE / 4)
            val max = com.uni404.speechkit.data.ClipCache.effectiveMax(chosen, used, free)
            val note = if (keep != com.uni404.speechkit.data.ClipCache.Keep.OFF && max < chosen)
                "Limited to %.1f GB to leave 1 GB free on the phone.".format(max / 1e9) else null
            ui { clipCacheNote = note }
            clipCache.prune(System.currentTimeMillis(), keep, max, loadedCacheId()).forEach { rememberGone(it) }
        }.onFailure { CrashLog.error(ctx, "Clip cache", it) }
    }

    /** History → Media: re-read Movies/SpeechKit404, Music/SpeechKit404 and the Clip cache. */
    fun refreshMedia() { scope.launch(Dispatchers.IO) { refreshMediaNow() } }

    private suspend fun refreshMediaNow() {
        pruneClipCache()
        val list = runCatching {
            com.uni404.speechkit.data.MediaLibrary.list(ctx, clipCache, mediaIndex, prefs.clipKeep)
        }.onFailure { CrashLog.error(ctx, "History media list", it) }.getOrDefault(emptyList())
        val used = clipCache.usedBytes()
        withContext(Dispatchers.Main) { mediaItems = list; mediaLoaded = true; clipCacheUsed = used }
    }

    /** Tap on a Media row: open it in Clip (a cleared one downloads again). */
    /** History → Media: open [item] in Clip, or with [watch] straight into Watch mode, playing. */
    fun openMedia(item: com.uni404.speechkit.data.MediaLibrary.Item, watch: Boolean = false) {
        val uri = item.uri
        if (item.state == com.uni404.speechkit.data.MediaLibrary.State.GONE || uri == null) { downloadMediaAgain(item); return }
        if (clipBusy) { toast = "Clip is busy. Try again when it's done."; return }
        mode = Mode.CLIP
        if (item.state == com.uni404.speechkit.data.MediaLibrary.State.CACHED) {
            item.cacheId?.let { id -> scope.launch(Dispatchers.IO) { clipCache.touch(id) } }
            if (item.url != null) ytUrl = item.url
            unloadClip(deleteCache = true)
            loadClip(uri, item.title, downloaded = true, watch = watch)
        } else {
            loadClip(uri, item.title, downloaded = false, watch = watch)
        }
    }

    fun downloadMediaAgain(item: com.uni404.speechkit.data.MediaLibrary.Item) {
        val url = item.url ?: return
        if (clipBusy) { toast = "Clip is busy. Try again when it's done."; return }
        item.quality?.let { q -> runCatching { YouTube.Quality.valueOf(q) }.getOrNull()?.let { clipQuality = it } }
        ytUrl = url
        mode = Mode.CLIP
        loadYouTubeClip()
    }

    fun transcribeMedia(item: com.uni404.speechkit.data.MediaLibrary.Item) {
        val uri = item.uri ?: return
        if (files.running) { toast = "A file is already being transcribed."; return }
        transcribeUri(uri, item.title)
    }

    fun deleteMedia(item: com.uni404.speechkit.data.MediaLibrary.Item) {
        val uri = item.uri
        if (uri != null && clipSource == uri) unloadClip(deleteCache = false)
        scope.launch(Dispatchers.IO) {
            when (item.state) {
                com.uni404.speechkit.data.MediaLibrary.State.GONE ->
                    item.url?.let { mediaIndex.removeGone(it, item.quality.orEmpty()) }
                com.uni404.speechkit.data.MediaLibrary.State.CACHED ->
                    item.cacheId?.let { clipCache.remove(it) }
                com.uni404.speechkit.data.MediaLibrary.State.SAVED -> if (uri != null) deleteSaved(item, uri)
            }
            refreshMediaNow()
        }
    }

    private suspend fun deleteSaved(item: com.uni404.speechkit.data.MediaLibrary.Item, uri: Uri) {
        try {
            val n = ctx.contentResolver.delete(uri, null, null)
            if (n > 0) {
                item.mediaId?.let { mediaIndex.removeSaved(it) }
                withContext(Dispatchers.Main) { toast = "Deleted ${item.title}" }
            } else withContext(Dispatchers.Main) { toast = "That file was already gone." }
        } catch (e: SecurityException) {
            // Not saved by this install (from before a reinstall): Android asks you itself.
            val ask = when {
                android.os.Build.VERSION.SDK_INT >= 30 ->
                    runCatching { android.provider.MediaStore.createDeleteRequest(ctx.contentResolver, listOf(uri)).intentSender }.getOrNull()
                android.os.Build.VERSION.SDK_INT == 29 && e is android.app.RecoverableSecurityException -> e.userAction.actionIntent.intentSender
                else -> null
            }
            withContext(Dispatchers.Main) {
                if (ask != null) { mediaDeletePending = item; mediaDeleteAsk = ask }
                else { CrashLog.error(ctx, "Delete media", e); toast = "Android didn't allow deleting that file." }
            }
        } catch (t: Throwable) {
            CrashLog.error(ctx, "Delete media", t)
            withContext(Dispatchers.Main) { toast = "Couldn't delete: ${t.message}" }
        }
    }

    /** The answer to Android's delete prompt. */
    fun mediaDeleteAnswered(allowed: Boolean) {
        val item = mediaDeletePending
        mediaDeletePending = null
        mediaDeleteAsk = null
        if (!allowed || item == null) return
        scope.launch(Dispatchers.IO) {
            // Android 11+ deleted it already; Android 10 granted access, so delete now.
            if (android.os.Build.VERSION.SDK_INT == 29) item.uri?.let { runCatching { ctx.contentResolver.delete(it, null, null) } }
            item.mediaId?.let { mediaIndex.removeSaved(it) }
            withContext(Dispatchers.Main) { toast = "Deleted ${item.title}" }
            refreshMediaNow()
        }
    }

    /**
     * Clip's × : back to the empty Clip screen. A temporary YouTube copy is deleted; a cached
     * one stays for the Clip cache; a file from the phone is only closed.
     */
    fun closeClip() {
        if (clipBusy) return
        unloadClip(deleteCache = true)
        refreshClipCache()
    }

    private fun openSharedFile(uri: Uri, watch: Boolean = false) {
        mode = Mode.CLIP
        loadClip(uri, displayName(uri).substringBeforeLast('.'), downloaded = false, watch = watch)
    }

    fun pickClipFile(uri: Uri) {
        // Keep read access while the file sits in Clip, even across a restart.
        runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        openSharedFile(uri)
    }

    /** Clip's quick "Transcribe" for a shared YouTube link. */
    fun transcribeSharedLink() {
        ytUrl = sharedLink ?: ytUrl
        sharedLink = null
        transcribeYouTube()
    }

    fun loadSharedLinkForClip() {
        ytUrl = sharedLink ?: ytUrl
        sharedLink = null
        loadYouTubeClip()
    }

    /** Downloads the YouTube link in [ytUrl] at [clipQuality] and loads it for clipping. */
    fun loadYouTubeClip() {
        val url = ytUrl.trim()
        if (url.isEmpty() || clipBusy) return
        clipError = null
        clipLoading = true
        clipLoadProgress = -1f
        val q = clipQuality
        val keep = prefs.clipKeep
        clipJob = scope.launch(Dispatchers.IO) {
            try {
                val dir = ClipTools.cacheDir(ctx)
                // A new source replaces the old one (a temporary download is deleted).
                withContext(Dispatchers.Main) { unloadClip(deleteCache = false) }
                dir.deleteRecursively()
                // Already in the Clip cache at this quality: open it straight away.
                if (keep != com.uni404.speechkit.data.ClipCache.Keep.OFF) {
                    clipCache.find(url, q.name)?.let { e ->
                        clipCache.touch(e.id)
                        withContext(Dispatchers.Main) {
                            clipLoading = false
                            loadClip(Uri.fromFile(e.file), e.title, downloaded = true)
                        }
                        return@launch
                    }
                }
                YouTube.updateIfStale(ctx)
                currentCoroutineContext().ensureActive()
                var lastPct = -2
                // Video and audio download one after the other; this keeps one bar that only goes up.
                val yt = com.uni404.speechkit.jobs.YtProgress()
                val res = YouTube.downloadMedia(ctx, url, q, File(dir, "src")) { _, line ->
                    yt.feed(line)
                    val p = yt.fraction
                    val pct = if (p <= 0f) -1 else (p * 100).toInt()
                    if (pct != lastPct) { lastPct = pct; ui { clipLoadProgress = if (pct < 0) -1f else pct / 100f } }
                }
                var file = res.file
                if (keep != com.uni404.speechkit.data.ClipCache.Keep.OFF) {
                    // Keep it for the Clip cache (a rename within the cache folder, no copy).
                    runCatching { clipCache.put(url, res.title, q.name, res.file) }
                        .onSuccess { e -> file = e.file; mediaIndex.removeGone(url, q.name) }
                        .onFailure { CrashLog.error(ctx, "Clip cache", it) }
                }
                withContext(Dispatchers.Main) {
                    clipLoading = false
                    loadClip(Uri.fromFile(file), res.title, downloaded = true)
                }
                pruneClipCache()
            } catch (t: Throwable) {
                if (t !is CancellationException) CrashLog.error(ctx, "YouTube download for Clip", t)
                withContext(Dispatchers.Main + NonCancellable) {
                    clipLoading = false
                    if (t !is CancellationException) clipError = YouTube.explain(t)
                }
            }
        }
    }

    fun cancelClipLoad() { YouTube.cancel(); clipJob?.cancel() }

    private fun loadClip(uri: Uri, title: String, downloaded: Boolean, watch: Boolean = false) {
        if (!downloaded) {
            // A local file replaces a downloaded one, so clear the download cache.
            unloadClip()
            scope.launch(Dispatchers.IO) { ClipTools.cacheDir(ctx).deleteRecursively() }
        }
        clipError = null
        clipSource = uri
        clipTitle = title.ifBlank { "Clip" }
        clipCounter = 1
        clipMarks.clear()
        clipFrames = emptyList()
        clipWave = null
        dropClipTiles()
        scope.launch(Dispatchers.IO) {
            val info = runCatching { ClipTools.probe(ctx, uri) }.getOrNull()
            withContext(Dispatchers.Main) {
                if (clipSource != uri) return@withContext
                if (info == null || info.durationMs <= 0) {
                    clipError = "Couldn't open that file. Try another one."
                    unloadClip(); return@withContext
                }
                clipDurationMs = info.durationMs
                clipHasVideo = info.hasVideo
                clipIn = 0L
                clipOut = info.durationMs
                if (!info.hasVideo && clipOutFormat == ClipOut.MP4) clipOutFormat = ClipOut.MP3
                if (info.hasVideo && clipOutFormat != ClipOut.MP4 && downloaded) clipOutFormat = ClipOut.MP4
                clipPlayer = runCatching {
                    ExoPlayer.Builder(ctx)
                        // A call or another app's sound pauses it; unplugged headphones pause it
                        // instead of blasting the speaker; the CPU stays up with the screen off.
                        .setAudioAttributes(
                            androidx.media3.common.AudioAttributes.Builder()
                                .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                                .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                            true,
                        )
                        .setHandleAudioBecomingNoisy(true)
                        .setWakeMode(androidx.media3.common.C.WAKE_MODE_LOCAL)
                        .build().apply {
                        // A file the phone can't decode: say so instead of a frozen player.
                        addListener(object : androidx.media3.common.Player.Listener {
                            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                                reportError("Clip playback", error, quiet = true)
                                clipError = "Can't play this file here. Export may still work."
                            }
                            override fun onIsPlayingChanged(isPlaying: Boolean) {
                                clipPlaying = isPlaying
                                // First play: Android's media notification and lock-screen controls.
                                if (isPlaying) clipPlayer?.let { p -> runCatching { com.uni404.speechkit.media.ClipMedia.attach(ctx, p) }.onFailure { e -> reportError("Media notification", e, quiet = true) } }
                            }
                            override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) {
                                if (size.width > 0 && size.height > 0)
                                    clipVideoAspect = size.width * size.pixelWidthHeightRatio / size.height
                            }
                        })
                        // The title shows on the media notification and the lock screen.
                        setMediaItem(
                            MediaItem.Builder().setUri(uri)
                                .setMediaMetadata(androidx.media3.common.MediaMetadata.Builder().setTitle(title.ifBlank { "Media" }).setArtist("SpeechKit 404").build())
                                .build(),
                        )
                        prepare()
                    }
                }.getOrElse { reportError("Clip player", it, "Couldn't start the player: ${it.message}"); null }
                if (watch && clipPlayer != null) { clipWatching = true; clipPlayer?.play() }
            }
            clipPreviewJob = scope.launch(Dispatchers.IO + kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
                // Frames and loudness are extras: the clip still plays and exports without them.
                reportError("Clip preview", e, quiet = true)
            }) {
                val job = currentCoroutineContext()[Job]
                if (info != null && info.hasVideo) {
                    val frames = ClipTools.filmstrip(ctx, uri, info.durationMs, 10, 96) { job?.isActive == false }
                    withContext(Dispatchers.Main) { if (clipSource == uri) clipFrames = frames }
                }
                if (info != null) {
                    // Audio bars for audio-only sources; the fine envelope feeds the HUD's silence meter.
                    val l = ClipTools.loudness(ctx, uri, info.durationMs, 160) { job?.isActive == false }
                    withContext(Dispatchers.Main) {
                        if (clipSource == uri) {
                            if (!info.hasVideo) clipWave = l?.bars
                            clipEnv = l?.takeIf { e -> e.env.any { it > 0f } }
                        }
                    }
                }
            }
        }
    }

    /** The media notification's Stop: pause, back to the start, and the notification goes. The file stays loaded in Clip. */
    fun stopClipPlayback() {
        clipPlayer?.pause()
        clipPlayer?.seekTo(0)
        clipWatching = false
        com.uni404.speechkit.media.ClipMedia.release()
    }

    /** Unload / New source: drops the player and the downloaded file. */
    fun unloadClip(deleteCache: Boolean = true) {
        clipPreviewJob?.cancel()
        com.uni404.speechkit.media.ClipMedia.release()
        clipPlayer?.release()
        clipPlayer = null
        clipPlaying = false
        clipWatching = false
        clipVideoAspect = 16f / 9f
        val was = clipSource
        clipSource = null
        clipTitle = ""
        clipDurationMs = 0L
        clipIn = 0L; clipOut = 0L
        clipMarks.clear()
        clipFrames = emptyList()
        clipWave = null
        clipEnv = null
        dropClipTiles()
        if (deleteCache && was?.scheme == "file") scope.launch(Dispatchers.IO) { ClipTools.cacheDir(ctx).deleteRecursively() }
    }

    private val minClipMs = 100L
    /** Moves the In (or Out) handle onto a quiet spot within 150 ms, if there is one. True if it moved. */
    fun snapClipEdge(isIn: Boolean): Boolean {
        if (!clipSnap) return false
        val l = clipEnv ?: return false
        val at = if (isIn) clipIn else clipOut
        val to = com.uni404.speechkit.clip.QuietSnap.snap(l.env, l.stepMs, at, clipDurationMs) ?: return false
        if (to == at) return false
        if (isIn) moveClipIn(to) else moveClipOut(to)
        return (if (isIn) clipIn else clipOut) == to
    }

    fun moveClipIn(ms: Long) { clipIn = ms.coerceIn(0L, (clipOut - minClipMs).coerceAtLeast(0L)); clipNudgeIn = true }
    fun moveClipOut(ms: Long) { clipOut = ms.coerceIn(clipIn + minClipMs, clipDurationMs); clipNudgeIn = false }
    fun nudgeClip(deltaMs: Long) {
        if (clipNudgeIn) { moveClipIn(clipIn + deltaMs); clipPlayer?.seekTo(clipIn) }
        else { moveClipOut(clipOut + deltaMs); clipPlayer?.seekTo((clipOut - 1500).coerceAtLeast(clipIn)) }
        clipProbe(if (clipNudgeIn) clipIn else clipOut)
    }

    fun addClipMark() {
        val p = ClipPart(clipIn, clipOut)
        if (clipMarks.none { it == p }) clipMarks.add(p)
        flash("Marked #${clipMarks.size}")
    }
    fun removeClipMark(p: ClipPart) { clipMarks.remove(p) }
    fun jumpToMark(p: ClipPart) { clipIn = p.inMs; clipOut = p.outMs; clipPlayer?.seekTo(p.inMs) }

    private fun nextClipName(fmt: ClipOut): String =
        "${ClipTools.safeName(clipTitle)}_clip%02d.${fmt.ext}".format(clipCounter++)

    /** Save Clip: the current selection, in the chosen format. The source stays loaded. */
    fun saveClip() = exportClips(listOf(ClipPart(clipIn, clipOut)), joined = true)

    /** Export All: every mark, as separate files or one joined file. */
    fun exportMarks(joined: Boolean) { if (clipMarks.isNotEmpty()) exportClips(clipMarks.toList(), joined) }

    private fun exportClips(parts: List<ClipPart>, joined: Boolean) {
        val src = clipSource ?: return
        if (clipBusy) return
        val fmt = if (!clipHasVideo && clipOutFormat.video) ClipOut.MP3 else clipOutFormat
        clipPlayer?.pause()
        val groups = if (joined) listOf(parts) else parts.map { listOf(it) }
        val names = groups.map { nextClipName(fmt) }
        clipExportLabel = "Exporting"
        clipExportProgress = 0f
        clipJob = scope.launch {
            val saved = ArrayList<String>()
            try {
                groups.forEachIndexed { i, g ->
                    clipExportLabel = if (groups.size > 1) "Exporting clip ${i + 1}/${groups.size}" else "Exporting clip"
                    val file = ClipTools.render(ctx, src, g, fmt) { f -> clipExportProgress = (i + f) / groups.size }
                    val pub = withContext(Dispatchers.IO) { ClipTools.publish(ctx, file, names[i], fmt).also { file.delete() } }
                    com.uni404.speechkit.data.MediaLibrary.mediaIdOf(pub.uri)?.let { id ->
                        runCatching {
                            mediaIndex.putSaved(com.uni404.speechkit.data.MediaIndex.Saved(
                                id, ytUrl.trim().takeIf { clipSource?.scheme == "file" && it.isNotEmpty() }, names[i].substringBeforeLast('.'),
                                null, "clip", System.currentTimeMillis(),
                            ))
                        }
                    }
                    val where = pub.where
                    saved.add(where)
                }
                val last = saved.last()
                flash(if (saved.size == 1) "Saved ${names[0]}" else "Saved ${saved.size} clips")
                toast = if (saved.size == 1) "Saved to $last" else "Saved ${saved.size} clips to ${last.substringBeforeLast('/')}"
            } catch (t: Throwable) {
                if (t !is CancellationException) CrashLog.error(ctx, "Clip export", t)
                if (t !is CancellationException) {
                    clipError = t.message ?: "Export failed"
                    if (saved.isNotEmpty()) toast = "Saved ${saved.size} before it stopped"
                }
            } finally {
                clipExportLabel = null
                clipExportProgress = 0f
            }
        }
    }

    fun cancelClipExport() { clipJob?.cancel() }

    /** Transcribe Selection (or the whole source with [full]) into the Text view. */
    fun transcribeClip(full: Boolean) {
        val src = clipSource ?: return
        if (files.running) return
        clipPlayer?.pause()
        val from = if (full) 0L else clipIn
        val to = if (full) -1L else clipOut
        files.reset()
        files.running = true
        files.title = if (full) clipTitle else "$clipTitle · ${ClipTools.clock(from, false)}–${ClipTools.clock(clipOut, false)}"
        startSource(TextSource.FILE)
        files.phase = "Loading Parakeet…"
        filesJob = scope.launch(Dispatchers.Default) {
            runTranscription(files, "file", offsetSec = from / 1000f) { tr, isCancelled, progress ->
                AudioDecoder.decode(
                    ctx, src,
                    onInfo = { info -> if (info.durationUs > 0) ui { files.audioSeconds = info.durationUs / 1e6f } },
                    isCancelled = isCancelled,
                    onProgress = progress,
                    startUs = from * 1000L,
                    endUs = if (to > 0) to * 1000L else -1L,
                ) { tr.accept(it) }
            }
        }
    }

    private fun looksLikeYouTube(s: String) = com.uni404.speechkit.jobs.Links.looksLikeYouTube(s)
    private fun extractUrl(s: String) = com.uni404.speechkit.jobs.Links.extractUrl(s)

    private fun displayName(uri: Uri): String = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment ?: "Audio file"

    /** Headphones or a Bluetooth speaker dropped out: pause reading aloud and the Speak file
     *  rather than carry on out of the phone's speaker. Clip's player does this itself. */
    private val noisyReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context?, i: Intent?) {
            if (i?.action != android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY) return
            ui {
                if (speakState == SpeakState.PLAYING && player?.paused == false) pauseOrResume()
                pauseWav()
            }
        }
    }

    override fun onCleared() {
        runCatching { ctx.unregisterReceiver(noisyReceiver) }
        checkpointLive(blocking = true)
        SessionWork.onStop = null
        SessionWork.onTaskRemoved = null
        SessionWork.update(ctx, SessionWork.Work())
        stopSpeaking = true
        player?.stop()
        liveRecJob?.cancel()
        releaseWavPlayer()
        com.uni404.speechkit.media.ClipMedia.onStop = null
        com.uni404.speechkit.media.ClipMedia.release()
        clipPlayer?.release()
        super.onCleared()
    }

    // Must stay the LAST block in this class. viewModelScope runs on Dispatchers.Main.immediate,
    // so a launch inside an init block starts at once, while the view model is still being
    // built: any property declared below it is still null then. Build 56 had this wiring in
    // the first init block, which read speakState, downloading and the live state before they
    // existed and crashed the app on every launch. Down here everything above is ready, and
    // the extra Dispatchers.Main hop defers the first read until construction has finished.
    init {
        // Keep dictation, read-aloud and downloads alive with the screen off: publish what's
        // running; the foreground service follows it and stops as soon as nothing is.
        SessionWork.onStop = { ui { stopEverythingAudible() } }
        SessionWork.onTaskRemoved = { onSwipedAway() }
        com.uni404.speechkit.media.ClipMedia.onStop = { ui { stopClipPlayback() } }
        runCatching {
            ContextCompat.registerReceiver(
                ctx, noisyReceiver, android.content.IntentFilter(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
        scope.launch(Dispatchers.Main) {
            androidx.compose.runtime.snapshotFlow { sessionWork() }.collect { SessionWork.update(ctx, it) }
        }
    }
}

