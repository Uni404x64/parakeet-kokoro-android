package com.uni404.speechkit

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * What is running right now that has to survive a locked screen or a switch to another app.
 * The view model owns the work (Transcriber, Player, downloads) and publishes this; the
 * service only keeps the process in the foreground, holds a wake lock and shows the
 * notification. Nothing here keeps running after the app is swiped out of Recents.
 */
object SessionWork {
    data class Work(
        val mic: Boolean = false,
        val play: Boolean = false,
        val download: Boolean = false,
        /** A call or another app has taken the mic; recording resumes when it's handed back. */
        val micSilenced: Boolean = false,
        /** 0..100 for the download notification, or -1 while unknown. */
        val downloadPct: Int = -1,
        /** Share-action jobs waiting or running (from JobRunner, not the view model). */
        val jobs: Int = 0,
        /** Like "Transcribing 2 of 3 · title". */
        val jobLabel: String? = null,
        /** 0..100 for the running job, or -1 while unknown. */
        val jobPct: Int = -1,
        /** The running job transcribes or converts (mediaProcessing) rather than only downloads (dataSync). */
        val jobProcessing: Boolean = false,
    ) {
        val any get() = mic || play || download || jobs > 0
        val canStop get() = mic || play
    }

    private val _state = MutableStateFlow(Work())
    val state: StateFlow<Work> = _state
    // The view model's part and the background jobs' part, merged into [state].
    private var appPart = Work()
    private var jobPart = Work()

    @Synchronized
    private fun publish() {
        _state.value = appPart.copy(
            jobs = jobPart.jobs, jobLabel = jobPart.jobLabel, jobPct = jobPart.jobPct, jobProcessing = jobPart.jobProcessing,
        )
    }

    /** From JobRunner: the share-action queue changed. It never starts the service (the router does). */
    @Synchronized
    fun updateJobs(jobs: Int, label: String?, pct: Int, processing: Boolean) {
        jobPart = Work(jobs = jobs, jobLabel = label, jobPct = pct, jobProcessing = processing)
        publish()
    }

    /** The notification's Stop button. Set by the view model. */
    @Volatile var onStop: (() -> Unit)? = null
    /** The app was swiped out of Recents: save what's in progress, then stop. */
    @Volatile var onTaskRemoved: (() -> Unit)? = null

    /** Set by MainActivity: a session only ever starts the service from the screen (Android's rule for the mic). */
    @Volatile var appVisible = false

    @Synchronized
    fun update(ctx: Context, w: Work) {
        appPart = w
        publish()
        if (w.any && appVisible && !SpeechForegroundService.running) {
            runCatching {
                ContextCompat.startForegroundService(ctx, Intent(ctx, SpeechForegroundService::class.java))
            }.onFailure { Log.w("SpeechKit", "foreground service didn't start", it) }
        }
    }
}

/**
 * Foreground service for dictation (microphone), Kokoro playback (mediaPlayback) and model
 * downloads (dataSync). It passes only the types of what is actually running, so dataSync's
 * time limit never applies to recording or playback, and stops itself the moment nothing is.
 */
