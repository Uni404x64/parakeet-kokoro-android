package com.uni404.speechkit.jobs

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.core.app.NotificationCompat
import com.uni404.speechkit.CrashLog
import com.uni404.speechkit.MainActivity
import com.uni404.speechkit.R
import com.uni404.speechkit.SessionWork
import com.uni404.speechkit.SpeechKitApp
import com.uni404.speechkit.audio.AudioDecoder
import com.uni404.speechkit.audio.Exporter
import com.uni404.speechkit.clip.ClipOut
import com.uni404.speechkit.clip.ClipTools
import com.uni404.speechkit.engine.Models
import com.uni404.speechkit.engine.Segment
import com.uni404.speechkit.engine.TextFormat
import com.uni404.speechkit.engine.Transcriber
import com.uni404.speechkit.engine.YouTube
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * Share actions that run without opening the app (Transcribe, Save as MP3, Save video).
 * App-wide, not tied to any screen: the share router hands items to SpeechForegroundService,
 * which passes them here. One item runs at a time (Parakeet, yt-dlp and ffmpeg together would
 * strain memory), at most [CAP] wait, and every result is saved before its notification shows.
 */
object JobRunner {
    const val CAP = 5
    const val ACTION_ENQUEUE = "com.uni404.speechkit.ENQUEUE_JOB"
    const val EXTRA_KIND = "kind"
    const val EXTRA_URL = "url"
    private const val CHANNEL_DONE = "jobs_done"

    enum class Kind(val verb: String, val processing: Boolean) {
        TRANSCRIBE("Transcribing", true),
        MP3("Saving MP3", true),
        VIDEO("Downloading video", false),
    }

    class Item(val id: Long, val kind: Kind, val url: String?, val source: Uri?, @Volatile var title: String) {
        /** The shared file, copied into the cache as soon as it arrives (the grant can lapse later). */
        val staged = CompletableDeferred<File>()
        /** The foreground service confirmed it's protecting this item (or refused). Nothing runs before that. */
        val protectedRun = CompletableDeferred<Boolean>()
        val key get() = "${kind.name}:${url ?: source}"
        /** Set when the watchdog (or a space check) stops the item, so the user is told why. */
        @Volatile var failReason: String? = null
        @Volatile var lastActivity = android.os.SystemClock.elapsedRealtime()
        @Volatile var phase = YtProgress.Phase.DOWNLOAD
        @Volatile var downloading = false
        @Volatile var lastLine = ""
        /** The quality the video was downloaded at, for History → Media. */
        @Volatile var quality: String? = null
        fun touch() { lastActivity = android.os.SystemClock.elapsedRealtime() }
    }

