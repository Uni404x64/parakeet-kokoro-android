package com.uni404.speechkit.edge

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.uni404.speechkit.CrashLog
import com.uni404.speechkit.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Holds the mic for the Edge Drawer while it dictates: Android only lets an app record with the
 * screen on another app if a microphone foreground service is running. It records nothing
 * itself (the Edge Drawer does); it only keeps that permission alive, with a "Listening"
 * notification and Stop. Started on the tap; if Android refuses that, [EdgeMicActivity]
 * starts it from an invisible screen for a moment.
 */
class EdgeMicService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            SpeechKitEdgeService.instance?.stopFromNotification()
            return START_NOT_STICKY
        }
        val ok = try {
            channel()
            val n = notification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(NOTIF_ID, n)
            running = true
            lastError = null
            true
        } catch (e: Exception) {
            lastError = e.javaClass.simpleName + (e.message?.let { ": " + it.take(160) } ?: "")
            CrashLog.error(this, "Edge Drawer mic service refused", e)
            // After startForegroundService(), Android kills the whole app if the service stops
            // without ever calling startForeground(). The mic type was refused, so satisfy that
            // rule with dataSync (no mic rules apply to it) and step straight back out.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) runCatching {
                startForeground(NOTIF_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                stopForeground(STOP_FOREGROUND_REMOVE)
            }.onFailure { CrashLog.error(this, "Edge Drawer mic service fallback", it) }
            stopSelf(startId)
            false
        }
        pending?.complete(ok)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    private fun channel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Edge Drawer dictation", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shows while the Edge Drawer is listening."
                    setSound(null, null)
                },
            )
        }
    }

    private fun notification(): Notification {
        val stop = PendingIntent.getService(
            this, 0, Intent(this, EdgeMicService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_session)
            .setContentTitle("SpeechKit 404 is listening")
            .setContentText("Edge Drawer dictation")
            .setOngoing(true)
            .setSilent(true)
            .setUsesChronometer(true)
            .setWhen(System.currentTimeMillis())
            .addAction(0, "Stop", stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val CHANNEL = "edge_dictation"
        private const val NOTIF_ID = 405
        private const val ACTION_STOP = "com.uni404.speechkit.EDGE_STOP"

        @Volatile var running = false; private set
        /** Why the last start failed, for Copy diagnostics. */
        @Volatile var lastError: String? = null; private set
        @Volatile private var pending: CompletableDeferred<Boolean>? = null

        /** Starts the service from [ctx]; true once it's in the foreground, false if Android refused. */
        suspend fun start(ctx: Context): Boolean {
            if (running) return true
            val d = CompletableDeferred<Boolean>()
            pending = d
            try {
                ctx.startForegroundService(Intent(ctx, EdgeMicService::class.java))
            } catch (e: Exception) {
                lastError = e.javaClass.simpleName + (e.message?.let { ": " + it.take(160) } ?: "")
                CrashLog.error(ctx, "Edge Drawer mic service didn't start", e)
                pending = null
                return false
            }
            return (withTimeoutOrNull(3000) { d.await() } ?: false).also { pending = null }
        }

        /** Start it from the invisible screen instead (an activity on screen always may). */
        suspend fun startViaScreen(ctx: Context): Boolean {
            if (running) return true
            val d = CompletableDeferred<Boolean>()
            pending = d
            val launched = runCatching {
                ctx.startActivity(
                    Intent(ctx, EdgeMicActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS),
                )
            }.onFailure { CrashLog.error(ctx, "Edge Drawer mic screen didn't open", it) }.isSuccess
            if (!launched) { pending = null; return false }
            return (withTimeoutOrNull(4000) { d.await() } ?: false).also { pending = null }
        }

        fun stop(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, EdgeMicService::class.java)) }
            running = false
        }

        fun status(): String = "Edge mic service: ${if (running) "running" else "stopped"}" +
            (lastError?.let { ", last refusal $it" } ?: "")
    }
}

/** Invisible for a moment: starts [EdgeMicService] while an app screen is up, then closes. */
class EdgeMicActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { startForegroundService(Intent(this, EdgeMicService::class.java)) }
            .onFailure { CrashLog.error(this, "Edge Drawer mic screen", it) }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
