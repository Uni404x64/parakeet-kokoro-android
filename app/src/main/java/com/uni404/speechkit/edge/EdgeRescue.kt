package com.uni404.speechkit.edge

import android.app.NotificationChannel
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
import androidx.core.app.NotificationManagerCompat
import com.uni404.speechkit.CrashLog
import com.uni404.speechkit.R
import java.io.File

/**
 * A cut-off dictation with History's "Save new" off: the words never go into History.
 * They wait in one private file instead, with a "Dictation cut off" notification whose tap
 * copies them (then the file goes). Swiping the notification away deletes the file, and so
 * does age: after 24 hours it's gone. A second cut-off dictation replaces the first. With
 * notifications off, the same line shows at the top of the Edge Drawer.
 */
object EdgeRescue {
    const val TITLE = "Dictation cut off"
    const val LINE = "Tap to copy what you said."
    const val MAX_AGE_MS = 24L * 3600 * 1000
    private const val CHANNEL = "edge_rescue"
    private const val NOTIF_ID = 4041

    private fun file(ctx: Context) = File(ctx.applicationContext.noBackupFilesDir, "edge-rescue.txt")

    /** First line the time it was saved, then the words. */
    internal fun encode(time: Long, text: String) = "$time\n$text"
    internal fun decode(raw: String): Pair<Long, String>? {
        val nl = raw.indexOf('\n')
        if (nl <= 0) return null
        val t = raw.substring(0, nl).toLongOrNull() ?: return null
        return t to raw.substring(nl + 1)
    }
    internal fun expired(savedAt: Long, now: Long) = now - savedAt > MAX_AGE_MS || savedAt > now + 60_000

    /** The waiting words, or null (an expired file is deleted). */
    fun read(ctx: Context): String? {
        val f = file(ctx)
        val d = runCatching { decode(f.readText()) }.getOrNull() ?: run { f.delete(); return null }
        if (expired(d.first, System.currentTimeMillis()) || d.second.isBlank()) { delete(ctx); return null }
        return d.second
    }

    /** Keeps [text] (replacing any earlier rescue) and says so. Returns true if a notification went up. */
    fun save(ctx: Context, text: String): Boolean {
        if (text.isBlank()) return false
        val f = file(ctx)
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(encode(System.currentTimeMillis(), text))
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        return notify(ctx)
    }

    fun delete(ctx: Context) {
        file(ctx).delete()
        runCatching { ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID) }
    }

    /** Notifications are on for the app and for this channel. */
    fun canNotify(ctx: Context): Boolean {
        if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return false
        val ch = ctx.getSystemService(NotificationManager::class.java)?.getNotificationChannel(CHANNEL) ?: return true
        return ch.importance != NotificationManager.IMPORTANCE_NONE
    }

    private fun notify(ctx: Context): Boolean {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return false
        runCatching {
            if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Cut-off dictations", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Words from a dictation that stopped early, kept for 24 hours."
                }
            )
        }
        if (!canNotify(ctx)) return false
        fun broadcast(action: String, rc: Int) = PendingIntent.getBroadcast(
            ctx, rc, Intent(ctx, EdgeRescueReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_session)
            .setContentTitle(TITLE)
            .setContentText(LINE)
            .setContentIntent(broadcast(EdgeRescueReceiver.ACTION_COPY, 11))
            .setDeleteIntent(broadcast(EdgeRescueReceiver.ACTION_DISMISS, 12))
            .setAutoCancel(true)
            .setTimeoutAfter(MAX_AGE_MS)
            .build()
        return runCatching { nm.notify(NOTIF_ID, n) }.isSuccess
    }

    /**
     * Puts the words on the clipboard; the file is deleted only if that worked. Android 13+
     * shows its own "copied" note. Returns true if copied.
     */
    fun copy(ctx: Context): Boolean {
        val text = read(ctx) ?: run {
            toast(ctx, "Those words are gone (kept for 24 hours).")
            return false
        }
        val ok = runCatching {
            ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Dictation", text))
        }.onFailure { CrashLog.error(ctx, "Copy cut-off dictation", it) }.isSuccess
        if (ok) {
            delete(ctx)
            if (Build.VERSION.SDK_INT < 33) toast(ctx, "Copied")
        } else toast(ctx, "Couldn't copy it. Try again.")
        return ok
    }

    private fun toast(ctx: Context, s: String) =
        android.os.Handler(android.os.Looper.getMainLooper()).post { Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show() }
}

/** The "Dictation cut off" notification: a tap copies the words, a swipe deletes them. */
class EdgeRescueReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            ACTION_COPY -> {
                val pending = goAsync()
                Thread {
                    try {
                        EdgeRescue.copy(ctx)
                        SpeechKitEdgeService.instance?.rescueChanged()
                    } finally { pending.finish() }
                }.start()
            }
            ACTION_DISMISS -> {
                EdgeRescue.delete(ctx)
                SpeechKitEdgeService.instance?.rescueChanged()
            }
        }
    }

    companion object {
        const val ACTION_COPY = "com.uni404.speechkit.EDGE_RESCUE_COPY"
        const val ACTION_DISMISS = "com.uni404.speechkit.EDGE_RESCUE_DISMISS"
    }
}