    private val ids = AtomicLong(System.currentTimeMillis())
    private val queue = JobQueue<Item>(CAP) { it.key }
    private val channel = Channel<Item>(Channel.UNLIMITED)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e ->
        android.util.Log.e("SpeechKit", "job runner", e)
    })
    private lateinit var app: Context
    @Volatile private var current: Job? = null
    @Volatile private var currentItem: Item? = null
    /** A share-action job is running. Non-blocking peek for the voice keyboard. */
    val busy: Boolean get() = currentItem?.kind == Kind.TRANSCRIBE // only Transcribe uses Parakeet
    @Volatile private var pct = -1

    /** From SpeechKitApp.onCreate: start the worker and drop staged files a killed run left behind. */
    fun init(ctx: Context) {
        app = ctx.applicationContext
        // A new process means nothing from before is still running: a progress notification
        // left in the shade by the old process is a leftover, and so is any job marker.
        if (!com.uni404.speechkit.SpeechForegroundService.running) {
            runCatching { app.getSystemService(NotificationManager::class.java)?.cancel(com.uni404.speechkit.SpeechForegroundService.NOTIF_ID) }
        }
        val lost = runCatching { JobMarkers.leftOver(File(app.cacheDir, "jobs")) }.getOrDefault(emptyList())
        runCatching { stagedDir(app).deleteRecursively() }
        runCatching { File(app.cacheDir, "jobs").deleteRecursively() }
        lost.forEach {
            CrashLog.error(app, "Share action lost", IllegalStateException("${it.kind} '${it.title}' was still running when the app closed"))
            notifyDone(it.id, "Stopped: ${it.title}", "Android closed SpeechKit 404 before this finished. Share it again to retry.", null)
        }
        scope.launch { for (item in channel) run(item) }
    }

    /**
     * From the service, after each start: whether it got its foreground status. Waiting items
     * are released (true) or failed with a message (false); a share job never runs unprotected,
     * because without the service Android freezes the app and the job hangs silently.
     */
    fun foregroundResult(ok: Boolean, why: String?) {
        if (ok) {
            queue.snapshot().forEach { it.protectedRun.complete(true) }
            return
        }
        val msg = startFailureMessage(why)
        // Only items that were never protected; one already running keeps its protection.
        queue.snapshot().filter { !it.protectedRun.isCompleted }.forEach {
            it.failReason = msg
            it.protectedRun.complete(false)
            it.staged.cancel()
            queue.done(it)
            CrashLog.error(app, "Share action not started", IllegalStateException(msg))
            notifyDone(it.id, "Couldn't start: ${it.title}", msg, null)
        }
        publish()
    }

    /**
     * What "Couldn't start" says. Only Android's own background-start refusal is helped by
     * opening the app; anything else (like build 78's InvalidForegroundServiceTypeException)
     * is the app's bug, so it says that instead of sending you round in circles.
     */
    fun startFailureMessage(why: String?): String {
        val detail = why?.let { " ($it)" } ?: ""
        return if (why != null && why.startsWith("ForegroundServiceStartNotAllowedException"))
            "Android didn't allow SpeechKit 404 to start background work just now$detail. " +
                "Open the app once, then share it again."
        else
            "SpeechKit 404 couldn't start its background work because of a bug in the app$detail. " +
                "Opening the app won't fix this one. Tap the status strip under the top bar, then Copy diagnostics, and send that in a bug report."
    }

    /** One line for Copy diagnostics. */
    fun status(): String {
        val it = currentItem ?: return "Share jobs: none running, ${queue.size} waiting"
        val idle = (android.os.SystemClock.elapsedRealtime() - it.lastActivity) / 1000
        return "Share job: ${it.kind.name.lowercase()} \"${it.title}\", phase ${it.phase.name.lowercase()}, " +
            "${if (pct >= 0) "$pct%" else "no %"}, last output ${idle}s ago: ${it.lastLine.take(120)}; ${queue.size} in queue"
    }

    private fun stagedDir(ctx: Context) = File(ctx.cacheDir, "staged")

    /** Called by the service with the router's intent. Returns quickly; any file copy runs on IO. */
    fun enqueue(ctx: Context, intent: Intent) {
        val kind = runCatching { Kind.valueOf(intent.getStringExtra(EXTRA_KIND) ?: "") }.getOrNull() ?: return
        val url = intent.getStringExtra(EXTRA_URL)
        val uri = intent.data
        if (url == null && uri == null) return
        val item = Item(ids.incrementAndGet(), kind, url, uri, if (url != null) "YouTube video" else displayName(ctx, uri!!))
        when (val r = queue.offer(item)) {
            is JobQueue.Offer.Full -> { toast(ctx, "SpeechKit 404 is busy with $CAP items. Try again in a moment."); return }
            is JobQueue.Offer.Duplicate -> { toast(ctx, "That's already in the queue."); return }
            is JobQueue.Offer.Accepted -> if (r.position > 1) toast(ctx, "Queued (${r.position} in line)")
        }
        if (uri != null) {
            // Copy now, while the grant from the sharing app is certainly alive.
            scope.launch(Dispatchers.IO) {
                runCatching { stage(ctx, uri, item) }
                    .onSuccess { item.staged.complete(it) }
                    .onFailure { item.staged.completeExceptionally(it) }
            }
        }
        publish()
        channel.trySend(item)
    }

    /** The notification's Cancel: stop the running item and drop the rest. */
    fun cancelAll(reason: String? = null) {
        val dropped = queue.clear()
        dropped.forEach { it.staged.cancel(); it.protectedRun.complete(false) }
        YouTube.cancel(YouTube.BG_PROC)
        current?.cancel()
        runCatching { stagedDir(app).deleteRecursively() }
        publish()
        if (reason != null && dropped.isNotEmpty()) {
            val first = dropped.first()
            val more = if (dropped.size > 1) " ${dropped.size - 1} more waiting were dropped too." else ""
            notifyDone(first.id, "Stopped: ${first.title}", reason + more, null)
        }
    }

    private suspend fun run(item: Item) {
        // Cancelled while waiting: skip.
        if (queue.snapshot().none { it === item }) return
        // Start only once the foreground service is protecting the work (see foregroundResult).
        val ok = withTimeoutOrNull(20_000) { item.protectedRun.await() }
        if (ok != true) {
            // foregroundResult already told the user when it was refused; this is the timeout.
            if (queue.snapshot().any { it === item }) {
                queue.done(item)
                val why = item.failReason ?: "Android didn't start the background service in time. Open SpeechKit 404 once, then share it again."
                CrashLog.error(app, "Share action not started", IllegalStateException(why))
                notifyDone(item.id, "Couldn't start: ${item.title}", why, null)
                publish()
            }
            return
        }
        currentItem = item
        pct = -1
        item.touch()
        val dir = File(app.cacheDir, "jobs/${item.id}")
        JobMarkers.write(dir, item.id, item.kind.name, item.title, item.url)
        publish()
        val started = android.os.SystemClock.elapsedRealtime()
        val job = scope.launch {
            try {
                when (item.kind) {
                    Kind.TRANSCRIBE -> transcribe(item)
                    Kind.MP3 -> mp3(item)
                    Kind.VIDEO -> video(item)
                }
            } catch (t: Throwable) {
                val reason = item.failReason
                when {
                    reason != null -> {
                        CrashLog.error(app, "Share action ${item.kind.name.lowercase()} stopped", IllegalStateException(reason, t))
                        notifyDone(item.id, "Couldn't finish: ${item.title}", reason, null)
                    }
                    // Cancelled by the user (Cancel kills yt-dlp, which throws its own exception).
                    t is CancellationException || !currentCoroutineContext().isActive -> Unit
                    else -> {
                        CrashLog.error(app, "Share action ${item.kind.name.lowercase()}", t)
                        val why = if (item.url != null) YouTube.explain(t) else (t.message ?: t.javaClass.simpleName)
                        notifyDone(item.id, "Couldn't finish: ${item.title}", why.take(300), null)
                    }
                }
            } finally {
                runCatching { File(stagedDir(app), "${item.id}").deleteRecursively() }
                runCatching { dir.deleteRecursively() }
            }
        }
        current = job
        // Watchdog: a download that goes quiet, or a job that runs for hours, is stopped and reported.
        val watch = scope.launch {
            while (isActive && job.isActive) {
                delay(10_000)
                val why = Watchdog.verdict(android.os.SystemClock.elapsedRealtime(), started, item.lastActivity, item.phase, item.downloading)
                if (why != null && job.isActive) {
                    item.failReason = why
                    YouTube.cancel(YouTube.BG_PROC)
                    job.cancel()
                    break
                }
            }
        }
        job.join()
        watch.cancel()
        current = null
        currentItem = null
        queue.done(item)
        publish()
    }

    // ---------------------------------------------------------------- the three jobs

    private suspend fun source(item: Item, audioOnly: Boolean, share: Float): File {
        val url = item.url ?: return item.staged.await()
        if (!YouTube.isReady) YouTube.init(app)
        item.touch()
        val checked = YouTube.updateIfStale(app)
        item.touch()
        // The jobs folder also holds the job marker, so downloads go one level down.
        val dir = File(app.cacheDir, "jobs/${item.id}/dl")
        // Save video follows Clip's quality picker; "Audio only" there makes no sense for a video file.
        val q = com.uni404.speechkit.data.Prefs(app).clipQuality.let { if (it == YouTube.Quality.AUDIO) YouTube.Quality.P1080 else it }
        if (!audioOnly) item.quality = q.name
        fun once(): YouTube.Result {
            val yt = YtProgress()
            var spaceChecked = false
            val progress: (Float, String) -> Unit = { _, line ->
                item.touch()
                item.lastLine = line
                val changed = yt.feed(line)
                var relabel = false
                if (item.phase != yt.phase) { item.phase = yt.phase; relabel = true }
                yt.title?.let { t ->
                    if (t != item.title) {
                        // The real title, as soon as yt-dlp prints it (build 71 waited for the end).
                        item.title = t; relabel = true
                        JobMarkers.updateTitle(File(app.cacheDir, "jobs/${item.id}"), t)
                    }
                }
                if (relabel) publish()
                if (!audioOnly && !spaceChecked && yt.sizeKnownOrNa && line.startsWith("SIZES=")) {
                    spaceChecked = true
                    val need = Watchdog.spaceNeeded(yt.sizeBytes)
                    val free = runCatching { android.os.StatFs(app.cacheDir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
                    if (free < need) {
                        item.failReason = "Not enough free space: this video needs about %.1f GB free and the phone has %.1f GB. Try 720p in Clip's quality picker, or free up space."
                            .format(need / 1e9, free / 1e9)
                        YouTube.cancel(YouTube.BG_PROC)
                    }
                }
                if (changed) setPct(if (yt.fraction < 0f) -1 else (yt.fraction * share * 100).toInt())
            }
            item.downloading = true
            try {
                return if (audioOnly) YouTube.downloadAudio(app, url, YouTube.BG_PROC, dir, progress)
                else YouTube.downloadMedia(app, url, q, dir, YouTube.BG_PROC, progress)
            } finally {
                item.downloading = false
                item.phase = YtProgress.Phase.POST
                item.touch()
            }
        }
        val res = try { once() } catch (first: Throwable) {
            // As in the app: YouTube may have changed; update yt-dlp once and retry.
            if (first is CancellationException || checked || item.failReason != null || !currentCoroutineContext().isActive) throw first
            runCatching { YouTube.update(app) }
            item.phase = YtProgress.Phase.DOWNLOAD
            once()
        }
        item.title = res.title
        publish()
        return res.file
    }

    private suspend fun transcribe(item: Item) {
        check(Models.isInstalled(app, Models.PARAKEET) && Models.isInstalled(app, Models.VAD)) {
            "The speech models aren't downloaded yet. Open SpeechKit 404 once to set it up."
        }
        val input = source(item, audioOnly = true, share = 0.3f)
        val engine = SpeechKitApp.engine(app)
        val segs = ArrayList<Segment>()
        val job = currentCoroutineContext()[Job]
        val tr = Transcriber(engine) { synchronized(segs) { segs.add(it) }; item.touch() }
        try {
            val base = if (item.url != null) 30 else 0
            AudioDecoder.decodePath(
                input.absolutePath,
                isCancelled = { job?.isActive == false },
                onProgress = { f -> item.touch(); setPct(base + (f * (100 - base)).toInt()) },
            ) { tr.accept(it) }
            if (job?.isActive == false) throw CancellationException()
            tr.finish()
        } catch (t: Throwable) {
            tr.cancel(); throw t
        }
        val text = synchronized(segs) { TextFormat.paragraphs(segs.toList()) }
        check(text.isNotBlank()) { "No speech found. Parakeet only understands English." }
        // Saved first, so Copy, Open and Share only ever carry the History id, never the text.
        val saved = SpeechKitApp.history(app).add(if (item.url != null) "youtube" else "file", item.title, text)
            ?: error("Couldn't save the transcript")
        notifyDone(item.id, "Transcript ready: ${item.title}", text.take(140), saved.id)
    }

    private suspend fun mp3(item: Item) {
        val input = source(item, audioOnly = true, share = 0.6f)
        val out = File(app.cacheDir, "jobs/${item.id}/out.mp3").apply { parentFile?.mkdirs(); delete() }
        setPct(if (item.url != null) 70 else 10)
        withContext(Dispatchers.IO) {
            Exporter.ffmpeg(app, listOf("-i", input.absolutePath, "-vn", "-codec:a", "libmp3lame", "-b:a", "192k", out.absolutePath))
        }
        item.touch()
        val saved = withContext(Dispatchers.IO) { ClipTools.publish(app, out, Links.fileName(item.title, "mp3"), ClipOut.MP3) }
        remember(item, saved)
        notifyDone(item.id, "MP3 saved: ${item.title}", "Saved to ${saved.where}. Tap to open it in Clip.", null, saved)
    }

    private suspend fun video(item: Item) {
        val input = source(item, audioOnly = false, share = 0.95f)
        setPct(97)
        item.touch()
        val saved = withContext(Dispatchers.IO) { ClipTools.publish(app, input, Links.fileName(item.title, "mp4"), ClipOut.MP4) }
        remember(item, saved)
        notifyDone(item.id, "Video saved: ${item.title}", "Saved to ${saved.where}. Tap to open it in Clip.", null, saved)
    }

    // ---------------------------------------------------------------- helpers

    private fun setPct(p: Int) {
        val v = p.coerceIn(-1, 100)
        if (v != pct) { pct = v; publish() }
    }

    private fun publish() {
        val running = currentItem
        val n = queue.size
        val label = when {
            n == 0 -> null
            running == null -> "Starting…"
            queue.batchTotal > 1 -> "${verb(running)} ${queue.runningNumber} of ${queue.batchTotal} · ${running.title}"
            else -> "${verb(running)} · ${running.title}"
        }
        SessionWork.updateJobs(n, label, if (running == null) -1 else pct, (running ?: queue.snapshot().firstOrNull())?.kind?.processing ?: false)
    }

    /** The link and quality, which the phone's media library doesn't keep, for History → Media. */
    private fun remember(item: Item, saved: ClipTools.Published) {
        val id = com.uni404.speechkit.data.MediaLibrary.mediaIdOf(saved.uri) ?: return
        runCatching {
            SpeechKitApp.mediaIndex(app).putSaved(
                com.uni404.speechkit.data.MediaIndex.Saved(id, item.url, item.title, item.quality, "share", System.currentTimeMillis())
            )
        }
    }

    private fun verb(i: Item) = when {
        i.kind == Kind.VIDEO && i.phase == YtProgress.Phase.POST -> "Finishing video"
        i.kind == Kind.MP3 && i.phase == YtProgress.Phase.POST && i.url != null -> "Converting to MP3"
        else -> i.kind.verb
    }

    private fun stage(ctx: Context, uri: Uri, item: Item): File {
        val dir = File(stagedDir(ctx), "${item.id}").apply { mkdirs() }
        val ext = displayName(ctx, uri).substringAfterLast('.', "").takeIf { it.length in 1..5 } ?: "bin"
        val dst = File(dir, "source.$ext")
        val input = ctx.contentResolver.openInputStream(uri) ?: error("Couldn't open the shared file")
        input.use { i -> dst.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
        return dst
    }

    private fun displayName(ctx: Context, uri: Uri): String = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment ?: "Shared file"

    private fun toast(ctx: Context, msg: String) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            android.widget.Toast.makeText(ctx.applicationContext, msg, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun channel(nm: NotificationManager) {
        if (Build.VERSION.SDK_INT < 26 || nm.getNotificationChannel(CHANNEL_DONE) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_DONE, "Finished share actions", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "A transcript, MP3 or video from a share action is ready."
                setSound(null, null)
            }
        )
    }

    /**
     * One notification per finished item. Its buttons carry only the History id (never the
     * text, which can be far too big for a notification), with request codes keyed off it so
     * several finished notifications never overwrite each other's buttons.
     */
    private fun notifyDone(itemId: Long, title: String, text: String, historyId: Long?, media: ClipTools.Published? = null) {
        val nm = app.getSystemService(NotificationManager::class.java) ?: return
        channel(nm)
        val rc = ((historyId ?: itemId) % 1_000_000).toInt()
        val body = Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        when {
            historyId != null -> body.setAction(ACTION_OPEN_HISTORY).putExtra(EXTRA_HISTORY_ID, historyId)
            // A saved video or MP3: tapping opens that file in Clip.
            media != null -> body.setAction(ACTION_OPEN_MEDIA).setDataAndType(media.uri, media.mime)
                .putExtra(EXTRA_TITLE, title.substringAfter(": ", title))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            else -> body.setAction(Intent.ACTION_MAIN)
        }
        val open = PendingIntent.getActivity(app, rc * 4, body, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b = NotificationCompat.Builder(app, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_stat_session)
            .setContentTitle(title.take(120))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
        if (historyId != null) {
            val copy = PendingIntent.getBroadcast(
                app, rc * 4 + 1,
                Intent(app, CopyReceiver::class.java).setAction(CopyReceiver.ACTION_COPY).putExtra(EXTRA_HISTORY_ID, historyId)
                    .putExtra(CopyReceiver.EXTRA_NOTIFICATION, rc),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val share = PendingIntent.getActivity(
                app, rc * 4 + 2,
                Intent(app, MainActivity::class.java).setAction(ACTION_SHARE_HISTORY).putExtra(EXTRA_HISTORY_ID, historyId)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            b.addAction(0, "Copy", copy).addAction(0, "Open", open).addAction(0, "Share", share)
        } else if (media != null) {
            val folder = PendingIntent.getActivity(
                app, rc * 4 + 3,
                Intent(app, OpenFolderActivity::class.java).putExtra(OpenFolderActivity.EXTRA_VIDEO, media.video)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val send = Intent(Intent.ACTION_SEND).setType(media.mime).putExtra(Intent.EXTRA_STREAM, media.uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = android.content.ClipData.newRawUri("", media.uri)
            val share = PendingIntent.getActivity(
                app, rc * 4 + 2,
                Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            b.addAction(0, "Open folder", folder).addAction(0, "Share", share)
        }
        runCatching { nm.notify(NOTIF_BASE + rc, b.build()) }
    }

    const val ACTION_OPEN_HISTORY = "com.uni404.speechkit.OPEN_HISTORY"
    const val ACTION_SHARE_HISTORY = "com.uni404.speechkit.SHARE_HISTORY"
    const val ACTION_OPEN_MEDIA = "com.uni404.speechkit.OPEN_MEDIA"
    const val EXTRA_TITLE = "title"
    const val EXTRA_HISTORY_ID = "history_id"
    const val NOTIF_BASE = 10_000
}
