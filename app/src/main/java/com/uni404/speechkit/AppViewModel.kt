package com.uni404.speechkit

import android.annotation.SuppressLint
import android.app.Application
import android.content.ContentValues
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.uni404.speechkit.audio.AudioDecoder
import com.uni404.speechkit.audio.Player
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
import com.uni404.speechkit.engine.Transcriber
import com.uni404.speechkit.engine.Voices
import com.uni404.speechkit.engine.YouTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Tab(val label: String) { SPEAK("Speak"), FILES("Files"), YOUTUBE("YouTube"), LIVE("Live"), HISTORY("History"), STYLE("Style") }

/** One transcription run (file or YouTube). */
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
    fun reset() {
        running = false; phase = ""; progress = 0f; title = ""; segments.clear(); error = null; backend = null
        seconds = 0f; audioSeconds = 0f
    }
}

enum class SpeakState { IDLE, LOADING, PLAYING, PAUSED }

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    val prefs = Prefs(app)
    val history = History(app)
    private val themeStore = ThemeStore(app)
    val engine = Engine(app, prefs)

    // ------------------------------------------------------------ general
    var tab by mutableStateOf(Tab.SPEAK)
    var theme by mutableStateOf(themeStore.load())
        private set
    var savedThemes by mutableStateOf(themeStore.saved())
        private set
    var toast by mutableStateOf<String?>(null)
    var transcriptView by mutableStateOf(0) // 0 plain, 1 paragraphs, 2 timestamps

    val busy: Boolean get() = speakState != SpeakState.IDLE || files.running || yt.running || liveRunning

    init {
        // The NPU crash guard: if the last NPU start never finished, the app died in it.
        if (prefs.npuStarting) {
            prefs.npuStarting = false
            prefs.npuCrashed = true
        }
    }

    // ------------------------------------------------------------ models
    var modelsReady by mutableStateOf(Models.coreReady(app))
    val downloadProgress = mutableStateListOf<Pair<String, Float>>()
    var downloading by mutableStateOf(false)
    var downloadError by mutableStateOf<String?>(null)
    var npuPackInstalled by mutableStateOf(Models.isInstalled(app, Models.PARAKEET_NPU_SM8750))

    fun downloadCore() = downloadPacks(Models.CORE.filterNot { Models.isInstalled(ctx, it) })

    fun downloadNpuPack() = downloadPacks(listOf(Models.PARAKEET_NPU_SM8750))

    fun removeNpuPack() {
        Models.remove(ctx, Models.PARAKEET_NPU_SM8750)
        npuPackInstalled = false
        engine.reset()
    }

    private fun downloadPacks(packs: List<ModelPack>) {
        if (downloading || packs.isEmpty()) return
        downloading = true
        downloadError = null
        downloadProgress.clear()
        packs.forEach { downloadProgress.add(it.title to 0f) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                packs.forEachIndexed { i, p ->
                    Models.install(ctx, p) { done, total ->
                        val f = if (total > 0) done.toFloat() / total else 0f
                        viewModelScope.launch { downloadProgress[i] = p.title to f }
                    }
                    withContext(Dispatchers.Main) { downloadProgress[i] = p.title to 1f }
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) { downloadError = t.message ?: t.toString() }
            } finally {
                withContext(Dispatchers.Main) {
                    downloading = false
                    modelsReady = Models.coreReady(ctx)
                    npuPackInstalled = Models.isInstalled(ctx, Models.PARAKEET_NPU_SM8750)
                    if (npuPackInstalled) engine.reset()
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
    var lastWav by mutableStateOf<File?>(null)
    private var player: Player? = null
    private var speakJob: Job? = null
    @Volatile private var stopSpeaking = false

    fun setVoice(id: Int) { voiceId = id; prefs.voiceId = id }
    fun setSpeedValue(v: Float) { speed = v; prefs.speed = v }
    fun updateSpeakText(t: String) { speakText = t; prefs.lastText = t }

    fun speak() {
        val text = speakText.trim()
        if (text.isEmpty() || speakState != SpeakState.IDLE) return
        stopSpeaking = false
        speakState = SpeakState.LOADING
        speakStatus = "Warming up Kokoro…"
        speakJob = viewModelScope.launch(Dispatchers.Default) {
            try {
                val voice = Voices.byId(voiceId)
                val tts = engine.tts(voice)
                val p = Player(tts.sampleRate())
                player = p
                p.onFinished = {
                    viewModelScope.launch(Dispatchers.Main) {
                        if (player === p) { player = null; speakState = SpeakState.IDLE; if (!stopSpeaking) speakStatus = "Done" }
                    }
                }
                p.start()
                withContext(Dispatchers.Main) { speakState = SpeakState.PLAYING; speakStatus = "Speaking with ${voice.name}" }
                val t0 = SystemClock.elapsedRealtime()
                val audio = tts.generateWithConfigAndCallback(
                    text,
                    GenerationConfig(sid = voice.sid, speed = speed),
                ) { samples ->
                    p.enqueue(samples.copyOf())
                    if (stopSpeaking) 0 else 1
                }
                p.finish()
                if (!stopSpeaking && audio.samples.isNotEmpty()) {
                    val dir = File(ctx.cacheDir, "audio").apply { mkdirs() }
                    val f = File(dir, "speechkit-${System.currentTimeMillis()}.wav")
                    audio.save(f.absolutePath)
                    dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(5)?.forEach { it.delete() }
                    val genSec = (SystemClock.elapsedRealtime() - t0) / 1000f
                    val audSec = audio.samples.size / audio.sampleRate.toFloat()
                    withContext(Dispatchers.Main) {
                        lastWav = f
                        speakStatus = "Generated %.1fs of audio in %.1fs (%.1fx realtime)".format(audSec, genSec, audSec / genSec.coerceAtLeast(0.01f))
                    }
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    speakStatus = "Kokoro error: ${t.message}"
                    speakState = SpeakState.IDLE
                    player?.stop(); player = null
                }
            }
        }
    }

    fun pauseOrResume() {
        val p = player ?: return
        if (p.paused) { p.resume(); speakState = SpeakState.PLAYING } else { p.pause(); speakState = SpeakState.PAUSED }
    }

    fun stopSpeak() {
        stopSpeaking = true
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

    fun saveWavToMusic() {
        val f = lastWav ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                val cv = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, f.name)
                    put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
                    put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/SpeechKit")
                }
                val uri = ctx.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cv)!!
                ctx.contentResolver.openOutputStream(uri)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
                toast = "Saved to Music/SpeechKit"
            } else {
                toast = "Use Share to save on this Android version"
            }
        }.onFailure { toast = "Couldn't save: ${it.message}" }
    }

    // ------------------------------------------------------------ files
    val files = TranscriptState()
    private var filesJob: Job? = null

    fun transcribeUri(uri: Uri) {
        if (files.running) return
        files.reset()
        files.running = true
        files.title = displayName(uri)
        files.phase = "Loading Parakeet…"
        filesJob = viewModelScope.launch(Dispatchers.Default) {
            runTranscription(files, "file") { tr, isCancelled ->
                AudioDecoder.decode(
                    ctx, uri,
                    onInfo = { if (it.durationUs > 0) files.audioSeconds = it.durationUs / 1e6f },
                    isCancelled = isCancelled,
                    onProgress = { files.progress = it },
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

    fun transcribeYouTube() {
        val url = ytUrl.trim()
        if (url.isEmpty() || yt.running) return
        yt.reset()
        yt.running = true
        yt.phase = "Starting yt-dlp…"
        ytJob = viewModelScope.launch(Dispatchers.Default) {
            var file: File? = null
            try {
                val res = YouTube.downloadAudio(ctx, url) { p, _ ->
                    yt.phase = "Downloading audio ${(p * 100).toInt()}%"
                    yt.progress = p * 0.25f
                }
                file = res.file
                withContext(Dispatchers.Main) { yt.title = res.title }
                runTranscription(yt, "youtube", progressBase = 0.25f) { tr, isCancelled ->
                    AudioDecoder.decodePath(
                        res.file.absolutePath,
                        onInfo = { if (it.durationUs > 0) yt.audioSeconds = it.durationUs / 1e6f },
                        isCancelled = isCancelled,
                        onProgress = { yt.progress = 0.25f + it * 0.75f },
                    ) { tr.accept(it) }
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    yt.running = false
                    yt.error = if (t is kotlinx.coroutines.CancellationException) "Cancelled"
                    else "YouTube download failed: ${t.message?.take(400)}\nIf YouTube changed something, try Update yt-dlp."
                }
            } finally {
                file?.delete()
            }
        }
    }

    fun cancelYouTube() { YouTube.cancel(); ytJob?.cancel() }

    fun refreshYtVersion() { viewModelScope.launch(Dispatchers.IO) { val v = YouTube.version(ctx); withContext(Dispatchers.Main) { ytVersion = v } } }

    fun updateYtDlp() {
        if (ytUpdating) return
        ytUpdating = true
        viewModelScope.launch(Dispatchers.IO) {
            val msg = runCatching { YouTube.update(ctx) }.getOrElse { "Update failed: ${it.message}" }
            val v = YouTube.version(ctx)
            withContext(Dispatchers.Main) { toast = msg; ytVersion = v; ytUpdating = false }
        }
    }

    // ------------------------------------------------------------ shared transcription runner
    private suspend fun runTranscription(
        st: TranscriptState,
        kind: String,
        progressBase: Float = 0f,
        feed: (Transcriber, () -> Boolean) -> Unit,
    ) {
        val t0 = SystemClock.elapsedRealtime()
        var tr: Transcriber? = null
        try {
            val job = kotlinx.coroutines.currentCoroutineContext()[Job]
            tr = Transcriber(engine) { seg ->
                viewModelScope.launch(Dispatchers.Main) { st.segments.add(seg) }
            }
            withContext(Dispatchers.Main) {
                st.backend = engine.asrBackend
                st.phase = "Transcribing on ${engine.asrBackend.label}…"
            }
            feed(tr) { job?.isActive == false }
            if (job?.isActive == false) throw kotlinx.coroutines.CancellationException()
            withContext(Dispatchers.Main) { st.phase = "Finishing…" }
            tr.finish()
            tr = null
            val elapsed = (SystemClock.elapsedRealtime() - t0) / 1000f
            withContext(Dispatchers.Main) {
                st.seconds = elapsed
                st.progress = 1f
                st.running = false
                val speedup = if (st.audioSeconds > 0) " (%.1fx realtime)".format(st.audioSeconds / elapsed.coerceAtLeast(0.01f)) else ""
                st.phase = "Done in %.1fs on %s%s".format(elapsed, engine.asrBackend.label, speedup)
                if (prefs.saveHistory) {
                    history.add(kind, st.title, TextFormat.paragraphs(st.segments))
                    refreshHistory()
                }
            }
        } catch (t: Throwable) {
            tr?.cancel()
            withContext(Dispatchers.Main + kotlinx.coroutines.NonCancellable) {
                st.running = false
                st.error = if (t is kotlinx.coroutines.CancellationException) "Cancelled" else "Transcription failed: ${t.message}"
                if (t is kotlinx.coroutines.CancellationException && st.segments.isNotEmpty()) st.phase = "Stopped early, kept what was done"
            }
        }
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
    val liveSegments = mutableStateListOf<Segment>()
    var liveError by mutableStateOf<String?>(null)
    private var liveJob: Job? = null

    @SuppressLint("MissingPermission")
    fun startLive() {
        if (liveRunning) return
        liveError = null
        liveRunning = true
        liveJob = viewModelScope.launch(Dispatchers.Default) {
            var rec: AudioRecord? = null
            var tr: Transcriber? = null
            try {
                val tr0 = Transcriber(engine) { seg -> viewModelScope.launch(Dispatchers.Main) { liveSegments.add(seg) } }
                tr = tr0
                val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
                rec = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, maxOf(min, 16000 * 4 * 10)
                )
                rec.startRecording()
                val buf = FloatArray(1600) // 100 ms
                while (isActive) {
                    val n = rec.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING)
                    if (n <= 0) continue
                    val chunk = buf.copyOf(n)
                    var peak = 0f
                    for (v in chunk) if (kotlin.math.abs(v) > peak) peak = kotlin.math.abs(v)
                    tr0.accept(chunk)
                    val speaking = tr0.speechNow
                    withContext(Dispatchers.Main) { liveLevel = peak; liveSpeech = speaking }
                }
            } catch (t: Throwable) {
                if (t !is kotlinx.coroutines.CancellationException) {
                    withContext(Dispatchers.Main + kotlinx.coroutines.NonCancellable) { liveError = "Mic error: ${t.message}" }
                }
            } finally {
                runCatching { rec?.stop() }
                rec?.release()
                runCatching { tr?.finish() }
                withContext(Dispatchers.Main + kotlinx.coroutines.NonCancellable) {
                    liveRunning = false
                    liveSpeech = false
                    liveLevel = 0f
                }
            }
        }
    }

    fun stopLive() {
        liveJob?.cancel()
    }

    fun saveLiveToHistory() {
        history.add("live", "Dictation", TextFormat.paragraphs(liveSegments))
        refreshHistory()
        toast = "Saved to History"
    }

    // ------------------------------------------------------------ history
    var historyItems by mutableStateOf(history.all())
        private set

    fun refreshHistory() { historyItems = history.all() }
    fun deleteHistory(item: HistoryItem) { history.delete(item.id); refreshHistory() }
    fun clearHistory() { history.clear(); refreshHistory() }

    fun speakFromHistory(item: HistoryItem) = speakFromHistoryText(item.text)

    fun speakFromHistoryText(text: String) {
        updateSpeakText(text)
        tab = Tab.SPEAK
    }

    // ------------------------------------------------------------ theme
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

    fun setThreadCount(n: Int) { threads = n; prefs.threads = n; engine.reset() }
    fun setNpu(on: Boolean) { useNpu = on; prefs.useNpu = on; if (on) { prefs.npuCrashed = false; npuCrashed = false }; engine.reset() }

    // ------------------------------------------------------------ incoming shares
    fun handleIntent(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val type = intent.type ?: ""
                if (type.startsWith("text/")) {
                    val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
                    if (looksLikeYouTube(text)) {
                        ytUrl = extractUrl(text)
                        tab = Tab.YOUTUBE
                        if (modelsReady && !yt.running) transcribeYouTube()
                    } else {
                        updateSpeakText(text)
                        tab = Tab.SPEAK
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val uri = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                    else intent.getParcelableExtra(Intent.EXTRA_STREAM)
                    uri?.let { tab = Tab.FILES; if (modelsReady) transcribeUri(it) }
                }
            }
            Intent.ACTION_VIEW -> intent.data?.let { tab = Tab.FILES; if (modelsReady) transcribeUri(it) }
        }
    }

    private fun looksLikeYouTube(s: String) = Regex("(youtube\\.com|youtu\\.be)/", RegexOption.IGNORE_CASE).containsMatchIn(s)
    private fun extractUrl(s: String) = Regex("https?://\\S+").find(s)?.value ?: s.trim()

    private fun displayName(uri: Uri): String = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment ?: "Audio file"

    override fun onCleared() {
        player?.stop()
        super.onCleared()
    }
}
