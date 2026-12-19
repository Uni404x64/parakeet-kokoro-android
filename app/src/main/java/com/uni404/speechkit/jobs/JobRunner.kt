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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
        val key get() = "${kind.name}:${url ?: source}"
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
    val busy: Boolean get() = currentItem != null
    @Volatile private var pct = -1

    /** From SpeechKitApp.onCreate: start the worker and drop staged files a killed run left behind. */
    fun init(ctx: Context) {
        app = ctx.applicationContext
        runCatching { stagedDir(app).deleteRecursively() }
        runCatching { File(app.cacheDir, "jobs").deleteRecursively() }
        scope.launch { for (item in channel) run(item) }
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
        dropped.forEach { it.staged.cancel() }
        YouTube.cancel(YouTube.BG_PROC)
        current?.cancel()
        runCatching { stagedDir(app).deleteRecursively() }
        publish()
        if (reason != null && dropped.isNotEmpty()) notifyDone(dropped.first().id, "Stopped", reason, null)
    }

    private suspend fun run(item: Item) {
        // Cancelled while waiting: skip.
        if (queue.snapshot().none { it === item }) return
        currentItem = item
        pct = -1
        publish()
        val job = scope.launch {
            try {
                when (item.kind) {
                    Kind.TRANSCRIBE -> transcribe(item)
                    Kind.MP3 -> mp3(item)
                    Kind.VIDEO -> video(item)
                }
            } catch (t: Throwable) {
                if (t is CancellationException) return@launch
                CrashLog.error(app, "Share action ${item.kind.name.lowercase()}", t)
                val why = if (item.url != null) YouTube.explain(t) else (t.message ?: t.javaClass.simpleName)
                notifyDone(item.id, "Couldn't finish: ${item.title}", why.take(300), null)
            } finally {
                runCatching { File(stagedDir(app), "${item.id}").deleteRecursively() }
                runCatching { File(app.cacheDir, "jobs/${item.id}").deleteRecursively() }
            }
        }
        current = job
        job.join()
        current = null
        currentItem = null
        queue.done(item)
        publish()
    }

    // ---------------------------------------------------------------- the three jobs

    private suspend fun source(item: Item, audioOnly: Boolean, share: Float): File {
        val url = item.url ?: return item.staged.await()
        if (!YouTube.isReady) YouTube.init(app)
        val checked = YouTube.updateIfStale(app)
        val dir = File(app.cacheDir, "jobs/${item.id}")
        val progress: (Float, String) -> Unit = { p, _ -> setPct(if (p <= 0f) -1 else (p * share * 100).toInt()) }
        fun once() = if (audioOnly) YouTube.downloadAudio(app, url, YouTube.BG_PROC, dir, progress)
        else YouTube.downloadMedia(app, url, YouTube.Quality.P1080, dir, YouTube.BG_PROC, progress)
        val res = try { once() } catch (first: Throwable) {
            // As in the app: YouTube may have changed; update yt-dlp once and retry.
            if (first is CancellationException || checked) throw first
            runCatching { YouTube.update(app) }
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
        val tr = Transcriber(engine) { synchronized(segs) { segs.add(it) } }
        try {
            val base = if (item.url != null) 30 else 0
            AudioDecoder.decodePath(
                input.absolutePath,
                isCancelled = { job?.isActive == false },
                onProgress = { f -> setPct(base + (f * (100 - base)).toInt()) },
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
        val where = withContext(Dispatchers.IO) { ClipTools.publish(app, out, Links.fileName(item.title, "mp3"), ClipOut.MP3) }
        notifyDone(item.id, "MP3 saved: ${item.title}", "Saved to $where", null)
    }

    private suspend fun video(item: Item) {
        val input = source(item, audioOnly = false, share = 0.95f)
        val where = withContext(Dispatchers.IO) { ClipTools.publish(app, input, Links.fileName(item.title, "mp4"), ClipOut.MP4) }
        notifyDone(item.id, "Video saved: ${item.title}", "Saved to $where", null)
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
            queue.batchTotal > 1 -> "${running.kind.verb} ${queue.runningNumber} of ${queue.batchTotal} · ${running.title}"
            else -> "${running.kind.verb} · ${running.title}"
        }
        SessionWork.updateJobs(n, label, if (running == null) -1 else pct, running?.kind?.processing ?: true)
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
    private fun notifyDone(itemId: Long, title: String, text: String, historyId: Long?) {
        val nm = app.getSystemService(NotificationManager::class.java) ?: return
        channel(nm)
        val rc = ((historyId ?: itemId) % 1_000_000).toInt()
        val open = PendingIntent.getActivity(
            app, rc * 4,
            Intent(app, MainActivity::class.java).setAction(if (historyId != null) ACTION_OPEN_HISTORY else Intent.ACTION_MAIN)
                .putExtra(EXTRA_HISTORY_ID, historyId ?: -1L)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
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
        }
        runCatching { nm.notify(NOTIF_BASE + rc, b.build()) }
    }

    const val ACTION_OPEN_HISTORY = "com.uni404.speechkit.OPEN_HISTORY"
    const val ACTION_SHARE_HISTORY = "com.uni404.speechkit.SHARE_HISTORY"
    const val EXTRA_HISTORY_ID = "history_id"
    const val NOTIF_BASE = 10_000
}
