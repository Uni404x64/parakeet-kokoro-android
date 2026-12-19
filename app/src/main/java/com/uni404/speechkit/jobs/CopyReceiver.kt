package com.uni404.speechkit.jobs

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.uni404.speechkit.CrashLog
import com.uni404.speechkit.MainActivity
import com.uni404.speechkit.R
import com.uni404.speechkit.SpeechKitApp

/**
 * The Copy button on a finished-transcript notification. The notification only carries the
 * History id; the text is read here, on tap. Writing the clipboard from the background is
 * allowed; if the text is too big for it, a notification offers to open it in the app instead
 * (Android 12+ doesn't let a button like this open an activity directly).
 */
class CopyReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != ACTION_COPY) return
        val id = intent.getLongExtra(JobRunner.EXTRA_HISTORY_ID, -1L)
        val pending = goAsync()
        Thread {
            try {
                val item = runCatching { SpeechKitApp.history(ctx).all().firstOrNull { it.id == id } }.getOrNull()
                val main = android.os.Handler(android.os.Looper.getMainLooper())
                if (item == null) {
                    main.post { Toast.makeText(ctx, "That transcript isn't in History any more.", Toast.LENGTH_SHORT).show() }
                    return@Thread
                }
                val ok = runCatching {
                    val cm = ctx.getSystemService(ClipboardManager::class.java)
                    cm.setPrimaryClip(ClipData.newPlainText(item.title, item.text))
                }.onFailure { CrashLog.error(ctx, "Copy from notification", it) }.isSuccess
                if (ok) {
                    // Android 13+ shows its own "copied" note.
                    if (Build.VERSION.SDK_INT < 33) main.post { Toast.makeText(ctx, "Transcript copied", Toast.LENGTH_SHORT).show() }
                } else tooBig(ctx, id)
            } finally {
                pending.finish()
            }
        }.start()
    }

    private fun tooBig(ctx: Context, id: Long) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val rc = (id % 1_000_000).toInt()
        val open = PendingIntent.getActivity(
            ctx, rc * 4 + 3,
            Intent(ctx, MainActivity::class.java).setAction(JobRunner.ACTION_OPEN_HISTORY).putExtra(JobRunner.EXTRA_HISTORY_ID, id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(ctx, "jobs_done")
            .setSmallIcon(R.drawable.ic_stat_session)
            .setContentTitle("Too long to copy from here")
            .setContentText("Tap to open it in SpeechKit 404 and copy it there.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(JobRunner.NOTIF_BASE + rc, n) }
    }

    companion object {
        const val ACTION_COPY = "com.uni404.speechkit.COPY_HISTORY"
        const val EXTRA_NOTIFICATION = "notification"
    }
}
