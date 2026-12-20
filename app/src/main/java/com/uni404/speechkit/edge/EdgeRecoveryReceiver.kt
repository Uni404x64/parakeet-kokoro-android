package com.uni404.speechkit.edge

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.uni404.speechkit.R
import com.uni404.speechkit.jobs.CopyReceiver
import com.uni404.speechkit.jobs.JobRunner

/**
 * The "recovered dictation" notification after Android killed the app (or it crashed) mid
 * dictation: Copy puts the saved text on the clipboard, Continue starts dictating onto it.
 */
class EdgeRecoveryReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != ACTION_CONTINUE) return
        val id = intent.getLongExtra(JobRunner.EXTRA_HISTORY_ID, -1L)
        ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
        val svc = SpeechKitEdgeService.instance
        if (svc == null) {
            android.widget.Toast.makeText(ctx, "Turn on Edge Dictation to continue it.", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        svc.continueRecovered(id)
    }

    companion object {
        const val ACTION_CONTINUE = "com.uni404.speechkit.EDGE_CONTINUE"
        private const val CHANNEL = "edge_recovery"
        private const val NOTIF_ID = 4040

        fun notify(ctx: Context, historyId: Long, line: String) {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            runCatching {
                if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "Recovered dictations", NotificationManager.IMPORTANCE_DEFAULT).apply {
                        description = "A dictation the phone cut off, saved to History."
                    }
                )
            }
            val copy = PendingIntent.getBroadcast(
                ctx, 1,
                Intent(ctx, CopyReceiver::class.java).setAction(CopyReceiver.ACTION_COPY).putExtra(JobRunner.EXTRA_HISTORY_ID, historyId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val cont = PendingIntent.getBroadcast(
                ctx, 2,
                Intent(ctx, EdgeRecoveryReceiver::class.java).setAction(ACTION_CONTINUE).putExtra(JobRunner.EXTRA_HISTORY_ID, historyId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val n = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_session)
                .setContentTitle("Dictation recovered")
                .setContentText(line)
                .setStyle(NotificationCompat.BigTextStyle().bigText(line))
                .addAction(0, "Copy", copy)
                .addAction(0, "Continue", cont)
                .setAutoCancel(true)
                .build()
            runCatching { nm.notify(NOTIF_ID, n) }
        }
    }
}