class SpeechForegroundService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null
    private var types = -1
    private var startedAt = 0L
    private var startedFor = SessionWork.Work()
    /** onStartCommand has run, so startForeground() may be called and the service may stop. */
    private var started = false
    /** startForeground() succeeded and stopForeground() hasn't run: only then is notification 404 ours to update. */
    private var foreground = false
    private var collector: Job? = null
    private var lastStartId = 0
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        channel()
        ensureCollector()
    }

    /**
     * Follows SessionWork.state. At most about two updates a second while a share job reports
     * progress: Android drops a package's notification updates above ~5 a second.
     */
    private fun ensureCollector() {
        if (collector?.isActive == true) return
        collector = scope.launch {
            SessionWork.state.collect { w ->
                if (started) render(w)
                if (w.jobs > 0 && w.any) delay(500)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if (intent?.action == ACTION_STOP) {
            SessionWork.onStop?.invoke()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_CANCEL_JOBS) {
            // Older notifications' Cancel (build 71 and before). New ones use JobCancelReceiver.
            com.uni404.speechkit.jobs.JobRunner.cancelAll("You cancelled it.")
            if (!foreground) {
                // Started just for the Cancel: nothing of ours is showing, so tidy up and go.
                cancelNotification()
                stopSelf(startId)
            }
            return START_NOT_STICKY
        }
        val enqueue = intent?.action == com.uni404.speechkit.jobs.JobRunner.ACTION_ENQUEUE
        if (enqueue) {
            // From the share router: the intent carries the link or the file (with a read grant
            // that lasts while this service runs). JobRunner copies a file right away.
            com.uni404.speechkit.jobs.JobRunner.enqueue(this, intent!!)
        }
        started = true
        ensureCollector()
        val w = SessionWork.state.value
        if (w.any) {
            // Android kills the whole app if startForeground() never happens after
            // startForegroundService(). If the real types are refused, satisfy that rule with
            // the least demanding type and step aside; the app's own work carries on in the app,
            // and share jobs are told and stopped (they would hang without the service).
            val wasForeground = foreground
            val ok = render(w, force = true)
            if (w.jobs > 0) com.uni404.speechkit.jobs.JobRunner.foregroundResult(ok || wasForeground, lastRefusal)
            if (!ok && !wasForeground) {
                if (typesFor(w) != dataSyncType()) goForeground(notification(w), dataSyncType())
                shutdown()
            }
        } else {
            // Everything ended between the start request and now. Android still requires one
            // startForeground() after startForegroundService(), so post briefly and leave.
            goForeground(notification(SessionWork.Work(download = true)), dataSyncType())
            shutdown()
        }
        return START_NOT_STICKY
    }

    /** Shows [w]; returns false only if a forced startForeground() was refused. */
    private fun render(w: SessionWork.Work, force: Boolean = false): Boolean {
        if (!w.any) { shutdown(); return true }
        val kind = (if (w.mic) 1 else 0) or (if (w.play) 2 else 0) or (if (w.download) 4 else 0)
        val oldKind = (if (startedFor.mic) 1 else 0) or (if (startedFor.play) 2 else 0) or (if (startedFor.download) 4 else 0)
        if (startedAt == 0L || kind != oldKind) startedAt = System.currentTimeMillis()
        val n = notification(w)
        val t = typesFor(w)
        var ok = true
        if (force || t != types) {
            // A new set of jobs: tell Android exactly which kinds of work are running. If it
            // refuses, post nothing ourselves: a plain notify() of 404 without the service
            // behind it was build 71's stuck "Downloading video" notification.
            if (!goForeground(n, t)) { if (foreground) notify(n); if (force) ok = false }
        } else notify(n)
        startedFor = w
        if (ok || foreground) holdWakeLock()
        return ok
    }

    /** Only the types that are active; dataSync is never mixed in with recording or playback. */
    private fun typesFor(w: SessionWork.Work): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        var t = 0
        if (w.mic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (w.play) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        if (t == 0 && w.jobs > 0) {
            // Transcribing or converting is media processing (Android 15+); a plain download,
            // or any job on older Android, is dataSync.
            t = if (w.jobProcessing && Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
        if (t == 0 && w.download) t = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        return t
    }

    private fun dataSyncType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0

    /** Why the last startForeground() was refused, for the share job's message and diagnostics. */
    private var lastRefusal: String? = null

    private fun goForeground(n: Notification, t: Int): Boolean = try {
        ServiceCompat.startForeground(this, NOTIF_ID, n, t)
        types = t
        foreground = true
        foregroundNow = true
        lastRefusal = null
        lastEvent = "in the foreground as ${typeName(t)}"
        true
    } catch (e: Exception) {
        // e.g. Android refusing a type change while the app is in the background; the
        // service keeps its current types, so the work carries on. Logged for Copy diagnostics,
        // since build 71 only logged it where nobody could see it.
        lastRefusal = e.javaClass.simpleName + (e.message?.let { ": " + it.take(160) } ?: "")
        lastEvent = "startForeground(${typeName(t)}) refused: $lastRefusal"
        CrashLog.error(this, "Foreground service refused (${typeName(t)}, was foreground $foreground)", e)
        false
    }

    /** Updates notification 404 only while it's the service's own foreground notification. */
    private fun notify(n: Notification) {
        if (!foreground) return
        runCatching { getSystemService(NotificationManager::class.java).notify(NOTIF_ID, n) }
    }

    private fun cancelNotification() {
        runCatching { getSystemService(NotificationManager::class.java).cancel(NOTIF_ID) }
    }

    private fun typeName(t: Int): String = when {
        t == 0 -> "none"
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q -> "$t"
        else -> buildList {
            if (t and ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC != 0) add("dataSync")
            if (t and ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK != 0) add("mediaPlayback")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && t and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE != 0) add("microphone")
            if (Build.VERSION.SDK_INT >= 35 && t and ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING != 0) add("mediaProcessing")
        }.joinToString("|").ifEmpty { "$t" }
    }

    private fun holdWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java) ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SpeechKit404:session").apply {
            setReferenceCounted(false)
            // Upper bound in case something goes badly wrong; normal stops release it at once.
            acquire(12 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        runCatching { wakeLock?.let { if (it.isHeld) it.release() } }
        wakeLock = null
    }

    /**
     * Stop and take notification 404 down for good. Order matters: the state collector goes
     * first, so no late update can re-post 404 after the service has left the foreground;
     * then stopForeground and an explicit cancel; a second cancel shortly after is only a
     * safety net for an update Android was still processing.
     */
    private fun shutdown() {
        collector?.cancel()
        collector = null
        releaseWakeLock()
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        foreground = false
        foregroundNow = false
        types = -1
        cancelNotification()
        val nm = getSystemService(NotificationManager::class.java)
        main.postDelayed({ if (!foregroundNow) runCatching { nm?.cancel(NOTIF_ID) } }, 750)
        // stopSelf(id): if another start came in meanwhile, the service stays for it.
        if (!stopSelfResult(lastStartId)) ensureCollector()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Only the app's own task. The share router's invisible task also ends right after a
        // share, and Android reports that here too; treating it as a swipe-away would stop
        // dictation or read-aloud running in the app.
        val own = rootIntent?.component?.className == MainActivity::class.java.name
        lastEvent = "task removed (${rootIntent?.component?.shortClassName ?: "?"}, app's own: $own)"
        if (own) {
            // Swiped out of Recents: save the transcript so far, stop everything, leave nothing running.
            runCatching { SessionWork.onTaskRemoved?.invoke() }
            // Share-action jobs were started from another app and don't belong to the swiped task:
            // they finish, and the service stops by itself after them.
            if (SessionWork.state.value.jobs == 0) shutdown()
        }
        super.onTaskRemoved(rootIntent)
    }

    /** Android 15 time limit (dataSync only, since that's the only time-limited type here). */
    override fun onTimeout(startId: Int, fgsType: Int) {
        lastEvent = "Android's time limit for ${typeName(fgsType)}"
        CrashLog.error(this, "Foreground service timeout", IllegalStateException("type ${typeName(fgsType)}"))
        com.uni404.speechkit.jobs.JobRunner.cancelAll("Android's daily background time limit was reached")
        shutdown()
    }

    override fun onDestroy() {
        running = false
        foregroundNow = false
        releaseWakeLock()
        scope.cancel()
        super.onDestroy()
    }

    private fun channel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Running sessions", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shows while dictation, read-aloud or a model download is running."
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
        )
    }

    private fun notification(w: SessionWork.Work): Notification {
        val mode = if (w.mic || (w.jobs > 0 && !w.play)) Mode.TEXT else Mode.SPEAK
        val open = PendingIntent.getActivity(
            this, 1,
            Intent(this, MainActivity::class.java)
                .setAction(ACTION_OPEN).putExtra(EXTRA_MODE, mode.name)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val jobsOnly = w.jobs > 0 && !w.canStop && !w.download
        val title = when {
            w.mic && w.micSilenced -> "Mic paused by a call or another app"
            w.mic && w.play -> "Listening… and reading aloud"
            w.mic -> "Listening…"
            w.play -> "Reading aloud…"
            w.download -> "Downloading models…"
            else -> w.jobLabel ?: "Working…"
        }
        val text = when {
            w.mic && w.micSilenced -> "Dictation carries on when the mic is free again."
            w.download && w.downloadPct >= 0 -> "Model download ${w.downloadPct}%"
            w.download && !w.canStop -> "Keeps going with the screen off."
            jobsOnly -> if (w.jobPct >= 0) "${w.jobPct}%" else "You can keep using other apps."
            w.jobs > 0 -> w.jobLabel
            else -> null
        }
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_session)
            .setContentTitle(title)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(if (w.canStop) NotificationCompat.CATEGORY_SERVICE else NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setWhen(startedAt.takeIf { it > 0 } ?: System.currentTimeMillis())
            .setShowWhen(true)
            .setUsesChronometer(true)
        if (text != null) b.setContentText(text)
        if (w.download && !w.canStop) b.setProgress(100, w.downloadPct.coerceAtLeast(0), w.downloadPct < 0)
        else if (jobsOnly) b.setProgress(100, w.jobPct.coerceAtLeast(0), w.jobPct < 0)
        if (w.canStop) {
            val stop = PendingIntent.getService(
                this, 2, Intent(this, SpeechForegroundService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            b.addAction(0, "Stop", stop)
        }
        if (w.jobs > 0) {
            // A broadcast: it works even if this service is gone (build 71's Cancel didn't).
            val cancel = PendingIntent.getBroadcast(
                this, 3,
                Intent(this, com.uni404.speechkit.jobs.JobCancelReceiver::class.java).setAction(com.uni404.speechkit.jobs.JobCancelReceiver.ACTION),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            b.addAction(0, if (w.jobs > 1) "Cancel all" else "Cancel", cancel)
        }
        return b.build()
    }

    companion object {
        @Volatile var running = false; private set
        /** The service is in the foreground right now (owns notification 404). */
        @Volatile var foregroundNow = false; private set
        /** The last notable service event, for Copy diagnostics. */
        @Volatile var lastEvent: String = "none"

        fun status(): String = "Foreground service: ${if (running) "running" else "stopped"}, " +
            "${if (foregroundNow) "in the foreground" else "not in the foreground"}; last event: $lastEvent"
        const val CHANNEL = "sessions"
        const val NOTIF_ID = 404
        const val ACTION_STOP = "com.uni404.speechkit.STOP_SESSION"
        const val ACTION_CANCEL_JOBS = "com.uni404.speechkit.CANCEL_JOBS"
        const val ACTION_OPEN = "com.uni404.speechkit.OPEN_SESSION"
        const val EXTRA_MODE = "mode"
    }
}
